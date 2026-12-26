package io.github.nolanbetter.burrow.core;

/**
 * One movement of a path. {@code breaks} must be cleared before moving,
 * {@code place} must be filled (or {@link Pos#NONE}).
 */
public record Step(Type type, long from, long to, long[] breaks, long place, double cost) {
    public enum Type { WALK, DIAGONAL, ASCEND, DESCEND, FALL, UP, DOWN, JUMP }

    public int dx() { return Integer.signum(Pos.x(to) - Pos.x(from)); }

    public int dz() { return Integer.signum(Pos.z(to) - Pos.z(from)); }

    @Override
    public String toString() {
        return type + " " + Pos.str(from) + " -> " + Pos.str(to)
                + (breaks.length > 0 ? " break" + breaks.length : "") + (place != Pos.NONE ? " place" : "");
    }
}
