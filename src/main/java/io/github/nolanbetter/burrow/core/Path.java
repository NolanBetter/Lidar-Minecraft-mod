package io.github.nolanbetter.burrow.core;

import java.util.List;

/** Result of a search. {@code complete} is false when it only gets closer to the goal. */
public record Path(List<Step> steps, long start, long end, boolean complete, double cost, int nodesExplored, long millis) {
    public boolean isEmpty() { return steps.isEmpty(); }

    /** Estimated seconds left when standing at step {@code index}. */
    public double secondsFrom(int index) {
        double t = 0;
        for (int i = Math.max(0, index); i < steps.size(); i++) t += steps.get(i).cost();
        return t / 20;
    }
}
