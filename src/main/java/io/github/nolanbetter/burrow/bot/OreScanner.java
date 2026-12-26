package io.github.nolanbetter.burrow.bot;

import io.github.nolanbetter.burrow.core.Cell;
import io.github.nolanbetter.burrow.core.Ore;
import io.github.nolanbetter.burrow.core.Pos;
import io.github.nolanbetter.burrow.core.Sight;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/** Keeps a list of wanted blocks around the player, scanning a little every tick. */
public final class OreScanner {
    public record Kind(String label, int rgb, double bias) {}

    public record Found(long pos, Kind kind) {}

    private static final long BUDGET_NANOS = 1_500_000;

    private final Bot bot;
    private final Map<Block, Kind> wanted = new IdentityHashMap<>();
    private Set<Ore> builtOres = Set.of();
    private Set<String> builtExtra = Set.of();
    private final Long2ObjectOpenHashMap<List<Found>> chunks = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet seen = new LongOpenHashSet();
    private int cursor, section, sightCursor, passes;
    private List<Found> partial = new ArrayList<>();

    OreScanner(Bot bot) { this.bot = bot; }

    void reset() {
        chunks.clear();
        seen.clear();
        cursor = section = passes = 0;
        partial = new ArrayList<>();
    }

    /** How many times everything in range has been looked at. */
    int passes() { return passes; }

    boolean wants(BlockState s) { return wanted.containsKey(s.getBlock()); }

    public Iterable<List<Found>> found() { return chunks.values(); }

    public int count() {
        int n = 0;
        for (List<Found> l : chunks.values()) n += l.size();
        return n;
    }

    /** With "find hidden ores" off, only blocks the player has had in view count. */
    public boolean known(long pos) { return bot.settings.xray.on() || seen.contains(pos); }

    void tick() {
        refreshWanted();
        if (wanted.isEmpty()) return;
        int radius = Math.min(bot.settings.searchRadius.whole() >> 4, bot.client().options.getEffectiveRenderDistance());
        int side = radius * 2 + 1, total = side * side;
        int px = bot.player().getBlockX() >> 4, pz = bot.player().getBlockZ() >> 4;
        long end = System.nanoTime() + BUDGET_NANOS;
        while (System.nanoTime() < end) {
            if (cursor >= total) {
                cursor = 0;
                passes++;
                chunks.keySet().removeIf((long k) -> Math.abs(ChunkPos.getX(k) - px) > radius || Math.abs(ChunkPos.getZ(k) - pz) > radius);
                break;
            }
            long at = spiral(cursor);
            int cx = px + (int) (at >> 32), cz = pz + (int) at;
            LevelChunk c = bot.level().getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
            if (c != null && section < c.getSections().length) {
                scan(c, section++);
                continue;
            }
            if (c != null) chunks.put(ChunkPos.pack(cx, cz), partial);
            partial = new ArrayList<>();
            section = 0;
            cursor++;
        }
        if (!bot.settings.xray.on()) lookAround();
    }

    private void scan(LevelChunk c, int index) {
        LevelChunkSection s = c.getSection(index);
        if (s.hasOnlyAir() || !s.maybeHas(this::wants)) return;
        int y0 = c.getSectionYFromSectionIndex(index) << 4, x0 = c.getPos().getMinBlockX(), z0 = c.getPos().getMinBlockZ();
        for (int y = 0; y < 16; y++)
            for (int z = 0; z < 16; z++)
                for (int x = 0; x < 16; x++) {
                    Kind k = wanted.get(s.getBlockState(x, y, z).getBlock());
                    if (k != null) partial.add(new Found(Pos.pack(x0 + x, y0 + y, z0 + z), k));
                }
    }

    private void lookAround() {
        List<Found> all = new ArrayList<>();
        long eye = bot.feet();
        for (List<Found> l : chunks.values()) for (Found f : l) if (!seen.contains(f.pos) && Pos.distSq(f.pos, eye) < 40 * 40) all.add(f);
        if (all.isEmpty()) return;
        LiveWorld w = bot.live();
        for (int i = 0; i < Math.min(60, all.size()); i++) {
            long p = all.get(sightCursor++ % all.size()).pos;
            if (exposed(w, p) && Sight.clear(w, Pos.x(eye), Pos.y(eye), Pos.z(eye), Pos.x(p), Pos.y(p), Pos.z(p))) seen.add(p);
        }
    }

    private static boolean exposed(LiveWorld w, long p) {
        int x = Pos.x(p), y = Pos.y(p), z = Pos.z(p);
        return Cell.has(w.flags(x + 1, y, z) | w.flags(x - 1, y, z) | w.flags(x, y + 1, z) | w.flags(x, y - 1, z)
                | w.flags(x, y, z + 1) | w.flags(x, y, z - 1), Cell.PASS);
    }

    private void refreshWanted() {
        if (builtOres.equals(bot.settings.ores) && builtExtra.equals(bot.settings.extraBlocks)) return;
        builtOres = Set.copyOf(bot.settings.ores);
        builtExtra = Set.copyOf(bot.settings.extraBlocks);
        wanted.clear();
        for (Ore o : builtOres) {
            Kind k = new Kind(o.label, o.rgb, o.bias);
            for (String id : o.blocks) block(id, k);
            if (o == Ore.LOGS) for (Block b : BuiltInRegistries.BLOCK)
                if (b.defaultBlockState().is(BlockTags.LOGS) && !BuiltInRegistries.BLOCK.getKey(b).getPath().startsWith("stripped")) wanted.put(b, k);
        }
        for (String id : builtExtra) {
            Block b = find(id);
            if (b != null) wanted.put(b, new Kind(b.getName().getString(), 0xFFFFFF, 0));
        }
        reset();
    }

    private void block(String id, Kind k) {
        Block b = find(id);
        if (b != null) wanted.put(b, k);
    }

    /** A block by id, with or without "minecraft:", or null. */
    public static Block find(String id) {
        Identifier key = Identifier.tryParse(id.trim().toLowerCase(java.util.Locale.ROOT).replace(' ', '_'));
        return key == null ? null : BuiltInRegistries.BLOCK.getOptional(key).orElse(null);
    }

    /** Chunk offsets in rings around the player, packed as x << 32 | z. */
    private static long spiral(int i) {
        if (i == 0) return 0;
        int ring = (int) Math.ceil((Math.sqrt(i + 1) - 1) / 2), side = ring * 2, k = i - (side - 1) * (side - 1), leg = k / side, o = k % side;
        int x, z;
        switch (leg) {
            case 0 -> { x = -ring + o; z = -ring; }
            case 1 -> { x = ring; z = -ring + o; }
            case 2 -> { x = ring - o; z = ring; }
            default -> { x = -ring; z = ring - o; }
        }
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }
}
