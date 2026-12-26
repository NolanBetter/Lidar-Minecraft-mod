package io.github.nolanbetter.burrow.bot;

import io.github.nolanbetter.burrow.core.Cell;
import io.github.nolanbetter.burrow.core.Goal;
import io.github.nolanbetter.burrow.core.Moves;
import io.github.nolanbetter.burrow.core.Pos;
import io.github.nolanbetter.burrow.core.Sight;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Builds a {@link Blueprint} layer by layer, walking and climbing to wherever the next blocks go. */
public final class BuildJob implements Job {
    private static final double REACH = 4;

    private record Task(long pos, BlockState want, boolean remove) {}

    /** How to click so that a stair or log ends up facing the right way. */
    private record Click(BlockHitResult hit, float yaw, float pitch, boolean careful) {}

    private final Blueprint print;
    private final Map<Long, BlockState> cells;
    private final LongOpenHashSet plan = new LongOpenHashSet();
    private final Long2LongOpenHashMap banned = new Long2LongOpenHashMap();
    /** Some support blocks couldn't be reached just now and will be tried again. */
    private boolean postponed;
    private final Map<Item, Integer> missing = new HashMap<>();
    /** How often no way was found to give a block its exact direction. */
    private final Long2IntOpenHashMap misses = new Long2IntOpenHashMap();
    /** Blocks where any direction will do, because the exact one didn't work out. */
    private final LongOpenHashSet loose = new LongOpenHashSet();
    private long cleanUntil = -1;
    private List<Task> tasks = List.of();
    private Task current;
    private Click click;
    private String status = "Checking the site";
    private int done, age = 100, stuckTicks, idle, arrivedInVain;

    public BuildJob(Blueprint print, BlockPos origin, Direction facing) {
        this.print = print;
        this.cells = print.at(origin, facing);
        cells.forEach((p, s) -> {
            if (!s.isAir()) plan.add(p.longValue());
        });
    }

    public Map<Long, BlockState> cells() { return cells; }

    @Override public String title() { return "Building " + print.name(); }

    @Override public String status() { return status; }

    @Override public float progress() { return cells.isEmpty() ? 1 : (float) done / cells.size(); }

    @Override
    public void resume() {
        current = null;
        age = 100;
    }

    @Override
    public void tick(Bot bot) {
        if (++age >= 20 && current == null) survey(bot);
        if (done == cells.size() && cleanUntil < 0) {
            cleanUntil = bot.level().getGameTime() + 1800;
            current = null;
            survey(bot);
        }
        if (cleanUntil >= 0 && current == null && (tasks.isEmpty() && !postponed || bot.level().getGameTime() > cleanUntil)) {
            bot.finish("Finished " + print.name());
            return;
        }
        if (current != null) {
            work(bot);
            return;
        }
        current = nextInReach(bot);
        if (current != null) {
            bot.nav.stop();
            stuckTicks = arrivedInVain = 0;
            click = null;
            return;
        }
        travel(bot);
    }

    /** Compares the site with the plan and lists what can be done in the lowest unfinished layer. */
    private void survey(Bot bot) {
        age = 0;
        done = 0;
        bot.plan(plan);
        missing.clear();
        LiveWorld w = bot.live();
        long now = bot.level().getGameTime();
        LongOpenHashSet finished = new LongOpenHashSet();
        TreeMap<Integer, List<Task>> layers = new TreeMap<>();
        boolean creative = bot.player().getAbilities().instabuild;
        Map<Item, Integer> have = new HashMap<>();
        for (var e : cells.entrySet()) {
            long p = e.getKey();
            BlockState want = e.getValue(), is = w.state(Pos.x(p), Pos.y(p), Pos.z(p));
            if (is == null) continue;
            if (fine(p, want, is)) {
                done++;
                if (!want.isAir()) finished.add(p);
                continue;
            }
            boolean blocked = !is.canBeReplaced();
            Task t;
            if (blocked) {
                int f = BlockInfo.flags(is);
                if (!bot.settings.clearSite.on() && !want.isAir() || !Cell.has(f, Cell.BREAK)) {
                    done++; // can't or mustn't touch it, so don't wait for it
                    continue;
                }
                t = new Task(p, want, true);
            } else {
                if (secondHalf(want)) continue; // comes with the other half
                Item item = want.getBlock().asItem();
                if (item == Items.AIR) {
                    done++; // fluids, portals and the like
                    continue;
                }
                int left = creative ? 1 : have.computeIfAbsent(item, i -> bot.body.hands.count(s -> s.is(i)));
                if (left <= 0) {
                    missing.merge(item, 1, Integer::sum);
                    continue;
                }
                if (!creative) have.put(item, left - 1);
                t = new Task(p, want, false);
            }
            if (banned.get(p) <= now) layers.computeIfAbsent(want.isAir() ? -Pos.y(p) - 100_000 : Pos.y(p), y -> new ArrayList<>()).add(t);
        }
        bot.keep(finished);
        if (done == cells.size()) {
            tasks = cleanUntil < 0 ? List.of() : scaffolding(bot, w, now);
            return;
        }
        // Lowest layer first. If nothing there has a neighbour to attach to yet, include the next ones.
        List<Task> found = new ArrayList<>();
        for (List<Task> layer : layers.values()) {
            found.addAll(layer);
            if (found.stream().anyMatch(t -> t.remove || anchored(w, t.pos))) break;
        }
        tasks = found;
    }

