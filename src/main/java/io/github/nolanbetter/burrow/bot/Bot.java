package io.github.nolanbetter.burrow.bot;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.client.multiplayer.ServerData;
import io.github.nolanbetter.burrow.core.PathConfig;
import io.github.nolanbetter.burrow.core.Path;
import io.github.nolanbetter.burrow.core.Pos;
import io.github.nolanbetter.burrow.core.Settings;
import io.github.nolanbetter.burrow.core.Settings.Threats;
import io.github.nolanbetter.burrow.core.Settings.Waypoint;
import io.github.nolanbetter.burrow.core.Step;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Runs one {@link Job} at a time and holds everything the parts share. */
public final class Bot {
    static final Logger LOG = LoggerFactory.getLogger("Burrow");

    public record Event(String text, long time) {}

    private final Minecraft mc;
    public final Settings settings;
    public final Body body;
    public final Guardian guardian;
    public final OreScanner scanner;
    final Navigator nav;

    private Job job;
    private boolean paused, interrupted;
    private ClientLevel lastLevel;
    private LiveWorld live;
    private Loadout loadout;
    private int loadoutAge;
    private LongSet keep = LongSets.EMPTY_SET, plan = LongSets.EMPTY_SET;
    /** Support blocks left behind during a build. */
    final LongOpenHashSet scaffold = new LongOpenHashSet();
    private final Long2LongOpenHashMap avoid = new Long2LongOpenHashMap();
    private final Deque<Event> events = new ArrayDeque<>();

    public Bot(Minecraft mc, Settings settings) {
        this.mc = mc;
        this.settings = settings;
        body = new Body(mc, settings);
        guardian = new Guardian(this);
        scanner = new OreScanner(this);
        nav = new Navigator(this);
    }

    public Minecraft client() { return mc; }

    LocalPlayer player() { return mc.player; }

    ClientLevel level() { return mc.level; }

    // ---- for the menu and overlays ----

    public Job job() { return job; }

    public boolean paused() { return paused; }

    public boolean working() { return job != null && !paused; }

    public Path path() { return nav.walker.path(); }

    public int pathIndex() { return nav.walker.index(); }

    public BlockPos digging() { return body.mining() ? body.digging : null; }

    public Deque<Event> events() { return events; }

    public String status() {
        if (job == null) return "Ready";
        if (paused) return "Paused";
        return !guardian.status().isEmpty() ? guardian.status() : job.status();
    }

    /** Everything about the current moment in one line, for bug reports and tests. */
    public String describe() {
        if (mc.player == null) return "not in a world";
        Step step = nav.walker.step();
        String at = String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f", mc.player.getX(), mc.player.getY(), mc.player.getZ());
        return at + " | " + status() + " | " + (step == null ? "no step" : step.type() + " to " + Pos.str(step.to()) + " (" + nav.walker.remaining() + " left)")
                + (body.digging == null ? "" : " | digging " + body.digging.toShortString() + (body.mining() ? "" : " (aiming)"))
                + " | holding " + mc.player.getMainHandItem() + " | health " + mc.player.getHealth() + " food " + mc.player.getFoodData().getFoodLevel();
    }

    public void say(String text) {
        events.addFirst(new Event(text, System.currentTimeMillis()));
        while (events.size() > 3) events.removeLast();
        LOG.info(text);
    }

    // ---- control ----

    public void start(Job j) {
        nav.stop();
        guardian.reset();
        avoid.clear();
        keep = plan = LongSets.EMPTY_SET;
        scaffold.clear();
        loadout = null; // look at the inventory again
        job = j;
        paused = false;
        say(j.title());
    }

    public void pause(String why) {
        if (job == null || paused) return;
        paused = true;
        nav.stop();
        body.surrender();
        say(why);
    }

    public void resume() {
        if (job == null || !paused) return;
        paused = false;
        guardian.reset();
        job.resume();
        say("Carrying on");
    }

    public void stop(String why) {
        if (job == null) return;
        job = null;
        paused = false;
        nav.stop();
        body.surrender();
        keep = plan = LongSets.EMPTY_SET;
        say(why);
    }

    void finish(String message) { stop(message); }

    // ---- tick ----

