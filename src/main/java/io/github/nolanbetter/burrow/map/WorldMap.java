package io.github.nolanbetter.burrow.map;

import io.github.nolanbetter.burrow.core.MapRegion;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Remembers every chunk that was loaded, for each world and dimension, also after closing the game. */
public final class WorldMap {
    private static final Logger LOG = LoggerFactory.getLogger("Burrow map");
    /** One thread, so that reading always sees what was written before it. */
    private static final ExecutorService DISK = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Burrow map");
        t.setDaemon(true);
        return t;
    });
    private static final long TIME_PER_TICK = 2_000_000, FORGET_AFTER = 30_000_000_000L;
    private static final int SAVE_EVERY = 600;

    private static WorldMap current;

    /** A piece of the map in memory. */
    public static final class Tile {
        public final int x, z;
        public final MapRegion cells = new MapRegion();
        /** Goes up with every change, to know when a picture of it is out of date. */
        public int version;
        private boolean unsaved, reading;
        private long used = System.nanoTime();

        private Tile(int x, int z) {
            this.x = x;
            this.z = z;
        }
    }

    private final Minecraft mc;
    private final Path folder;
    private ClientLevel level;
    private Surveyor surveyor;
    private final Map<Long, Tile> tiles = new HashMap<>();
    /** Pieces that have a file. */
    private final Set<Long> saved = ConcurrentHashMap.newKeySet();
    private final LongLinkedOpenHashSet waiting = new LongLinkedOpenHashSet();
    private int ticks;

    private WorldMap(Minecraft mc, Path folder) {
        this.mc = mc;
        this.folder = folder;
        DISK.execute(() -> {
            if (!Files.isDirectory(folder)) return;
            try (Stream<Path> files = Files.list(folder)) {
                for (Path p : (Iterable<Path>) files::iterator) {
                    String[] n = p.getFileName().toString().split("\\.");
                    if (n.length == 3 && n[2].equals("map")) saved.add(key(Integer.parseInt(n[0]), Integer.parseInt(n[1])));
                }
            } catch (IOException | RuntimeException e) {
                LOG.warn("Couldn't list {}", folder, e);
            }
        });
    }

    /** Null while there is no world. */
    public static WorldMap current() { return current; }

    public static void register() {
        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
            if (current != null && current.level == level) current.waiting.add(chunk.getPos().pack());
        });
    }

    /** @param folder where the map of this world and dimension is kept */
    public static void tick(Minecraft mc, java.util.function.Supplier<Path> folder) {
        if (mc.level == null || mc.player == null) {
            close();
            return;
        }
        if (current == null || current.level != mc.level) {
            Path f = folder.get();
            if (current == null || !current.folder.equals(f)) {
                close();
                current = new WorldMap(mc, f);
            }
            current.enter(mc.level);
        }
        current.tick();
    }

    private static void close() {
        if (current == null) return;
        current.save();
        current = null;
    }

    /** Waits until everything is on the disk. */
    public static void shutDown() {
        close();
        DISK.shutdown();
        try {
            if (!DISK.awaitTermination(10, TimeUnit.SECONDS)) LOG.warn("The map wasn't saved in time");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- looking at the world ----

    private void enter(ClientLevel level) {
        this.level = level;
        surveyor = new Surveyor(level);
        waiting.clear();
        for (int i = 0, n = square(mc.options.getEffectiveRenderDistance() + 1); i < n; i++) waiting.add(around(i));
    }

    private static int square(int radius) { return (2 * radius + 1) * (2 * radius + 1); }

    /** The chunks around the player one after the other, from the middle outwards. */
    private long around(int i) {
        int r = (int) Math.ceil((Math.sqrt(i + 1) - 1) / 2), x = 0, z = 0;
        if (r > 0) {
            int on = i - square(r - 1), side = on / (2 * r), along = on % (2 * r) - r;
            switch (side) {
                case 0 -> { x = along; z = -r; }
                case 1 -> { x = r; z = along; }
                case 2 -> { x = -along; z = r; }
                default -> { x = -r; z = -along; }
            }
        }
        ChunkPos c = mc.player.chunkPosition();
        return ChunkPos.pack(c.x() + x, c.z() + z);
    }

    private void tick() {
        ticks++;
        // Blocks change after a chunk has loaded, so it keeps looking again: around you every few seconds, further away less often.
        waiting.addAndMoveToFirst(around(ticks % square(mc.options.getEffectiveRenderDistance())));
        waiting.addAndMoveToFirst(around(ticks % square(3)));
        long end = System.nanoTime() + TIME_PER_TICK;
        while (!waiting.isEmpty() && System.nanoTime() < end) {
            long c = waiting.removeFirstLong();
            int x = ChunkPos.getX(c), z = ChunkPos.getZ(c);
            LevelChunk chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
            if (chunk == null || chunk.isEmpty()) continue;
            Tile t = tile(x >> 5, z >> 5, true);
            if (surveyor.survey(chunk, t.cells)) {
                t.version++;
                t.unsaved = true;
            }
        }
        if (ticks % SAVE_EVERY == 0) {
            save();
            long now = System.nanoTime();
            tiles.values().removeIf(t -> !t.unsaved && !t.reading && now - t.used > FORGET_AFTER);
        }
    }

    // ---- pieces ----

    private static long key(int x, int z) { return ChunkPos.pack(x, z); }

    /** A piece to draw, or null if nobody has been there or it is still being read. */
    public Tile tile(int x, int z) { return tile(x, z, false); }

    /** The same, but only if it is in memory anyway. */
    public Tile ready(int x, int z) { return tiles.get(key(x, z)); }

    private Tile tile(int x, int z, boolean create) {
        long k = key(x, z);
        Tile t = tiles.get(k);
        if (t == null) {
            boolean stored = saved.contains(k);
            if (!stored && !create) return null;
            tiles.put(k, t = new Tile(x, z));
            read(t);
        }
        t.used = System.nanoTime();
        return t;
    }

    /** The height of the ground, or null if it isn't on the map. */
    public Integer height(int x, int z) {
        Tile t = ready(x >> MapRegion.BITS, z >> MapRegion.BITS);
        return t == null || !t.cells.known(x, z) ? null : t.cells.height(x, z);
    }

    // ---- files ----

    private Path file(Tile t) { return folder.resolve(t.x + "." + t.z + ".map"); }

    private void read(Tile t) {
        t.reading = true;
        DISK.execute(() -> {
            MapRegion older = load(file(t));
            mc.execute(() -> {
                if (older != null) {
                    t.cells.fill(older);
                    t.version++;
                }
                t.reading = false;
            });
        });
    }

    private static MapRegion load(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return MapRegion.read(in);
        } catch (NoSuchFileException e) {
            return null;
        } catch (IOException e) {
            LOG.warn("Couldn't read {}, starting it again", file, e);
            return null;
        }
    }

    private void save() {
        for (Tile t : List.copyOf(tiles.values())) {
            if (!t.unsaved) continue;
            t.unsaved = false;
            MapRegion cells = t.cells.copy();
            boolean unread = t.reading; // then what the file has isn't in memory yet
            Path file = file(t), tmp = file.resolveSibling(file.getFileName() + ".tmp");
            DISK.execute(() -> {
                if (unread) {
                    MapRegion older = load(file);
                    if (older != null) cells.fill(older);
                }
                try {
                    Files.createDirectories(folder);
                    try (OutputStream out = Files.newOutputStream(tmp)) {
                        cells.write(out);
                    }
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                    saved.add(key(t.x, t.z));
                } catch (IOException e) {
                    LOG.error("Couldn't save {}", file, e);
                }
            });
        }
    }
}
