package io.github.nolanbetter.burrow.bot;

import io.github.nolanbetter.burrow.core.Cell;
import io.github.nolanbetter.burrow.core.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/** Moves the player: walking, looking, mining, placing. Requests last one tick and are applied by {@link #finish}. */
public final class Body {
    enum Result { WORKING, DONE, FAILED }

    /** Replaces the keyboard while the bot is in control, so real key presses stay readable. */
    private static final class BotInput extends ClientInput {
        Vec2 move = Vec2.ZERO;
        boolean jump, sneak, sprint;

        @Override
        public void tick() {
            keyPresses = new Input(move.y > 0.3, move.y < -0.3, move.x > 0.3, move.x < -0.3, jump, sneak, sprint);
            moveVector = move;
        }
    }

    private static final double REACH = 4.4;

    private final Minecraft mc;
    private final Settings settings;
    final Hands hands;
    private final BotInput input = new BotInput();

    private double moveX, moveZ;
    private boolean moving, jump, sneak, sprint;
    private Vec3 look;
    private boolean mining, using;
    private int placeCooldown, blockedTicks;
    BlockPos digging;

    Body(Minecraft mc, Settings settings) {
        this.mc = mc;
        this.settings = settings;
        this.hands = new Hands(mc);
    }

    private LocalPlayer me() { return mc.player; }

    // ---- control ----

    void begin() {
        if (me().input != input) me().input = input;
        moving = jump = sneak = sprint = mining = using = false;
        look = null;
        digging = null;
        if (placeCooldown > 0) placeCooldown--;
    }

    /** Applies everything asked for this tick. */
    void finish() {
        LocalPlayer p = me();
        if (look != null) turn(look);
        if (!mining && mc.gameMode.isDestroying()) mc.gameMode.stopDestroyBlock();
        if (!using && p.isUsingItem()) release();
        input.jump = jump;
        input.sneak = sneak;
        input.move = Vec2.ZERO;
        input.sprint = false;
        if (moving) {
            double dx = moveX - p.getX(), dz = moveZ - p.getZ(), len = Math.sqrt(dx * dx + dz * dz);
            if (len > 0.04) {
                double yaw = Math.toRadians(p.getYRot()), sin = Math.sin(yaw), cos = Math.cos(yaw);
                double scale = Math.min(1, len / (p.onGround() ? 0.25 : 0.12)) / len;
                double forward = (-dx * sin + dz * cos) * scale, left = (dx * cos + dz * sin) * scale;
                input.move = new Vec2((float) left, (float) forward);
                input.sprint = sprint && forward > 0.75;
            }
        }
        if (p.isSprinting() && !input.sprint) p.setSprinting(false);
    }

    void surrender() {
        if (me() == null) return;
        if (mc.gameMode != null && mc.gameMode.isDestroying()) mc.gameMode.stopDestroyBlock();
        using = false;
        if (me().isUsingItem()) release();
        if (me().input == input) me().input = new KeyboardInput(mc.options);
    }

    public boolean mining() { return mining; }

    public boolean using() { return using; }

    void walkTo(double x, double z, boolean sprint) {
        moving = true;
        moveX = x;
        moveZ = z;
        this.sprint = sprint;
    }

    void jump() { jump = true; }

    void sneak() { sneak = true; }

    void lookAt(Vec3 target) { look = target; }

    // ---- looking ----

    private void turn(Vec3 target) {
        LocalPlayer p = me();
        float[] want = angles(target);
        float max = (float) settings.turnSpeed.num();
        p.setYRot(p.getYRot() + ease(Mth.wrapDegrees(want[0] - p.getYRot()), max));
        p.setXRot(Mth.clamp(p.getXRot() + ease(want[1] - p.getXRot(), max), -90, 90));
    }

    /** Fast when far off, gentle near the end, so the camera never snaps. */
    private static float ease(float diff, float max) {
        float step = Math.abs(diff) < 1.5F ? diff : diff * 0.55F;
        return Mth.clamp(step, -max, max);
    }

