package io.github.nolanbetter.burrow.bot;

import io.github.nolanbetter.burrow.core.Cell;
import io.github.nolanbetter.burrow.core.Goal;
import io.github.nolanbetter.burrow.core.Pos;
import io.github.nolanbetter.burrow.core.Settings;
import io.github.nolanbetter.burrow.core.Settings.Threats;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Keeps the player alive. Runs before the job every tick and takes over when something is wrong. */
public final class Guardian {
    private static final Set<Item> BAD_FOOD = Set.of(Items.ROTTEN_FLESH, Items.SPIDER_EYE, Items.POISONOUS_POTATO, Items.PUFFERFISH,
            Items.CHICKEN, Items.SUSPICIOUS_STEW, Items.CHORUS_FRUIT);
    private static final Set<Item> RARE_FOOD = Set.of(Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE, Items.GOLDEN_CARROT);
    private static final double SCAN = 32;

    private final Bot bot;
    private final Settings settings;
    private final List<LivingEntity> hostiles = new ArrayList<>();
    private List<LiveWorld.Threat> threats = List.of();
    private String status = "";
    private boolean healing, eating;
    private int fleeAge, healTicks, chaseTicks;
    private float healedFrom;
    private LivingEntity target;
    private BlockPos plug;
    private int wallTicks, wallRest;

    Guardian(Bot bot) {
        this.bot = bot;
        this.settings = bot.settings;
    }

    public String status() { return status; }

    /** Hostile mobs nearby, closest first. */
    public List<LivingEntity> hostiles() { return hostiles; }

    public LivingEntity target() { return target; }

    List<LiveWorld.Threat> threats() { return threats; }

    void reset() {
        healing = eating = false;
        target = null;
        fleeAge = healTicks = chaseTicks = wallTicks = wallRest = 0;
        plug = null;
    }

    // ---- looking around ----

    void scan() {
        LocalPlayer p = bot.player();
        hostiles.clear();
        for (Entity e : bot.level().entitiesForRendering())
            if (e instanceof LivingEntity l && e.distanceTo(p) < SCAN && hostile(l)) hostiles.add(l);
        hostiles.sort(Comparator.comparingDouble(e -> e.distanceToSqr(p)));
        List<LiveWorld.Threat> found = new ArrayList<>();
        double care = switch (settings.threats.get()) { case AVOID -> 40; case RUN -> 90; case HUNT -> 6; };
        for (LivingEntity e : hostiles) {
            double r = settings.avoidRadius.num(), w = care;
            if (e instanceof Creeper) { r += 2; w *= 1.6; }
            else if (e instanceof Warden) { r = 30; w = 300; }
            else if (e instanceof RangedAttackMob) r += 3;
            found.add(new LiveWorld.Threat(e.getX(), e.getY(), e.getZ(), r, w));
            if (found.size() == 24) break;
        }
        threats = List.copyOf(found);
    }

    private boolean hostile(LivingEntity e) {
        if (!e.isAlive() || e instanceof Player) return false;
        boolean provoked = e instanceof Mob m && m.isAggressive() || hurtUs(e);
        if (e instanceof NeutralMob) return provoked;
        return e instanceof Enemy;
    }

    private boolean hurtUs(LivingEntity e) {
        var source = bot.player().getLastDamageSource();
        return source != null && source.getEntity() == e;
    }

    private boolean sees(LivingEntity e) { return bot.player().hasLineOfSight(e); }

    // ---- taking over ----

    /** @return true if the job has to wait this tick */
    boolean tick() {
        LocalPlayer p = bot.player();
        status = "";
        float hp = p.getHealth() + p.getAbsorptionAmount();
        offhand(hp);
        if (leave(hp)) return true;
        if (rescue(p)) return true;

        if (hp <= settings.retreatAt.num() * 2 && !healing) {
            healing = true;
            healTicks = 0;
            healedFrom = hp;
            fleeAge = 0;
        }
        if (healing && hp >= Math.min(p.getMaxHealth() - 1, settings.retreatAt.num() * 2 + 8)) {
            healing = false;
            bot.nav.stop();
        }
        if (wallRest > 0) wallRest--;
        if (healing && recover(p, hp)) return true;
        if (crowded(p)) return true;
        if (fight(p)) return true;
        return eat(p, false);
    }

