package io.github.nolanbetter.burrow.core;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/** Joins blocks that touch into larger boxes, so the shape of a big build can be drawn with few lines. */
public final class Boxes {
    /** Both corners belong to the box. */
    public record Box(long min, long max) {
        public int volume() { return (Pos.x(max) - Pos.x(min) + 1) * (Pos.y(max) - Pos.y(min) + 1) * (Pos.z(max) - Pos.z(min) + 1); }
    }

    private Boxes() {}

    /** @return boxes that cover exactly the given blocks, leaving out blocks that others hide from every side */
    public static List<Box> of(Collection<Long> blocks) {
        LongOpenHashSet all = new LongOpenHashSet(blocks), left = new LongOpenHashSet();
        for (long p : all) if (!hidden(all, p)) left.add(p);
        long[] order = left.toLongArray();
        Long[] sorted = Arrays.stream(order).boxed().toArray(Long[]::new);
        Arrays.sort(sorted, java.util.Comparator.<Long>comparingInt(Pos::y).thenComparingInt(Pos::z).thenComparingInt(Pos::x));
        List<Box> out = new ArrayList<>();
        for (long p : sorted) {
            if (!left.contains(p)) continue;
            int x = Pos.x(p), y = Pos.y(p), z = Pos.z(p), x1 = x, y1 = y, z1 = z;
            while (full(left, x1 + 1, y, z, x1 + 1, y, z)) x1++;
            while (full(left, x, y, z1 + 1, x1, y, z1 + 1)) z1++;
            while (full(left, x, y1 + 1, z, x1, y1 + 1, z1)) y1++;
            for (int j = y; j <= y1; j++) for (int k = z; k <= z1; k++) for (int i = x; i <= x1; i++) left.remove(Pos.pack(i, j, k));
            out.add(new Box(p, Pos.pack(x1, y1, z1)));
        }
        return out;
    }

    private static boolean hidden(LongOpenHashSet all, long p) {
        return all.contains(Pos.offset(p, 1, 0, 0)) && all.contains(Pos.offset(p, -1, 0, 0)) && all.contains(Pos.offset(p, 0, 1, 0))
                && all.contains(Pos.offset(p, 0, -1, 0)) && all.contains(Pos.offset(p, 0, 0, 1)) && all.contains(Pos.offset(p, 0, 0, -1));
    }

    private static boolean full(LongOpenHashSet in, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) if (!in.contains(Pos.pack(x, y, z))) return false;
        return true;
    }
}
