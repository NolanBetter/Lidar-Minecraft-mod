package io.github.nolanbetter.burrow.ui;

import io.github.nolanbetter.burrow.bot.Blueprint;
import io.github.nolanbetter.burrow.bot.BuildJob;
import io.github.nolanbetter.burrow.core.Boxes;
import io.github.nolanbetter.burrow.core.Pos;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** A build that follows the crosshair until it is confirmed. */
public final class Preview {
    private final Blueprint print;
    private final int lift;
    private BlockPos origin;
    private Direction facing;
    /** Every block for a small build, or just the shape of a big one. */
    private Map<Long, BlockState> cells = Map.of();
    private final List<Boxes.Box> shape;
    private List<AABB> boxes = List.of();

    public Preview(Blueprint print, int lift) {
        this.print = print;
        this.lift = lift;
        shape = print.cells().size() > WorldOverlay.MAX_GHOSTS ? Boxes.of(print.cells().keySet()) : null;
    }

    public String name() { return print.name(); }

    Map<Long, BlockState> cells() { return cells; }

    List<AABB> boxes() { return boxes; }

    public void tick(Minecraft mc) {
        HitResult hit = mc.player.pick(48, 1, false);
        Direction f = mc.player.getDirection();
        BlockPos at = hit.getType() == HitResult.Type.BLOCK
                ? ((BlockHitResult) hit).getBlockPos().relative(((BlockHitResult) hit).getDirection())
                : mc.player.blockPosition().relative(f, 4);
        at = at.above(lift);
        if (at.equals(origin) && f == facing) return;
        origin = at;
        facing = f;
        if (shape == null) {
            cells = print.at(origin, facing);
            return;
        }
        boxes = shape.stream().map(b -> {
            long a = print.at(b.min(), origin, facing), c = print.at(b.max(), origin, facing);
            return AABB.encapsulatingFullBlocks(new BlockPos(Pos.x(a), Pos.y(a), Pos.z(a)), new BlockPos(Pos.x(c), Pos.y(c), Pos.z(c)));
        }).toList();
    }

    public BuildJob confirm() { return new BuildJob(print, origin, facing); }
}
