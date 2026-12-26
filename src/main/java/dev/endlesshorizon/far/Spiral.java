package dev.endlesshorizon.far;

import dev.endlesshorizon.EndlessHorizon;

import java.util.Arrays;

/** All chunk offsets within reach, nearest first. */
final class Spiral {
    private static final int[] OFFSETS;
    /** COUNT[r] = how many offsets lie within r chunks. */
    private static final int[] COUNT = new int[EndlessHorizon.REACH + 1];

    static {
        int r = EndlessHorizon.REACH, n = 0;
        long[] sorted = new long[(2 * r + 1) * (2 * r + 1)];
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                int d = x * x + z * z;
                if (d <= r * r) sorted[n++] = (long) d << 32 | (x + r) << 16 | z + r;
            }
        }
        Arrays.sort(sorted, 0, n);
        OFFSETS = new int[n];
        int within = 0;
        for (int i = 0; i < n; i++) {
            OFFSETS[i] = (int) sorted[i];
            int d = (int) (sorted[i] >>> 32);
            while (d > within * within) COUNT[within++] = i;
        }
        while (within <= r) COUNT[within++] = n;
    }

    static int[] offsets() {
        return OFFSETS;
    }

    static int count(int distance) {
        return COUNT[Math.clamp(distance, 0, EndlessHorizon.REACH)];
    }

    static int x(int offset) {
        return (offset >>> 16) - EndlessHorizon.REACH;
    }

    static int z(int offset) {
        return (offset & 0xFFFF) - EndlessHorizon.REACH;
    }

    static double distance(int index) {
        int o = OFFSETS[Math.min(index, OFFSETS.length - 1)];
        return Math.hypot(x(o), z(o));
    }
}
