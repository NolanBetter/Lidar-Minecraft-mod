package io.github.nolanbetter.burrow.core;

/** Block positions packed into a long, so the search never allocates per node. */
public final class Pos {
    public static final long NONE = Long.MIN_VALUE;

    private Pos() {}

    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFFL);
    }

    public static int x(long p) { return (int) (p >> 38); }

    public static int y(long p) { return (int) (p << 52 >> 52); }

    public static int z(long p) { return (int) (p << 26 >> 38); }

    public static long offset(long p, int dx, int dy, int dz) {
        return pack(x(p) + dx, y(p) + dy, z(p) + dz);
    }

    public static double distSq(long a, long b) {
        double dx = x(a) - x(b), dy = y(a) - y(b), dz = z(a) - z(b);
        return dx * dx + dy * dy + dz * dz;
    }

    public static String str(long p) {
        return p == NONE ? "none" : x(p) + " " + y(p) + " " + z(p);
    }
}