    /** The highest support blocks that are still standing outside the build. */
    private List<Task> scaffolding(Bot bot, LiveWorld w, long now) {
        List<Task> out = new ArrayList<>();
        int top = Integer.MIN_VALUE;
        postponed = false;
        for (long p : bot.scaffold) {
            BlockState is = w.state(Pos.x(p), Pos.y(p), Pos.z(p));
            if (cells.containsKey(p) || is == null || !Loadout.BRIDGE.contains(is.getBlock().asItem())) continue;
            if (banned.get(p) > now) {
                postponed = true;
                continue;
            }
            if (Pos.y(p) < top) continue;
            if (Pos.y(p) > top) out.clear();
            top = Pos.y(p);
            out.add(new Task(p, Blocks.AIR.defaultBlockState(), true));
        }
        return out;
    }

    private boolean fine(long p, BlockState want, BlockState is) { return Blueprint.satisfied(want, is, print.exact() && !loose.contains(p)); }

    /** The top of a door or tall plant and the head of a bed appear by themselves. */
    private static boolean secondHalf(BlockState s) {
        return s.getOptionalValue(BlockStateProperties.DOUBLE_BLOCK_HALF).orElse(null) == DoubleBlockHalf.UPPER
                || s.getOptionalValue(BlockStateProperties.BED_PART).orElse(null) == BedPart.HEAD;
    }

    private static boolean anchored(LiveWorld w, long p) {
        for (Direction d : Direction.values())
            if (!Cell.has(w.flags(Pos.x(p) + d.getStepX(), Pos.y(p) + d.getStepY(), Pos.z(p) + d.getStepZ()), Cell.REPLACEABLE | Cell.UNKNOWN)) return true;
        return false;
    }

    private Task nextInReach(Bot bot) {
        LiveWorld w = bot.live();
        long feet = bot.feet(), now = bot.level().getGameTime();
        if (!bot.nav.walker.steady()) return null;
        AABB me = bot.player().getBoundingBox();
        return tasks.stream()
                .filter(t -> Pos.distSq(t.pos, Pos.offset(feet, 0, 1, 0)) <= 25 && banned.get(t.pos) <= now)
                .filter(t -> !fine(t.pos, t.want, w.state(Pos.x(t.pos), Pos.y(t.pos), Pos.z(t.pos))))
                .filter(t -> new Vec3(Pos.x(feet) + 0.5, Pos.y(feet) + 1.62, Pos.z(feet) + 0.5).distanceTo(Vec3.atCenterOf(Walker.block(t.pos))) <= REACH + 0.2)
                .filter(t -> t.remove ? Pos.y(t.pos) >= Pos.y(feet) || Pos.x(t.pos) != Pos.x(feet) || Pos.z(t.pos) != Pos.z(feet)
                        : anchored(w, t.pos) && !me.intersects(new AABB(Walker.block(t.pos))))
                .filter(t -> Sight.clear(w, Pos.x(feet), Pos.y(feet), Pos.z(feet), Pos.x(t.pos), Pos.y(t.pos), Pos.z(t.pos)))
                .min(Comparator.comparingDouble(t -> Pos.distSq(t.pos, feet))).orElse(null);
    }

    private void work(Bot bot) {
        BlockPos pos = Walker.block(current.pos);
        BlockState is = bot.level().getBlockState(pos);
        boolean fine = fine(current.pos, current.want, is);
        if (fine || current.remove == is.canBeReplaced()) {
            if (fine && cells.containsKey(current.pos)) done++;
            current = null;
            age = Math.max(age, 12);
            return;
        }
        if (++stuckTicks > 100) {
            banned.put(current.pos, bot.level().getGameTime() + 300);
            current = null;
            return;
        }
        if (current.remove) {
            status = cleanUntil < 0 ? "Clearing the site" : "Taking down scaffolding";
            if (!Moves.safeToOpen(bot.live(), bot.settings.nearWater.on(), pos.getX(), pos.getY(), pos.getZ())
                    || bot.body.mine(pos, bot.loadout(), false) == Body.Result.FAILED) stuckTicks = 1000;
            return;
        }
        status = "Placing " + current.want.getBlock().getName().getString();
        int slot = slotFor(bot, current.want.getBlock().asItem());
        if (slot < 0) {
            current = null;
            age = 100;
            return;
        }
        if (!print.exact() || !Blueprint.oriented(current.want)) {
            if (bot.body.place(pos, slot) == Body.Result.FAILED) stuckTicks = 1000;
            return;
        }
        bot.body.hands.select(slot);
        if (click == null) click = aim(bot, pos, current.want, bot.body.hands.stack(bot.player().getInventory().getSelectedSlot()));
        if (click == null) {
            // Neighbours that come later may help. After a few tries, close enough beats a hole.
            if (!loose.contains(current.pos)) {
                if (misses.addTo(current.pos, 1) < 3) {
                    banned.put(current.pos, bot.level().getGameTime() + 100);
                    current = null;
                    return;
                }
                loose.add(current.pos);
            }
            if (bot.body.place(pos, slot) != Body.Result.WORKING) stuckTicks = 1000;
            return;
        }
        bot.body.use(click.hit, slot, pos, click.careful, bot.player().getEyePosition().add(Vec3.directionFromRotation(click.pitch, click.yaw).scale(4)));
    }

