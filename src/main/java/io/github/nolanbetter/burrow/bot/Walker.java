package io.github.nolanbetter.burrow.bot;

import io.github.nolanbetter.burrow.core.Cell;
import io.github.nolanbetter.burrow.core.Moves;
import io.github.nolanbetter.burrow.core.Path;
import io.github.nolanbetter.burrow.core.Pos;
import io.github.nolanbetter.burrow.core.Step;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Carries out a path step by step, checking the real world again before every action. */
final class Walker {
    enum State { MOVING, FINISHED, BLOCKED }

    private final Bot bot;
    private Path path;
    private int index, ticksOnStep, ticksAstray;
    private boolean settled;

    Walker(Bot bot) { this.bot = bot; }

    void follow(Path p) {
        path = p;
        index = 0;
        ticksOnStep = ticksAstray = 0;
        settled = false;
        resync();
    }

    Path path() { return path; }

    int index() { return index; }

    Step step() { return path != null && index < path.steps().size() ? path.steps().get(index) : null; }

    int remaining() { return path == null ? 0 : path.steps().size() - index; }

    /** True when stopping right now would not leave the player hanging in mid-air or half over an edge. */
    boolean steady() {
        LocalPlayer p = bot.player();
        return p.onGround() || p.isInWater() || p.onClimbable();
    }

    State tick() {
        LocalPlayer p = bot.player();
        resync();
        Step s = step();
        if (s == null) return State.FINISHED;
        long feet = bot.feet();
        ticksOnStep++;
        boolean onTrack = feet == s.from() || feet == s.to() || !steady() || s.type() == Step.Type.JUMP || s.type() == Step.Type.FALL
                || Pos.distSq(feet, s.from()) <= 2;
        ticksAstray = onTrack ? 0 : ticksAstray + 1;
        if (ticksAstray > 15) return State.BLOCKED;
        if (ticksOnStep > s.cost() * 3 + 120) {
            bot.avoid(s.to());
            return State.BLOCKED;
        }
        if (dangerAhead()) return State.BLOCKED;

        int tx = Pos.x(s.to()), ty = Pos.y(s.to()), tz = Pos.z(s.to()), fy = Pos.y(s.from());
        double cx = tx + 0.5, cz = tz + 0.5, dist = Math.hypot(cx - p.getX(), cz - p.getZ());
        lookAhead();

        // Look again now and then: a laggy server can put blocks back.
        if (ticksOnStep % 30 == 0) settled = false;

        // Clear the way first.
        if (steady() && !settled) {
            State cleared = clear(s);
            if (cleared != null) return cleared;
            if (s.place() != Pos.NONE && s.type() != Step.Type.UP && Cell.has(bot.live().flags(Pos.x(s.place()), Pos.y(s.place()), Pos.z(s.place())), Cell.REPLACEABLE)) {
                if (s.type() == Step.Type.WALK) bot.body.sneak();
                centre(s.from(), 0.3);
                return support(s.place()) == Body.Result.FAILED ? State.BLOCKED : State.MOVING;
            }
            settled = true;
        }

        boolean careful = risky(tx, ty, tz) || risky(Pos.x(s.from()), fy, Pos.z(s.from()));
        boolean sprint = bot.settings.sprint.on() && !careful && p.getFoodData().getFoodLevel() > 6;
        switch (s.type()) {
            case WALK, DIAGONAL -> {
                bot.body.walkTo(cx, cz, sprint && straightOn());
                if (careful && s.type() == Step.Type.WALK) bot.body.sneak();
                if (p.isInWater() && p.getY() < ty + 0.35) bot.body.jump();
                if (!careful) digAhead(s);
            }
            case ASCEND -> {
                bot.body.walkTo(cx, cz, sprint && dist < 1.2);
                if (p.isInWater() || p.onClimbable() || p.onGround() && ty - p.getY() > 0.6 && dist < 1.35) bot.body.jump();
            }
            case DESCEND, FALL -> bot.body.walkTo(cx, cz, false);
            case JUMP -> {
                int gap = Math.max(Math.abs(tx - Pos.x(s.from())), Math.abs(tz - Pos.z(s.from())));
                double along = (p.getX() - Pos.x(s.from()) - 0.5) * s.dx() + (p.getZ() - Pos.z(s.from()) - 0.5) * s.dz();
                bot.body.walkTo(cx, cz, gap > 2);
                if (p.onGround() && along > 0.45 && along < 1) bot.body.jump();
            }
            case UP -> up(s, p);
            case DOWN -> {
                centre(s.from(), 0.2);
                if (p.isInWater() && Cell.has(bot.live().flags(tx, ty, tz), Cell.WATER)) bot.body.sneak();
            }
        }
        return State.MOVING;
    }

