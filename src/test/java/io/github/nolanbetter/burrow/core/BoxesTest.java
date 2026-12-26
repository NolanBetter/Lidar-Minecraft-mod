package io.github.nolanbetter.burrow.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BoxesTest {
    @Test
    void aSolidBlockBecomesItsShell() {
        Set<Long> cells = new HashSet<>();
        for (int y = 0; y < 20; y++) for (int z = 0; z < 20; z++) for (int x = 0; x < 20; x++) cells.add(Pos.pack(x, y, z));
        List<Boxes.Box> boxes = Boxes.of(cells);
        assertTrue(boxes.size() <= 6, "boxes: " + boxes.size());
        assertEquals(20 * 20 * 20 - 18 * 18 * 18, boxes.stream().mapToInt(Boxes.Box::volume).sum());
    }

    @Test
    void coversEveryBlockOnce() {
        Random r = new Random(4);
        for (int round = 0; round < 50; round++) {
            Set<Long> cells = new HashSet<>();
            for (int i = 0; i < 150; i++) cells.add(Pos.pack(r.nextInt(9) - 4, r.nextInt(5) - 2, r.nextInt(9) - 4));
            Set<Long> seen = new HashSet<>();
            for (Boxes.Box b : Boxes.of(cells))
                for (int y = Pos.y(b.min()); y <= Pos.y(b.max()); y++) for (int z = Pos.z(b.min()); z <= Pos.z(b.max()); z++) for (int x = Pos.x(b.min()); x <= Pos.x(b.max()); x++) {
                    assertTrue(cells.contains(Pos.pack(x, y, z)), "a box covers an empty spot");
                    assertTrue(seen.add(Pos.pack(x, y, z)), "covered twice");
                }
            for (long c : cells) {
                boolean open = false;
                for (int[] d : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}}) open |= !cells.contains(Pos.offset(c, d[0], d[1], d[2]));
                assertEquals(open, seen.contains(c));
            }
        }
    }
}
