package io.github.nolanbetter.burrow.bot;

import io.github.nolanbetter.burrow.core.Cell;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.InfestedBlock;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Translates block states into {@link Cell} flags once, then remembers them. Safe to call from any thread. */
public final class BlockInfo {
    private static final int KNOWN = 1 << 30;
    private static final Set<Block> TOUCH_HURTS = Set.of(Blocks.CACTUS, Blocks.SWEET_BERRY_BUSH, Blocks.WITHER_ROSE,
            Blocks.POWDER_SNOW, Blocks.NETHER_PORTAL, Blocks.END_PORTAL, Blocks.END_GATEWAY, Blocks.BUBBLE_COLUMN,
            Blocks.POINTED_DRIPSTONE);
    /** Parts of names that only turn up in things players put there. */
    private static final String[] BUILT = {"planks", "glass", "wool", "concrete", "bricks", "glazed", "door", "fence",
            "bookshelf", "crafting_table", "torch", "lantern", "rail", "bed", "polished_", "chiseled_", "smooth_s", "smooth_q", "cut_", "_carpet"};

    private static volatile int[] cache = new int[0];
    private static volatile boolean protectBuilds = true;

    private BlockInfo() {}

    public static int flags(BlockState state) {
        int id = Block.getId(state);
        int[] c = cache;
        if (id >= c.length) cache = c = new int[Math.max(id + 1, Block.BLOCK_STATE_REGISTRY.size())];
        int f = c[id];
        if (f == 0) c[id] = f = compute(state) | KNOWN;
        return f;
    }

    static void protectBuilds(boolean on) {
        if (protectBuilds == on) return;
        protectBuilds = on;
        cache = new int[0];
    }

    private static int compute(BlockState s) {
        if (s.isAir()) return Cell.AIR;
        Block b = s.getBlock();
        int replace = s.canBeReplaced() ? Cell.REPLACEABLE : 0;
        if (s.getFluidState().is(FluidTags.LAVA)) return Cell.LAVA | replace;
        VoxelShape shape;
        float hardness;
        try {
            shape = s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            hardness = s.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (RuntimeException positionDependent) {
            return Cell.KEEP;
        }
        int f = replace;
        if (hardness >= 0 && !s.liquid()) f |= Cell.BREAK;
        if (s.hasBlockEntity() || b instanceof InfestedBlock || b == Blocks.TNT || s.is(BlockTags.BEDS) || protectBuilds && built(b)) f |= Cell.KEEP;
        if (b instanceof Fallable) f |= Cell.FALLING;
        if (b instanceof BaseFireBlock || TOUCH_HURTS.contains(b)) return f | Cell.HURT;
        if (s.getFluidState().is(FluidTags.WATER)) {
            if (shape.isEmpty()) return f | Cell.WATER | Cell.PASS;
            f |= Cell.WATER; // waterlogged: opening it would flood
        }
        if (b instanceof DoorBlock || b instanceof FenceGateBlock) return b == Blocks.IRON_DOOR ? f : f | Cell.OPENABLE;
        if (b instanceof TrapDoorBlock || b == Blocks.COBWEB) return f;
        if (s.is(BlockTags.CLIMBABLE)) return b instanceof ScaffoldingBlock ? f | Cell.FLOOR : f | Cell.CLIMB | Cell.PASS;
        if (shape.isEmpty()) return f | Cell.PASS;
        if (b == Blocks.MAGMA_BLOCK || b instanceof CampfireBlock) f |= Cell.HURT_FLOOR;
        if (b.getSpeedFactor() < 1) f |= Cell.SLOW;
        double top = shape.max(Axis.Y);
        boolean wide = shape.min(Axis.X) <= 0.13 && shape.max(Axis.X) >= 0.87 && shape.min(Axis.Z) <= 0.13 && shape.max(Axis.Z) >= 0.87;
        if (Block.isShapeFullBlock(shape)) f |= Cell.ANCHOR;
        if (top <= 0.2) f |= Cell.PASS;
        else if (wide && top <= 0.5) f |= Cell.LOW;
        else if (wide && top > 0.8 && top <= 1) f |= Cell.FLOOR;
        return f;
    }

    private static boolean built(Block b) {
        String name = BuiltInRegistries.BLOCK.getKey(b).getPath();
        if (name.contains("bedrock")) return false;
        for (String part : BUILT) if (name.contains(part)) return true;
        return false;
    }

}
