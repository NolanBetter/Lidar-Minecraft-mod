package io.github.nolanbetter.burrow.core;

/** Endless fishbone mine: a main tunnel with side branches, spaced so no ore is missed between them. */
public final class BranchMine {
    private static final int SPACING = 4, BRANCH = 24;

    private final int x, y, z, dx, dz;
    private final boolean branches;
    private int stage;

    /** @param branches false digs only the main tunnel, for when hidden ores are visible anyway */
    public BranchMine(int x, int y, int z, int dx, int dz, boolean branches) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.dx = dx;
        this.dz = dz;
        this.branches = branches;
    }

    public Goal current() {
        if (!branches) return at((stage + 1) * 16, 0);
        int main = (stage / 4 + 1) * SPACING;
        return switch (stage % 4) {
            case 1 -> at(main, BRANCH);
            case 3 -> at(main, -BRANCH);
            default -> at(main, 0);
        };
    }

    public void advance() { stage++; }

    private Goal at(int forward, int side) {
        return new Goal.Near(x + dx * forward - dz * side, y, z + dz * forward + dx * side, 1.5);
    }
}
