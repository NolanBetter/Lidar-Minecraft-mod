package io.github.nolanbetter.burrow.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/** A* over {@link Moves}. Returns the best partial route when the goal is too far for the time budget. */
public final class PathFinder {
    /** A longer path is worth it if it ends closer; each coefficient trades effort for progress differently. */
    private static final double[] PATIENCE = {1.5, 2, 2.5, 3, 4, 5, 10};
    private static final int MIN_PROGRESS_SQ = 25;
    /** How many steps back a route's own digging and placing is remembered. */
    private static final int MEMORY = 12;
    private static final long[] NOTHING = {};

    private static final class Node {
        final int x, y, z;
        double g = Double.POSITIVE_INFINITY, h, f;
        Node parent;
        byte move;
        long[] mined = NOTHING;
        long placedAt = Pos.NONE;
        int placed;
        int heap = -1;
        boolean end; // virtual node behind a goal position

        Node(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private final WorldView world;
    private final PathConfig cfg;
    private final Moves moves;

    private long[] keys = new long[1 << 14];
    private Node[] nodes = new Node[1 << 14];
    private int size;
    private Node[] heap = new Node[1024];
    private int heapSize;

    public PathFinder(WorldView world, PathConfig cfg) {
        this.world = world;
        this.cfg = cfg;
        this.moves = new Moves(world, cfg);
    }

    public Path find(long start, Goal goal, BooleanSupplier cancelled) {
        long t0 = System.nanoTime();
        long soft = t0 + cfg.softTimeoutMs() * 1_000_000, hard = t0 + cfg.hardTimeoutMs() * 1_000_000;
        Node s = node(Pos.x(start), Pos.y(start), Pos.z(start));
        s.g = 0;
        s.h = goal.estimate(s.x, s.y, s.z);
        s.f = s.h;
        push(s);
        Node[] best = new Node[PATIENCE.length];
        double[] bestScore = new double[PATIENCE.length];
        Arrays.fill(best, s);
        Arrays.fill(bestScore, s.h);
        int explored = 0;
        while (heapSize > 0) {
            Node n = pop();
            if (n.end) return build(s, n.parent, true, explored, t0);
            if ((explored++ & 127) == 0) {
                long now = System.nanoTime();
                boolean progress = pick(s, best) != null;
                if (cancelled.getAsBoolean() || now > hard || (now > soft && progress) || size > cfg.maxNodes()) break;
            }
            double finish = goal.finish(world, n.x, n.y, n.z);
            if (finish == 0) return build(s, n, true, explored, t0);
            if (finish > 0) {
                Node end = new Node(n.x, n.y, n.z);
                end.end = true;
                end.parent = n;
                end.f = n.g + finish;
                push(end);
            }
            expand(n, goal, s, best, bestScore);
        }
        Node b = pick(s, best);
        return build(s, b == null ? s : b, false, explored, t0);
    }

    private void expand(Node n, Goal goal, Node start, Node[] best, double[] bestScore) {
        recall(n);
        for (int id = 0; id < Moves.COUNT; id++) {
            if (!moves.evaluate(id, n.x, n.y, n.z, cfg.blocksCarried() - n.placed)) continue;
            Node to = node(moves.dx, moves.dy, moves.dz);
            double g = n.g + moves.cost;
            if (g >= to.g - 0.01) continue;
            if (to.parent == null && to != start) to.h = goal.estimate(to.x, to.y, to.z);
            to.g = g;
            to.f = g + to.h;
            to.parent = n;
            to.move = (byte) id;
            to.mined = moves.breakCount == 0 ? NOTHING : Arrays.copyOf(moves.breaks, moves.breakCount);
            to.placedAt = moves.place;
            to.placed = n.placed + (moves.place == Pos.NONE ? 0 : 1);
            if (to.heap >= 0) siftUp(to.heap);
            else push(to);
            for (int i = 0; i < PATIENCE.length; i++) {
                double score = to.h + to.g / PATIENCE[i];
                if (score < bestScore[i] - 0.01) {
                    bestScore[i] = score;
                    best[i] = to;
                }
            }
        }
    }

    /** Shows {@link #moves} the blocks this route changed on its way to {@code n}. */
    private void recall(Node n) {
        moves.clearEdits();
        Node a = n;
        for (int i = 0; i < MEMORY && a.parent != null; i++, a = a.parent)
            for (long b : a.mined) moves.addMined(b);
        a = n;
        for (int i = 0; i < MEMORY && a.parent != null; i++, a = a.parent)
            if (a.placedAt != Pos.NONE) moves.addPlaced(a.placedAt);
    }

    private static Node pick(Node s, Node[] best) {
        for (Node b : best) {
            double dx = b.x - s.x, dy = b.y - s.y, dz = b.z - s.z;
            if (dx * dx + dy * dy + dz * dz > MIN_PROGRESS_SQ) return b;
        }
        return null;
    }

    private Path build(Node start, Node end, boolean complete, int explored, long t0) {
        List<Step> steps = new ArrayList<>();
        for (Node n = end; n != start && n.parent != null; n = n.parent) {
            Node p = n.parent;
            recall(p);
            if (!moves.evaluate(n.move, p.x, p.y, p.z, cfg.blocksCarried() - p.placed)
                    || moves.dx != n.x || moves.dy != n.y || moves.dz != n.z) {
                // The parent was re-routed after this move was found. Keep the part that is still valid.
                steps.clear();
                end = p;
                complete = false;
                continue;
            }
            steps.add(new Step(moves.type, Pos.pack(p.x, p.y, p.z), Pos.pack(n.x, n.y, n.z),
                    Arrays.copyOf(moves.breaks, moves.breakCount), moves.place, moves.cost));
        }
        Collections.reverse(steps);
        return new Path(List.copyOf(steps), Pos.pack(start.x, start.y, start.z), Pos.pack(end.x, end.y, end.z),
                complete, end.g, explored, (System.nanoTime() - t0) / 1_000_000);
    }

    // ---- node table (open addressing) ----

    private Node node(int x, int y, int z) {
        long key = Pos.pack(x, y, z);
        int mask = keys.length - 1, i = (int) mix(key) & mask;
        while (nodes[i] != null) {
            if (keys[i] == key) return nodes[i];
            i = (i + 1) & mask;
        }
        if (size * 2 > keys.length) {
            grow();
            return node(x, y, z);
        }
        keys[i] = key;
        size++;
        return nodes[i] = new Node(x, y, z);
    }

    private void grow() {
        long[] ok = keys;
        Node[] on = nodes;
        keys = new long[ok.length * 2];
        nodes = new Node[ok.length * 2];
        int mask = keys.length - 1;
        for (int j = 0; j < ok.length; j++) {
            if (on[j] == null) continue;
            int i = (int) mix(ok[j]) & mask;
            while (nodes[i] != null) i = (i + 1) & mask;
            keys[i] = ok[j];
            nodes[i] = on[j];
        }
    }

    private static long mix(long k) {
        k *= 0x9E3779B97F4A7C15L;
        return k ^ (k >>> 32);
    }

    // ---- binary heap ----

    private void push(Node n) {
        if (heapSize == heap.length) heap = Arrays.copyOf(heap, heapSize * 2);
        heap[heapSize] = n;
        n.heap = heapSize;
        siftUp(heapSize++);
    }

    private Node pop() {
        Node top = heap[0], last = heap[--heapSize];
        heap[heapSize] = null;
        top.heap = -1;
        if (heapSize > 0) {
            heap[0] = last;
            last.heap = 0;
            siftDown(0);
        }
        return top;
    }

    private void siftUp(int i) {
        Node n = heap[i];
        while (i > 0) {
            int p = (i - 1) >>> 1;
            if (heap[p].f <= n.f) break;
            heap[i] = heap[p];
            heap[i].heap = i;
            i = p;
        }
        heap[i] = n;
        n.heap = i;
    }

    private void siftDown(int i) {
        Node n = heap[i];
        while (true) {
            int c = i * 2 + 1;
            if (c >= heapSize) break;
            if (c + 1 < heapSize && heap[c + 1].f < heap[c].f) c++;
            if (heap[c].f >= n.f) break;
            heap[i] = heap[c];
            heap[i].heap = i;
            i = c;
        }
        heap[i] = n;
        n.heap = i;
    }
}
