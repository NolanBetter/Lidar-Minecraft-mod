package io.github.nolanbetter.burrow.bot;

import io.github.nolanbetter.burrow.core.Pos;
import io.github.nolanbetter.burrow.core.Shapes;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Something to build, with positions relative to its front middle: x right, y up, z away from the player.
 *
 * @param exact also match facing, halves and so on. Off for plain shapes, where any version of the block will do.
 */
public record Blueprint(String name, Map<Long, BlockState> cells, boolean exact, int width) {
    /** Properties the player controls when placing. Others, like fence connections, sort themselves out. */
    private static final Set<Property<?>> PLACED = Set.of(BlockStateProperties.FACING, BlockStateProperties.HORIZONTAL_FACING,
            BlockStateProperties.HALF, BlockStateProperties.SLAB_TYPE, BlockStateProperties.AXIS, BlockStateProperties.DOOR_HINGE,
            BlockStateProperties.DOUBLE_BLOCK_HALF, BlockStateProperties.ATTACH_FACE, BlockStateProperties.FACING_HOPPER,
            BlockStateProperties.HORIZONTAL_AXIS, BlockStateProperties.BED_PART);

    public static Blueprint shape(Shapes shape, int width, int height, int length, Block block) {
        BlockState state = shape == Shapes.CLEAR ? Blocks.AIR.defaultBlockState() : block.defaultBlockState();
        Map<Long, BlockState> cells = new LinkedHashMap<>();
        for (long c : shape.cells(width, height, length)) cells.put(c, state);
        return new Blueprint(shape.label, cells, false, width);
    }

    /** World positions when built at {@code origin}, seen by someone looking towards {@code facing}. */
    public Map<Long, BlockState> at(BlockPos origin, Direction facing) {
        // Schematics are stored as if looking south, where x runs to the left.
        Rotation turn = switch (facing) {
            case SOUTH -> Rotation.NONE;
            case WEST -> Rotation.CLOCKWISE_90;
            case NORTH -> Rotation.CLOCKWISE_180;
            default -> Rotation.COUNTERCLOCKWISE_90;
        };
        Map<Long, BlockState> out = new LinkedHashMap<>();
        cells.forEach((c, s) -> out.put(at(c, origin, facing), exact ? s.rotate(turn) : s));
        return out;
    }

    /** Where one block of the plan goes. */
    public long at(long cell, BlockPos origin, Direction facing) {
        Direction right = facing.getClockWise();
        int side = Pos.x(cell) - (width - 1) / 2, away = Pos.z(cell);
        if (exact) side = -side;
        return Pos.pack(origin.getX() + right.getStepX() * side + facing.getStepX() * away, origin.getY() + Pos.y(cell),
                origin.getZ() + right.getStepZ() * side + facing.getStepZ() * away);
    }

    /** Whether a block in the world is good enough for the plan. */
    public static boolean satisfied(BlockState want, BlockState have, boolean exact) {
        if (want.isAir()) return have.isAir() || have.liquid();
        if (want.getBlock() != have.getBlock()) return false;
        if (exact) for (Property<?> p : want.getProperties()) if (PLACED.contains(p) && !want.getValue(p).equals(have.getValue(p))) return false;
        return true;
    }

    static boolean oriented(BlockState s) {
        for (Property<?> p : s.getProperties()) if (PLACED.contains(p)) return true;
        return false;
    }
}
