package dev.endlesshorizon.far;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerChunkLoadingManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.dimension.DimensionType;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** Reads far chunks straight out of a singleplayer world's save, so nothing is stored twice. */
final class OwnWorldChunks extends ChunkSource {
    private final ServerChunkLoadingManager storage;
    private final Path folder;

    OwnWorldChunks(ServerWorld world) {
        this.storage = world.getChunkManager().chunkLoadingManager;
        this.folder = DimensionType.getSaveDirectory(world.getRegistryKey(), world.getServer().getSavePath(WorldSavePath.ROOT)).resolve("region");
    }

    @Override
    Path regionFolder() {
        return folder;
    }

    @Override
    CompletableFuture<Optional<NbtCompound>> read(ChunkPos pos) {
        return ((SavedChunkReader) storage).endlesshorizon$read(pos);
    }

    @Override
    boolean remembers() {
        return false;
    }

    @Override
    void save(ChunkFormat format, ChunkFormat.Snapshot snapshot) {
    }

    @Override
    void close() {
    }
}
