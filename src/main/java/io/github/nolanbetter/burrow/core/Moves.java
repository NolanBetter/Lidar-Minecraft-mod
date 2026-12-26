package io.github.nolanbetter.burrow.core;

import static io.github.nolanbetter.burrow.core.Cell.*;

/**
 * Every way to get from one block to the next, what it costs in ticks and which blocks it changes.
 * A move is refused unless every block it touches is known and safe.
 */
public final class Moves {
    static final double INF = Double.POSITIVE_INFINITY;
    static final double WALK = 4.633, SPRINT = 3.564, SNEAK = 15.385, SWIM = 9.091, CLIMB_UP = 8.51, CLIMB_DOWN = 6.667;
    static final double JUMP = 5.2;
    static final int COUNT = 22;

    private static final int[] DX = {1, -1, 0, 0}, DZ = {0, 0, 1, -1};
    private static final int[] DDX = {1, 1, -1, -1}, DDZ = {1, -1, 1, -1};

    final WorldView w;
    final PathConfig cfg;

    // Result of the last evaluate() call.
    int dx, dy, dz;
    double cost;
    long place;
    Step.Type type;
    final long[] breaks = new long[32];
    int breakCount;

    // Blocks the route has already mined or placed just before this point.
    private final long[] edits = new long[256];
    private int editCount, minedCount;
    private long editMask;

    Moves(WorldView w, PathConfig cfg) {
        this.w = w;
        this.cfg = cfg;
    }

    void clearEdits() {
        editCount = minedCount = 0;
        editMask = 0;
    }

    /** Call for every recently mined block, then {@link #addPlaced} for placed ones. */
    void addMined(long pos) {
        if (editCount == edits.length) return;
        edits[editCount++] = pos;
        minedCount = editCount;
        editMask |= 1L << slot(pos);
    }

    void addPlaced(long pos) {
        if (editCount == edits.length) return;
        edits[editCount++] = pos;
        editMask |= 1L << slot(pos);
    }

    private static int slot(long pos) { return (int) ((pos * 0x9E3779B97F4A7C15L) >>> 58); }

    private int at(int x, int y, int z) {
        if (editMask != 0) {
            long pos = Pos.pack(x, y, z);
            if ((editMask >>> slot(pos) & 1) != 0)
                for (int i = editCount - 1; i >= 0; i--)
                    if (edits[i] == pos) return i >= minedCount ? Cell.STONE : Cell.AIR;
        }
        return w.flags(x, y, z);
    }

    /** @return true if the move is possible; the details are left in this object's fields */
    boolean evaluate(int id, int x, int y, int z, int blocksLeft) {
        breakCount = 0;
        place = Pos.NONE;
        cost = INF;
        if (id < 4) traverse(x, y, z, DX[id], DZ[id], blocksLeft);
        else if (id < 8) diagonal(x, y, z, DDX[id - 4], DDZ[id - 4]);
        else if (id < 12) ascend(x, y, z, DX[id - 8], DZ[id - 8], blocksLeft);
        else if (id < 16) descend(x, y, z, DX[id - 12], DZ[id - 12]);
        else if (id == 16) up(x, y, z, blocksLeft);
        else if (id == 17) down(x, y, z);
        else jump(x, y, z, DX[id - 18], DZ[id - 18]);
        if (cost == INF) return false;
        cost += w.danger(dx, dy, dz) + lavaNearby(dx, dy, dz);
        return cost < INF;
    }

    // ---- moves ----

