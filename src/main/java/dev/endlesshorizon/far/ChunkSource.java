package dev.endlesshorizon.far;

import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.ChunkPos;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** Where saved chunks come from: the world save itself in your own worlds, our own files on servers. */
abstract class ChunkSource {
    /** Which region files exist. Asking the game for a chunk creates an empty file for its region, so we look first. */
    private final Long2BooleanOpenHashMap regions = new Long2BooleanOpenHashMap();

    abstract Path regionFolder();

    abstract CompletableFuture<Optional<NbtCompound>> read(ChunkPos pos);

    /** Whether live chunks have to be written down before the game drops them. */
    abstract boolean remembers();

    abstract void save(ChunkFormat format, ChunkFormat.Snapshot snapshot);

    abstract void close();

    final boolean mightHave(int x, int z) {
        long key = ChunkPos.toLong(x >> 5, z >> 5);
        if (regions.containsKey(key)) return regions.get(key);
        boolean exists = Files.exists(regionFolder().resolve("r." + (x >> 5) + "." + (z >> 5) + ".mca"));
        regions.put(key, exists);
        return exists;
    }

    final void nowHas(int x, int z) {
        regions.put(ChunkPos.toLong(x >> 5, z >> 5), true);
    }
}
