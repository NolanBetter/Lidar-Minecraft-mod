package io.github.nolanbetter.burrow.core;

import java.util.LinkedHashSet;
import java.util.Set;

/** Built-in things to build. Positions are relative: x to the right, y up, z forward. */
public enum Shapes {
    WALL("Wall", "Flat wall, 1 thick"),
    FLOOR("Floor", "Flat floor or roof"),
    ROOM("Room", "Hollow box with walls, floor and roof"),
    BLOCK("Solid block", "Filled box"),
    CYLINDER("Tower", "Round hollow tower"),
    DOME("Dome", "Half sphere, hollow"),
    SPHERE("Sphere", "Hollow ball"),
    PYRAMID("Pyramid", "Stepped, hollow"),
    STAIRS("Staircase", "Solid steps going up"),
    BRIDGE("Bridge", "Path with low walls"),
    CLEAR("Clear area", "Mines everything in the box");

    public final String label, help;

    Shapes(String label, String help) {
        this.label = label;
        this.help = help;
    }

    public Set<Long> cells(int width, int height, int length) {
        Set<Long> out = new LinkedHashSet<>();
        for (int y = 0; y < height; y++)
            for (int z = 0; z < length; z++)
                for (int x = 0; x < width; x++)
                    if (inside(x, y, z, width, height, length)) out.add(Pos.pack(x, y, z));
        return out;
    }

    private boolean inside(int x, int y, int z, int w, int h, int l) {
        boolean edgeX = x == 0 || x == w - 1, edgeY = y == 0 || y == h - 1, edgeZ = z == 0 || z == l - 1;
        return switch (this) {
            case WALL -> z == 0;
            case FLOOR -> y == 0;
            case ROOM -> edgeX || edgeY || edgeZ;
            case BLOCK, CLEAR -> true;
            case CYLINDER -> ball(x, 0, z, w, 0, l) && !(ball(x - 1, 0, z, w, 0, l) && ball(x + 1, 0, z, w, 0, l)
                    && ball(x, 0, z - 1, w, 0, l) && ball(x, 0, z + 1, w, 0, l));
            case SPHERE -> shell(x, y, z, w, h, l);
            case DOME -> shell(x, y + h, z, w, h * 2, l);
            case PYRAMID -> {
                int in = Math.min(Math.min(x, w - 1 - x), Math.min(z, l - 1 - z));
                yield in == y || in > y && y == 0;
            }
            case STAIRS -> y <= z;
            case BRIDGE -> y == 0 || y == 1 && edgeX && w > 2;
        };
    }

    private static boolean shell(int x, int y, int z, int w, int h, int l) {
        return ball(x, y, z, w, h, l) && !(ball(x - 1, y, z, w, h, l) && ball(x + 1, y, z, w, h, l)
                && ball(x, y - 1, z, w, h, l) && ball(x, y + 1, z, w, h, l)
                && ball(x, y, z - 1, w, h, l) && ball(x, y, z + 1, w, h, l));
    }

    private static boolean ball(int x, int y, int z, int w, int h, int l) {
        double a = (2 * x + 1.0 - w) / w, b = h == 0 ? 0 : (2 * y + 1.0 - h) / h, c = (2 * z + 1.0 - l) / l;
        return a * a + b * b + c * c <= 1;
    }
}