    private void traverse(int x, int y, int z, int ox, int oz, int blocksLeft) {
        int tx = x + ox, tz = z + oz;
        double c = enter(tx, y, tz);
        if (c == INF) return;
        int src = at(x, y, z), feet = at(tx, y, tz), under = at(tx, y - 1, tz);
        if (has(src, LOW) && !open(at(tx, y + 2, tz))) return;
        if (has(feet, WATER)) {
            if (!cfg.allowSwim()) return;
            c += SWIM + drowning(tx, y, tz);
        } else if (supported(feet, under)) {
            c += walk(at(x, y - 1, z), under, breakCount > 0);
        } else {
            boolean anchored = has(at(x, y - 1, z), ANCHOR) && !has(src, LOW | WATER);
            if (!canPlace(under, blocksLeft) || !(anchored || anchor(tx, y - 1, tz))) return;
            place = Pos.pack(tx, y - 1, tz);
            c += SNEAK + cfg.placePenalty() + w.placeCost(tx, y - 1, tz);
        }
        done(Step.Type.WALK, tx, y, tz, c);
    }

    private void diagonal(int x, int y, int z, int ox, int oz) {
        int tx = x + ox, tz = z + oz;
        int feet = at(tx, y, tz), under = at(tx, y - 1, tz);
        if (!stand(feet) || !open(at(tx, y + 1, tz))) return;
        if (has(feet, LOW) || has(at(x, y, z), LOW)) return;
        if (!corner(x + ox, y, z) || !corner(x, y, z + oz)) return;
        double c;
        if (has(feet, WATER)) {
            if (!cfg.allowSwim()) return;
            c = SWIM + drowning(tx, y, tz);
        } else if (supported(feet, under)) {
            c = walk(at(x, y - 1, z), under, false);
        } else return;
        done(Step.Type.DIAGONAL, tx, y, tz, c * 1.41421356);
    }

    private void ascend(int x, int y, int z, int ox, int oz, int blocksLeft) {
        int tx = x + ox, tz = z + oz;
        double c = clear(x, y + 2, z);
        if (c == INF || has(at(x, y + 3, z), FALLING) && breakCount > 0) return;
        double e = enter(tx, y + 1, tz);
        if (e == INF) return;
        c += e;
        int step = at(tx, y, tz), feet = at(tx, y + 1, tz);
        if (has(feet, WATER)) return;
        if (!floor(step)) {
            if (has(feet, LOW) || !canPlace(step, blocksLeft) || !anchor(tx, y, tz)) return;
            place = Pos.pack(tx, y, tz);
            c += cfg.placePenalty() + 6 + w.placeCost(tx, y, tz);
        }
        if (has(at(x, y, z), WATER)) c += SWIM;
        if (has(at(x, y - 1, z), SLOW)) c += WALK;
        done(Step.Type.ASCEND, tx, y + 1, tz, c + JUMP + WALK);
    }

    private void descend(int x, int y, int z, int ox, int oz) {
        int tx = x + ox, tz = z + oz;
        double c = enter(tx, y, tz);
        if (c == INF || has(at(tx, y, tz), WATER | LOW)) return;
        int below = at(tx, y - 1, tz);
        if (supported(at(tx, y, tz), below) && !has(below, BREAK)) return;
        if (!stand(below)) {
            double b = clear(tx, y - 1, tz);
            if (b == INF) return;
            c += b;
        }
        land(tx, y - 1, tz, c + WALK * 0.8, y, false);
    }

    /** Falls down a column whose cell {@code fy} is already open, until something safe to land on. */
    private void land(int x, int fy, int z, double c, int fromY, boolean straightDown) {
        for (int ly = fy; ly >= w.minY(); ly--) {
            int cell = at(x, ly, z);
            if (ly != fy && !stand(cell)) return;
            int drop = fromY - ly;
            if (has(cell, WATER)) {
                if (!cfg.allowSwim()) return;
                c += fallTicks(drop) + 4;
            } else if (supported(cell, at(x, ly - 1, z))) {
                if (drop > cfg.maxFall()) return;
                c += fallTicks(drop);
            } else if (drop > 40) {
                return;
            } else continue;
            done(straightDown ? Step.Type.DOWN : drop == 1 ? Step.Type.DESCEND : Step.Type.FALL, x, ly, z, c);
            return;
        }
    }

