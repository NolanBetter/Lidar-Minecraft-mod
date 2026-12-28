package io.github.nolanbetter.burrow.ui;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.nolanbetter.burrow.core.MapRegion;
import io.github.nolanbetter.burrow.map.WorldMap;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** The pieces of the map as textures. They only exist while the map is open. */
final class MapPictures implements AutoCloseable {
    private static final long TIME_PER_FRAME = 6_000_000;
    private static int count;

    private static final class Picture {
        final Identifier id = Identifier.fromNamespaceAndPath("burrow", "map/" + count++);
        final DynamicTexture texture;
        int version = -1;

        Picture(int size) {
            texture = new DynamicTexture(id::toString, size, size, true);
            Minecraft.getInstance().getTextureManager().register(id, texture);
        }

        void show(int[] argb) {
            NativeImage to = texture.getPixels();
            int size = to.getWidth();
            for (int z = 0, i = 0; z < size; z++) for (int x = 0; x < size; x++) to.setPixel(x, z, argb[i++]);
            texture.upload();
        }
    }

    private final Map<WorldMap.Tile, Picture> full = new HashMap<>(), small = new HashMap<>();
    private final int[] pixels = new int[MapRegion.SIZE * MapRegion.SIZE], shrunk = new int[pixels.length / 16];
    private long until;

    /** Call before the first {@link #of} of a frame. */
    void frame() { until = System.nanoTime() + TIME_PER_FRAME; }

    /**
     * @param far whether it is drawn so small that a quarter of the detail is enough
     * @return null if there is no time left to make it in this frame
     */
    Identifier of(WorldMap map, WorldMap.Tile t, boolean far) {
        Map<WorldMap.Tile, Picture> in = far ? small : full;
        Picture p = in.get(t);
        if (p == null || p.version != t.version) {
            if (System.nanoTime() > until) return p == null ? null : p.id;
            if (p == null) in.put(t, p = new Picture(far ? MapRegion.SIZE / 4 : MapRegion.SIZE));
            WorldMap.Tile north = map.ready(t.x, t.z - 1), west = map.ready(t.x - 1, t.z);
            t.cells.paint(pixels, north == null ? null : north.cells, west == null ? null : west.cells);
            if (far) MapRegion.shrink(pixels, shrunk);
            p.show(far ? shrunk : pixels);
            p.version = t.version;
        }
        return p.id;
    }

    /** Frees everything. */
    @Override
    public void close() {
        for (Map<WorldMap.Tile, Picture> m : java.util.List.of(full, small)) {
            for (Picture p : m.values()) Minecraft.getInstance().getTextureManager().release(p.id);
            m.clear();
        }
    }
}
