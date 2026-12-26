package dev.endlesshorizon.far;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.tick.ChunkTickScheduler;

/** A chunk the server is not sending (any more). It can be looked at but never changes. */
public final class FarChunk extends WorldChunk {
    final FarLight light;
    /** Rough memory use in bytes. */
    final int bytes;

    FarChunk(World world, ChunkPos pos, ChunkSection[] sections, FarLight light, int bytes) {
        super(world, pos, UpgradeData.NO_UPGRADE_DATA, new ChunkTickScheduler<>(), new ChunkTickScheduler<>(), 0L, sections, null, null);
        this.light = light;
        this.bytes = bytes;
    }

    @Override
    public BlockState setBlockState(BlockPos pos, BlockState state, int flags) {
        return null; // its sections are shared with other far chunks
    }
}
