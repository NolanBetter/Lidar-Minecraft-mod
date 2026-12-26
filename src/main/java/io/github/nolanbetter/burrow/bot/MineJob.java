package io.github.nolanbetter.burrow.bot;

import io.github.nolanbetter.burrow.bot.OreScanner.Found;
import io.github.nolanbetter.burrow.core.BranchMine;
import io.github.nolanbetter.burrow.core.Cell;
import io.github.nolanbetter.burrow.core.Goal;
import io.github.nolanbetter.burrow.core.Moves;
import io.github.nolanbetter.burrow.core.Ore;
import io.github.nolanbetter.burrow.core.Pos;
import io.github.nolanbetter.burrow.core.Settings.WhenFull;
import io.github.nolanbetter.burrow.core.Sight;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Finds the ore that is quickest to get to, mines the whole vein, picks everything up, repeats. */
public final class MineJob implements Job {
    private enum Phase { LOOK, GO, DIG, COLLECT, TUNNEL }

    private static final double REACH = 4.2;

    private final Map<String, Integer> mined = new LinkedHashMap<>();
    private final Long2LongOpenHashMap banned = new Long2LongOpenHashMap();
    private Phase phase = Phase.LOOK;
    private String status = "Looking for ore";
    private List<Found> targets = List.of();
    private Found current;
    private BranchMine tunnel;
    private int ticks, collectTicks, tunnelFails, throwTicks;
    private int firstPass = -1;
    private boolean warned;

    @Override public String title() { return "Mining"; }

    @Override public String status() { return status; }

    @Override public Map<String, Integer> counts() { return mined; }

    @Override
    public void resume() {
        phase = Phase.LOOK;
        current = null;
        firstPass = -1;
    }

    @Override
    public void tick(Bot bot) {
        ticks++;
        if (!warned) {
            warned = true;
            if (!bot.loadout().hasPickaxe) bot.say("No pickaxe, so this will be slow");
        }
        if (full(bot)) return;
        switch (phase) {
            case LOOK -> look(bot);
            case GO -> go(bot);
            case DIG -> dig(bot);
            case COLLECT -> collect(bot);
            case TUNNEL -> tunnel(bot);
        }
    }

    // ---- choosing ----

    private void look(Bot bot) {
        if (firstPass < 0) firstPass = bot.scanner.passes();
        targets = candidates(bot);
        if (!targets.isEmpty()) {
            tunnel = null;
            List<Goal.Reach> goals = targets.stream()
                    .map(f -> new Goal.Reach(Pos.x(f.pos()), Pos.y(f.pos()), Pos.z(f.pos()), REACH, f.kind().bias())).toList();
            bot.nav.go(new Goal.AnyOf(goals));
            phase = Phase.GO;
            status = "Choosing the best ore";
        } else if (bot.scanner.passes() < firstPass + 2) {
            status = "Scanning for ore"; // the pass that was already running may have missed something
        } else if (bot.settings.tunnel.on()) {
            phase = Phase.TUNNEL;
        } else {
            bot.finish("No more ore in range");
        }
    }

    private List<Found> candidates(Bot bot) {
        long now = bot.level().getGameTime(), feet = bot.feet();
        double max = bot.settings.searchRadius.num();
        LiveWorld w = bot.live();
        List<Found> out = new ArrayList<>();
        for (List<Found> chunk : bot.scanner.found())
            for (Found f : chunk)
                if (Pos.distSq(f.pos(), feet) <= max * max && banned.get(f.pos()) <= now && bot.scanner.known(f.pos())) out.add(f);
        out.sort(Comparator.comparingDouble(f -> Math.sqrt(Pos.distSq(f.pos(), feet)) * 6 + f.kind().bias()));
        List<Found> good = new ArrayList<>();
        for (Found f : out) {
            if (!minable(bot, w, f.pos())) continue;
            good.add(f);
            if (good.size() == 40) break;
        }
        return good;
    }

    private boolean minable(Bot bot, LiveWorld w, long p) {
        BlockState s = w.state(Pos.x(p), Pos.y(p), Pos.z(p));
        return s != null && bot.scanner.wants(s) && bot.loadout().canHarvest(s)
                && Moves.safeToOpen(w, bot.settings.nearWater.on(), Pos.x(p), Pos.y(p), Pos.z(p));
    }

