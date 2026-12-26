package dev.endlesshorizon.gen;

import com.google.gson.Gson;
import dev.endlesshorizon.EndlessHorizon;
import dev.endlesshorizon.far.SavedChunkReader;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.entity.boss.ServerBossBar;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtString;
import net.minecraft.nbt.scanner.NbtScanQuery;
import net.minecraft.nbt.scanner.SelectiveNbtCollector;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerChunkLoadingManager;
import net.minecraft.server.world.ServerChunkManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.dimension.DimensionType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;

/** The work behind /loadchunks: makes and saves every chunk around a point. Runs on the singleplayer server's thread. */
public final class ChunkLoadTask {
    /** A ticket is how the game asks for a chunk. This kind only loads, nothing in the chunk runs. */
    private static final ChunkTicketType TICKET = new ChunkTicketType(ChunkTicketType.NO_EXPIRATION, ChunkTicketType.FOR_LOADING);
    private static final int MOST_AT_ONCE = Math.clamp(Runtime.getRuntime().availableProcessors() * 10L, 32, 128);
    private static final int MOST_IN_MEMORY = 6000;
    private static final long FREE_DISK_NEEDED = 4L << 30;
    private static final String FILE = "endless-horizon.json";

    private static volatile ChunkLoadTask current;

    /** What gets written to the world folder so a half finished task survives closing the game. */
    private static final class Saved {
        String dimension;
        int centerX, centerZ, radius;
        long square, done;
        boolean paused;
    }

    /** One 32x32 square of the work. */
    private static final class Square {
        final long number, before;
        int open;
        boolean handedOut;

        Square(long number, long before) {
            this.number = number;
            this.before = before;
        }
    }

    private record Held(ChunkPos pos, long since) {
    }

    private record Todo(ChunkPos pos, Square square) {
    }

    private final IntegratedServer server;
    private final ServerWorld world;
    private final ServerChunkManager chunks;
    private final Path regionFolder;
    private final int centerX, centerZ, radius;
    private final long total, squares;
    private final ServerBossBar bar = new ServerBossBar(Text.literal("Loading chunks"), BossBar.Color.GREEN, BossBar.Style.PROGRESS);
    private final ArrayDeque<Todo> toMake = new ArrayDeque<>();
    /** Squares with chunks still in the making, oldest first. After a restart the work begins again at the oldest. */
    private final ArrayDeque<Square> unfinished = new ArrayDeque<>();
    /** Chunks near a player, kept for a few seconds until light from their neighbours has spread and then saved by us. */
    private final ArrayDeque<Held> held = new ArrayDeque<>();
    /** {time, done} once a second, for the speed. */
    private final ArrayDeque<long[]> history = new ArrayDeque<>();

    /** visited counts every chunk handed out so far, done only the finished ones. */
    private long square, visited, done;
    private int inSquare, working, failed;
    private boolean paused, stopped;
    private long lastSecond, lastSave;
    private double speed;
    private volatile String status = "starting";

    private ChunkLoadTask(IntegratedServer server, ServerWorld world, int centerX, int centerZ, int radius) {
        this.server = server;
        this.world = world;
        this.chunks = world.getChunkManager();
        this.regionFolder = DimensionType.getSaveDirectory(world.getRegistryKey(), server.getSavePath(WorldSavePath.ROOT)).resolve("region");
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.radius = radius;
        this.total = radius < 0 ? -1 : LoadOrder.chunksWithin(radius);
        this.squares = radius < 0 ? Long.MAX_VALUE : LoadOrder.squaresFor(radius);
    }

    public static ChunkLoadTask current() {
        return current;
    }

    /** Radius in chunks, or -1 to keep going until stopped. */
    public static void start(IntegratedServer server, ServerWorld world, int centerX, int centerZ, int radius) {
        server.execute(() -> {
            if (current != null) current.stop();
            current = new ChunkLoadTask(server, world, centerX, centerZ, radius);
            current.save();
        });
    }

    public void setPaused(boolean paused) {
        server.execute(() -> {
            this.paused = paused;
            history.clear();
            speed = 0;
            updateBar();
            save();
        });
    }

    public void cancel() {
        server.execute(() -> {
            stop();
            if (current == this) current = null;
            try {
                Files.deleteIfExists(file(server));
            } catch (IOException ignored) {
            }
        });
    }

    public boolean paused() {
        return paused;
    }

    public String status() {
        return status;
    }

    public long done() {
        return done;
    }

