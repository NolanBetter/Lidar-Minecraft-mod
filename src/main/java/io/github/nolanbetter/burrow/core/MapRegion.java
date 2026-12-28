package io.github.nolanbetter.burrow.core;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** 512 x 512 blocks of the map, seen from above: the colour and height of the highest block in each column. */
public final class MapRegion {
    public static final int BITS = 9, SIZE = 1 << BITS;
    private static final int KNOWN = 1 << 28, MAGIC = 0x4252574D, LOWEST = -2048;

    /** Colour in the lower 16 bits, then 12 bits for the height, then whether it has been seen. */
    private final int[] cells;

    public MapRegion() { this(new int[SIZE * SIZE]); }

    private MapRegion(int[] cells) { this.cells = cells; }

    private static int at(int x, int z) { return (z & SIZE - 1) << BITS | x & SIZE - 1; }

    /** Coordinates may be those of the world. @return whether this is new */
    public boolean set(int x, int z, int rgb, int height) {
        int color = rgb >> 8 & 0xF800 | rgb >> 5 & 0x07E0 | rgb >> 3 & 0x1F;
        int cell = KNOWN | Math.clamp(height - LOWEST, 0, 4095) << 16 | color, i = at(x, z);
        if (cells[i] == cell) return false;
        cells[i] = cell;
        return true;
    }

    public boolean known(int x, int z) { return cells[at(x, z)] != 0; }

    public int height(int x, int z) { return (cells[at(x, z)] >> 16 & 4095) + LOWEST; }

    public int rgb(int x, int z) {
        int c = cells[at(x, z)], r = c >> 11 & 31, g = c >> 5 & 63, b = c & 31;
        return (r << 3 | r >> 2) << 16 | (g << 2 | g >> 4) << 8 | b << 3 | b >> 2;
    }

    /** Takes over what only the older one has seen. */
    public void fill(MapRegion older) {
        for (int i = 0; i < cells.length; i++) if (cells[i] == 0) cells[i] = older.cells[i];
    }

    public MapRegion copy() { return new MapRegion(cells.clone()); }

    /**
     * Colours for a picture, lit from the north-west so that hills stand out. Unseen places are 0.
     *
     * @param north the region above it, or null
     * @param west the region to its left, or null
     */
    public void paint(int[] argb, MapRegion north, MapRegion west) {
        for (int z = 0, i = 0; z < SIZE; z++)
            for (int x = 0; x < SIZE; x++, i++) {
                if (cells[i] == 0) {
                    argb[i] = 0;
                    continue;
                }
                int h = height(x, z), up = beside(z > 0 ? this : north, x, z - 1, h), left = beside(x > 0 ? this : west, x - 1, z, h);
                float light = 1 + Math.clamp(((h - up) * 2 + h - left) * 0.05F, -0.3F, 0.22F);
                int c = rgb(x, z);
                argb[i] = 0xFF000000 | lit(c >> 16 & 255, light) << 16 | lit(c >> 8 & 255, light) << 8 | lit(c & 255, light);
            }
    }

    private static int beside(MapRegion r, int x, int z, int otherwise) { return r == null || !r.known(x, z) ? otherwise : r.height(x, z); }

    private static int lit(int v, float light) { return Math.min(255, Math.round(v * light)); }

    /** Halves a picture twice: every pixel is the average of 4 x 4, as far as those have been seen. */
    public static void shrink(int[] argb, int[] out) {
        int n = SIZE / 4;
        for (int z = 0; z < n; z++)
            for (int x = 0; x < n; x++) {
                int r = 0, g = 0, b = 0, seen = 0;
                for (int i = 0; i < 16; i++) {
                    int c = argb[(z * 4 + i / 4) * SIZE + x * 4 + i % 4];
                    if (c == 0) continue;
                    r += c >> 16 & 255;
                    g += c >> 8 & 255;
                    b += c & 255;
                    seen++;
                }
                out[z * n + x] = seen == 0 ? 0 : 0xFF000000 | r / seen << 16 | g / seen << 8 | b / seen;
            }
    }

    public void write(OutputStream to) throws IOException {
        byte[] planes = new byte[cells.length * 4];
        for (int i = 0; i < cells.length; i++) for (int p = 0; p < 4; p++) planes[p * cells.length + i] = (byte) (cells[i] >> 24 - p * 8);
        Deflater d = new Deflater(Deflater.BEST_SPEED);
        try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(to, d))) {
            out.writeInt(MAGIC);
            out.write(planes);
        } finally {
            d.end();
        }
    }

    public static MapRegion read(InputStream from) throws IOException {
        int[] cells = new int[SIZE * SIZE];
        byte[] planes = new byte[cells.length * 4];
        try (DataInputStream in = new DataInputStream(new InflaterInputStream(from))) {
            if (in.readInt() != MAGIC) throw new IOException("Not a map");
            in.readFully(planes);
        }
        for (int i = 0; i < cells.length; i++) for (int p = 0; p < 4; p++) cells[i] |= (planes[p * cells.length + i] & 255) << 24 - p * 8;
        return new MapRegion(cells);
    }
}