    /** Where on a face to click. The height matters for slabs and stairs, the corner for door hinges. */
    private static final Vec3[] ON_SIDE = {Vec3.ZERO, new Vec3(0, 0.3, 0), new Vec3(0, -0.3, 0)},
            ON_TOP = {Vec3.ZERO, new Vec3(0.3, 0, 0.3), new Vec3(-0.3, 0, -0.3), new Vec3(0.3, 0, -0.3), new Vec3(-0.3, 0, 0.3)};

    /** Asks the block itself which face, height and view direction would give the wanted state. */
    private Click aim(Bot bot, BlockPos pos, BlockState want, ItemStack stack) {
        LocalPlayer p = bot.player();
        float yaw = p.getYRot(), pitch = p.getXRot();
        try {
            for (Direction d : Direction.values()) {
                BlockPos against = pos.relative(d);
                int flags = BlockInfo.flags(bot.level().getBlockState(against));
                if (Cell.has(flags, Cell.REPLACEABLE)) continue;
                boolean careful = !Cell.has(flags, Cell.ANCHOR) || Cell.has(flags, Cell.KEEP);
                Vec3 face = Vec3.atCenterOf(against).add(d.getOpposite().getUnitVec3().scale(0.5));
                for (Vec3 spot : d.getAxis() == Direction.Axis.Y ? ON_TOP : ON_SIDE)
                    for (float tryPitch : new float[]{20, 75, -75})
                        for (int i = 0; i < 4; i++) {
                            BlockHitResult hit = new BlockHitResult(face.add(spot), d.getOpposite(), against, false);
                            p.setYRot(i * 90);
                            p.setXRot(tryPitch);
                            BlockState got = want.getBlock().getStateForPlacement(new BlockPlaceContext(p, InteractionHand.MAIN_HAND, stack, hit));
                            if (got != null && Blueprint.satisfied(want, got, true)) return new Click(hit, i * 90, tryPitch, careful);
                        }
            }
            return null;
        } finally {
            p.setYRot(yaw);
            p.setXRot(pitch);
        }
    }

    private int slotFor(Bot bot, Item item) {
        int slot = bot.body.hands.find(s -> s.is(item));
        if (slot < 0 && bot.player().getAbilities().instabuild) {
            slot = 8;
            ItemStack stack = new ItemStack(item);
            bot.player().getInventory().setItem(slot, stack);
            bot.client().gameMode.handleCreativeModeItemAdd(stack, 36 + slot);
        }
        return slot;
    }

    private void travel(Bot bot) {
        if (tasks.isEmpty()) {
            if (!missing.isEmpty()) {
                var most = missing.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow();
                status = "Need " + most.getValue() + " more " + new ItemStack(most.getKey()).getHoverName().getString();
                bot.nav.stop();
            } else if (postponed) {
                status = "Taking down scaffolding";
            } else if (++idle > 400) {
                bot.finish("Finished what could be reached");
            }
            return;
        }
        idle = 0;
        status = "Moving into place";
        long feet = bot.feet(), now = bot.level().getGameTime();
        LiveWorld w = bot.live();
        List<Task> near = tasks.stream().filter(t -> banned.get(t.pos) <= now)
                .sorted(Comparator.comparingDouble(t -> Pos.distSq(t.pos, feet))).limit(32).toList();
        List<Goal> goals = new ArrayList<>();
        for (Task t : near) if (t.remove || anchored(w, t.pos)) goals.add(new Goal.Reach(Pos.x(t.pos), Pos.y(t.pos), Pos.z(t.pos), REACH, 0));
        // Nothing to attach to yet: climb up to it, which leaves a support block behind.
        if (goals.isEmpty()) for (Task t : near) goals.add(new Goal.At(Pos.x(t.pos), Pos.y(t.pos), Pos.z(t.pos)));
        if (goals.isEmpty()) {
            tasks = List.of();
            return;
        }
        if (!bot.nav.busy()) bot.nav.go(new Goal.AnyOf(goals));
        switch (bot.nav.tick()) {
            case ARRIVED -> {
                bot.nav.stop();
                if (++arrivedInVain > 3) {
                    near.stream().limit(4).forEach(t -> banned.put(t.pos, now + 200));
                    arrivedInVain = 0;
                }
                age = 100;
            }
            case FAILED -> {
                for (Task t : near) banned.put(t.pos, now + 400);
                age = 100;
            }
            default -> {}
        }
    }

}
