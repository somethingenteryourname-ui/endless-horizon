package dev.endlesshorizon.test;

import dev.endlesshorizon.EndlessHorizon;
import dev.endlesshorizon.far.FarChunk;
import dev.endlesshorizon.far.FarChunks;
import dev.endlesshorizon.gen.ChunkLoadTask;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.block.BlockState;
import net.minecraft.client.gui.screen.option.VideoOptionsScreen;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;

/** Runs in CI, in the real game: loads land with the command, then checks that the far chunks are there and right. */
public class HorizonTest implements FabricClientGameTest {
    private static final List<String> RESULTS = new ArrayList<>();
    private static final int RADIUS = EndlessHorizon.SODIUM ? 28 : 20;
    private static final String KIND = EndlessHorizon.SODIUM ? "sodium" : "vanilla";

    private interface Step {
        void run() throws Throwable;
    }

    private static void log(String s) {
        System.out.println("HORIZONTEST " + s);
    }

    private static void check(String name, boolean ok, String details) {
        String line = (ok ? "CHECK PASS " : "CHECK FAIL ") + name + " :: " + details;
        RESULTS.add(line);
        log(line);
    }

    private static void section(String name, Step step) {
        long t = System.nanoTime();
        log("---- " + name);
        try {
            step.run();
        } catch (Throwable e) {
            check("section " + name, false, "threw " + e);
            e.printStackTrace(System.out);
        }
        log("---- " + name + " took " + (System.nanoTime() - t) / 1_000_000_000L + " s");
    }

    private static ServerPlayerEntity player(MinecraftServer server) {
        return server.getPlayerManager().getPlayerList().get(0);
    }

    private static void command(ClientGameTestContext ctx, String command) {
        ctx.runOnClient(mc -> mc.player.networkHandler.sendChatCommand(command));
        ctx.waitTicks(3);
    }

