package io.github.nolanbetter.burrow.core;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class MapTest {
    @Test
    void remembersColoursAndHeights() throws IOException {
        MapRegion a = new MapRegion();
        assertTrue(a.set(-1, -512, 0x4080C0, -64));
        assertFalse(a.set(-1, -512, 0x4080C0, -64), "nothing new");
        a.set(5, 7, 0xFFFFFF, 319);
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        a.write(file);
        MapRegion b = MapRegion.read(new ByteArrayInputStream(file.toByteArray()));
        assertTrue(b.known(511, 0), "world coordinates count from the corner of the region");
        assertEquals(-64, b.height(511, 0));
        assertEquals(319, b.height(5, 7));
        assertEquals(0xFFFFFF, b.rgb(5, 7));
        for (int s = 0; s < 24; s += 8) assertEquals(0x4080C0 >> s & 255, b.rgb(511, 0) >> s & 255, 8);
        assertFalse(b.known(6, 7));
        assertThrows(IOException.class, () -> MapRegion.read(new ByteArrayInputStream(new byte[]{1, 2, 3})));
        byte[] cut = java.util.Arrays.copyOf(file.toByteArray(), file.size() / 2);
        assertThrows(IOException.class, () -> MapRegion.read(new ByteArrayInputStream(cut)));
    }

    @Test
    void newerWinsWhenFilledUp() {
        MapRegion now = new MapRegion(), old = new MapRegion();
        old.set(1, 1, 0xFF0000, 60);
        old.set(2, 1, 0xFF0000, 60);
        now.set(1, 1, 0x00FF00, 70);
        now.fill(old);
        assertEquals(70, now.height(1, 1));
        assertEquals(60, now.height(2, 1));
    }

    @Test
    void hillsAreLitFromTheNorthWest() {
        MapRegion r = new MapRegion();
        for (int z = 0; z < 8; z++) for (int x = 0; x < 8; x++) r.set(x, z, 0x808080, z == 4 ? 70 : 64);
        int[] p = new int[MapRegion.SIZE * MapRegion.SIZE], small = new int[p.length / 16];
        r.paint(p, null, null);
        int flat = p[2 * MapRegion.SIZE + 3] & 255, rise = p[4 * MapRegion.SIZE + 3] & 255, drop = p[5 * MapRegion.SIZE + 3] & 255;
        assertTrue(rise > flat && drop < flat, rise + " " + flat + " " + drop);
        assertEquals(0, p[20]);
        MapRegion.shrink(p, small);
        assertEquals(flat, small[0] & 255, 1);
        assertEquals(0, small[5]);
    }

    @Test
    void waypointsFromBefore() {
        Settings s = new Settings();
        s.fromJson(JsonParser.parseString("{\"waypoints\":[{\"name\":\"Home\",\"world\":\"world:Mine\",\"dimension\":\"minecraft:overworld\",\"x\":1,\"y\":64,\"z\":-3},"
                + "{\"name\":\"no world\",\"x\":1},{\"name\":\"New\",\"world\":\"w\",\"dimension\":\"d\",\"x\":1,\"y\":2,\"z\":3,\"color\":255,\"map\":false,\"marker\":false}]}").getAsJsonObject());
        assertEquals(2, s.waypoints.size(), "the broken one is left out");
        Settings.Waypoint home = s.waypoints.getFirst(), other = s.waypoints.getLast();
        assertTrue(home.map() && home.marker());
        assertEquals(Settings.COLORS[0], home.color());
        assertFalse(other.map() || other.marker());
        s.put(home, home.show(false, true));
        assertFalse(s.waypoints.getFirst().map(), "changed in its place");
        assertEquals(2, s.waypoints.size());
    }
}
