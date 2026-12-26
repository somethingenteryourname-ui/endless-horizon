package dev.endlesshorizon.sodium;

import net.caffeinemc.mods.sodium.client.render.chunk.map.ChunkStatus;
import net.caffeinemc.mods.sodium.client.render.chunk.map.ChunkTrackerHolder;
import net.minecraft.client.world.ClientWorld;

/** Sodium keeps its own list of chunks to draw. Only touch this class when Sodium is installed. */
public final class SodiumChunks {
    public static void added(ClientWorld world, int x, int z) {
        ChunkTrackerHolder.get(world).onChunkStatusAdded(x, z, ChunkStatus.FLAG_ALL);
    }

    public static void removed(ClientWorld world, int x, int z) {
        ChunkTrackerHolder.get(world).onChunkStatusRemoved(x, z, ChunkStatus.FLAG_ALL);
    }
}