    private boolean leave(float hp) {
        if (settings.leaveAt.num() <= 0 || hp > settings.leaveAt.num() * 2 || hp <= 0) return false;
        LocalPlayer p = bot.player();
        if (p.getOffhandItem().has(DataComponents.DEATH_PROTECTION) || p.getMainHandItem().has(DataComponents.DEATH_PROTECTION)) return false;
        String where = p.blockPosition().toShortString();
        bot.stop("Left to save you at " + where);
        Component reason = Component.literal("You had " + Math.round(hp) + " health left at " + where
                + ".\nIt may still be dangerous there, so be ready when you go back in.");
        bot.client().disconnectFromWorld(reason);
        bot.client().gui.setScreen(new DisconnectedScreen(bot.client().gui.screen(), Component.literal("Burrow left the world to keep you alive"), reason));
        return true;
    }

    private void offhand(float hp) {
        LocalPlayer p = bot.player();
        ItemStack off = p.getOffhandItem();
        if (settings.totem.on() && hp <= settings.retreatAt.num() * 2 + 3) {
            if (!off.has(DataComponents.DEATH_PROTECTION)) bot.body.hands.toOffhand(bot.body.hands.find(s -> s.has(DataComponents.DEATH_PROTECTION)));
        } else if (settings.shield.on() && !off.has(DataComponents.BLOCKS_ATTACKS) && (off.isEmpty() || off.has(DataComponents.DEATH_PROTECTION))) {
            bot.body.hands.toOffhand(bot.body.hands.find(s -> s.has(DataComponents.BLOCKS_ATTACKS)));
        }
    }

    /** Lava, drowning and being buried cannot wait. */
    private boolean rescue(LocalPlayer p) {
        BlockPos head = BlockPos.containing(p.getEyePosition());
        if (p.isInWall() && Cell.has(BlockInfo.flags(bot.level().getBlockState(head)), Cell.BREAK)) {
            status = "Digging out";
            bot.body.mine(head, bot.loadout(), false);
            return true;
        }
        if (p.isInLava()) {
            status = "Getting out of lava";
            bot.nav.stop();
            bot.body.jump();
            BlockPos dry = nearestDry(p.blockPosition());
            if (dry != null) {
                bot.body.lookAt(Vec3.atCenterOf(dry).add(0, 1, 0));
                bot.body.walkTo(dry.getX() + 0.5, dry.getZ() + 0.5, true);
            }
            return true;
        }
        if (p.isUnderWater() && p.getAirSupply() < p.getMaxAirSupply() * 0.45) {
            status = "Coming up for air";
            bot.nav.go(new Goal.Breathe());
            if (bot.nav.tick() != Navigator.Status.MOVING) bot.body.jump();
            return true;
        }
        return false;
    }

    private BlockPos nearestDry(BlockPos from) {
        LiveWorld w = bot.live();
        BlockPos best = null;
        double near = Double.MAX_VALUE;
        for (BlockPos b : BlockPos.betweenClosed(from.offset(-6, -1, -6), from.offset(6, 3, 6))) {
            int feet = w.flags(b.getX(), b.getY(), b.getZ()), head = w.flags(b.getX(), b.getY() + 1, b.getZ()), floor = w.flags(b.getX(), b.getY() - 1, b.getZ());
            if (!Cell.has(feet, Cell.PASS) || !Cell.has(head, Cell.PASS) || Cell.has(feet, Cell.HURT) || !Cell.has(floor, Cell.FLOOR)) continue;
            double d = b.distSqr(from);
            if (d < near) {
                near = d;
                best = b.immutable();
            }
        }
        return best;
    }

    // ---- healing ----

