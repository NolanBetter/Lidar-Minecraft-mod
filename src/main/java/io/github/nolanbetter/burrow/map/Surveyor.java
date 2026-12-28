package io.github.nolanbetter.burrow.map;

import io.github.nolanbetter.burrow.core.MapRegion;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.FoliageColor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

/** Works out what a chunk looks like from above. */
final class Surveyor {
    private static final int DEEP = 14, ROCK = 0x2A1518, LAVA = 0xD8641E;

    private final int bottom;
    /** The highest block to look at below a bedrock roof like the Nether's, or null if there is open sky. */
    private final Integer roof;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    Surveyor(ClientLevel level) {
        bottom = level.getMinY();
        roof = level.dimensionType().hasCeiling() ? bottom + level.dimensionType().logicalHeight() - 1 : null;
    }

    /** @return whether anything has changed */
    boolean survey(LevelChunk chunk, MapRegion to) {
        boolean changed = false;
        for (int i = 0; i < 256; i++) {
            int x = chunk.getPos().getMinBlockX() + (i & 15), z = chunk.getPos().getMinBlockZ() + (i >> 4);
            int y = roof == null ? chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) : below(chunk, x, z);
            BlockState s = null;
            while (y >= bottom && !shows(s = chunk.getBlockState(pos.set(x, y, z)), chunk)) y--;
            if (y >= bottom) changed |= to.set(x, z, color(chunk, s, x, y, z), y);
            else if (roof != null) changed |= to.set(x, z, ROCK, roof);
        }
        return changed;
    }

    /** The first open space under the roof. */
    private int below(LevelChunk chunk, int x, int z) {
        int y = roof;
        while (y >= bottom && !chunk.getBlockState(pos.set(x, y, z)).isAir()) y--;
        return y;
    }

    private boolean shows(BlockState s, LevelChunk chunk) {
        if (!s.getFluidState().isEmpty()) return true;
        if (s.isAir() || s.canBeReplaced() && !s.is(Blocks.SNOW)) return false; // grass and ferns, but not the ground
        return s.getMapColor(chunk, pos) != MapColor.NONE;
    }

    private int color(LevelChunk chunk, BlockState s, int x, int y, int z) {
        if (s.getFluidState().is(FluidTags.WATER) && s.getCollisionShape(chunk, pos).isEmpty()) {
            int deep = 1;
            while (deep < DEEP && chunk.getBlockState(pos.set(x, y - deep, z)).getFluidState().is(FluidTags.WATER)) deep++;
            return times(biome(chunk, x, y, z).getWaterColor(), 0.92F - 0.42F * deep / DEEP);
        }
        if (s.getFluidState().is(FluidTags.LAVA)) return LAVA;
        MapColor c = s.getMapColor(chunk, pos);
        if (c == MapColor.GRASS) return times(biome(chunk, x, y, z).getGrassColor(x, z), 0.72F);
        if (c == MapColor.PLANT && s.is(BlockTags.LEAVES)) {
            int leaves = s.is(Blocks.SPRUCE_LEAVES) ? FoliageColor.FOLIAGE_EVERGREEN : s.is(Blocks.BIRCH_LEAVES) ? FoliageColor.FOLIAGE_BIRCH
                    : biome(chunk, x, y, z).getFoliageColor();
            return times(leaves, 0.56F);
        }
        return times(c.col, 0.88F);
    }

    private static Biome biome(LevelChunk chunk, int x, int y, int z) { return chunk.getNoiseBiome(x >> 2, y >> 2, z >> 2).value(); }

    private static int times(int rgb, float by) {
        return Math.round((rgb >> 16 & 255) * by) << 16 | Math.round((rgb >> 8 & 255) * by) << 8 | Math.round((rgb & 255) * by);
    }
}
