package dev.endlesshorizon.far;

import dev.endlesshorizon.EndlessHorizon;
import dev.endlesshorizon.sodium.SodiumChunks;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientChunkManager;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.packet.s2c.play.LightData;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.LightType;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shows chunks past the ones the server sends. One of these belongs to each client world.
 * Except where noted, everything here runs on the render thread.
 */
public final class FarChunks {
    /** Put on the game's client chunk manager by a mixin. */
    public interface Holder {
        FarChunks endlesshorizon$far();
    }

    /** Put on the game's light engine by a mixin. */
    public interface LightUser {
        void endlesshorizon$use(FarChunks far, LightType type);
    }

    private static final int MOST_LOADING = 96;
    /** Memory limits never bring far chunks closer than this. */
    private static final int LEAST_REACH = 32;
    private static final int THREADS = Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 4);
    private static final ExecutorService READERS = Executors.newFixedThreadPool(THREADS, r -> {
        Thread t = new Thread(r, "Endless Horizon reading");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });

    private static volatile FarChunks active;

    private final ClientWorld world;
    private final ClientChunkManager manager;
    private final RegistryKey<World> dimension;

    /** Both read from the threads that build chunk meshes too. */
    private final Long2ObjectMap<FarChunk> far = Long2ObjectMaps.synchronize(new Long2ObjectOpenHashMap<>());
    private final Long2ObjectMap<FarLight> light = Long2ObjectMaps.synchronize(new Long2ObjectOpenHashMap<>());

    /** Chunks the server sent and has not taken back. */
    private final Long2ObjectOpenHashMap<WorldChunk> live = new Long2ObjectOpenHashMap<>();
    /** Light packets the game has received but not applied yet. */
    private final Long2ObjectOpenHashMap<LightData> waitingLight = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Job> loading = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet missing = new LongOpenHashSet();
    private final ConcurrentLinkedQueue<Job> arrived = new ConcurrentLinkedQueue<>();
    /** Chunks a singleplayer server just wrote. Filled by the server thread. */
    private final ConcurrentLinkedQueue<Long> written = new ConcurrentLinkedQueue<>();
    private final List<ChunkFormat.Snapshot> leaving = new ArrayList<>();

    private ChunkFormat format;
    private ChunkSource source;
    private boolean closed;

    private int liveDistance;
    private int centerX, centerZ, reach = -1;
    private int cursor;
    private boolean sweepNeeded;
    private long lastSweep, lastCheck, lastFrame;

    private long bytes;
    private int memoryReach = EndlessHorizon.REACH;
    private boolean outOfMemory;
    private int farthestSquared;
    private float fog;
    private float frameMicros;

    private static final class Job {
        final int x, z;
        volatile boolean cancelled;
        FarChunk chunk;

        Job(int x, int z) {
            this.x = x;
            this.z = z;
        }
    }

    public FarChunks(ClientWorld world, ClientChunkManager manager, int liveDistance) {
        this.world = world;
        this.manager = manager;
        this.dimension = world.getRegistryKey();
        this.liveDistance = liveDistance;
        for (LightType type : LightType.values()) {
            if (manager.getLightingProvider().get(type) instanceof LightUser user) user.endlesshorizon$use(this, type);
        }
        if (manager.getLightingProvider() instanceof LightUser user) user.endlesshorizon$use(this, null);
    }

    public static FarChunks of(ClientWorld world) {
        return world == null ? null : ((Holder) world.getChunkManager()).endlesshorizon$far();
    }

    public static FarChunks active() {
        return active;
    }

    /** Called every tick with the world the player is in, or null. */
    public static void follow(ClientWorld world) {
        FarChunks now = of(world);
        if (now == active) return;
        FarChunks old = active;
        active = now;
        if (old != null) old.close();
    }

    /** Any thread: a singleplayer world just saved this finished chunk. */
    public static void onWritten(RegistryKey<World> dimension, ChunkPos pos) {
        FarChunks f = active;
        if (f != null && f.dimension == dimension) f.written.add(pos.toLong());
    }

    // ---- looked up by the game, any thread

    public WorldChunk chunk(int x, int z) {
        return far.get(ChunkPos.toLong(x, z));
    }

    public FarLight light(int x, int z) {
        return light.get(ChunkPos.toLong(x, z));
    }

    // ---- every frame

    public void frame(MinecraftClient client) {
        if (closed || this != active || client.player == null) return;
        long now = System.nanoTime();
        update(client, now);
        frameMicros += ((System.nanoTime() - now) / 1000f - frameMicros) * 0.02f;
    }

    private void update(MinecraftClient client, long now) {
        float seconds = Math.min((now - lastFrame) / 1e9f, 0.5f);
        lastFrame = now;
        if (source == null) start(client);

        int newReach = EndlessHorizon.config().enabled ? EndlessHorizon.reach(client.options.getViewDistance().getValue()) : 0;
        ChunkPos at = client.player.getChunkPos();
        if (at.x != centerX || at.z != centerZ || newReach != reach) {
            centerX = at.x;
            centerZ = at.z;
            reach = newReach;
            cursor = 0;
            sweepNeeded = true;
        }
        if (now - lastCheck > 2_000_000_000L) {
            lastCheck = now;
            checkMemory();
        }
        if (sweepNeeded && now - lastSweep > 300_000_000L) {
            lastSweep = now;
            sweepNeeded = false;
            sweep();
        }

        long deadline = now + 1_500_000L;
        do {
            Job job = arrived.poll();
            if (job == null) break;
            finish(job);
        } while (System.nanoTime() < deadline);

        // new land from /loadchunks or exploring
        while (loading.size() < MOST_LOADING) {
            Long pos = written.poll();
            if (pos == null) break;
            int x = ChunkPos.getPackedX(pos), z = ChunkPos.getPackedZ(pos);
            source.nowHas(x, z);
            missing.remove((long) pos);
            if (wanted(x, z) && !present(pos)) load(x, z);
        }
        search();

        float target = Math.clamp((float) Math.sqrt(farthestSquared), Math.min(liveDistance, Math.max(reach, 2)), Math.max(reach, liveDistance));
        fog = fog == 0 ? Math.max(liveDistance, 2) : fog + (target - fog) * Math.min(1, seconds * 1.5f);
    }

    private void start(MinecraftClient client) {
        format = new ChunkFormat(world);
        IntegratedServer server = client.getServer();
        ServerWorld own = server == null ? null : server.getWorld(dimension);
        source = own != null ? new OwnWorldChunks(own) : new RememberedChunks(client, world);
    }

    /** Walks outwards from the player and asks for whatever isn't there. */
    private void search() {
        int limit = Math.min(reach, memoryReach);
        int[] spiral = Spiral.offsets();
        int end = Spiral.count(limit);
        for (int steps = 0; steps < 6000 && cursor < end && loading.size() < MOST_LOADING; steps++, cursor++) {
            int x = centerX + Spiral.x(spiral[cursor]), z = centerZ + Spiral.z(spiral[cursor]);
            long pos = ChunkPos.toLong(x, z);
            if (present(pos) || missing.contains(pos)) continue;
            if (!source.mightHave(x, z)) continue;
            if (overBudget() && Spiral.distance(cursor) > LEAST_REACH) {
                memoryReach = Math.max(LEAST_REACH, (int) Spiral.distance(cursor) - 1);
                outOfMemory = true;
                sweepNeeded = true;
                return;
            }
            load(x, z);
        }
    }

    private boolean present(long pos) {
        return live.containsKey(pos) || far.containsKey(pos) || loading.containsKey(pos);
    }

    private boolean wanted(int x, int z) {
        return distanceSquared(x, z) <= square(Math.min(reach, memoryReach));
    }

    private int distanceSquared(int x, int z) {
        return square(x - centerX) + square(z - centerZ);
    }

    private static int square(int a) {
        return a * a;
    }

    private void load(int x, int z) {
        Job job = new Job(x, z);
        loading.put(ChunkPos.toLong(x, z), job);
        ChunkPos pos = new ChunkPos(x, z);
        CompletableFuture<Optional<NbtCompound>> data;
        try {
            data = source.read(pos);
        } catch (RuntimeException e) {
            data = CompletableFuture.completedFuture(Optional.empty()); // the world is closing
        }
        data.whenCompleteAsync((nbt, error) -> {
            try {
                if (error == null && nbt.isPresent() && !job.cancelled) job.chunk = format.read(pos, nbt.get());
            } catch (Exception e) {
                EndlessHorizon.LOG.warn("Could not show far chunk {}", pos, e);
            } finally {
                arrived.add(job);
            }
        }, READERS);
    }

    private void finish(Job job) {
        long pos = ChunkPos.toLong(job.x, job.z);
        if (job.cancelled || !loading.remove(pos, job)) return;
        if (job.chunk == null) missing.add(pos);
        else if (!live.containsKey(pos) && wanted(job.x, job.z)) show(job.chunk);
    }

    private void show(FarChunk chunk) {
        ChunkPos p = chunk.getPos();
        long pos = p.toLong();
        light.put(pos, chunk.light);
        FarChunk before = far.put(pos, chunk);
        bytes += chunk.bytes - (before == null ? 0 : before.bytes);
        farthestSquared = Math.max(farthestSquared, distanceSquared(p.x, p.z));
        if (EndlessHorizon.SODIUM) {
            SodiumChunks.added(world, p.x, p.z);
        } else {
            world.resetChunkColor(p);
            for (int y = world.getBottomSectionCoord(); y <= world.getTopSectionCoord(); y++) world.scheduleBlockRenders(p.x, y, p.z);
            MinecraftClient.getInstance().worldRenderer.scheduleNeighborUpdates(p);
        }
    }

    /** Drops far chunks that are out of reach now. */
    private void sweep() {
        int keep = square(Math.min(reach, memoryReach) + 2), farthest = 0;
        List<FarChunk> gone = new ArrayList<>();
        synchronized (far) {
            for (FarChunk c : far.values()) {
                int d = distanceSquared(c.getPos().x, c.getPos().z);
                if (d > keep) gone.add(c);
                else farthest = Math.max(farthest, d);
            }
        }
        for (FarChunk c : gone) {
            ChunkPos p = c.getPos();
            far.remove(p.toLong());
            light.remove(p.toLong());
            bytes -= c.bytes;
            if (EndlessHorizon.SODIUM) SodiumChunks.removed(world, p.x, p.z);
        }
        farthestSquared = farthest;
        loading.values().removeIf(job -> job.cancelled = distanceSquared(job.x, job.z) > keep);
    }

    private boolean overBudget() {
        return bytes + loading.size() * 30_000L > EndlessHorizon.config().memoryBudget() || GraphicsMemory.low();
    }

    private void checkMemory() {
        GraphicsMemory.check();
        long budget = EndlessHorizon.config().memoryBudget();
        if (bytes > budget * 1.05) {
            memoryReach = Math.max(LEAST_REACH, Math.min(memoryReach, reach) - 4);
            outOfMemory = true;
            sweepNeeded = true;
        } else if (outOfMemory && bytes < budget * 0.85 && GraphicsMemory.plenty()) {
            memoryReach = Math.min(EndlessHorizon.REACH, memoryReach + 4);
            if (memoryReach >= reach) {
                memoryReach = EndlessHorizon.REACH;
                outOfMemory = false;
            }
            cursor = 0;
        }
    }

    // ---- called by the mixins when live chunks come and go

    public void liveArrived(WorldChunk chunk) {
        long pos = chunk.getPos().toLong();
        live.put(pos, chunk);
        missing.remove(pos);
        Job job = loading.remove(pos);
        if (job != null) job.cancelled = true;
        FarChunk old = far.remove(pos);
        if (old != null) bytes -= old.bytes;
        // the far light stays until the real light has been applied, otherwise the chunk would flash black
    }

    public void lightReceived(int x, int z, LightData data) {
        waitingLight.put(ChunkPos.toLong(x, z), data);
    }

    public void lightApplied(int x, int z) {
        long pos = ChunkPos.toLong(x, z);
        waitingLight.remove(pos);
        if (!far.containsKey(pos)) light.remove(pos);
    }

    /** Just before the game drops a live chunk. */
    public void liveLeaving(int x, int z) {
        long pos = ChunkPos.toLong(x, z);
        WorldChunk chunk = live.remove(pos);
        if (chunk == null || format == null || closed) return;
        leaving.add(format.snapshot(chunk, manager.getLightingProvider(), waitingLight.remove(pos)));
    }

    /** Just after: puts a far copy in the same place, so nothing disappears. */
    public void liveLeft() {
        if (leaving.isEmpty()) return;
        for (ChunkFormat.Snapshot s : leaving) {
            if (source.remembers()) source.save(format, s);
            if (wanted(s.pos().x, s.pos().z)) show(format.fromSnapshot(s));
            else light.remove(s.pos().toLong());
        }
        leaving.clear();
    }

    /** The square of chunks the game keeps has moved or changed size, and it silently forgets what is outside. */
    public void liveSquareChanges(int x, int z, int radius) {
        if (live.isEmpty()) return;
        for (long pos : live.keySet().toLongArray()) {
            int cx = ChunkPos.getPackedX(pos), cz = ChunkPos.getPackedZ(pos);
            if (Math.abs(cx - x) > radius || Math.abs(cz - z) > radius) liveLeaving(cx, cz);
        }
    }

    public void liveDistanceChanged(int distance) {
        liveDistance = distance;
    }

    private void close() {
        closed = true;
        loading.values().forEach(j -> j.cancelled = true);
        loading.clear();
        arrived.clear();
        written.clear();
        if (source != null) {
            if (source.remembers()) {
                for (WorldChunk chunk : live.values()) {
                    source.save(format, format.snapshot(chunk, manager.getLightingProvider(), waitingLight.get(chunk.getPos().toLong())));
                }
            }
            source.close();
        }
        live.clear();
        waitingLight.clear();
        far.clear();
        light.clear();
        bytes = 0;
    }

    // ---- information

    /** Distance in chunks where the fog should close. */
    public float fogDistance() {
        return fog;
    }

    /** Time this mod takes per frame, in microseconds, averaged over the last frames. */
    public int frameMicros() {
        return Math.round(frameMicros);
    }

    public int count() {
        return far.size();
    }

    public int liveCount() {
        return live.size();
    }

    public int waiting() {
        return loading.size();
    }

    public int farthest() {
        return (int) Math.sqrt(farthestSquared);
    }

    public long bytesUsed() {
        return bytes;
    }

    /** Distance in chunks where memory ran out, or -1. */
    public int memoryLimit() {
        return outOfMemory && memoryReach < reach ? memoryReach : -1;
    }

    /** True when everything saved within reach is on screen. */
    public boolean settled() {
        return source != null && loading.isEmpty() && written.isEmpty() && arrived.isEmpty() && cursor >= Spiral.count(Math.min(reach, memoryReach));
    }
}