    private boolean recover(LocalPlayer p, float hp) {
        healTicks++;
        List<LivingEntity> close = hostiles.stream().filter(e -> e.distanceTo(p) < 16 && (sees(e) || e.distanceTo(p) < 6)).toList();
        List<BlockPos> gaps = close.isEmpty() ? List.of() : gaps();
        if (!gaps.isEmpty()) {
            if (gaps.size() <= 6 && wallIn(p, gaps)) return true;
            if (settings.goldenApples.on() && close.getFirst().distanceTo(p) > 3 && eat(p, true)) return true;
            status = "Running from " + close.getFirst().getName().getString();
            if (fleeAge-- <= 0) {
                fleeAge = 30;
                bot.nav.go(new Goal.Away(close.stream().map(e -> new double[]{e.getX(), e.getY(), e.getZ()}).toList(), 22));
            }
            Navigator.Status s = bot.nav.tick();
            if (s == Navigator.Status.MOVING || s == Navigator.Status.PLANNING && dodge(p, close)) return true;
            fightBack(p);
            return true;
        }
        bot.nav.stop();
        if (eat(p, false) || p.getFoodData().getFoodLevel() < 20 && eatNow(p, food(false))) return true;
        status = "Healing";
        if (healTicks > 1200 && hp <= healedFrom) {
            bot.pause("Too hurt to go on, and no food to heal with");
            healing = false;
        }
        return true;
    }

    private boolean fightBack(LocalPlayer p) {
        return !hostiles.isEmpty() && hostiles.getFirst().distanceTo(p) < 5 && engage(p, hostiles.getFirst());
    }

    // ---- walling in ----

    /** Three or more on the way into a tunnel is too many to fight in there. Closes it behind the player and carries on. */
    private boolean crowded(LocalPlayer p) {
        if (wallRest > 0 || hostiles.size() < 3 || hostiles.get(2).distanceTo(p) > 8) return false;
        List<BlockPos> gaps = gaps();
        if (gaps.isEmpty() || gaps.size() > 3 || !wallIn(p, gaps)) return false;
        if (gaps.size() == 1 && plug == null) wallRest = 300; // that was the last one
        return true;
    }

    /** The open spots around the player that something could come in through. */
    private List<BlockPos> gaps() {
        BlockPos feet = Walker.block(bot.feet());
        List<BlockPos> out = new ArrayList<>();
        for (int y = 0; y < 2; y++) for (Direction d : Direction.Plane.HORIZONTAL) out.add(feet.above(y).relative(d));
        out.add(feet.above(2));
        out.add(feet.below());
        out.removeIf(b -> !Cell.has(bot.live().flags(b.getX(), b.getY(), b.getZ()), Cell.PASS));
        return out;
    }

    /** Puts a block into one gap after the other. @return false if there is no time or no room for that */
    private boolean wallIn(LocalPlayer p, List<BlockPos> gaps) {
        boolean can = settings.wallIn.on() && settings.place.on() && !p.isInWater() && bot.nav.walker.steady()
                && bot.body.hands.count(s -> Loadout.BRIDGE.contains(s.getItem())) >= gaps.size()
                && (plug != null || hostiles.getFirst().distanceTo(p) > gaps.size() * 0.7 + 0.5) && wallTicks < 100;
        for (BlockPos b : gaps)
            can &= bot.level().getEntitiesOfClass(LivingEntity.class, new AABB(b), e -> e != p && e.isAlive()).isEmpty();
        if (!can) {
            plug = null;
            wallTicks = Math.max(0, wallTicks - 1);
            return false;
        }
        wallTicks++;
        status = "Closing the tunnel";
        bot.nav.stop();
        BlockPos feet = Walker.block(bot.feet());
        if (Math.hypot(feet.getX() + 0.5 - p.getX(), feet.getZ() + 0.5 - p.getZ()) > 0.15) bot.body.walkTo(feet.getX() + 0.5, feet.getZ() + 0.5, false);
        if (plug == null || !gaps.contains(plug)) plug = gaps.stream().min(Comparator.comparingDouble(b -> hostiles.getFirst().distanceToSqr(Vec3.atCenterOf(b)))).orElseThrow();
        if (!Cell.has(bot.live().flags(plug.getX(), plug.getY(), plug.getZ()), Cell.REPLACEABLE)) {
            bot.body.mine(plug, bot.loadout(), false); // a torch, most of the time
            return true;
        }
        Body.Result r = bot.body.place(plug, bot.bridgeSlot());
        if (r == Body.Result.FAILED) {
            plug = null;
            return false;
        }
        if (r == Body.Result.DONE) {
            bot.scaffold.add(Pos.pack(plug.getX(), plug.getY(), plug.getZ()));
            plug = null;
            wallTicks = 0;
        }
        return true;
    }

