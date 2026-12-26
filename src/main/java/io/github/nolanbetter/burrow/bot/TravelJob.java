package io.github.nolanbetter.burrow.bot;

import io.github.nolanbetter.burrow.core.Goal;

/** Go somewhere and stop. */
public final class TravelJob implements Job {
    private final String name;
    private final Goal goal;
    private final int x, z;
    private String status = "Finding a route";
    private double startDistance = -1, distance;

    /** @param y null to arrive at any height */
    public TravelJob(String name, int x, Integer y, int z) {
        this.name = name;
        this.x = x;
        this.z = z;
        goal = y == null ? new Goal.Column(x, z) : new Goal.Near(x, y, z, 1.5);
    }

    @Override public String title() { return "Going to " + name; }

    @Override public String status() { return status; }

    @Override public float progress() { return startDistance <= 0 ? 0 : (float) Math.clamp(1 - distance / startDistance, 0, 1); }

    @Override
    public void tick(Bot bot) {
        distance = Math.hypot(x + 0.5 - bot.player().getX(), z + 0.5 - bot.player().getZ());
        if (startDistance < 0) startDistance = distance;
        bot.nav.go(goal);
        switch (bot.nav.tick()) {
            case ARRIVED -> bot.finish("Arrived at " + name);
            case FAILED -> bot.finish("No safe way to " + name);
            case PLANNING -> status = "Finding a route";
            default -> status = Math.round(distance) + " blocks left";
        }
    }
}