    // ---- getting there ----

    private void go(Bot bot) {
        if (ticks % 4 == 0 && bot.nav.walker.steady() && (current = inReach(bot)) != null) {
            bot.nav.stop();
            phase = Phase.DIG;
            return;
        }
        switch (bot.nav.tick()) {
            case ARRIVED -> phase = Phase.DIG;
            case FAILED, IDLE -> {
                // Nothing on the list can be reached safely. Leave these alone for a while.
                for (Found f : targets) ban(bot, f.pos(), 1200);
                phase = Phase.LOOK;
            }
            case PLANNING -> status = "Finding a route";
            case MOVING -> {
                Found f = goalOre(bot);
                status = f == null ? "On the way" : "Heading to " + f.kind().label();
                if (ticks % 20 == 0 && f != null && !minable(bot, bot.live(), f.pos())) {
                    bot.nav.stop();
                    phase = Phase.LOOK;
                }
            }
        }
    }

    private Found goalOre(Bot bot) {
        if (bot.path() == null) return null;
        long end = bot.path().end();
        return targets.stream().min(Comparator.comparingDouble(f -> Pos.distSq(f.pos(), end))).orElse(null);
    }

    // ---- digging ----

    private void dig(Bot bot) {
        LiveWorld w = bot.live();
        if (current != null && !minable(bot, w, current.pos())) {
            if (w.state(Pos.x(current.pos()), Pos.y(current.pos()), Pos.z(current.pos())).isAir()) mined.merge(current.kind().label(), 1, Integer::sum);
            else ban(bot, current.pos(), 1200);
            current = null;
        }
        if (current == null) current = inReach(bot);
        if (current == null) {
            phase = Phase.COLLECT;
            collectTicks = 0;
            return;
        }
        status = "Mining " + current.kind().label();
        BlockPos pos = Walker.block(current.pos());
        if (bot.body.mine(pos, bot.loadout(), true) == Body.Result.FAILED) {
            ban(bot, current.pos(), 200);
            current = null;
        }
    }

    private Found inReach(Bot bot) {
        long feet = bot.feet(), now = bot.level().getGameTime();
        LiveWorld w = bot.live();
        int x = Pos.x(feet), y = Pos.y(feet), z = Pos.z(feet);
        Found best = null;
        double near = Double.MAX_VALUE;
        for (List<Found> chunk : bot.scanner.found())
            for (Found f : chunk) {
                double d = Pos.distSq(f.pos(), Pos.offset(feet, 0, 1, 0));
                if (d > 25 || d >= near || banned.get(f.pos()) > now) continue;
                if (new Goal.Reach(Pos.x(f.pos()), Pos.y(f.pos()), Pos.z(f.pos()), REACH, 0).finish(w, x, y, z) < 0) continue;
                if (!minable(bot, w, f.pos())) continue;
                near = d;
                best = f;
            }
        return best;
    }

    private void ban(Bot bot, long pos, int ticks) { banned.put(pos, bot.level().getGameTime() + ticks); }

    // ---- picking up ----

    private final java.util.Set<Integer> skippedItems = new java.util.HashSet<>();

    private void collect(Bot bot) {
        ItemEntity item = bot.settings.collect.on() && ++collectTicks < 200 ? nearestDrop(bot) : null;
        // New drops take a moment to appear.
        if (item == null) {
            if (collectTicks > 6) phase = Phase.LOOK;
            return;
        }
        status = "Picking up " + item.getItem().getHoverName().getString();
        BlockPos at = item.blockPosition();
        bot.nav.go(new Goal.Near(at.getX(), at.getY(), at.getZ(), 1));
        switch (bot.nav.tick()) {
            case FAILED -> skippedItems.add(item.getId());
            case ARRIVED -> {
                bot.body.walkTo(item.getX(), item.getZ(), false);
                if (collectTicks % 40 == 39) skippedItems.add(item.getId());
            }
            default -> {}
        }
    }

