package io.github.nolanbetter.burrow.core;

/** What the planner needs to know about a block, as bit flags. */
public final class Cell {
    /** Nothing to bump into: air, plants, water, carpets. */
    public static final int PASS = 1;
    /** Full-height top surface that is safe to stand on. */
    public static final int FLOOR = 1 << 1;
    /** Half-height block (bottom slab): you stand inside this cell, no jump needed. */
    public static final int LOW = 1 << 2;
    public static final int WATER = 1 << 3;
    public static final int LAVA = 1 << 4;
    /** Hurts to touch: fire, cactus, berry bush, powder snow... */
    public static final int HURT = 1 << 5;
    /** Hurts to stand on: magma, campfires. */
    public static final int HURT_FLOOR = 1 << 6;
    /** Sand, gravel and friends. */
    public static final int FALLING = 1 << 7;
    public static final int CLIMB = 1 << 8;
    /** Doors and gates that open by hand. */
    public static final int OPENABLE = 1 << 9;
    public static final int BREAK = 1 << 10;
    /** Never break: chests, beds, spawners, anything the user protected. */
    public static final int KEEP = 1 << 11;
    /** A block can be placed into this cell. */
    public static final int REPLACEABLE = 1 << 12;
    /** Slows walking: soul sand, honey. */
    public static final int SLOW = 1 << 13;
    /** Chunk is not loaded. */
    public static final int UNKNOWN = 1 << 14;
    /** Has a solid face that a new block can be placed against. */
    public static final int ANCHOR = 1 << 15;

    public static final int AIR = PASS | REPLACEABLE;
    public static final int STONE = FLOOR | BREAK | ANCHOR;

    private Cell() {}

    public static boolean has(int flags, int bit) { return (flags & bit) != 0; }
}
