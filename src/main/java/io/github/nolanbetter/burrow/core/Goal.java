package io.github.nolanbetter.burrow.core;

import java.util.List;

/** Where to go. Costs are in ticks. */
public interface Goal {
    double NOT_REACHED = -1;
    double WALK = 3.564;   // sprinting one block
    double UP = 5;         // cheapest way to gain a block of height
    double DOWN = 1.5;     // long falls

    /** Lower-bound estimate of the cost from here to the goal. */
    double estimate(int x, int y, int z);

    /** {@link #NOT_REACHED}, or the extra cost of finishing here (0 for the best targets). */
    double finish(WorldView w, int x, int y, int z);

    static double octile(int dx, int dz) {
        dx = Math.abs(dx);
        dz = Math.abs(dz);
        int lo = Math.min(dx, dz), hi = Math.max(dx, dz);
        return (hi - lo + lo * 1.41421356) * WALK;
    }

    static double vertical(int from, int to) {
        return to > from ? (to - from) * UP : (from - to) * DOWN;
    }

    record At(int x, int y, int z) implements Goal {
        public double estimate(int px, int py, int pz) { return octile(px - x, pz - z) + vertical(py, y); }

        public double finish(WorldView w, int px, int py, int pz) {
            return px == x && py == y && pz == z ? 0 : NOT_REACHED;
        }
    }

    record Column(int x, int z) implements Goal {
        public double estimate(int px, int py, int pz) { return octile(px - x, pz - z); }

        public double finish(WorldView w, int px, int py, int pz) { return px == x && pz == z ? 0 : NOT_REACHED; }
    }

    record Height(int y) implements Goal {
        public double estimate(int px, int py, int pz) { return vertical(py, y); }

        public double finish(WorldView w, int px, int py, int pz) { return py == y ? 0 : NOT_REACHED; }
    }

    record Near(int x, int y, int z, double radius) implements Goal {
        public double estimate(int px, int py, int pz) {
            return Math.max(0, octile(px - x, pz - z) + vertical(py, y) - radius * 2 * UP);
        }

        public double finish(WorldView w, int px, int py, int pz) {
            double dx = px - x, dy = py - y, dz = pz - z;
            return dx * dx + dy * dy + dz * dz <= radius * radius ? 0 : NOT_REACHED;
        }
    }

    /**
     * Stand somewhere the block can be used from: within arm's reach with a clear line of sight.
     * {@code bias} makes less valuable targets look further away.
     */
    record Reach(int x, int y, int z, double reach, double bias) implements Goal {
        public double estimate(int px, int py, int pz) {
            double flat = Math.max(0, octile(px - x, pz - z) - reach * 1.42 * WALK);
            int up = Math.max(0, y - py - 1 - (int) reach), down = Math.max(0, py + 1 - y - (int) reach);
            return flat + up * UP + down * DOWN + bias;
        }

        public double finish(WorldView w, int px, int py, int pz) {
            double dx = px - x, dy = py + 1.12 - y, dz = pz - z;
            if (dx * dx + dy * dy + dz * dz > reach * reach) return NOT_REACHED;
            if (px == x && pz == z && y >= py - 1 && y <= py + 1) return NOT_REACHED; // not from inside, not from on top
            return Sight.clear(w, px, py, pz, x, y, z) ? bias : NOT_REACHED;
        }
    }

    record AnyOf(List<? extends Goal> goals) implements Goal {
        public double estimate(int x, int y, int z) {
            double best = Double.POSITIVE_INFINITY;
            for (Goal g : goals) best = Math.min(best, g.estimate(x, y, z));
            return best;
        }

        public double finish(WorldView w, int x, int y, int z) {
            double best = NOT_REACHED;
            for (Goal g : goals) {
                double f = g.finish(w, x, y, z);
                if (f >= 0 && (best < 0 || f < best)) best = f;
            }
            return best;
        }
    }

    /** Get the head out of water. */
    record Breathe() implements Goal {
        public double estimate(int x, int y, int z) { return 0; }

        public double finish(WorldView w, int x, int y, int z) {
            int head = w.flags(x, y + 1, z);
            return Cell.has(head, Cell.PASS) && !Cell.has(head, Cell.WATER | Cell.UNKNOWN) ? 0 : NOT_REACHED;
        }
    }

    /** Get at least {@code distance} away from every threat ({x, y, z} each). */
    record Away(List<double[]> threats, double distance) implements Goal {
        public double estimate(int x, int y, int z) {
            double need = 0;
            for (double[] t : threats) need = Math.max(need, distance - dist(t, x, y, z));
            return Math.max(0, need) * WALK * 0.9;
        }

        public double finish(WorldView w, int x, int y, int z) {
            for (double[] t : threats) if (dist(t, x, y, z) < distance) return NOT_REACHED;
            return 0;
        }

        private static double dist(double[] t, int x, int y, int z) {
            double dx = x + 0.5 - t[0], dy = y - t[1], dz = z + 0.5 - t[2];
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }
}