    private ItemEntity nearestDrop(Bot bot) {
        ItemEntity best = null;
        double near = 64;
        for (ItemEntity e : bot.level().getEntitiesOfClass(ItemEntity.class, bot.player().getBoundingBox().inflate(8))) {
            if (skippedItems.contains(e.getId()) || Loadout.JUNK.contains(e.getItem().getItem())) continue;
            double d = e.distanceToSqr(bot.player());
            int f = BlockInfo.flags(bot.level().getBlockState(e.blockPosition()));
            if (d < near && !Cell.has(f, Cell.LAVA | Cell.HURT)) {
                near = d;
                best = e;
            }
        }
        return best;
    }

    // ---- nothing in sight ----

    private void tunnel(Bot bot) {
        if (ticks % 20 == 0 && !candidates(bot).isEmpty()) {
            bot.nav.stop();
            phase = Phase.LOOK;
            return;
        }
        if (tunnel == null) {
            Direction d = bot.player().getDirection();
            for (int i = 0; i < tunnelFails % 4; i++) d = d.getClockWise();
            BlockPos p = bot.player().blockPosition();
            boolean surface = bot.settings.ores.stream().allMatch(o -> o == Ore.LOGS) && bot.settings.extraBlocks.isEmpty();
            int y = surface ? p.getY() : Math.max(bestHeight(bot), bot.level().getMinY() + 5);
            tunnel = new BranchMine(p.getX(), y, p.getZ(), d.getStepX(), d.getStepZ(), !bot.settings.xray.on());
        }
        Goal.Near spot = (Goal.Near) tunnel.current();
        status = "Tunnelling at height " + spot.y();
        bot.nav.go(spot);
        switch (bot.nav.tick()) {
            case ARRIVED -> tunnel.advance();
            case FAILED -> {
                tunnelFails++;
                if (tunnelFails > 12) bot.finish("Couldn't find a safe place to tunnel");
                else if (tunnelFails % 3 == 0) tunnel = null; // turn around
                else tunnel.advance();
            }
            default -> {}
        }
    }

    private static int bestHeight(Bot bot) {
        boolean nether = bot.dimension().endsWith("the_nether");
        return bot.settings.ores.stream().filter(o -> o != Ore.LOGS && o.nether() == nether).findFirst()
                .map(o -> o.bestY).orElse(bot.player().getBlockY());
    }

    // ---- full inventory ----

    private boolean full(Bot bot) {
        if (throwTicks > 0) {
            throwTicks--;
            return throwJunk(bot);
        }
        if (ticks % 20 != 0 || bot.body.hands.freeSlots() > 0) return false;
        if (bot.settings.whenFull.get() == WhenFull.DROP_JUNK && junkSlot(bot) >= 0) {
            throwTicks = 60;
            return true;
        }
        if (bot.settings.whenFull.get() == WhenFull.GO_HOME) {
            var home = bot.waypointsHere().stream().filter(p -> p.name().equalsIgnoreCase("Home")).findFirst();
            if (home.isPresent()) {
                bot.say("Inventory full, going home");
                bot.start(new TravelJob("Home", home.get().x(), home.get().y(), home.get().z()));
                return true;
            }
        }
        bot.finish("Inventory full");
        return true;
    }

    private boolean throwJunk(Bot bot) {
        int slot = junkSlot(bot);
        if (slot < 0) {
            throwTicks = 0;
            return false;
        }
        status = "Throwing out junk";
        bot.nav.stop();
        phase = Phase.LOOK;
        // Throw it back the way we came, so it isn't picked up again.
        Vec3 behind = bot.player().getEyePosition().subtract(Vec3.directionFromRotation(0, away).scale(3));
        bot.body.lookAt(behind);
        if (throwTicks == 59) away = bot.player().getYRot();
        else if (throwTicks < 45 && throwTicks % 4 == 0) bot.body.hands.drop(slot);
        return true;
    }

    private float away;

    /** A stack of junk beyond the two that are kept for building bridges. */
    private static int junkSlot(Bot bot) {
        int blocks = bot.body.hands.count(s -> Loadout.BRIDGE.contains(s.getItem()));
        return bot.body.hands.best(s -> !Loadout.JUNK.contains(s.getItem()) ? 0
                : Loadout.BRIDGE.contains(s.getItem()) ? (blocks - s.getCount() >= 96 ? 1 : 0) : 2);
    }
}
