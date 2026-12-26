package io.github.nolanbetter.burrow.bot;

import io.github.nolanbetter.burrow.core.Cell;
import io.github.nolanbetter.burrow.core.Pos;
import io.github.nolanbetter.burrow.core.WorldView;
import it.unimi.dsi.fastutil.ints.Int2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/** The loaded world for one search. Use each instance from a single thread. */
final class LiveWorld implements WorldView {
    /** A mob to keep away from. */
    record Threat(double x, double y, double z, double radius, double weight) {}

    private final ClientLevel level;
    private final Loadout tools;
    private final List<Threat> threats;
    private final LongSet keep, avoid, plan;
    private final int minY, maxY;
    private final double west, east, north, south;
    private final Long2ObjectOpenHashMap<LevelChunk> chunks = new Long2ObjectOpenHashMap<>();
    private final Int2DoubleOpenHashMap mining = new Int2DoubleOpenHashMap();
    private long lastKey = Long.MIN_VALUE;
    private LevelChunk last;

    /**
     * @param keep  blocks that must not be broken, such as finished parts of a build
     * @param avoid spots where the bot got stuck recently
     * @param plan  spots that will be part of a build
     */
    LiveWorld(ClientLevel level, Loadout tools, List<Threat> threats, LongSet keep, LongSet avoid, LongSet plan) {
        this.level = level;
        this.tools = tools;
        this.threats = threats;
        this.keep = keep;
        this.avoid = avoid;
        this.plan = plan;
        minY = level.getMinY();
        maxY = level.getMaxY();
        WorldBorder b = level.getWorldBorder();
        west = b.getMinX();
        east = b.getMaxX();
        north = b.getMinZ();
        south = b.getMaxZ();
        mining.defaultReturnValue(-1);
    }

    BlockState state(int x, int y, int z) {
        if (y < minY || y > maxY) return Blocks.VOID_AIR.defaultBlockState();
        LevelChunk c = chunk(x >> 4, z >> 4);
        if (c == null) return null;
        LevelChunkSection s = c.getSection(c.getSectionIndex(y));
        return s.hasOnlyAir() ? Blocks.AIR.defaultBlockState() : s.getBlockState(x & 15, y & 15, z & 15);
    }

    @Override
    public int flags(int x, int y, int z) {
        if (y < minY) return Cell.UNKNOWN;
        if (y > maxY) return Cell.AIR;
        if (x < west || x + 1 > east || z < north || z + 1 > south) return Cell.UNKNOWN;
        BlockState s = state(x, y, z);
        if (s == null) return Cell.UNKNOWN;
        int f = BlockInfo.flags(s);
        return !keep.isEmpty() && keep.contains(Pos.pack(x, y, z)) ? f | Cell.KEEP : f;
    }

    private LevelChunk chunk(int cx, int cz) {
        long key = ChunkPos.pack(cx, cz);
        if (key == lastKey) return last;
        LevelChunk c = chunks.get(key);
        if (c == null) {
            c = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
            if (c == null) return null;
            chunks.put(key, c);
        }
        lastKey = key;
        return last = c;
    }

    @Override
    public double breakTicks(int x, int y, int z) {
        BlockState s = state(x, y, z);
        if (s == null) return Double.POSITIVE_INFINITY;
        int id = Block.getId(s);
        double t = mining.get(id);
        if (t < 0) mining.put(id, t = tools.ticks(s));
        return t;
    }

    @Override
    public double danger(int x, int y, int z) {
        double cost = avoid.contains(Pos.pack(x, y, z)) ? 400 : 0;
        for (Threat t : threats) {
            double dx = x + 0.5 - t.x, dy = (y - t.y) * 1.5, dz = z + 0.5 - t.z, d = dx * dx + dy * dy + dz * dz;
            if (d < t.radius * t.radius) cost += t.weight * (1 - Math.sqrt(d) / t.radius);
        }
        return cost;
    }

    @Override
    public double placeCost(int x, int y, int z) { return !plan.isEmpty() && plan.contains(Pos.pack(x, y, z)) ? 80 : 0; }

    @Override
    public int minY() { return minY; }

    @Override
    public int maxY() { return maxY; }
}