    /** In a straight tunnel, starts on the next blocks while still walking up to them. */
    private void digAhead(Step s) {
        if (s.type() != Step.Type.WALK || index + 1 >= path.steps().size()) return;
        Step next = path.steps().get(index + 1);
        if (next.type() != Step.Type.WALK || next.breaks().length == 0 || next.dx() != s.dx() || next.dz() != s.dz()) return;
        LiveWorld w = bot.live();
        for (long c : cells(next)) {
            int x = Pos.x(c), y = Pos.y(c), z = Pos.z(c), f = w.flags(x, y, z);
            if (Cell.has(f, Cell.PASS)) continue;
            if (Cell.has(f, Cell.BREAK) && !Cell.has(f, Cell.KEEP | Cell.OPENABLE) && bot.body.inReach(block(c))
                    && Moves.safeToOpen(w, bot.settings.nearWater.on(), x, y, z)) bot.body.mine(block(c), bot.loadout(), bot.isWanted(block(c)));
            return;
        }
    }

    private Body.Result support(long cell) {
        Body.Result r = bot.body.place(block(cell), bot.bridgeSlot());
        if (r == Body.Result.DONE) bot.scaffold.add(cell);
        return r;
    }

    private void up(Step s, LocalPlayer p) {
        centre(s.from(), 0.15);
        if (s.place() == Pos.NONE || p.isInWater() || p.onClimbable()) {
            bot.body.jump();
            return;
        }
        BlockPos cell = block(s.place());
        Vec3 floor = Vec3.atBottomCenterOf(cell);
        bot.body.lookAt(floor);
        bot.body.hands.select(bot.bridgeSlot());
        double off = Math.hypot(floor.x - p.getX(), floor.z - p.getZ());
        if (off < 0.25 && bot.body.facing(floor, 25)) bot.body.jump();
        if (p.getY() >= cell.getY() + 1) support(s.place());
    }

    /** Mines or opens whatever is in the way. Null when there is nothing left to do. */
    private State clear(Step s) {
        LiveWorld w = bot.live();
        for (long c : cells(s)) {
            int x = Pos.x(c), y = Pos.y(c), z = Pos.z(c), f = w.flags(x, y, z);
            boolean feet = y == Pos.y(s.to());
            if (Cell.has(f, Cell.LAVA | Cell.HURT | Cell.UNKNOWN)) return State.BLOCKED;
            if (Cell.has(f, Cell.OPENABLE)) {
                if (!bot.level().getBlockState(block(c)).getValueOrElse(BlockStateProperties.OPEN, true)) {
                    centre(s.from(), 0.3);
                    open(block(c));
                    return State.MOVING;
                }
                continue;
            }
            if (Cell.has(f, Cell.PASS) || feet && Cell.has(f, Cell.LOW)) continue;
            boolean allowed = bot.settings.dig.on() && Cell.has(f, Cell.BREAK) && !Cell.has(f, Cell.KEEP);
            if (!allowed || !Moves.safeToOpen(w, bot.settings.nearWater.on(), x, y, z)) return State.BLOCKED;
            if (Pos.distSq(bot.feet(), s.from()) > 0) centre(s.from(), 0.35);
            return bot.body.mine(block(c), bot.loadout(), bot.isWanted(block(c))) == Body.Result.FAILED ? State.BLOCKED : State.MOVING;
        }
        // Wait for sand that is still coming down.
        AABB column = new AABB(Pos.x(s.to()), Pos.y(s.to()), Pos.z(s.to()), Pos.x(s.to()) + 1, Pos.y(s.to()) + 6, Pos.z(s.to()) + 1);
        if (s.breaks().length > 0 && !bot.level().getEntitiesOfClass(FallingBlockEntity.class, column).isEmpty()) {
            centre(s.from(), 0.35);
            return State.MOVING;
        }
        return null;
    }

