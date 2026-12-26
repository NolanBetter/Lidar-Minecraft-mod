package io.github.nolanbetter.burrow.ui;

import io.github.nolanbetter.burrow.bot.Blueprint;
import io.github.nolanbetter.burrow.bot.BuildJob;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** A build that follows the crosshair until it is confirmed. */
public final class Preview {
    private final Blueprint print;
    private final int lift;
    private BlockPos origin;
    private Direction facing;
    private Map<Long, BlockState> cells = Map.of();

    Preview(Blueprint print, int lift) {
        this.print = print;
        this.lift = lift;
    }

    public String name() { return print.name(); }

    Map<Long, BlockState> cells() { return cells; }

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
        cells = print.at(origin, facing);
    }

    public BuildJob confirm() { return new BuildJob(print, origin, facing); }
}