    // ---- fighting ----

    private boolean fight(LocalPlayer p) {
        if (shieldFromArrow(p)) return true;
        LivingEntity next = null;
        for (LivingEntity e : hostiles)
            if (e instanceof Creeper c && lit(c) && e.distanceTo(p) < 7 && sees(e)) return engage(p, e); // this one can't wait
        for (LivingEntity e : hostiles) {
            double d = e.distanceTo(p);
            boolean worth = switch (settings.threats.get()) {
                case RUN -> false;
                case HUNT -> d < 14 && !(e instanceof Warden);
                case AVOID -> e instanceof Creeper ? d < settings.creeperRadius.num()
                        : d < 4.5 || d < 14 && hurtUs(e) && p.tickCount - lastHurt < 80;
            };
            if (worth && sees(e)) {
                next = e;
                break;
            }
        }
        if (p.hurtTime > 0) lastHurt = p.tickCount;
        if (next == null) {
            target = null;
            chaseTicks = 0;
            return false;
        }
        return engage(p, weakest(p, next));
    }

    /** Of all the mobs that can be hit from here the one that is closest to dying. One less is worth more than several wounded. */
    private LivingEntity weakest(LocalPlayer p, LivingEntity next) {
        if (reach(p, next) > p.entityInteractionRange() - 0.1 || next instanceof Creeper) return next;
        for (LivingEntity e : hostiles)
            if (e.getHealth() < next.getHealth() && reach(p, e) < p.entityInteractionRange() - 0.1 && sees(e)) next = e;
        return next;
    }

    private static double reach(LocalPlayer p, LivingEntity e) {
        return Math.sqrt(p.getEyePosition().distanceToSqr(closest(e, p.getEyePosition())));
    }

    private int lastHurt = -1000;

    private boolean engage(LocalPlayer p, LivingEntity e) {
        if (e != target) chaseTicks = 0;
        target = e;
        double d = reach(p, e);
        status = "Fighting " + e.getName().getString();
        boolean ready = p.getAttackStrengthScale(0.5F) >= 0.93F;
        bot.body.hands.select(weapon());
        if (e instanceof Creeper c && lit(c)) {
            boolean kill = ready && d < p.entityInteractionRange() - 0.1 && c.getHealth() <= p.getAttributeValue(Attributes.ATTACK_DAMAGE);
            if (!kill) {
                blast(p, c);
                return true;
            }
        }
        fleeAge = 0;
        if (d > p.entityInteractionRange() - 0.1) {
            boolean go = !(e instanceof Creeper) && (settings.threats.get() == Threats.HUNT || e instanceof RangedAttackMob);
            if (go && ++chaseTicks < 300) {
                bot.nav.go(new Goal.Near(e.getBlockX(), e.getBlockY(), e.getBlockZ(), 2.5));
                if (bot.nav.tick() == Navigator.Status.FAILED) chaseTicks = 300;
                return true;
            }
            bot.nav.stop();
            if (chaseTicks >= 300 || d > 5 && !(e instanceof Creeper)) return false; // cannot get to it, carry on working
            bot.body.lookAt(e.getEyePosition());
            block(p, e);
            return true;
        }
        bot.nav.stop();
        Vec3 aim = e.getBoundingBox().getCenter().add(0, e.getBbHeight() * 0.2, 0);
        bot.body.lookAt(aim);
        boolean crit = settings.crits.on() && !p.isInWater() && !p.onClimbable();
        if (crit && ready && p.onGround()) bot.body.jump();
        // With a mob right on top there is no telling where to look, and any swing hits it.
        if (ready && (d < 1 || bot.body.facing(aim, 25)) && (!crit || !p.onGround() && p.getDeltaMovement().y < 0)) {
            if (!p.isUsingItem()) bot.body.attack(e);
        } else if (!ready && p.getAttackStrengthScale(1.5F) < 0.93F) { // down one tick before the next swing
            block(p, e);
        }
        return true;
    }