    private void open(BlockPos door) {
        LocalPlayer p = bot.player();
        Direction face = Direction.getApproximateNearest(p.getEyePosition().subtract(Vec3.atCenterOf(door)));
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(door), face, door, false);
        bot.body.lookAt(hit.getLocation());
        if (ticksOnStep % 6 == 5 && bot.client().gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit).consumesAction()) bot.body.swing();
    }

    /** Every cell the player passes through during a step, top first so falling blocks come down before entering. */
    private static LongList cells(Step s) {
        LongList out = new LongArrayList();
        int fx = Pos.x(s.from()), fy = Pos.y(s.from()), fz = Pos.z(s.from()), tx = Pos.x(s.to()), ty = Pos.y(s.to()), tz = Pos.z(s.to());
        switch (s.type()) {
            case WALK, DIAGONAL -> column(out, tx, tz, ty + 1, ty);
            case ASCEND -> {
                out.add(Pos.pack(fx, fy + 2, fz));
                column(out, tx, tz, ty + 1, ty);
            }
            case DESCEND, FALL -> column(out, tx, tz, fy + 1, ty);
            case UP -> out.add(Pos.pack(fx, fy + 2, fz));
            case DOWN -> column(out, tx, tz, fy - 1, ty);
            case JUMP -> {
                int n = Math.max(Math.abs(tx - fx), Math.abs(tz - fz));
                for (int i = 1; i <= n; i++) column(out, fx + s.dx() * i, fz + s.dz() * i, fy + 1, fy);
            }
        }
        return out;
    }

    private static void column(LongList out, int x, int z, int top, int bottom) {
        for (int y = top; y >= bottom; y--) out.add(Pos.pack(x, y, z));
    }

    private void resync() {
        if (path == null) return;
        LocalPlayer p = bot.player();
        long feet = bot.feet();
        if (!steady()) return;
        for (int i = Math.min(path.steps().size(), index + 5) - 1; i >= index; i--) {
            Step s = path.steps().get(i);
            if (s.to() != feet) continue;
            boolean flowing = i + 1 < path.steps().size() && flat(path.steps().get(i + 1)) && flat(s);
            double off = Math.hypot(Pos.x(feet) + 0.5 - p.getX(), Pos.z(feet) + 0.5 - p.getZ());
            if (off > (flowing ? 0.6 : 0.25)) return;
            advanceTo(i + 1);
            return;
        }
    }

    private static boolean flat(Step s) {
        return (s.type() == Step.Type.WALK || s.type() == Step.Type.DIAGONAL) && s.breaks().length == 0 && s.place() == Pos.NONE;
    }

    private void advanceTo(int i) {
        Step done = path.steps().get(i - 1);
        index = i;
        ticksOnStep = 0;
        settled = false;
        torch(done);
    }

    /** Lights the cell just left behind if monsters could spawn there. */
    private void torch(Step done) {
        if (!bot.settings.torches.on() || done.type() != Step.Type.WALK || bot.player().isInWater()) return;
        BlockPos at = block(done.from());
        if (bot.level().getBrightness(LightLayer.BLOCK, at) > 1 || bot.level().getBrightness(LightLayer.SKY, at) > 0) return;
        BlockState there = bot.level().getBlockState(at);
        int floor = BlockInfo.flags(bot.level().getBlockState(at.below()));
        int slot = bot.body.hands.find(i -> i.is(Items.TORCH));
        if (slot < 0 || !there.isAir() || !Cell.has(floor, Cell.ANCHOR)) return;
        bot.body.hands.select(slot);
        BlockHitResult hit = new BlockHitResult(Vec3.atBottomCenterOf(at), Direction.UP, at.below(), false);
        if (bot.client().gameMode.useItemOn(bot.player(), InteractionHand.MAIN_HAND, hit).consumesAction()) bot.body.swing();
    }

    private boolean straightOn() {
        Step a = step();
        for (int i = 1; i <= 2; i++) {
            if (index + i >= path.steps().size()) return i > 1;
            Step b = path.steps().get(index + i);
            if (!flat(b) || b.dx() != a.dx() || b.dz() != a.dz()) return i > 1;
        }
        return true;
    }

    /** Lava, fire or a long drop right next to this spot. */
    private boolean risky(int x, int y, int z) {
        LiveWorld w = bot.live();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int nx = x + d.getStepX(), nz = z + d.getStepZ();
            int feet = w.flags(nx, y, nz);
            if (Cell.has(feet, Cell.LAVA | Cell.HURT)) return true;
            if (!Cell.has(feet, Cell.PASS)) continue;
            boolean caught = false;
            for (int i = 1; i <= bot.settings.maxFall.whole() + 1 && !caught; i++) {
                int f = w.flags(nx, y - i, nz);
                if (Cell.has(f, Cell.LAVA | Cell.HURT)) return true;
                caught = !Cell.has(f, Cell.PASS) || Cell.has(f, Cell.WATER);
            }
            if (!caught) return true;
        }
        return false;
    }

    /** Lava may have flowed onto the route since it was planned. */
    private boolean dangerAhead() {
        LiveWorld w = bot.live();
        for (int i = index; i < Math.min(index + 4, path.steps().size()); i++) {
            long c = path.steps().get(i).to();
            int x = Pos.x(c), y = Pos.y(c), z = Pos.z(c);
            if (Cell.has(w.flags(x, y, z) | w.flags(x, y + 1, z), Cell.LAVA | Cell.HURT)) return true;
        }
        return false;
    }

    private void lookAhead() {
        Step s = path.steps().get(Math.min(index + (straightOn() ? 2 : 0), path.steps().size() - 1));
        double y = Pos.y(s.to()) + 1.45;
        bot.body.lookAt(new Vec3(Pos.x(s.to()) + 0.5, y, Pos.z(s.to()) + 0.5));
    }

    private void centre(long cell, double slack) {
        double x = Pos.x(cell) + 0.5, z = Pos.z(cell) + 0.5;
        if (Math.hypot(x - bot.player().getX(), z - bot.player().getZ()) > slack) bot.body.walkTo(x, z, false);
    }

    static BlockPos block(long p) { return new BlockPos(Pos.x(p), Pos.y(p), Pos.z(p)); }
}
