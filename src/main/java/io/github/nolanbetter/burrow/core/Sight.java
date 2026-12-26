package io.github.nolanbetter.burrow.core;

/** Voxel line-of-sight from a standing player's eyes to the middle of a block. */
public final class Sight {
    private static final double EYE = 1.62;

    private Sight() {}

    public static boolean clear(WorldView w, int px, int py, int pz, int bx, int by, int bz) {
        double ox = px + 0.5, oy = py + EYE, oz = pz + 0.5;
        double dx = bx + 0.5 - ox, dy = by + 0.5 - oy, dz = bz + 0.5 - oz;
        int x = px, y = (int) Math.floor(oy), z = pz;
        int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
        double tx = first(ox, dx, sx), ty = first(oy, dy, sy), tz = first(oz, dz, sz);
        double ix = dx == 0 ? 1e9 : Math.abs(1 / dx), iy = dy == 0 ? 1e9 : Math.abs(1 / dy), iz = dz == 0 ? 1e9 : Math.abs(1 / dz);
        for (int i = 0; i < 256; i++) {
            if (x == bx && y == by && z == bz) return true;
            int f = w.flags(x, y, z);
            if (i > 0 && (!Cell.has(f, Cell.PASS) || Cell.has(f, Cell.LAVA))) return false;
            if (tx <= ty && tx <= tz) { x += sx; tx += ix; }
            else if (ty <= tz) { y += sy; ty += iy; }
            else { z += sz; tz += iz; }
        }
        return false;
    }

    private static double first(double o, double d, int s) {
        if (d == 0) return 1e9;
        double edge = s > 0 ? Math.floor(o) + 1 : Math.floor(o);
        return Math.abs((edge - o) / d);
    }
}
