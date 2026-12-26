package io.github.nolanbetter.burrow.core;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CoreTest {
    @Test
    void settingsSurviveSaving(@TempDir Path dir) throws Exception {
        Settings a = new Settings(), b = new Settings();
        a.xray.set(false);
        a.maxFall.set(7.2);
        a.threats.set(Settings.Threats.RUN);
        a.ores.clear();
        a.ores.add(Ore.DEBRIS);
        a.extraBlocks.add("minecraft:obsidian");
        a.waypoints.add(new Settings.Waypoint("Home", "w", "minecraft:overworld", 1, -64, -3));
        a.save(dir.resolve("sub/burrow.json"));
        b.load(dir.resolve("sub/burrow.json"));
        assertFalse(b.xray.on());
        assertEquals(7, b.maxFall.whole());
        assertEquals(Settings.Threats.RUN, b.threats.get());
        assertEquals(Set.of(Ore.DEBRIS), b.ores);
        assertEquals(a.extraBlocks, b.extraBlocks);
        assertEquals(a.waypoints, b.waypoints);
    }

    @Test
    void brokenSettingsKeepTheRest(@TempDir Path dir) throws Exception {
        Settings s = new Settings();
        s.fromJson(JsonParser.parseString("{\"settings\":{\"xray\":false,\"threats\":\"NOPE\",\"maxFall\":999},\"ores\":[\"IRON\",\"GONE\"]}").getAsJsonObject());
        assertFalse(s.xray.on());
        assertEquals(Settings.Threats.AVOID, s.threats.get());
        assertEquals(10, s.maxFall.whole());
        assertEquals(Set.of(Ore.IRON), s.ores);
        Files.writeString(dir.resolve("bad.json"), "not json");
        assertThrows(java.io.IOException.class, () -> s.load(dir.resolve("bad.json")));
    }

    @Test
    void settingKeysAreUnique() {
        var keys = new java.util.HashSet<String>();
        new Settings().groups.values().forEach(g -> g.forEach(s -> assertTrue(keys.add(s.key), s.key)));
    }

    @Test
    void shapesHaveTheRightSize() {
        assertEquals(20, Shapes.WALL.cells(5, 4, 9).size());
        assertEquals(45, Shapes.FLOOR.cells(5, 4, 9).size());
        assertEquals(27 - 1, Shapes.ROOM.cells(3, 3, 3).size());
        assertEquals(27, Shapes.CLEAR.cells(3, 3, 3).size());
        for (Shapes s : Shapes.values()) assertFalse(s.cells(7, 7, 7).isEmpty(), s.label);
        assertFalse(Shapes.SPHERE.cells(9, 9, 9).contains(Pos.pack(4, 4, 4)), "sphere is hollow");
        assertTrue(Shapes.DOME.cells(9, 5, 9).contains(Pos.pack(4, 4, 4)), "dome is closed at the top");
        assertFalse(Shapes.CYLINDER.cells(9, 4, 9).contains(Pos.pack(4, 1, 4)), "tower is hollow");
    }

    @Test
    void branchMineCoversBothSides() {
        BranchMine m = new BranchMine(0, 11, 0, 1, 0, true);
        double left = 0, right = 0;
        for (int i = 0; i < 8; i++, m.advance()) {
            Goal.Near g = (Goal.Near) m.current();
            left = Math.max(left, g.z());
            right = Math.min(right, g.z());
        }
        assertEquals(24, left);
        assertEquals(-24, right);
    }
}