    private void up(int x, int y, int z, int blocksLeft) {
        int feet = at(x, y, z), above = at(x, y + 1, z);
        if (has(feet, WATER)) {
            if (cfg.allowSwim() && has(above, WATER) && open(at(x, y + 2, z)))
                done(Step.Type.UP, x, y + 1, z, SWIM + drowning(x, y + 1, z));
            return;
        }
        double c = clear(x, y + 2, z);
        if (c == INF || has(at(x, y + 3, z), FALLING) && breakCount > 0) return;
        if (has(feet, CLIMB)) {
            if (has(above, CLIMB)) done(Step.Type.UP, x, y + 1, z, c + CLIMB_UP);
            return;
        }
        if (!canPlace(feet, blocksLeft)) return;
        if (!has(at(x, y - 1, z), ANCHOR)) return;
        place = Pos.pack(x, y, z);
        done(Step.Type.UP, x, y + 1, z, c + JUMP + 6 + cfg.placePenalty() + w.placeCost(x, y, z));
    }

    private void down(int x, int y, int z) {
        if (!open(at(x, y, z))) return; // a slab underfoot is in the way
        int below = at(x, y - 1, z);
        if (has(below, WATER)) {
            if (cfg.allowSwim() && has(at(x, y, z), WATER))
                done(Step.Type.DOWN, x, y - 1, z, SWIM + drowning(x, y - 1, z));
            return;
        }
        if (has(below, CLIMB)) {
            done(Step.Type.DOWN, x, y - 1, z, CLIMB_DOWN);
            return;
        }
        if (!has(below, FLOOR)) return;
        double c = clear(x, y - 1, z);
        if (c == INF) return;
        land(x, y - 1, z, c, y, true);
    }

    private void jump(int x, int y, int z, int ox, int oz) {
        if (!cfg.allowParkour()) return;
        int src = at(x, y, z), floor = at(x, y - 1, z);
        if (!floor(floor) || has(floor, SLOW) || has(src, WATER | LOW | CLIMB) || !open(at(x, y + 2, z))) return;
        for (int d = 1; d <= cfg.maxJump(); d++) {
            int tx = x + ox * d, tz = z + oz * d;
            int feet = at(tx, y, tz), under = at(tx, y - 1, tz);
            if (!open(feet) || has(feet, WATER) || !open(at(tx, y + 1, tz)) || !open(at(tx, y + 2, tz))) return;
            if (floor(under)) {
                if (d == 1) return; // just walk
                if (d > 2 && !cfg.allowSprint()) return;
                done(Step.Type.JUMP, tx, y, tz, d * SPRINT + JUMP + 6);
                return;
            }
            if (!survivable(tx, y, tz)) return; // missing the jump must not kill us
        }
    }

    // ---- block rules ----

    /** Cost of making the 2-high column enterable, including sand that will slide down into it. */
    private double enter(int x, int y, int z) {
        int feet = at(x, y, z);
        double c = 0;
        if (!stand(feet)) c = clear(x, y, z);
        else if (has(feet, OPENABLE)) c = 3;
        if (c == INF) return INF;
        double h = clear(x, y + 1, z);
        if (h == INF) return INF;
        c += h;
        if (has(feet, LOW) && !open(at(x, y + 2, z))) return INF;
        if (breakCount > 0) {
            for (int i = 2; i < 12 && has(at(x, y + i, z), FALLING); i++) {
                double b = w.breakTicks(x, y + i, z);
                if (b == INF || !safeToBreak(x, y + i, z)) return INF;
                c += b + 6;
            }
        }
        return c;
    }

    /** 0 if already open, the mining time if it can be opened safely, otherwise infinity. */
    private double clear(int x, int y, int z) {
        int f = at(x, y, z);
        if (open(f)) return 0;
        if (has(f, OPENABLE)) return 1;
        if (!cfg.allowBreak() || !has(f, BREAK) || has(f, KEEP | LAVA | UNKNOWN)) return INF;
        if (!safeToBreak(x, y, z)) return INF;
        double t = w.breakTicks(x, y, z);
        if (!(t < 6000)) return INF;
        breaks[breakCount++] = Pos.pack(x, y, z);
        return t + cfg.breakPenalty();
    }

