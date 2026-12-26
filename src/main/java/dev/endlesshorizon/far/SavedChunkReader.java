package dev.endlesshorizon.far;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.ChunkPos;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** Added to the server's chunk storage by a mixin. */
public interface SavedChunkReader {
    CompletableFuture<Optional<NbtCompound>> endlesshorizon$read(ChunkPos pos);
}
