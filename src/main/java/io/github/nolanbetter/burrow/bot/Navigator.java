package io.github.nolanbetter.burrow.bot;

import io.github.nolanbetter.burrow.core.Goal;
import io.github.nolanbetter.burrow.core.Path;
import io.github.nolanbetter.burrow.core.PathConfig;
import io.github.nolanbetter.burrow.core.PathFinder;
import io.github.nolanbetter.burrow.core.Pos;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Gets to a goal: plans on another thread, walks, plans the next stretch before the current one runs out. */
final class Navigator {
    enum Status { IDLE, PLANNING, MOVING, ARRIVED, FAILED }

    private static final ExecutorService PLANNER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Burrow planner");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });

    private final class Search {
        final AtomicBoolean cancelled = new AtomicBoolean();
        final CompletableFuture<Path> result;

        Search(long from, Goal goal) {
            LiveWorld world = bot.snapshot();
            PathConfig cfg = bot.pathConfig();
            result = CompletableFuture.supplyAsync(() -> new PathFinder(world, cfg).find(from, goal, cancelled::get), PLANNER);
        }

        boolean ready() { return result.isDone(); }

        Path get() {
            if (result.isCompletedExceptionally()) {
                result.whenComplete((p, e) -> Bot.LOG.error("Path search failed", e));
                return null;
            }
            return result.join();
        }

        void cancel() { cancelled.set(true); }
    }

    private final Bot bot;
    final Walker walker;
    private Goal goal;
    private Search search, ahead;
    private int failures, stalls, dangerCheck;

    Navigator(Bot bot) {
        this.bot = bot;
        walker = new Walker(bot);
    }

    void go(Goal g) {
        if (g.equals(goal)) return;
        stop();
        goal = g;
    }

    void stop() {
        goal = null;
        failures = stalls = 0;
        if (search != null) search.cancel();
        dropRoute();
        search = null;
    }

    private void dropRoute() {
        if (ahead != null) ahead.cancel();
        ahead = null;
        walker.follow(null);
    }

    boolean busy() { return goal != null; }

    Status tick() {
        if (goal == null) return Status.IDLE;
        if (search != null && search.ready()) {
            Path p = search.get();
            search = null;
            if (p == null) return fail();
            if (p.isEmpty()) return p.complete() ? Status.ARRIVED : fail();
            if (!p.complete() && !closer(p) && ++stalls >= 2) return fail();
            if (ahead != null) ahead.cancel();
            ahead = null;
            walker.follow(p);
        }
        if (walker.path() == null) {
            if (search == null && walker.steady()) search = new Search(bot.feet(), goal);
            return Status.PLANNING;
        }
        reactToMobs();
        switch (walker.tick()) {
            case BLOCKED -> {
                if (++failures >= 6) return fail();
                dropRoute();
                return Status.PLANNING;
            }
            case FINISHED -> {
                Path done = walker.path();
                if (done.complete()) {
                    if (goal.finish(bot.live(), Pos.x(bot.feet()), Pos.y(bot.feet()), Pos.z(bot.feet())) >= 0) return Status.ARRIVED;
                    if (++failures >= 4) return fail();
                    dropRoute();
                    return Status.PLANNING;
                }
                if (ahead == null) {
                    dropRoute();
                } else if (ahead.ready()) {
                    Search s = ahead;
                    ahead = null;
                    walker.follow(null);
                    search = s;
                }
                return Status.PLANNING;
            }
            case MOVING -> {
                Path p = walker.path();
                if (walker.index() > 3) failures = 0;
                if (!p.complete() && ahead == null && walker.remaining() <= 14) ahead = new Search(p.end(), goal);
                return Status.MOVING;
            }
        }
        return Status.MOVING;
    }

    /** Partial routes must gain ground, otherwise the goal is walled off. */
    private boolean closer(Path p) {
        double from = goal.estimate(Pos.x(p.start()), Pos.y(p.start()), Pos.z(p.start()));
        double to = goal.estimate(Pos.x(p.end()), Pos.y(p.end()), Pos.z(p.end()));
        return to < from - 8;
    }

    /** Re-plans around a mob that has moved onto the route, without stopping. */
    private void reactToMobs() {
        if (++dangerCheck % 20 != 0 || search != null || walker.step() == null) return;
        // The new route starts where this step ends, so the step must not need any digging or placing first.
        if (walker.step().breaks().length > 0 || walker.step().place() != Pos.NONE) return;
        LiveWorld w = bot.live();
        var steps = walker.path().steps();
        double danger = 0;
        for (int i = walker.index(); i < Math.min(steps.size(), walker.index() + 12); i++) {
            long c = steps.get(i).to();
            danger += w.danger(Pos.x(c), Pos.y(c), Pos.z(c));
        }
        if (danger > 60) search = new Search(walker.step().to(), goal);
    }

    private Status fail() {
        stop();
        return Status.FAILED;
    }
}
