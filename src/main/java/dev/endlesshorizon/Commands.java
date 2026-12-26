package dev.endlesshorizon;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.endlesshorizon.far.FarChunks;
import dev.endlesshorizon.gen.ChunkLoadTask;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.MinecraftClient;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.ChunkPos;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/** /loadchunks and /horizon. They run in the client, so your own worlds don't need cheats for them. */
final class Commands {
    private static final int DEFAULT_RADIUS = 128;
    private static final int FOREVER = -1;

    static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(loading(literal("loadchunks")));
        dispatcher.register(literal("horizon")
                .executes(c -> status(c.getSource()))
                .then(literal("status").executes(c -> status(c.getSource())))
                .then(loading(literal("load")))
                .then(literal("distance")
                        .then(literal("infinite").executes(c -> distance(c.getSource(), EndlessHorizon.INFINITE)))
                        .then(argument("chunks", IntegerArgumentType.integer(2, EndlessHorizon.INFINITE - 1))
                                .executes(c -> distance(c.getSource(), IntegerArgumentType.getInteger(c, "chunks")))))
                .then(literal("live")
                        .then(argument("chunks", IntegerArgumentType.integer(2, 32))
                                .executes(c -> live(c.getSource(), IntegerArgumentType.getInteger(c, "chunks"))))));
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> loading(LiteralArgumentBuilder<FabricClientCommandSource> root) {
        return root.executes(c -> load(c.getSource(), DEFAULT_RADIUS))
                .then(literal("infinite").executes(c -> load(c.getSource(), FOREVER)))
                .then(argument("radius", IntegerArgumentType.integer(1, 2000))
                        .executes(c -> load(c.getSource(), IntegerArgumentType.getInteger(c, "radius"))))
                .then(literal("pause").executes(c -> pause(c.getSource(), true)))
                .then(literal("resume").executes(c -> pause(c.getSource(), false)))
                .then(literal("stop").executes(c -> stop(c.getSource())));
    }

    private static int load(FabricClientCommandSource source, int radius) {
        MinecraftClient client = source.getClient();
        IntegratedServer server = client.getServer();
        if (server == null) {
            source.sendError(Text.literal("Only a server can make its own chunks. Here, everything you explore is remembered and stays visible. "
                    + "To fill in the rest, run a chunk loading plugin on the server and fly around."));
            return 0;
        }
        ServerWorld world = server.getWorld(source.getWorld().getRegistryKey());
        if (world == null) return 0;

        int slider = client.options.getViewDistance().getValue();
        if (!EndlessHorizon.isInfinite(slider) && (radius == FOREVER || slider < radius)) {
            EndlessHorizon.setRenderDistance(client, EndlessHorizon.INFINITE);
            source.sendFeedback(Text.literal("Render distance is now Infinite.").formatted(Formatting.GREEN));
        }
        ChunkPos at = source.getPlayer().getChunkPos();
        ChunkLoadTask.start(server, world, at.x, at.z, radius);
        if (radius == FOREVER) {
            source.sendFeedback(Text.literal("Loading all chunks around you, further and further out, until you type /loadchunks stop."));
        } else {
            source.sendFeedback(Text.literal(String.format("Loading all chunks within %d chunks (%,d blocks) of you. You can keep playing, and if you leave it carries on next time.",
                    radius, radius * 16)));
        }
        return 1;
    }

    private static int pause(FabricClientCommandSource source, boolean pause) {
        ChunkLoadTask task = running(source);
        if (task == null) return 0;
        task.setPaused(pause);
        source.sendFeedback(Text.literal(pause ? "Paused. /loadchunks resume carries on." : "Carrying on."));
        return 1;
    }

    private static int stop(FabricClientCommandSource source) {
        ChunkLoadTask task = running(source);
        if (task == null) return 0;
        task.cancel();
        source.sendFeedback(Text.literal(String.format("Stopped after %,d chunks. They are saved and stay visible.", task.done())));
        return 1;
    }

    private static ChunkLoadTask running(FabricClientCommandSource source) {
        ChunkLoadTask task = source.getClient().getServer() == null ? null : ChunkLoadTask.current();
        if (task == null) source.sendError(Text.literal("No chunks are being loaded. Start with /loadchunks."));
        return task;
    }

    private static int distance(FabricClientCommandSource source, int slider) {
        EndlessHorizon.setRenderDistance(source.getClient(), slider);
        source.sendFeedback(Text.literal("Render distance is now " + name(slider) + "."));
        return 1;
    }

    private static int live(FabricClientCommandSource source, int chunks) {
        EndlessHorizon.config().liveDistance = chunks;
        EndlessHorizon.config().save();
        source.sendFeedback(Text.literal("In your own worlds, chunks within " + chunks + " are fully live now. The rest are far chunks."));
        return 1;
    }

    private static String name(int slider) {
        return EndlessHorizon.isInfinite(slider) ? "Infinite" : slider + " chunks";
    }

    private static int status(FabricClientCommandSource source) {
        FarChunks far = FarChunks.active();
        source.sendFeedback(Text.literal("Render distance: " + name(source.getClient().options.getViewDistance().getValue())).formatted(Formatting.AQUA));
        if (far != null) {
            source.sendFeedback(Text.literal(String.format("Showing %,d far chunks, up to %d chunks away%s.", far.count(), far.farthest(),
                    far.waiting() > 0 ? ", more on the way" : "")));
            source.sendFeedback(Text.literal(String.format("Memory for them: %,d of %,d MB", far.bytesUsed() >> 20, EndlessHorizon.config().memoryBudget() >> 20)));
            if (far.memoryLimit() > 0) {
                source.sendFeedback(Text.literal("Memory is what stops it at " + far.memoryLimit() + " chunks. Give Minecraft more RAM in your launcher to see further.")
                        .formatted(Formatting.YELLOW));
            }
        }
        ChunkLoadTask task = source.getClient().getServer() == null ? null : ChunkLoadTask.current();
        if (task != null) source.sendFeedback(Text.literal(task.status()));
        return 1;
    }
}
