package dev.endlesshorizon.far;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** Added to the server's chunk storage by a mixin. */
public interface SavedChunkReader {
    CompletableFuture<Optional<NbtCompound>> endlesshorizon$read(ChunkPos pos);

    /** Saves a chunk now, if it has changed. The game only does that when it unloads one, which can take forever near a player. */
    void endlesshorizon$save(Chunk chunk);
}
