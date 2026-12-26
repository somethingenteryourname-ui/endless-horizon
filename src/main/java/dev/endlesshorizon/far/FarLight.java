package dev.endlesshorizon.far;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkSection;

import java.util.Arrays;

/** Light of one far chunk column, kept outside the game's light engine because that one copies its whole table on every change. */
public final class FarLight {
    static final ChunkNibbleArray DARK = new ChunkNibbleArray(0);
    static final ChunkNibbleArray LIT = new ChunkNibbleArray(15);

    /** Section Y of the first entry, one below the world. */
    final int bottom;
    final ChunkNibbleArray[] block;
    final ChunkNibbleArray[] sky;

    FarLight(int bottom, ChunkNibbleArray[] block, ChunkNibbleArray[] sky) {
        this.bottom = bottom;
        this.block = block;
        this.sky = sky;
    }

    public ChunkNibbleArray section(LightType type, int sectionY) {
        int i = sectionY - bottom;
        if (i < 0) return DARK;
        if (i >= sky.length) return type == LightType.SKY ? LIT : DARK;
        return (type == LightType.SKY ? sky : block)[i];
    }

    public int level(LightType type, BlockPos pos) {
        return section(type, ChunkSectionPos.getSectionCoord(pos.getY())).get(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
    }

    /**
     * Fills the gaps the game leaves. Missing block light is dark. Missing sky light carries on from the section
     * above, except where there are blocks: the game only leaves those out when they are completely dark.
     */
    static void complete(ChunkNibbleArray[] block, ChunkNibbleArray[] sky, ChunkSection[] sections, boolean hasSky, boolean known) {
        ChunkNibbleArray above = hasSky ? LIT : DARK;
        ChunkNibbleArray below = above;
        for (int i = sky.length - 1; i >= 0; i--) {
            block[i] = shrink(block[i] == null ? DARK : block[i]);
            ChunkSection here = i > 0 && i <= sections.length ? sections[i - 1] : null;
            if (sky[i] == null && known && here != null && !here.isEmpty()) sky[i] = DARK;
            if (sky[i] == null) {
                if (below == null) below = shrink(carryDown(above));
                sky[i] = below;
            } else {
                sky[i] = above = shrink(sky[i]);
                below = null;
            }
        }
    }

    private static ChunkNibbleArray carryDown(ChunkNibbleArray above) {
        if (above == LIT || above == DARK || above.isUninitialized()) return above;
        byte[] from = above.asByteArray(), to = new byte[ChunkNibbleArray.BYTES_LENGTH];
        for (int y = 0; y < 16; y++) System.arraycopy(from, 0, to, y * 128, 128);
        return new ChunkNibbleArray(to);
    }

    /** One shared object for the very common all-dark and all-lit sections. */
    private static ChunkNibbleArray shrink(ChunkNibbleArray a) {
        if (a == LIT || a == DARK) return a;
        if (a.isUninitialized()) return a.get(0, 0, 0) == 15 ? LIT : a.get(0, 0, 0) == 0 ? DARK : a;
        byte[] bytes = a.asByteArray();
        byte first = bytes[0];
        if (first != 0 && first != -1) return a;
        for (byte b : bytes) if (b != first) return a;
        return first == 0 ? DARK : LIT;
    }

    /** Memory this column really uses, not counting the shared sections. */
    int bytes() {
        int n = 400;
        for (ChunkNibbleArray a : block) if (a != LIT && a != DARK) n += 2080;
        ChunkNibbleArray last = null;
        for (ChunkNibbleArray a : sky) {
            if (a != LIT && a != DARK && a != last) n += 2080;
            last = a;
        }
        return n;
    }

    /** Same light with everything below the given array index dark. */
    FarLight darkBelow(int index) {
        if (index <= 0) return this;
        ChunkNibbleArray[] b = block.clone(), s = sky.clone();
        Arrays.fill(b, 0, Math.min(index, b.length), DARK);
        Arrays.fill(s, 0, Math.min(index, s.length), DARK);
        return new FarLight(bottom, b, s);
    }
}
