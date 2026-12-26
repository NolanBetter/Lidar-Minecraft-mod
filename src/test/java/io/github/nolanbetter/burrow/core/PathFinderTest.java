package io.github.nolanbetter.burrow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class PathFinderTest {
    private static final PathConfig CFG = PathConfig.defaults();

    private static Path find(GridWorld w, PathConfig cfg, long from, Goal goal) {
        Path p = new PathFinder(w, cfg).find(from, goal, () -> false);
        Replay.check(w, p, cfg);
        return p;
    }

    private static long count(Path p, Step.Type t) { return p.steps().stream().filter(s -> s.type() == t).count(); }

    @Test
    void positionsSurvivePacking() {
        for (int[] c : new int[][]{{0, 0, 0}, {-1, -64, -1}, {29_999_999, 319, -29_999_999}, {-5, 2000, 7}}) {
            long p = Pos.pack(c[0], c[1], c[2]);
            assertArrayEquals(c, new int[]{Pos.x(p), Pos.y(p), Pos.z(p)});
        }
    }

    @Test
    void walksStraightAcrossOpenGround() {
        Path p = find(GridWorld.flat(32, 6), CFG, Pos.pack(2, 1, 2), new Goal.At(20, 1, 2));
        assertTrue(p.complete());
        assertEquals(18, p.steps().size());
    }

    @Test
    void goesAroundWhenDiggingIsSlower() {
        GridWorld w = GridWorld.flat(24, 6);
        w.box(10, 1, 8, 10, 5, 12, Cell.STONE);
        Path p = find(w, CFG, Pos.pack(8, 1, 10), new Goal.At(12, 1, 10));
        assertTrue(p.complete());
        assertTrue(p.steps().stream().allMatch(s -> s.breaks().length == 0), "should walk around a small wall");
    }

    @Test
    void digsThroughWhenThereIsNoWayAround() {
        GridWorld w = GridWorld.flat(24, 6);
        w.box(10, 1, 0, 10, 5, 23, Cell.STONE);
        assertTrue(find(w, CFG, Pos.pack(8, 1, 10), new Goal.At(12, 1, 10)).complete());
        assertFalse(find(w, CFG.withBreak(false).withBlocks(0), Pos.pack(8, 1, 10), new Goal.At(12, 1, 10)).complete());
    }

    @Test
    void bridgesAndPillarsOnlyWithBlocks() {
        GridWorld w = new GridWorld(24, 20, 5, Cell.AIR);
        w.box(0, 10, 0, 5, 10, 4, Cell.STONE);
        w.box(14, 10, 0, 23, 10, 4, Cell.STONE);
        Goal far = new Goal.At(16, 11, 2);
        Path p = find(w, CFG, Pos.pack(2, 11, 2), far);
        assertTrue(p.complete());
        assertTrue(p.steps().stream().filter(s -> s.place() != Pos.NONE).count() >= 7);
        assertFalse(find(w, CFG.withBlocks(3), Pos.pack(2, 11, 2), far).complete());
        assertTrue(find(GridWorld.flat(8, 14), CFG, Pos.pack(4, 1, 4), new Goal.At(4, 9, 4)).complete());
    }

    @Test
    void jumpsSmallGapsButNotOverLava() {
        GridWorld w = new GridWorld(20, 12, 1, Cell.AIR);
        w.box(0, 0, 0, 19, 5, 0, Cell.STONE);
        w.box(8, 4, 0, 9, 5, 0, Cell.AIR);
        PathConfig cfg = CFG.withBlocks(0).withBreak(false);
        assertEquals(1, count(find(w, cfg, Pos.pack(3, 6, 0), new Goal.At(15, 6, 0)), Step.Type.JUMP));
        w.box(8, 4, 0, 9, 4, 0, GridWorld.LAVA);
        assertFalse(find(w, cfg, Pos.pack(3, 6, 0), new Goal.At(15, 6, 0)).complete());
    }

    @Test
    void neverFallsFurtherThanAllowed() {
        GridWorld w = GridWorld.flat(20, 20);
        w.box(0, 1, 0, 9, 8, 19, GridWorld.BEDROCK);
        assertFalse(find(w, CFG.withBlocks(0), Pos.pack(5, 9, 5), new Goal.At(15, 1, 5)).complete());
        w.box(12, 1, 5, 12, 1, 5, GridWorld.WATER);
        w.box(10, 1, 5, 10, 1, 5, GridWorld.WATER);
        assertTrue(find(w, CFG.withBlocks(0), Pos.pack(5, 9, 5), new Goal.At(15, 1, 5)).complete(), "water breaks the fall");
    }

    @Test
    void keepsAwayFromMobs() {
        GridWorld w = GridWorld.flat(32, 5);
        for (int x = 0; x < 32; x++)
            for (int z = 0; z < 32; z++) {
                double d = Math.hypot(x - 16, z - 16);
                if (d < 6) for (int y = 1; y < 4; y++) w.danger.put(Pos.pack(x, y, z), 60 * (1 - d / 6));
            }
        Path p = find(w, CFG, Pos.pack(4, 1, 16), new Goal.At(28, 1, 16));
        assertTrue(p.complete());
        for (Step s : p.steps()) assertTrue(Math.hypot(Pos.x(s.to()) - 16, Pos.z(s.to()) - 16) >= 4, "walked up to a mob");
    }

    @Test
    void minesFromWhereItCanSeeTheOre() {
        GridWorld w = GridWorld.flat(24, 8);
        w.set(18, 2, 5, Cell.STONE);
        Path p = find(w, CFG, Pos.pack(3, 1, 5), new Goal.Reach(18, 2, 5, 4, 0));
        assertTrue(p.complete());
        assertTrue(Pos.x(p.end()) < 18 && Pos.x(p.end()) >= 13);
    }

    @Test
    void picksTheOreThatIsQuickestToReachNotTheClosest() {
        GridWorld w = GridWorld.flat(40, 10);
        w.box(8, 1, 0, 11, 9, 39, GridWorld.BEDROCK);
        w.set(13, 1, 20, Cell.STONE);
        w.set(5, 1, 2, Cell.STONE);
        Goal both = new Goal.AnyOf(List.of(new Goal.Reach(13, 1, 20, 4, 0), new Goal.Reach(5, 1, 2, 4, 0)));
        Path p = find(w, CFG.withBlocks(0), Pos.pack(6, 1, 20), both);
        assertTrue(p.complete());
        assertTrue(Pos.z(p.end()) < 8);
    }

    @Test
    void valuableOreWinsWhenBothAreClose() {
        GridWorld w = GridWorld.flat(30, 6);
        w.set(4, 1, 15, Cell.STONE);
        w.set(24, 1, 15, Cell.STONE);
        Goal both = new Goal.AnyOf(List.of(new Goal.Reach(4, 1, 15, 4, 60), new Goal.Reach(24, 1, 15, 4, 0)));
        assertTrue(Pos.x(find(w, CFG, Pos.pack(12, 1, 15), both).end()) > 12);
    }

    @Test
    void runsFromThreats() {
        GridWorld w = GridWorld.flat(48, 6);
        Path p = find(w, CFG, Pos.pack(24, 1, 24), new Goal.Away(List.of(new double[]{26, 1, 24}), 16));
        assertTrue(p.complete());
    }

    @Test
    void unreachableGoalStillMakesProgress() {
        GridWorld w = GridWorld.flat(64, 5);
        Path p = find(w, CFG, Pos.pack(2, 1, 2), new Goal.Column(5000, 2));
        assertFalse(p.complete());
        assertTrue(Pos.x(p.end()) > 50);
    }

    @Test
    void heuristicDoesNotCostRouteQuality() {
        int compared = 0;
        for (int seed = 0; seed < 40; seed++) {
            GridWorld w = GridWorld.caves(seed, 16);
            long from = standable(w, new Random(seed)), to = standable(w, new Random(seed + 999));
            if (from == Pos.NONE || to == Pos.NONE) continue;
            Goal goal = new Goal.At(Pos.x(to), Pos.y(to), Pos.z(to));
            Goal blind = new Goal() {
                public double estimate(int x, int y, int z) { return 0; }

                public double finish(WorldView v, int x, int y, int z) { return goal.finish(v, x, y, z); }
            };
            Path fast = find(w, CFG, from, goal), exact = find(w, CFG, from, blind);
            assertEquals(exact.complete(), fast.complete(), "seed " + seed);
            if (!exact.complete()) continue;
            compared++;
            assertTrue(fast.cost() <= exact.cost() * 1.10 + 1, "seed " + seed + ": " + fast.cost() + " vs " + exact.cost());
        }
        assertTrue(compared > 15, "only " + compared + " solvable worlds");
    }

    /** Set -Dcaves=N to sweep more worlds. */
    @Test
    void randomCavesNeverHurt() {
        int worlds = Integer.getInteger("caves", 3000);
        AtomicInteger complete = new AtomicInteger(), steps = new AtomicInteger();
        PathConfig[] styles = {CFG, CFG.withBlocks(0), CFG.withBreak(false), CFG.withBlocks(4).withParkour(false)};
        IntStream.range(0, worlds).parallel().forEach(seed -> {
            GridWorld w = GridWorld.caves(seed, 24);
            Random r = new Random(seed);
            long from = standable(w, r), to = standable(w, r);
            if (from == Pos.NONE || to == Pos.NONE) return;
            try {
                Path p = find(w, styles[seed % styles.length], from, new Goal.At(Pos.x(to), Pos.y(to), Pos.z(to)));
                if (p.complete()) complete.incrementAndGet();
                steps.addAndGet(p.steps().size());
            } catch (AssertionError e) {
                throw new AssertionError("seed " + seed + ": " + e.getMessage(), e);
            }
        });
        System.out.println("caves solved: " + complete + " of " + worlds + ", steps checked: " + steps);
        assertTrue(complete.get() > worlds * 0.4, "solved only " + complete);
    }

    static long standable(GridWorld w, Random r) {
        for (int i = 0; i < 20_000; i++) {
            int x = r.nextInt(w.sx), y = 1 + r.nextInt(w.sy - 3), z = r.nextInt(w.sz);
            if (w.flags(x, y, z) == Cell.AIR && w.flags(x, y + 1, z) == Cell.AIR && w.flags(x, y - 1, z) == Cell.STONE)
                return Pos.pack(x, y, z);
        }
        return Pos.NONE;
    }
}