    /** The same rule against the live world, checked again right before swinging the pickaxe. */
    public static boolean safeToOpen(WorldView w, boolean nearWater, int x, int y, int z) {
        int liquids = LAVA | UNKNOWN | (nearWater ? 0 : WATER);
        return !has(w.flags(x, y + 1, z) | w.flags(x + 1, y, z) | w.flags(x - 1, y, z)
                | w.flags(x, y, z + 1) | w.flags(x, y, z - 1), liquids);
    }

    /** Opening this block must not let lava (or, by default, water) flow in. */
    boolean safeToBreak(int x, int y, int z) {
        return noFlood(at(x, y + 1, z)) && noFlood(at(x + 1, y, z)) && noFlood(at(x - 1, y, z))
                && noFlood(at(x, y, z + 1)) && noFlood(at(x, y, z - 1));
    }

    private boolean noFlood(int f) {
        return !has(f, LAVA | UNKNOWN) && (cfg.breakNearWater() || !has(f, WATER));
    }

    private static boolean open(int f) { return has(f, PASS) && !has(f, LAVA | HURT | UNKNOWN); }

    /** Feet may be in this cell. */
    private static boolean stand(int f) { return (has(f, PASS | LOW | OPENABLE)) && !has(f, LAVA | HURT | UNKNOWN); }

    private static boolean floor(int f) { return has(f, FLOOR) && !has(f, HURT_FLOOR | HURT); }

    private static boolean supported(int feet, int under) {
        return has(feet, LOW | CLIMB) || floor(under);
    }

    private boolean corner(int x, int y, int z) {
        int f = at(x, y, z);
        return open(f) && open(at(x, y + 1, z)) && !has(at(x, y - 1, z), LAVA | HURT | HURT_FLOOR | UNKNOWN);
    }

    private boolean canPlace(int f, int blocksLeft) {
        return cfg.allowPlace() && blocksLeft > 0 && has(f, REPLACEABLE) && !has(f, LAVA | UNKNOWN);
    }

    private boolean anchor(int x, int y, int z) {
        return has(at(x, y - 1, z), ANCHOR) || has(at(x + 1, y, z), ANCHOR) || has(at(x - 1, y, z), ANCHOR)
                || has(at(x, y, z + 1), ANCHOR) || has(at(x, y, z - 1), ANCHOR);
    }

    private boolean survivable(int x, int y, int z) {
        for (int ly = y - 1; ly >= y - 1 - cfg.maxFall(); ly--) {
            int f = at(x, ly, z);
            if (has(f, WATER) || floor(f)) return true;
            if (!stand(f)) return false;
        }
        return false;
    }

    private double drowning(int x, int y, int z) {
        return has(at(x, y + 1, z), WATER) ? 14 : 0;
    }

    private double walk(int from, int to, boolean stopped) {
        double c = cfg.allowSprint() && !stopped ? SPRINT : WALK;
        if (has(from, SLOW)) c += WALK * 0.75;
        if (has(to, SLOW)) c += WALK * 0.75;
        return c;
    }

    private double lavaNearby(int x, int y, int z) {
        if (cfg.lavaPenalty() <= 0) return 0;
        for (int ox = -1; ox <= 1; ox++)
            for (int oz = -1; oz <= 1; oz++)
                for (int oy = -1; oy <= 1; oy++)
                    if (has(at(x + ox, y + oy, z + oz), LAVA)) return cfg.lavaPenalty();
        return 0;
    }

    static double fallTicks(int blocks) {
        double y = 0, v = 0;
        int t = 0;
        while (y < blocks) {
            v = (v + 0.08) * 0.98;
            y += v;
            t++;
        }
        return t;
    }

    private void done(Step.Type t, int x, int y, int z, double c) {
        type = t;
        dx = x;
        dy = y;
        dz = z;
        cost = c;
    }
}
