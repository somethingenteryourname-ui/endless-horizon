package dev.endlesshorizon.far;

import dev.endlesshorizon.EndlessHorizon;
import dev.endlesshorizon.mixin.BiomeAccessAccessor;
import net.minecraft.SharedConstants;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.datafixer.DataFixTypes;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.storage.StorageKey;
import net.minecraft.world.storage.VersionedChunkStorage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Remembers the chunks a server has sent, in .minecraft/endless-horizon/server/world/dimension. */
public final class RememberedChunks extends ChunkSource {
    /** One thread, so a folder is always closed before it can be opened again. */
    private static final ExecutorService SAVER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Endless Horizon saving");
        t.setDaemon(true);
        return t;
    });

    private final Path folder;
    private final CompletableFuture<VersionedChunkStorage> storage;

    RememberedChunks(MinecraftClient client, ClientWorld world) {
        ServerInfo server = client.getCurrentServerEntry();
        String name = server == null ? "unknown" : server.isRealm() ? "realms" : server.address;
        long seed = ((BiomeAccessAccessor) world.getBiomeAccess()).endlesshorizon$seed();
        var id = world.getRegistryKey().getValue();
        folder = client.runDirectory.toPath().resolve("endless-horizon").resolve(safe(name)).resolve(Long.toHexString(seed))
                .resolve(safe(id.getNamespace())).resolve(safe(id.getPath()));
        StorageKey key = new StorageKey("endless-horizon", world.getRegistryKey(), "chunk");
        storage = CompletableFuture.supplyAsync(() -> {
            try {
                Files.createDirectories(folder);
            } catch (Exception e) {
                throw new RuntimeException("Could not create " + folder, e);
            }
            return new VersionedChunkStorage(key, folder, client.getDataFixer(), false, DataFixTypes.CHUNK);
        }, SAVER);
    }

    private static String safe(String name) {
        String s = name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]", "_").replaceAll("^\\.+", "_");
        return s.isEmpty() ? "_" : s;
    }

    @Override
    Path regionFolder() {
        return folder;
    }

    @Override
    CompletableFuture<Optional<NbtCompound>> read(ChunkPos pos) {
        int version = SharedConstants.getGameVersion().dataVersion().id();
        return storage.thenCompose(s -> s.getNbt(pos)).thenApply(o -> o.filter(n -> n.getInt("DataVersion", 0) == version));
    }

    @Override
    boolean remembers() {
        return EndlessHorizon.config().rememberServers;
    }

    @Override
    void save(ChunkFormat format, ChunkFormat.Snapshot snapshot) {
        nowHas(snapshot.pos().x, snapshot.pos().z);
        SAVER.execute(() -> {
            try {
                storage.join().setNbt(snapshot.pos(), format.write(snapshot));
            } catch (Exception e) {
                EndlessHorizon.LOG.warn("Could not remember chunk {}", snapshot.pos(), e);
            }
        });
    }

    @Override
    void close() {
        SAVER.execute(() -> {
            try {
                storage.join().close();
            } catch (Exception e) {
                EndlessHorizon.LOG.warn("Could not finish saving {}", folder, e);
            }
        });
    }

    /** Called when the game closes. */
    public static void finishSaving() {
        SAVER.shutdown();
        try {
            if (!SAVER.awaitTermination(30, TimeUnit.SECONDS)) EndlessHorizon.LOG.warn("Gave up waiting for server chunks to be saved");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