    /** Hissing, or about to. Once lit it only calms down when the player is 7 blocks away or out of sight. */
    private static boolean lit(Creeper c) { return c.getSwellDir() > 0 || c.getSwelling(1) > 0.05F; }

    /** A raised shield stops the whole blast. Without one, distance is all that helps. */
    private void blast(LocalPlayer p, Creeper c) {
        if (block(p, c)) {
            status = "Blocking a creeper";
            bot.nav.stop();
            return;
        }
        status = "Backing off from a creeper";
        if (dodge(p, List.of(c))) {
            bot.nav.stop();
            fleeAge = 0;
            return;
        }
        if (fleeAge-- <= 0) {
            fleeAge = 40;
            bot.nav.go(new Goal.Away(List.of(new double[]{c.getX(), c.getY(), c.getZ()}), 9));
        }
        bot.nav.tick();
    }

    /** Steps to whichever spot next to the player is furthest from the mobs. Needs no planning, so it works at once. */
    private boolean dodge(LocalPlayer p, List<? extends LivingEntity> from) {
        LiveWorld w = bot.live();
        long feet = bot.feet();
        int x = Pos.x(feet), y = Pos.y(feet), z = Pos.z(feet);
        double best = gap(from, x, z) + 0.2;
        int bx = 0, by = 0, bz = 0;
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                if (dx != 0 && dz != 0 && (!open(w, x + dx, y, z) || !open(w, x, y, z + dz))) continue;
                for (int dy = 1; dy >= -1; dy--) {
                    if (dy == 1 && (dx != 0 && dz != 0 || !Cell.has(w.flags(x, y + 2, z), Cell.PASS))) continue;
                    if (dy == -1 && !open(w, x + dx, y, z + dz)) break;
                    if (!open(w, x + dx, y + dy, z + dz)) continue;
                    int floor = w.flags(x + dx, y + dy - 1, z + dz);
                    if (!Cell.has(floor, Cell.FLOOR) || Cell.has(floor, Cell.HURT_FLOOR)) continue;
                    // Dead ends are worth less than spots with room behind them.
                    double score = gap(from, x + dx, z + dz) + (open(w, x + dx * 2, y + dy, z + dz * 2) ? 0.5 : 0);
                    if (score <= best) continue;
                    best = score;
                    bx = dx;
                    by = dy;
                    bz = dz;
                }
            }
        if (bx == 0 && bz == 0) return false;
        double tx = x + bx + 0.5, tz = z + bz + 0.5;
        bot.body.lookAt(new Vec3(x + bx * 3 + 0.5, p.getEyeY(), z + bz * 3 + 0.5));
        bot.body.walkTo(tx, tz, true);
        if (by > 0 && p.onGround()) bot.body.jump();
        return true;
    }

    private static boolean open(LiveWorld w, int x, int y, int z) {
        int feet = w.flags(x, y, z), head = w.flags(x, y + 1, z);
        return Cell.has(feet, Cell.PASS) && Cell.has(head, Cell.PASS) && !Cell.has(feet | head, Cell.HURT | Cell.LAVA);
    }

    private static double gap(List<? extends LivingEntity> mobs, int x, int z) {
        double near = Double.MAX_VALUE;
        for (LivingEntity e : mobs) near = Math.min(near, Math.hypot(x + 0.5 - e.getX(), z + 0.5 - e.getZ()));
        return near;
    }

    private static Vec3 closest(LivingEntity e, Vec3 from) {
        var b = e.getBoundingBox();
        return new Vec3(Math.clamp(from.x, b.minX, b.maxX), Math.clamp(from.y, b.minY, b.maxY), Math.clamp(from.z, b.minZ, b.maxZ));
    }

    private boolean block(LocalPlayer p, LivingEntity from) {
        if (!settings.shield.on() || !p.getOffhandItem().has(DataComponents.BLOCKS_ATTACKS) || p.getCooldowns().isOnCooldown(p.getOffhandItem())) return false;
        bot.body.lookAt(from.getEyePosition());
        bot.body.keepUsing(InteractionHand.OFF_HAND);
        return true;
    }

    private boolean shieldFromArrow(LocalPlayer p) {
        if (!settings.shield.on() || !p.getOffhandItem().has(DataComponents.BLOCKS_ATTACKS)) return false;
        for (AbstractArrow a : bot.level().getEntitiesOfClass(AbstractArrow.class, p.getBoundingBox().inflate(10))) {
            Vec3 v = a.getDeltaMovement(), to = p.getBoundingBox().getCenter().subtract(a.position());
            if (v.lengthSqr() < 0.3 || a.getOwner() == p || v.normalize().dot(to.normalize()) < 0.96) continue;
            status = "Blocking an arrow";
            bot.body.lookAt(a.position());
            bot.body.keepUsing(InteractionHand.OFF_HAND);
            return true;
        }
        return false;
    }

    private int weapon() {
        return bot.body.hands.best(s -> {
            if (Loadout.worn(s, settings)) return 0;
            double[] stats = {1, 4};
            var mods = s.get(DataComponents.ATTRIBUTE_MODIFIERS);
            if (mods == null) return 0;
            mods.forEach(EquipmentSlot.MAINHAND, (attribute, m) -> {
                if (attribute.is(Attributes.ATTACK_DAMAGE)) stats[0] += m.amount();
                if (attribute.is(Attributes.ATTACK_SPEED)) stats[1] += m.amount();
            });
            return stats[0] <= 1 ? 0 : stats[0] * Math.sqrt(Math.max(0.1, stats[1])); // big hits matter more than fast ones
        });
    }

    // ---- eating ----

    private boolean eat(LocalPlayer p, boolean emergency) {
        if (!settings.eat.on() && !emergency) return false;
        int level = p.getFoodData().getFoodLevel();
        boolean hungry = level <= settings.eatAt.num() || p.getHealth() < p.getMaxHealth() - 4 && level < 18;
        if (level >= 20) eating = false;
        if (!emergency && !hungry && !eating) return false;
        // A meal takes long enough for a mob to walk up. If it can wait, don't start one that will be interrupted.
        boolean canWait = level > 6 && p.getHealth() >= p.getMaxHealth() - 4 && !p.isUsingItem();
        if (!emergency && !hostiles.isEmpty() && hostiles.getFirst().distanceTo(p) < (canWait ? 14 : 7) && sees(hostiles.getFirst())) return false;
        return eatNow(p, food(emergency));
    }

    private boolean eatNow(LocalPlayer p, int slot) {
        eating = slot >= 0;
        if (!eating || !bot.nav.walker.steady()) return false;
        status = "Eating";
        bot.body.hands.select(slot);
        bot.body.keepUsing(InteractionHand.MAIN_HAND);
        if (p.getFoodData().getFoodLevel() > settings.eatAt.num() && !p.isUsingItem()) eating = false;
        return true;
    }

    private int food(boolean emergency) {
        return bot.body.hands.best(s -> {
            FoodProperties f = s.get(DataComponents.FOOD);
            if (f == null || BAD_FOOD.contains(s.getItem())) return 0;
            boolean apple = s.is(Items.GOLDEN_APPLE) || s.is(Items.ENCHANTED_GOLDEN_APPLE);
            if (emergency) return apple ? 1 : 0;
            return apple ? 0 : (f.nutrition() + f.saturation()) * (RARE_FOOD.contains(s.getItem()) ? 0.1 : 1);
        });
    }
}