    private float[] angles(Vec3 target) {
        Vec3 d = target.subtract(me().getEyePosition());
        double flat = Math.sqrt(d.x * d.x + d.z * d.z);
        float yaw = flat < 1e-3 ? me().getYRot() : (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        return new float[]{yaw, (float) -Math.toDegrees(Math.atan2(d.y, flat))};
    }

    boolean facing(Vec3 target, double tolerance) {
        float[] want = angles(target);
        return Math.abs(Mth.wrapDegrees(want[0] - me().getYRot())) * Math.cos(Math.toRadians(want[1])) < tolerance
                && Math.abs(want[1] - me().getXRot()) < tolerance;
    }

    private BlockHitResult ray(Vec3 to) {
        Vec3 eye = me().getEyePosition(), dir = to.subtract(eye).normalize();
        return mc.level.clip(new ClipContext(eye, eye.add(dir.scale(REACH + 0.6)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, me()));
    }

    /** A point on the block that can be seen from here, or null. */
    private BlockHitResult visible(BlockPos pos) {
        Vec3 c = Vec3.atCenterOf(pos);
        BlockHitResult hit = ray(c);
        if (hits(hit, pos)) return hit;
        for (Direction d : Direction.values()) {
            hit = ray(c.add(d.getStepX() * 0.45, d.getStepY() * 0.45, d.getStepZ() * 0.45));
            if (hits(hit, pos)) return hit;
        }
        return null;
    }

    private static boolean hits(BlockHitResult hit, BlockPos pos) {
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos);
    }

    boolean inReach(BlockPos pos) {
        return me().getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= (REACH + 0.4) * (REACH + 0.4);
    }

    // ---- mining ----

    /** Mines a block. If something else is in front of it, mines that first. */
    Result mine(BlockPos pos, Loadout tools, boolean valuable) {
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir() || state.liquid()) return Result.DONE;
        if (!inReach(pos)) return Result.FAILED;
        BlockHitResult hit = visible(pos);
        if (hit == null) {
            BlockHitResult front = ray(Vec3.atCenterOf(pos));
            BlockState f = mc.level.getBlockState(front.getBlockPos());
            int flags = BlockInfo.flags(f);
            boolean open = front.getType() == HitResult.Type.BLOCK && Cell.has(flags, Cell.BREAK) && !Cell.has(flags, Cell.KEEP);
            if (++blockedTicks > 60 || !open) return Result.FAILED;
            hit = front;
            state = f;
            valuable = false;
        } else {
            blockedTicks = 0;
        }
        int slot = tools.bestSlot(state, valuable);
        if (slot >= 0) hands.select(slot);
        lookAt(hit.getLocation());
        digging = hit.getBlockPos();
        if (me().isUsingItem()) return Result.WORKING;
        if (hits(ray(me().getEyePosition().add(me().getViewVector(1))), hit.getBlockPos()) || facing(hit.getLocation(), 6)) {
            mining = true;
            if (mc.gameMode.continueDestroyBlock(hit.getBlockPos(), hit.getDirection())) swing();
        }
        return mc.level.getBlockState(pos).isAir() ? Result.DONE : Result.WORKING;
    }

    void swing() {
        me().swing(InteractionHand.MAIN_HAND, me().getMainHandItem().getAttackAnimation(), false);
        me().connection.send(ServerboundPunchPacket.INSTANCE);
    }

    // ---- placing and using ----

    /** Places the item in {@code slot} at {@code pos} against a neighbour, preferably a solid one. */
    Result place(BlockPos pos, int slot) {
        if (slot < 0) return Result.FAILED;
        for (boolean solid : new boolean[]{true, false})
            for (Direction d : new Direction[]{Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP}) {
                BlockPos against = pos.relative(d);
                int f = BlockInfo.flags(mc.level.getBlockState(against));
                if (solid ? !Cell.has(f, Cell.ANCHOR) || Cell.has(f, Cell.OPENABLE) : Cell.has(f, Cell.REPLACEABLE)) continue;
                return use(new BlockHitResult(Vec3.atCenterOf(against).add(d.getOpposite().getUnitVec3().scale(0.5)), d.getOpposite(), against, false),
                        slot, pos, !solid || Cell.has(f, Cell.KEEP));
            }
        return Result.FAILED;
    }

    /** Right-clicks a block face with an item. {@code fills} is the space that has to be free of entities. */
    Result use(BlockHitResult hit, int slot, BlockPos fills, boolean careful) { return use(hit, slot, fills, careful, hit.getLocation()); }

    /** @param facing where to look while clicking, which decides the direction of stairs, logs and so on */
    Result use(BlockHitResult hit, int slot, BlockPos fills, boolean careful, Vec3 facing) {
        if (!inReach(hit.getBlockPos())) return Result.FAILED;
        if (careful) sneak = true;
        hands.select(slot);
        lookAt(facing);
        if (fills != null && occupied(fills)) return Result.WORKING;
        if (placeCooldown > 0 || !facing(facing, facing == hit.getLocation() ? 20 : 8) || me().isUsingItem() || careful && !me().isShiftKeyDown()) return Result.WORKING;
        placeCooldown = settings.placeDelay.whole();
        if (!mc.gameMode.useItemOn(me(), InteractionHand.MAIN_HAND, hit).consumesAction()) return Result.WORKING;
        swing();
        return Result.DONE;
    }

    private boolean occupied(BlockPos pos) {
        AABB box = new AABB(pos).deflate(0.001);
        for (Entity e : mc.level.getEntities((Entity) null, box, e -> e.blocksBuilding && e.isAlive())) if (e.getBoundingBox().intersects(box)) return true;
        return false;
    }

    /** Keeps using the held item: eating or blocking. Call every tick for as long as it should go on. */
    void keepUsing(InteractionHand hand) {
        LocalPlayer p = me();
        // The other hand may still be busy, and a server can lose track of a bite. Let go and start over.
        if (p.isUsingItem() && (p.getUsedItemHand() != hand || hand == InteractionHand.MAIN_HAND && p.getTicksUsingItem() > 100)) release();
        using = true;
        if (!p.isUsingItem()) mc.gameMode.useItem(p, hand);
    }

    private void release() {
        boolean was = using;
        using = false;
        mc.gameMode.releaseUsingItem(me());
        using = was;
    }

    void attack(Entity target) {
        mc.gameMode.attack(me(), target);
        swing();
    }
}