    public static void tick(IntegratedServer server) {
        ChunkLoadTask task = current;
        if (task != null && task.server == server && !task.stopped) task.work();
    }

    private void work() {
        long now = System.currentTimeMillis();
        if (now - lastSecond >= 1000) {
            lastSecond = now;
            everySecond(now);
        }
        if (stopped) return;
        if (server.isPaused()) {
            // the game doesn't unload or save chunks on the pause screen, so memory would fill up
            chunks.tick(() -> true, false);
        }
        letGo(false);
        if (paused) return;

        boolean room = chunks.chunkLoadingManager.getLoadedChunkCount() < MOST_IN_MEMORY;
        while (room && working < MOST_AT_ONCE && !toMake.isEmpty()) make(toMake.poll());
        // looking whether a chunk already exists is quick, so stay ahead of the making
        int looks = 0;
        while (working < MOST_AT_ONCE && toMake.size() < MOST_AT_ONCE && looks++ < 512) {
            Todo next = next();
            if (next == null) break;
            look(next);
        }
        if (square >= squares && working == 0 && toMake.isEmpty() && held.isEmpty()) finish();
    }

    private Todo next() {
        while (square < squares) {
            if (inSquare == 0) unfinished.add(new Square(square, visited));
            Square now = unfinished.peekLast();
            int[] s = LoadOrder.square(square);
            int x0 = (Math.floorDiv(centerX, LoadOrder.SIZE) + s[0]) * LoadOrder.SIZE;
            int z0 = (Math.floorDiv(centerZ, LoadOrder.SIZE) + s[1]) * LoadOrder.SIZE;
            while (inSquare < LoadOrder.SIZE * LoadOrder.SIZE) {
                int row = inSquare / LoadOrder.SIZE, i = inSquare % LoadOrder.SIZE;
                inSquare++;
                int x = x0 + ((row & 1) == 0 ? i : LoadOrder.SIZE - 1 - i), z = z0 + row;
                if (radius >= 0) {
                    long dx = x - centerX, dz = z - centerZ;
                    if (dx * dx + dz * dz > (long) radius * radius) continue;
                }
                ChunkPos pos = new ChunkPos(x, z);
                visited++;
                if (world.getWorldBorder().contains(pos)) {
                    now.open++;
                    return new Todo(pos, now);
                }
                done++;
            }
            inSquare = 0;
            square++;
            now.handedOut = true;
            forgetFinished();
        }
        return null;
    }

    private void finished(Todo todo) {
        done++;
        todo.square.open--;
        forgetFinished();
    }

    private void forgetFinished() {
        while (!unfinished.isEmpty() && unfinished.peek().handedOut && unfinished.peek().open == 0) unfinished.poll();
    }

    private void look(Todo todo) {
        ChunkPos pos = todo.pos;
        if (!Files.exists(regionFolder.resolve("r." + (pos.x >> 5) + "." + (pos.z >> 5) + ".mca"))) {
            toMake.add(todo);
            return;
        }
        SelectiveNbtCollector wanted = new SelectiveNbtCollector(new NbtScanQuery(NbtString.TYPE, "Status"));
        working++;
        chunks.getChunkIoWorker().scanChunk(pos, wanted).handleAsync((nothing, error) -> {
            working--;
            boolean exists = error == null && wanted.getRoot() instanceof NbtCompound nbt && nbt.getString("Status", "").endsWith("full");
            if (exists) finished(todo);
            else toMake.add(todo);
            return null;
        }, server);
    }

    private void make(Todo todo) {
        ChunkPos pos = todo.pos;
        working++;
        CompletableFuture<?> chunk;
        try {
            chunk = chunks.addChunkLoadingTicket(TICKET, pos, 0);
        } catch (RuntimeException e) {
            chunk = CompletableFuture.failedFuture(e);
        }
        chunk.whenCompleteAsync((result, error) -> {
            if (nearPlayer(pos)) held.add(new Held(pos, System.currentTimeMillis()));
            else chunks.removeTicket(TICKET, pos, 0);
            working--;
            finished(todo);
            if (error != null && failed++ < 5) EndlessHorizon.LOG.warn("Could not load chunk {}", pos, error);
        }, server);
    }

    /** The game keeps chunks around players in memory without saving them. */
    private boolean nearPlayer(ChunkPos pos) {
        int near = server.getPlayerManager().getViewDistance() + 16;
        for (ServerPlayerEntity player : world.getPlayers()) {
            if (player.getChunkPos().getChebyshevDistance(pos) <= near) return true;
        }
        return false;
    }

