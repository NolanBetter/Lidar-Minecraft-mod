package io.github.nolanbetter.burrow.core;

import static io.github.nolanbetter.burrow.core.Cell.*;

/**
 * Walks a path through a copy of the world, applying every change, and throws if anything would hurt the player.
 * Written separately from {@link Moves} on purpose, so it does not share its mistakes.
 */
final class Replay {
    static void check(GridWorld original, Path path, PathConfig cfg) {
        GridWorld w = new GridWorld(original.sx, original.sy, original.sz, 0);
        System.arraycopy(original.cells, 0, w.cells, 0, w.cells.length);
        long at = path.start();
        int placed = 0;
        for (Step s : path.steps()) {
            String where = s + " in " + path.steps().size() + " steps";
            require(s.from() == at, "path is not connected: " + where);
            int fx = Pos.x(at), fy = Pos.y(at), fz = Pos.z(at), tx = Pos.x(s.to()), ty = Pos.y(s.to()), tz = Pos.z(s.to());
            require(cfg.allowBreak() || s.breaks().length == 0, "broke a block with breaking off: " + where);
            for (long b : s.breaks()) {
                int x = Pos.x(b), y = Pos.y(b), z = Pos.z(b), f = w.flags(x, y, z);
                if (f == AIR) continue; // an earlier step already mined it
                require(has(f, BREAK) && !has(f, KEEP), "broke a protected block: " + where);
                for (int[] o : new int[][]{{0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}}) {
                    int n = w.flags(x + o[0], y + o[1], z + o[2]);
                    require(!has(n, LAVA), "released lava: " + where);
                    require(cfg.breakNearWater() || !has(n, WATER), "released water: " + where);
                }
                w.set(x, y, z, AIR);
            }
            if (s.place() != Pos.NONE) {
                int x = Pos.x(s.place()), y = Pos.y(s.place()), z = Pos.z(s.place());
                require(has(w.flags(x, y, z), REPLACEABLE) && !has(w.flags(x, y, z), LAVA), "cannot place: " + where);
                boolean anchored = false;
                for (int[] o : new int[][]{{0, 1, 0}, {0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}})
                    anchored |= has(w.flags(x + o[0], y + o[1], z + o[2]), ANCHOR);
                require(anchored, "placed a block on nothing: " + where);
                w.set(x, y, z, STONE);
                require(++placed <= cfg.blocksCarried(), "ran out of blocks: " + where);
            }
            if (ty > fy) body(w, fx, fy + 1, fz, where);
            if (ty < fy) for (int y = fy; y >= ty; y--) body(w, tx, s.type() == Step.Type.DOWN ? Math.min(y, fy) : y, tz, where);
            if (s.type() == Step.Type.JUMP) {
                int n = Math.max(Math.abs(tx - fx), Math.abs(tz - fz));
                for (int i = 1; i <= n; i++) {
                    body(w, fx + s.dx() * i, fy, fz + s.dz() * i, where);
                    body(w, fx + s.dx() * i, fy + 1, fz + s.dz() * i, where);
                }
            }
            if (s.type() == Step.Type.DIAGONAL) {
                body(w, tx, fy, fz, where);
                body(w, fx, fy, tz, where);
            }
            body(w, tx, ty, tz, where);
            int feet = w.flags(tx, ty, tz), under = w.flags(tx, ty - 1, tz);
            boolean held = has(feet, WATER | CLIMB | LOW) || has(under, FLOOR) && !has(under, HURT_FLOOR | HURT)
                    || has(under, CLIMB | WATER) && s.type() == Step.Type.UP;
            require(held, "nothing to stand on: " + where);
            if (!has(feet, WATER)) require(fy - ty <= cfg.maxFall(), "fell too far: " + where);
            at = s.to();
        }
        require(at == path.end(), "path ends elsewhere");
    }

    private static void body(GridWorld w, int x, int y, int z, String where) {
        for (int i = 0; i < 2; i++) {
            int f = w.flags(x, y + i, z);
            require(!has(f, UNKNOWN), "walked into unloaded chunk: " + where);
            require(!has(f, LAVA), "touched lava: " + where);
            require(!has(f, HURT), "touched something that hurts: " + where);
            require(has(f, PASS | OPENABLE) || i == 0 && has(f, LOW), "walked into a wall: " + where);
        }
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