    public void tick() {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            if (job != null) stop("Left the world");
            lastLevel = null;
            return;
        }
        if (mc.isPaused()) return;
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            loadout = null;
            nav.stop();
            scanner.reset();
        }
        live = null;
        BlockInfo.protectBuilds(settings.protectBuilds.on());
        if (loadout == null || ++loadoutAge >= 10) {
            loadout = new Loadout(mc.player, settings);
            loadoutAge = 0;
        }
        guardian.scan();
        scanner.tick();
        if (!working()) return;
        if (mc.player.isDeadOrDying()) {
            stop("Died at " + mc.player.blockPosition().toShortString());
            return;
        }
        if (mc.player.isSpectator() || mc.player.isPassenger()) {
            pause(mc.player.isSpectator() ? "Can't work in spectator mode" : "Can't work while riding");
            return;
        }
        if (settings.yield.on() && mc.gui.screen() == null && playerMoves()) {
            pause("Paused, you took over");
            return;
        }
        body.begin();
        if (guardian.tick()) {
            interrupted = true;
        } else if (working()) {
            if (interrupted) {
                interrupted = false;
                nav.stop();
                job.resume();
            }
            job.tick(this);
        }
        if (working() && mc.player != null) body.finish();
    }

    private boolean playerMoves() {
        var o = mc.options;
        return o.keyUp.isDown() || o.keyDown.isDown() || o.keyLeft.isDown() || o.keyRight.isDown() || o.keyJump.isDown();
    }

    // ---- shared by the parts ----

    /** The block the player's feet count as being in. Slabs and soul sand round to where the planner expects. */
    long feet() {
        LocalPlayer p = player();
        return Pos.pack(p.getBlockX(), Mth.floor(p.getY() + 0.2), p.getBlockZ());
    }

    /** World view for checks on the game thread, rebuilt every tick. */
    LiveWorld live() {
        if (live == null) live = snapshot();
        return live;
    }

    LiveWorld snapshot() {
        long now = level().getGameTime();
        avoid.long2LongEntrySet().removeIf(e -> e.getLongValue() < now);
        return new LiveWorld(level(), loadout, guardian.threats(), keep, avoid.isEmpty() ? LongSets.EMPTY_SET : new LongOpenHashSet(avoid.keySet()), plan);
    }

    Loadout loadout() { return loadout; }

    void keep(LongSet blocks) { keep = blocks; }

    void plan(LongSet blocks) { plan = blocks; }

    void avoid(long cell) { avoid.put(cell, level().getGameTime() + 600); }

    boolean isWanted(BlockPos pos) { return scanner.wants(level().getBlockState(pos)); }

    int bridgeSlot() {
        return body.hands.best(s -> Loadout.BRIDGE.contains(s.getItem()) ? 65 - Math.min(64, s.getCount()) : 0);
    }

    PathConfig pathConfig() {
        PathConfig d = PathConfig.defaults();
        boolean creative = player().getAbilities().instabuild;
        return new PathConfig(settings.dig.on(), settings.place.on(), settings.sprint.on(), settings.parkour.on(), settings.swim.on(),
                settings.nearWater.on(), settings.maxFall.whole(), settings.sprint.on() ? 3 : 2,
                creative && bridgeSlot() < 0 ? 0 : Math.max(0, loadout.bridgeBlocks - 2), d.breakPenalty(), d.placePenalty(), settings.lavaCare.num(),
                settings.threats.get() == Threats.RUN ? 250 : d.softTimeoutMs(), d.hardTimeoutMs(), d.maxNodes());
    }

    // ---- waypoints ----

    /** Tells worlds and servers apart so that waypoints and maps from one don't show up in another. */
    public String worldId() {
        if (mc.getSingleplayerServer() != null)
            return "save:" + mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName();
        ServerData s = mc.getCurrentServer();
        if (s == null) return "unknown";
        // The address of a friend's world is a different one each time they open it.
        return s.isLan() ? "lan:" + s.name : s.isRealm() ? "realm:" + s.name : "server:" + s.ip;
    }

    /** What waypoints were saved under before 1.3. */
    private String oldWorldId() {
        if (mc.getSingleplayerServer() != null) return "world:" + mc.getSingleplayerServer().getWorldData().getLevelName();
        return mc.getCurrentServer() == null ? "unknown" : "server:" + mc.getCurrentServer().ip;
    }

    public String dimension() { return mc.level.dimension().identifier().toString(); }

    /** Those of this world, in all dimensions. */
    public List<Waypoint> waypoints() {
        String now = worldId(), old = oldWorldId();
        return settings.waypoints.stream().filter(p -> p.world().equals(now) || p.world().equals(old)).toList();
    }

    public List<Waypoint> waypointsHere() {
        String d = dimension();
        return waypoints().stream().filter(p -> p.dimension().equals(d)).toList();
    }

    /** Saves where you stand. A place that already has this name moves here. */
    public void saveWaypoint(String name) {
        BlockPos p = mc.player.blockPosition();
        Waypoint old = waypointsHere().stream().filter(o -> o.name().equalsIgnoreCase(name)).findFirst().orElse(null);
        settings.put(old, new Waypoint(name, worldId(), dimension(), p.getX(), Mth.floor(mc.player.getY() + 0.2), p.getZ(),
                old == null ? settings.nextColor() : old.color(), old == null || old.map(), old == null || old.marker()));
        say("Saved " + name);
    }

    /** Where the map of this world and dimension is kept. */
    public java.nio.file.Path mapFolder() {
        String w = worldId();
        String name = w.replaceAll("[^A-Za-z0-9 _-]+", "_");
        return FabricLoader.getInstance().getGameDir().resolve("burrow-map")
                .resolve(name.substring(0, Math.min(40, name.length())).trim() + "-" + Integer.toHexString(w.hashCode()))
                .resolve(dimension().replaceAll("[^a-z0-9_-]+", "_"));
    }
}