    private void letGo(boolean all) {
        long before = System.currentTimeMillis() - 4000;
        while (!held.isEmpty() && (all || held.peek().since < before)) {
            ChunkPos pos = held.poll().pos;
            WorldChunk chunk = chunks.getWorldChunk(pos.x, pos.z);
            if (chunk != null) ((SavedChunkReader) chunks.chunkLoadingManager).endlesshorizon$save(chunk);
            chunks.removeTicket(TICKET, pos, 0);
        }
    }

    private void everySecond(long now) {
        if (!paused) {
            history.add(new long[]{now, done});
            while (history.size() > 20) history.poll();
            long[] first = history.peek();
            speed = now > first[0] ? (done - first[1]) * 1000.0 / (now - first[0]) : 0;
            long free = server.getSavePath(WorldSavePath.ROOT).toFile().getUsableSpace();
            if (free > 0 && free < FREE_DISK_NEEDED) {
                paused = true;
                tell(Text.literal("Paused loading chunks: less than 4 GB of disk space is left.").formatted(Formatting.RED));
            }
        }
        updateBar();
        if (now - lastSave > 10_000) save();
    }

    private void updateBar() {
        String speedText = paused ? "paused" : speed < 1 ? "" : String.format("%.0f/s", speed);
        String text;
        if (total < 0) {
            text = String.format("Loading chunks: %,d done, %d chunks out", done, LoadOrder.ring(square) * LoadOrder.SIZE);
        } else {
            text = String.format("Loading chunks: %,d of %,d (%d%%)", Math.min(done, total), total, done * 100 / total);
            if (!paused && speed >= 1) speedText += ", " + time((long) ((total - done) / speed)) + " left";
            bar.setPercent(Math.clamp((float) done / total, 0, 1));
        }
        if (!speedText.isEmpty()) text += " · " + speedText;
        status = text;
        bar.setName(Text.literal(text));
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            if (server.isHost(player.getPlayerConfigEntry()) && !bar.getPlayers().contains(player)) bar.addPlayer(player);
        }
    }

    public static String time(long seconds) {
        if (seconds < 60) return Math.max(1, seconds) + " s";
        if (seconds < 3600) return (seconds + 30) / 60 + " min";
        return seconds / 3600 + " h " + seconds % 3600 / 60 + " min";
    }

    private void finish() {
        tell(Text.literal(String.format("All %,d chunks are loaded and saved.", total)).formatted(Formatting.GREEN));
        stop();
        current = null;
        try {
            Files.deleteIfExists(file(server));
        } catch (IOException ignored) {
        }
    }

    private void tell(Text text) {
        for (ServerPlayerEntity player : bar.getPlayers()) player.sendMessage(text, false);
    }

    private void stop() {
        stopped = true;
        letGo(true);
        bar.clearPlayers();
    }

    // ---- surviving a restart

    private static Path file(MinecraftServer server) {
        return server.getSavePath(WorldSavePath.ROOT).resolve(FILE);
    }

    private void save() {
        lastSave = System.currentTimeMillis();
        Saved s = new Saved();
        s.dimension = world.getRegistryKey().getValue().toString();
        s.centerX = centerX;
        s.centerZ = centerZ;
        s.radius = radius;
        Square oldest = unfinished.peek();
        s.square = oldest == null ? square : oldest.number;
        s.done = oldest == null ? visited : oldest.before;
        s.paused = paused;
        try {
            Files.writeString(file(server), new Gson().toJson(s));
        } catch (IOException e) {
            EndlessHorizon.LOG.warn("Could not save the /loadchunks progress", e);
        }
    }

    public static void onServerStarted(MinecraftServer server) {
        current = null;
        if (!(server instanceof IntegratedServer own) || !Files.exists(file(server))) return;
        try {
            Saved s = new Gson().fromJson(Files.readString(file(server)), Saved.class);
            ServerWorld world = server.getWorld(RegistryKey.of(RegistryKeys.WORLD, Identifier.of(s.dimension)));
            if (world == null) return;
            ChunkLoadTask task = new ChunkLoadTask(own, world, s.centerX, s.centerZ, s.radius);
            task.square = s.square;
            task.done = task.visited = s.done;
            task.paused = s.paused;
            current = task;
        } catch (IOException | RuntimeException e) {
            EndlessHorizon.LOG.warn("Could not carry on with /loadchunks", e);
        }
    }

    public static void onServerStopping(MinecraftServer server) {
        ChunkLoadTask task = current;
        if (task == null || task.server != server) return;
        task.save();
        task.stop();
        current = null;
    }
}
