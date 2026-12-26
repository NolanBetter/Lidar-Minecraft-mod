package io.github.nolanbetter.burrow.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/** Small editable world for tests. Everything outside the box is unloaded. */
final class GridWorld implements WorldView {
    static final int WATER = Cell.PASS | Cell.WATER | Cell.REPLACEABLE, LAVA = Cell.LAVA | Cell.REPLACEABLE;
    static final int GRAVEL = Cell.STONE | Cell.FALLING, BEDROCK = Cell.FLOOR | Cell.ANCHOR;
    static final int CHEST = Cell.FLOOR | Cell.ANCHOR | Cell.KEEP | Cell.BREAK;
    static final int CACTUS = Cell.HURT | Cell.BREAK, MAGMA = Cell.STONE | Cell.HURT_FLOOR;
    static final int LADDER = Cell.PASS | Cell.CLIMB, SLAB = Cell.LOW | Cell.BREAK, WEB = Cell.BREAK;

    final int sx, sy, sz;
    final int[] cells;
    final Map<Long, Double> danger = new HashMap<>();

    GridWorld(int sx, int sy, int sz, int fill) {
        this.sx = sx;
        this.sy = sy;
        this.sz = sz;
        cells = new int[sx * sy * sz];
        java.util.Arrays.fill(cells, fill);
    }

    /** Flat floor at y=0, air above. */
    static GridWorld flat(int size, int height) {
        GridWorld w = new GridWorld(size, height, size, Cell.AIR);
        w.box(0, 0, 0, size - 1, 0, size - 1, BEDROCK);
        return w;
    }

    static GridWorld caves(long seed, int size) {
        Random r = new Random(seed);
        GridWorld w = new GridWorld(size, size, size, Cell.STONE);
        w.box(0, 0, 0, size - 1, 0, size - 1, BEDROCK);
        for (int i = 0; i < size; i++) {
            int kind = r.nextInt(10);
            int cell = kind < 6 ? Cell.AIR : kind == 6 ? LAVA : kind == 7 ? WATER : kind == 8 ? GRAVEL : MAGMA;
            int x = r.nextInt(size), y = 1 + r.nextInt(size - 1), z = r.nextInt(size), rad = 1 + r.nextInt(4);
            w.box(x - rad, y - rad / 2, z - rad, x + rad, y + rad / 2, z + rad, cell);
        }
        for (int i = 0; i < size * size; i++) {
            int[] odd = {LAVA, WATER, GRAVEL, CACTUS, MAGMA, CHEST, SLAB, LADDER, WEB, Cell.AIR};
            w.set(r.nextInt(size), 1 + r.nextInt(size - 1), r.nextInt(size), odd[r.nextInt(odd.length)]);
        }
        return w;
    }

    void box(int x0, int y0, int z0, int x1, int y1, int z1, int cell) {
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) set(x, y, z, cell);
    }

    void set(int x, int y, int z, int cell) {
        if (inside(x, y, z)) cells[(x * sy + y) * sz + z] = cell;
    }

    boolean inside(int x, int y, int z) { return x >= 0 && y >= 0 && z >= 0 && x < sx && y < sy && z < sz; }

    @Override
    public int flags(int x, int y, int z) { return inside(x, y, z) ? cells[(x * sy + y) * sz + z] : Cell.UNKNOWN; }

    @Override
    public double breakTicks(int x, int y, int z) { return Cell.has(flags(x, y, z), Cell.BREAK) ? 8 : Moves.INF; }

    @Override
    public double danger(int x, int y, int z) { return danger.getOrDefault(Pos.pack(x, y, z), 0.0); }

    @Override
    public int minY() { return 0; }

    @Override
    public int maxY() { return sy; }
}