    private static String state(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            FarChunks f = FarChunks.active();
            return f == null ? "none" : "far=" + f.count() + " live=" + f.liveCount() + " waiting=" + f.waiting() + " farthest=" + f.farthest()
                    + " mb=" + (f.bytesUsed() >> 20) + " fog=" + f.fogDistance() + " limit=" + f.memoryLimit() + " | " + mc.worldRenderer.getChunksDebugString() + " fps=" + mc.getCurrentFps() + " ours=" + f.frameMicros() + "us";
        });
    }

    private static void settle(ClientGameTestContext ctx) {
        for (int i = 0; i < 300; i++) {
            ctx.waitTicks(10);
            if (ctx.computeOnClient(mc -> FarChunks.active() != null && FarChunks.active().settled())) return;
        }
        log("did not settle: " + state(ctx));
    }

    private static void shot(ClientGameTestContext ctx, TestSingleplayerContext sp, String name) {
        drawn(ctx);
        ctx.waitTicks(80);
        ctx.takeScreenshot(KIND + "_" + name);
        log("screenshot " + name + " " + state(ctx));
    }

    /** Waits until the renderer has been idle for a while; it says it is done between two batches too. */
    private static void drawn(ClientGameTestContext ctx) {
        int idle = 0;
        String before = "";
        for (int i = 0; i < 150; i++) {
            ctx.waitTicks(10);
            String now = ctx.computeOnClient(mc -> mc.worldRenderer.isTerrainRenderComplete() + mc.worldRenderer.getChunksDebugString().replaceAll("fps.*", ""));
            idle = now.startsWith("true") && now.equals(before) ? idle + 1 : 0;
            before = now;
            if (idle >= 8) {
                log("drawn after " + i * 10 + " ticks");
                return;
            }
        }
        log("still drawing: " + state(ctx));
    }

    /** Sodium keeps its own list of what to draw. Every chunk that has all its neighbours must be on it. */
    private static void sodiumDrawsAll(ClientGameTestContext ctx, String when) {
        if (!EndlessHorizon.SODIUM) return;
        ctx.waitTicks(20);
        String r = ctx.computeOnClient(mc -> {
            int ready = 0;
            ChunkPos c = mc.player.getChunkPos();
            for (int x = -90; x <= 90; x++) for (int z = -90; z <= 90; z++) {
                boolean all = true;
                for (int i = 0; i < 9 && all; i++) all = mc.world.getChunkManager().isChunkLoaded(c.x + x + i % 3 - 1, c.z + z + i / 3 - 1);
                if (all) ready++;
            }
            int drawn = Integer.parseInt(mc.worldRenderer.getChunksDebugString().split("/")[1].split(" ")[0]) / mc.world.countVerticalSections();
            return ready + " ready, " + drawn + " in Sodium";
        });
        check("Sodium draws every chunk " + when, r.split(" ")[0].equals(r.split(" ")[2]), r);
    }

    private static void fly(ClientGameTestContext ctx, TestSingleplayerContext sp, double x, double y, double z, float yaw, float pitch) {
        sp.getServer().runOnServer(server -> {
            ServerPlayerEntity p = player(server);
            p.teleport((ServerWorld) p.getEntityWorld(), x, y, z, Set.of(), yaw, pitch, false);
            p.getAbilities().allowFlying = true;
            p.getAbilities().flying = true;
            p.sendAbilitiesUpdate();
        });
        ctx.waitTicks(20);
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            mc.options.getMaxFps().setValue(60);
            mc.options.getSimulationDistance().setValue(5);
            EndlessHorizon.config().liveDistance = 5;
        });
        section("slider", () -> slider(ctx));
        TestWorldSave[] save = new TestWorldSave[1];
        section("own world", () -> save[0] = ownWorld(ctx));
        if (save[0] != null) section("own world again", () -> again(ctx, save[0]));
        section("server", () -> server(ctx));
        log("==== SUMMARY " + KIND);
        for (String s : RESULTS) log(s);
    }

    private void slider(ClientGameTestContext ctx) throws java.io.IOException {
        String text = ctx.computeOnClient(mc -> {
            mc.options.getViewDistance().setValue(EndlessHorizon.INFINITE);
            return mc.options.getViewDistance().toString() + " value " + mc.options.getViewDistance().getValue() + " clamped " + mc.options.getClampedViewDistance();
        });
        check("Infinite is accepted", text.endsWith("value " + EndlessHorizon.INFINITE + " clamped " + EndlessHorizon.REACH), text);
        ctx.runOnClient(mc -> mc.options.write());
        String saved = ctx.computeOnClient(mc -> java.nio.file.Files.readAllLines(mc.runDirectory.toPath().resolve("options.txt")).stream().filter(l -> l.startsWith("renderDistance")).findFirst().orElse("none"));
        check("Infinite is saved", saved.equals("renderDistance:" + EndlessHorizon.INFINITE), saved);
        ctx.setScreen(() -> new VideoOptionsScreen(null, net.minecraft.client.MinecraftClient.getInstance(), net.minecraft.client.MinecraftClient.getInstance().options));
        ctx.waitTicks(20);
        for (int i = 0; i < 6; i++) ctx.getInput().scroll(-1);
        ctx.waitTicks(5);
        ctx.takeScreenshot(KIND + "_00_video_settings");
        if (EndlessHorizon.SODIUM) {
            ctx.setScreen(() -> {
                try {
                    return (net.minecraft.client.gui.screen.Screen) Class.forName("net.caffeinemc.mods.sodium.client.gui.VideoSettingsScreen")
                            .getMethod("createScreen", net.minecraft.client.gui.screen.Screen.class).invoke(null, (Object) null);
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
            });
            ctx.waitTicks(20);
            ctx.takeScreenshot(KIND + "_00_sodium_settings");
        }
        ctx.setScreen(() -> new net.minecraft.client.gui.screen.TitleScreen());
        ctx.waitTicks(10);
    }

    private TestWorldSave ownWorld(ClientGameTestContext ctx) {
        try (TestSingleplayerContext sp = ctx.worldBuilder().adjustSettings(c -> c.setSeed("8675309")).setUseConsistentSettings(false).create()) {
            sp.getServer().runCommand("gamemode spectator @a");
            sp.getServer().runCommand("time set noon");
            sp.getServer().runCommand("gamerule advance_time false");
            ctx.runOnClient(mc -> mc.options.hudHidden = false);
            ctx.waitTicks(100);
            log("start " + state(ctx));
            fly(ctx, sp, 8, 190, 8, 225, 14);
            shot(ctx, sp, "01_before");

            section("loadchunks", () -> {
                long t = System.nanoTime();
                command(ctx, "loadchunks " + RADIUS);
                boolean shown = false;
                for (int i = 0; i < 2000; i++) {
                    ctx.waitTicks(20);
                    if (i % 10 == 0) log("loading: " + ctx.computeOnClient(mc -> ChunkLoadTask.current() == null ? "done" : ChunkLoadTask.current().status()) + " | " + state(ctx));
                    if (!shown && i == 12) {
                        ctx.takeScreenshot(KIND + "_02_loading");
                        shown = true;
                    }
                    if (ctx.computeOnClient(mc -> ChunkLoadTask.current() == null)) break;
                }
                double s = (System.nanoTime() - t) / 1e9;
                check("loadchunks finishes", ctx.computeOnClient(mc -> ChunkLoadTask.current() == null), String.format("%.0f s", s));
                settle(ctx);
                int want = 0;
                for (int x = -RADIUS; x <= RADIUS; x++) for (int z = -RADIUS; z <= RADIUS; z++) if (x * x + z * z <= RADIUS * RADIUS) want++;
                int need = want;
                int have = ctx.computeOnClient(mc -> {
                    int n = 0;
                    ChunkPos c = mc.player.getChunkPos();
                    for (int x = -RADIUS; x <= RADIUS; x++) for (int z = -RADIUS; z <= RADIUS; z++)
                        if (x * x + z * z <= RADIUS * RADIUS && mc.world.getChunkManager().isChunkLoaded(c.x + x, c.z + z)) n++;
                    return n;
                });
                check("every chunk in the circle is visible", have == need, have + " of " + need + " " + state(ctx));
                ctx.waitTicks(400);
                int server = sp.getServer().computeOnServer(sv -> player(sv).getEntityWorld().getChunkManager().getLoadedChunkCount());
                check("the server let go of them", server <= 1600, server + " chunks loaded on the server");
            });
            fly(ctx, sp, 8, 190, 8, 225, 14);
            ctx.runOnClient(mc -> mc.options.hudHidden = true);
            shot(ctx, sp, "03_after");
            sodiumDrawsAll(ctx, "after loading");
            section("far chunks match the world", () -> compare(ctx, sp));
            section("fly across the edge", () -> {
                // over land that was far until now
                fly(ctx, sp, 8 + 14 * 16, 130, 8, 90, 10);
                ctx.waitTicks(100);
                settle(ctx);
                String holes = holes(ctx, RADIUS - 15);
                check("no holes after moving", holes.isEmpty(), holes.isEmpty() ? state(ctx) : holes);
                String mixed = ctx.computeOnClient(mc -> {
                    ChunkPos c = mc.player.getChunkPos();
                    return (mc.world.getChunk(c.x, c.z) instanceof FarChunk ? "far" : "live") + " here, " + (mc.world.getChunk(0, 0) instanceof FarChunk ? "far" : "live") + " at the start";
                });
                check("live here, far where we were", mixed.equals("live here, far at the start"), mixed);
                sodiumDrawsAll(ctx, "after moving");
                shot(ctx, sp, "04_moved");
                compare(ctx, sp);
                fly(ctx, sp, 8, 190, 8, 45, 14);
                ctx.waitTicks(100);
                settle(ctx);
                holes(ctx, RADIUS);
                sodiumDrawsAll(ctx, "after going back");
                shot(ctx, sp, "05_back");
                for (int i = 0; i < 30; i++) {
                    fly(ctx, sp, 8 + i * 13, 150, 8 + i * 5, 225, 12);
                }
                settle(ctx);
                sodiumDrawsAll(ctx, "after flying around");
                check("still right after flying around", holes(ctx, 6).isEmpty(), state(ctx));
                compare(ctx, sp);
            });
            section("high up", () -> {
                fly(ctx, sp, 8, 300, 8, 225, 20);
                shot(ctx, sp, "06_high");
            });
            section("other dimensions", () -> {
                sp.getServer().runCommand("execute in minecraft:the_nether run tp @a 8 90 8");
                ctx.waitTicks(100);
                log("nether " + state(ctx));
                sp.getServer().runCommand("execute in minecraft:overworld run tp @a 8 160 8 45 12");
                ctx.waitTicks(100);
                settle(ctx);
                check("far chunks come back after the Nether", ctx.computeOnClient(mc -> FarChunks.active().count()) > RADIUS * RADIUS * 2, state(ctx));
            });
            section("commands", () -> {
                command(ctx, "loadchunks infinite");
                ctx.waitTicks(100);
                command(ctx, "loadchunks pause");
                ctx.waitTicks(20);
                check("pause", ctx.computeOnClient(mc -> ChunkLoadTask.current() != null && ChunkLoadTask.current().paused()), "");
                command(ctx, "loadchunks resume");
                command(ctx, "horizon");
                ctx.waitTicks(40);
                ctx.runOnClient(mc -> mc.options.hudHidden = false);
                ctx.waitTicks(5);
                ctx.takeScreenshot(KIND + "_07_status");
                command(ctx, "horizon distance 16");
                ctx.waitTicks(40);
                settle(ctx);
                check("distance command", ctx.computeOnClient(mc -> mc.options.getViewDistance().getValue()) == 16 && ctx.computeOnClient(mc -> FarChunks.active().farthest()) <= 18, state(ctx));
                command(ctx, "horizon distance infinite");
                // left running on purpose, the next section checks that it carries on
            });
            return sp.getWorldSave();
        }
    }

    private void again(ClientGameTestContext ctx, TestWorldSave save) {
        try (TestSingleplayerContext sp = save.open()) {
            ctx.waitTicks(60);
            check("loadchunks carries on after leaving", ctx.computeOnClient(mc -> ChunkLoadTask.current() != null), ctx.computeOnClient(mc -> ChunkLoadTask.current() == null ? "gone" : ChunkLoadTask.current().status()));
            command(ctx, "loadchunks stop");
            settle(ctx);
            int n = ctx.computeOnClient(mc -> FarChunks.active().count());
            check("far chunks are there right after joining", n > RADIUS * RADIUS * 2, state(ctx));
            compare(ctx, sp);
            section("pause screen", () -> {
                command(ctx, "loadchunks 32");
                ctx.waitTicks(20);
                long[] before = {ctx.computeOnClient(mc -> ChunkLoadTask.current() == null ? -1L : ChunkLoadTask.current().done())};
                ctx.setScreen(() -> new net.minecraft.client.gui.screen.GameMenuScreen(true));
                ctx.waitTicks(200);
                long after = ctx.computeOnClient(mc -> ChunkLoadTask.current() == null ? Long.MAX_VALUE : ChunkLoadTask.current().done());
                check("carries on while paused", after > before[0], before[0] + " -> " + after + " paused=" + ctx.computeOnClient(mc -> mc.isPaused()));
                ctx.setScreen(() -> null);
                command(ctx, "loadchunks stop");
            });
        }
    }

    private void server(ClientGameTestContext ctx) {
        Properties p = new Properties();
        p.setProperty("view-distance", "4");
        p.setProperty("level-type", "minecraft:normal");
        p.setProperty("generate-structures", "true");
        p.setProperty("level-seed", "8675309");
        try (TestDedicatedServerContext server = ctx.worldBuilder().createServer(p)) {
            int[] seen = new int[1];
            try (TestServerConnection c = server.connect()) {
                ctx.waitTicks(100);
                server.runCommand("gamemode spectator @a");
                for (int i = 0; i <= 8; i++) {
                    server.runCommand("tp @a " + (8 + i * 32) + " 160 8 90 12");
                    ctx.waitTicks(40);
                }
                ctx.waitTicks(40);
                log("server " + state(ctx));
                seen[0] = ctx.computeOnClient(mc -> FarChunks.active().count());
                check("explored server chunks stay visible", seen[0] > 80, state(ctx));
                command(ctx, "loadchunks 20");
                check("no loading on servers", ctx.computeOnClient(mc -> ChunkLoadTask.current() == null), "");
                drawn(ctx);
                ctx.waitTicks(60);
                ctx.takeScreenshot(KIND + "_08_server");
            }
            ctx.waitTicks(20);
            try (TestServerConnection c = server.connect()) {
                ctx.waitTicks(100);
                settle(ctx);
                int n = ctx.computeOnClient(mc -> FarChunks.active().count());
                check("remembered after joining again", n >= seen[0] - 5, n + " now, " + seen[0] + " before");
                String wrong = ctx.computeOnClient(mc -> {
                    int blocks = 0, dark = 0, chunks = 0;
                    for (int x = -5; x < 22; x++) for (int z = -5; z < 6; z++) {
                        if (!(mc.world.getChunk(x, z) instanceof FarChunk f)) continue;
                        chunks++;
                        int y = f.sampleHeightmap(Heightmap.Type.WORLD_SURFACE, 8, 8);
                        BlockPos top = new BlockPos(x * 16 + 8, y, z * 16 + 8);
                        if (mc.world.getBlockState(top).isAir() && mc.world.getBlockState(top.down()).isAir()) blocks++;
                        if (mc.world.getLightLevel(LightType.SKY, top.up(2)) < 15) dark++;
                    }
                    return chunks + " chunks, " + blocks + " without ground, " + dark + " dark";
                });
                check("remembered chunks look right", wrong.endsWith(", 0 dark"), wrong);
            }
        }
    }

    private static String holes(ClientGameTestContext ctx, int radius) {
        return ctx.computeOnClient(mc -> {
            StringBuilder s = new StringBuilder();
            int n = 0;
            ChunkPos c = mc.player.getChunkPos();
            for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++)
                if (x * x + z * z <= radius * radius && !mc.world.getChunkManager().isChunkLoaded(c.x + x, c.z + z) && n++ < 10) s.append(x).append(',').append(z).append(' ');
            return n == 0 ? "" : n + " holes: " + s;
        });
    }

    private record Sample(int x, int y, int z, BlockState state, int sky, int block) {
    }

    /** Takes blocks and light around the surface of far chunks and compares them with the server's. */
    private static void compare(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        List<Sample> samples = ctx.computeOnClient(mc -> {
            ClientWorld w = mc.world;
            List<Sample> out = new ArrayList<>();
            ChunkPos c = mc.player.getChunkPos();
            for (int cx = -RADIUS; cx <= RADIUS; cx += 3) for (int cz = -RADIUS; cz <= RADIUS; cz += 3) {
                if (!(w.getChunk(c.x + cx, c.z + cz) instanceof FarChunk f)) continue;
                for (int i = 0; i < 4; i++) {
                    int lx = 3 + i * 3, lz = 13 - i * 3, y = f.sampleHeightmap(Heightmap.Type.WORLD_SURFACE, lx, lz);
                    for (int dy = -4; dy <= 2; dy++) {
                        BlockPos p = new BlockPos(f.getPos().getStartX() + lx, y + dy, f.getPos().getStartZ() + lz);
                        out.add(new Sample(p.getX(), p.getY(), p.getZ(), w.getBlockState(p), w.getLightLevel(LightType.SKY, p), w.getLightLevel(LightType.BLOCK, p)));
                    }
                }
            }
            return out;
        });
        String r = sp.getServer().computeOnServer(s -> {
            World w = s.getOverworld();
            int blocks = 0, plants = 0, light = 0;
            StringBuilder examples = new StringBuilder();
            BlockPos.Mutable p = new BlockPos.Mutable();
            for (Sample a : samples) {
                p.set(a.x, a.y, a.z);
                w.getChunk(a.x >> 4, a.z >> 4);
                BlockState real = w.getBlockState(p);
                if (!real.isOf(a.state.getBlock())) {
                    if (a.state.isAir() && !real.isSolidBlock(w, p) || a.state.getFluidState().isStill() && real.getFluidState().isStill()) plants++;
                    else if (blocks++ < 6) examples.append(p.toShortString()).append(" far ").append(a.state).append(" real ").append(real).append(" | ");
                }
                if (w.getLightLevel(LightType.SKY, p) != a.sky || w.getLightLevel(LightType.BLOCK, p) != a.block) {
                    if (light++ < 6) examples.append(p.toShortString()).append(" light far ").append(a.sky).append('/').append(a.block).append(" real ")
                            .append(w.getLightLevel(LightType.SKY, p)).append('/').append(w.getLightLevel(LightType.BLOCK, p)).append(" | ");
                }
            }
            return blocks + " wrong blocks, " + light + " wrong lights, " + plants + " plants left out, of " + samples.size() + ". " + examples;
        });
        int wrongBlocks = Integer.parseInt(r.split(" ")[0]), wrongLights = Integer.parseInt(r.split(", ")[1].split(" ")[0]);
        check("far chunks equal the server's", samples.size() > 200 && wrongBlocks <= samples.size() / 200 && wrongLights <= samples.size() / 100, r);
    }
}
