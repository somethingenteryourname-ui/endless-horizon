package dev.endlesshorizon.gen;

/**
 * The order /loadchunks works in: squares of 32x32 chunks (one save file each) in rings around the player.
 * Neighbouring chunks share a lot of work while they generate, so going square by square is several times
 * faster than going in thin circles.
 */
final class LoadOrder {
    static final int SIZE = 32;

    /** Square number n, counting outwards, as {x, z} relative to the middle square. */
    static int[] square(long n) {
        if (n == 0) return new int[]{0, 0};
        int ring = ring(n);
        long side = 2L * ring, i = n - (2L * ring - 1) * (2L * ring - 1);
        int step = (int) (i % side);
        return switch ((int) (i / side)) {
            case 0 -> new int[]{ring, -ring + 1 + step};
            case 1 -> new int[]{ring - 1 - step, ring};
            case 2 -> new int[]{-ring, ring - 1 - step};
            default -> new int[]{-ring + 1 + step, -ring};
        };
    }

    static int ring(long n) {
        int r = (int) Math.ceil((Math.sqrt(n + 1.0) - 1) / 2);
        while ((2L * r + 1) * (2L * r + 1) <= n) r++;
        while (r > 0 && (2L * r - 1) * (2L * r - 1) > n) r--;
        return r;
    }

    /** Chunks within a circle of this radius. */
    static long chunksWithin(int radius) {
        long n = 0;
        for (int x = -radius; x <= radius; x++) n += 2L * (long) Math.sqrt((long) radius * radius - (long) x * x) + 1;
        return n;
    }

    /** How many squares have to be visited to cover the radius. */
    static long squaresFor(int radius) {
        long side = 2L * ((radius + SIZE - 1) / SIZE + 1) + 1;
        return side * side;
    }
}
