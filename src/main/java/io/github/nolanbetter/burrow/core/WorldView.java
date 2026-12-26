package io.github.nolanbetter.burrow.core;

/** Read-only world as the planner sees it. Called from the planner thread. */
public interface WorldView {
    int flags(int x, int y, int z);

    /** Ticks to mine this block with the best tool carried, or infinity. */
    double breakTicks(int x, int y, int z);

    /** Extra cost for standing here because of nearby mobs. 0 when safe. */
    default double danger(int x, int y, int z) { return 0; }

    /** Extra cost for leaving a support block here, for spots that are meant for something else. */
    default double placeCost(int x, int y, int z) { return 0; }

    int minY();

    int maxY();
}
