package io.github.nolanbetter.burrow.core;

/** Immutable rules for one search. */
public record PathConfig(
        boolean allowBreak,
        boolean allowPlace,
        boolean allowSprint,
        boolean allowParkour,
        boolean allowSwim,
        boolean breakNearWater,
        int maxFall,
        int maxJump,
        int blocksCarried,
        double breakPenalty,
        double placePenalty,
        double lavaPenalty,
        long softTimeoutMs,
        long hardTimeoutMs,
        int maxNodes) {

    public static PathConfig defaults() {
        return new PathConfig(true, true, true, true, true, false, 3, 3, 64,
                2, 18, 12, 400, 3000, 600_000);
    }

    public PathConfig withBlocks(int blocks) {
        return new PathConfig(allowBreak, allowPlace, allowSprint, allowParkour, allowSwim, breakNearWater,
                maxFall, maxJump, blocks, breakPenalty, placePenalty, lavaPenalty, softTimeoutMs, hardTimeoutMs, maxNodes);
    }

    public PathConfig withBreak(boolean allow) {
        return new PathConfig(allow, allowPlace, allowSprint, allowParkour, allowSwim, breakNearWater,
                maxFall, maxJump, blocksCarried, breakPenalty, placePenalty, lavaPenalty, softTimeoutMs, hardTimeoutMs, maxNodes);
    }

    public PathConfig withParkour(boolean allow) {
        return new PathConfig(allowBreak, allowPlace, allowSprint, allow, allowSwim, breakNearWater,
                maxFall, maxJump, blocksCarried, breakPenalty, placePenalty, lavaPenalty, softTimeoutMs, hardTimeoutMs, maxNodes);
    }
}
