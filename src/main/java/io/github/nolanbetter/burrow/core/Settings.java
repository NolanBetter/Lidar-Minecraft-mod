package io.github.nolanbetter.burrow.core;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Every option. The settings screen is generated from {@link #groups}, so adding one here is enough. */
public final class Settings {
    public enum Threats { AVOID, HUNT, RUN;
        @Override public String toString() { return switch (this) {
            case AVOID -> "Avoid, then fight"; case HUNT -> "Fight everything"; case RUN -> "Never fight"; }; } }

    public enum WhenFull { DROP_JUNK, GO_HOME, STOP;
        @Override public String toString() { return switch (this) {
            case DROP_JUNK -> "Throw out junk"; case GO_HOME -> "Go home"; case STOP -> "Stop"; }; } }

    public enum Corner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT;
        @Override public String toString() { return switch (this) {
            case TOP_LEFT -> "Top left"; case TOP_RIGHT -> "Top right";
            case BOTTOM_LEFT -> "Bottom left"; case BOTTOM_RIGHT -> "Bottom right"; }; } }

    /** A place at the edge of the screen: column and row, each from 0 to 2. */
    public enum Spot { TOP_LEFT(0, 0), TOP_CENTER(1, 0), TOP_RIGHT(2, 0), MIDDLE_LEFT(0, 1), MIDDLE_RIGHT(2, 1), BOTTOM_LEFT(0, 2), BOTTOM_CENTER(1, 2), BOTTOM_RIGHT(2, 2);
        public final int col, row;
        Spot(int col, int row) { this.col = col; this.row = row; }
        @Override public String toString() { return name().charAt(0) + name().substring(1).toLowerCase(java.util.Locale.ROOT).replace('_', ' '); } }

    public enum Accent { AMBER(0xFFB347), DIAMOND(0x4EE6D8), EMERALD(0x4ADE80), AMETHYST(0xB48CFF), REDSTONE(0xFF6B6B);
        public final int rgb;
        Accent(int rgb) { this.rgb = rgb; }
        @Override public String toString() { return name().charAt(0) + name().substring(1).toLowerCase(java.util.Locale.ROOT); } }

    public abstract static class Setting<T> {
        public final String key, name, help;
        public final T initial;
        protected T value;

        Setting(String key, String name, T initial, String help) {
            this.key = key;
            this.name = name;
            this.help = help;
            this.initial = value = initial;
        }

        public T get() { return value; }

        public void set(T v) { value = v; }

        public void reset() { set(initial); }

        abstract JsonElement save();

        abstract void load(JsonElement e);
    }

    public static final class Toggle extends Setting<Boolean> {
        Toggle(String key, String name, boolean initial, String help) { super(key, name, initial, help); }

        public boolean on() { return value; }

        JsonElement save() { return new JsonPrimitive(value); }

        void load(JsonElement e) { value = e.getAsBoolean(); }
    }

    public static final class Slider extends Setting<Double> {
        public final double min, max, step;
        public final String unit;

        Slider(String key, String name, double initial, double min, double max, double step, String unit, String help) {
            super(key, name, initial, help);
            this.min = min;
            this.max = max;
            this.step = step;
            this.unit = unit;
        }

        @Override
        public void set(Double v) {
            value = Math.clamp(min + Math.round((v - min) / step) * step, min, max);
        }

        public double num() { return value; }

        public int whole() { return (int) Math.round(value); }

        public String text() {
            String n = value == Math.rint(value) ? String.valueOf(value.longValue()) : String.format(java.util.Locale.ROOT, "%.1f", value);
            return n + unit;
        }

        JsonElement save() { return new JsonPrimitive(value); }

        void load(JsonElement e) { set(e.getAsDouble()); }
    }

    public static final class Choice<E extends Enum<E>> extends Setting<E> {
        public final E[] options;

        Choice(String key, String name, E initial, String help) {
            super(key, name, initial, help);
            options = initial.getDeclaringClass().getEnumConstants();
        }

        public void next(int by) { value = options[Math.floorMod(value.ordinal() + by, options.length)]; }

        JsonElement save() { return new JsonPrimitive(value.name()); }

        void load(JsonElement e) { value = Enum.valueOf(initial.getDeclaringClass(), e.getAsString()); }
    }

    /**
     * A saved place.
     *
     * @param map whether the map shows it
     * @param marker whether it is marked in the world
     */
    public record Waypoint(String name, String world, String dimension, int x, int y, int z, int color, boolean map, boolean marker) {
        public Waypoint {
            java.util.Objects.requireNonNull(name);
            java.util.Objects.requireNonNull(world);
            java.util.Objects.requireNonNull(dimension);
        }

        public Waypoint(String name, String world, String dimension, int x, int y, int z) { this(name, world, dimension, x, y, z, COLORS[0], true, true); }

        public Waypoint show(boolean map, boolean marker) { return new Waypoint(name, world, dimension, x, y, z, color, map, marker); }

        public double distance(double px, double py, double pz) { return Math.sqrt((x + 0.5 - px) * (x + 0.5 - px) + (y - py) * (y - py) + (z + 0.5 - pz) * (z + 0.5 - pz)); }
    }

    /** To choose from for waypoints. */
    public static final int[] COLORS = {0xFFB347, 0xFF6B6B, 0xFF8AD8, 0xB48CFF, 0x6EA8FF, 0x4EE6D8, 0x4ADE80, 0xF2F4F8};

    public final Map<String, List<Setting<?>>> groups = new LinkedHashMap<>();
    private List<Setting<?>> open;
    private final Set<String> read = new HashSet<>();

    { group("Mining"); }
    public final Toggle xray = toggle("xray", "Find hidden ores", true, "Go for ores anywhere in loaded chunks. Off: only ores you could actually see.");
    public final Slider searchRadius = slider("searchRadius", "Search distance", 96, 16, 192, 16, " blocks", "How far away an ore can be and still be worth going for.");
    public final Toggle collect = toggle("collect", "Pick up drops", true, "Walk over to the items after mining.");
    public final Toggle tunnel = toggle("tunnel", "Dig tunnels when nothing is found", true, "Branch mine at the best height for the ores you picked.");
    public final Toggle fortune = toggle("fortune", "Save Fortune for ores", true, "Uses your Fortune pickaxe on ores and the other one for stone.");
    public final Toggle torches = toggle("torches", "Place torches", true, "Lights up dark spots on the way so fewer mobs spawn.");
    public final Choice<WhenFull> whenFull = choice("whenFull", "When inventory is full", WhenFull.DROP_JUNK, "Junk is cobblestone, dirt, netherrack and similar. Home is the waypoint named Home.");

    { group("Movement"); }
    public final Toggle sprint = toggle("sprint", "Sprint", true, "Faster, but uses more food.");
    public final Toggle parkour = toggle("parkour", "Jump over gaps", true, "Only gaps where missing the jump would not hurt.");
    public final Toggle swim = toggle("swim", "Swim", true, "Allow routes through water.");
    public final Toggle dig = toggle("dig", "Dig through blocks", true, "Off: only walks where it can already fit.");
    public final Toggle place = toggle("place", "Bridge and pillar", true, "Uses junk blocks from your inventory to cross gaps and climb.");
    public final Toggle protectBuilds = toggle("protectBuilds", "Don't dig through builds", true, "Never breaks planks, glass, bricks, wool, doors and other things players build with.");
    public final Slider maxFall = slider("maxFall", "Highest drop", 3, 1, 10, 1, " blocks", "Falls of 3 or less never hurt.");
    public final Slider turnSpeed = slider("turnSpeed", "Turn speed", 30, 8, 90, 1, "°/tick", "Lower looks smoother and more human. Higher is faster.");

    { group("Safety"); }
    public final Slider lavaCare = slider("lavaCare", "Stay away from lava", 12, 0, 40, 2, "", "Higher takes longer detours. It never digs next to lava, whatever this is set to.");
    public final Toggle nearWater = toggle("nearWater", "Dig next to water", false, "Allow flooding the tunnel. Lava is never allowed.");
    public final Slider retreatAt = slider("retreatHearts", "Run and heal below", 4, 0, 9, 0.5, " hearts", "Stops working and gets away from mobs until health is back.");
    public final Toggle wallIn = toggle("wallIn", "Wall in when cornered", true, "Closes a tunnel with cobblestone or dirt when too many mobs come in, and heals in there.");
    public final Slider leaveAt = slider("leaveHearts", "Leave the world below", 2, 0, 6, 0.5, " hearts", "Last resort: disconnects so you can't die. 0 turns this off.");
    public final Toggle totem = toggle("totem", "Hold a totem", true, "Moves a Totem of Undying to your off hand when health is low.");
    public final Toggle yield = toggle("yield", "Pause when I move", true, "Pressing a movement key gives you control back.");

    { group("Mobs"); }
    public final Choice<Threats> threats = choice("threats", "Hostile mobs", Threats.AVOID, "Avoid: routes around mobs, and fights the ones that reach you.");
    public final Slider avoidRadius = slider("avoidRadius", "Keep distance", 10, 4, 24, 1, " blocks", "How wide the detour around a mob is.");
    public final Slider creeperRadius = slider("creeperRadius", "Back off from creepers", 6, 3, 12, 1, " blocks", "Steps back when a creeper gets this close.");
    public final Toggle shield = toggle("shield", "Use shield", true, "Blocks arrows and creeper blasts if you carry one.");
    public final Toggle crits = toggle("crits", "Critical hits", false, "Jumps for extra damage. Slightly riskier in tight tunnels.");

    { group("Food & tools"); }
    public final Toggle eat = toggle("eat", "Eat automatically", true, "Picks the best food that is not rare or harmful.");
    public final Slider eatAt = slider("eatAt", "Eat below", 14, 6, 19, 1, " food", "Full is 20. Health only comes back by itself at 18 or more.");
    public final Toggle goldenApples = toggle("goldenApples", "Golden apples in emergencies", true, "Eats one when health is low and mobs are close.");
    public final Slider toolSaver = slider("toolSaver", "Stop using tools at", 8, 0, 100, 2, " uses left", "Keeps your good pickaxe from breaking.");

    { group("Building"); }
    public final Toggle clearSite = toggle("clearSite", "Clear wrong blocks", true, "Mines blocks that are in the way of the build.");
    public final Toggle ghost = toggle("ghost", "Show preview", true, "Outlines the blocks that are still missing.");
    public final Slider placeDelay = slider("placeDelay", "Delay between blocks", 3, 1, 10, 1, " ticks", "Raise this if the server rejects blocks.");

    { group("PvP"); }
    public final Toggle anchorSwap = toggle("anchorSwap", "Anchor and glowstone swap", true, "Place an anchor to get glowstone in hand, charge it to get anchors back.");
    public final Toggle totemSwap = toggle("totemSwap", "Pick the next totem", true, "Selects a new totem when yours is used up. You press the off hand key.");
    public final Slider totemDelay = slider("totemDelay", "Wait before the next totem", 20, 0, 100, 1, " ticks", "20 ticks are one second.");
    public final Toggle shieldFallback = toggle("shieldFallback", "Shield when out of totems", true, "Selects a shield if there is no totem left on your hotbar.");
    public final Toggle totemClickInventory = toggle("totemClickInventory", "Right-click totem in inventory", true, "Sends it straight to your off hand.");
    public final Toggle totemClickHand = toggle("totemClickHand", "Right-click totem in hand", true, "Moves the totem you hold to your off hand.");
    public final Toggle totemReturn = toggle("totemReturn", "Go back after equipping", true, "Then selects what you held before the totem.");
    public final Toggle swordSwap = toggle("swordSwap", "Sword swap on hit", true, "Hit a player to switch to your sword, hit again to switch back.");
    public final Toggle foodSwap = toggle("foodSwap", "Pick food when hurt", true, "Selects your best food. You still hold right-click to eat.");
    public final Slider foodHearts = slider("foodHearts", "Pick food below", 7, 1, 9.5, 0.5, " hearts", "Gives your slot back once you have healed.");
    public final Toggle hideExplosions = toggle("hideExplosions", "Hide explosion particles", true, "So you can see during crystal and anchor fights.");
    public final Toggle hideTotems = toggle("hideTotems", "Hide totem particles", true, "Leaves the animation and the sound alone.");

    { group("Display"); }
    public final Toggle fps = toggle("fps", "FPS counter", true, "Shows your frames per second while you play.");
    public final Choice<Spot> fpsSpot = choice("fpsSpot", "FPS position", Spot.TOP_RIGHT, "Click a spot on the little screen to put the counter there.");
    public final Toggle showPath = toggle("showPath", "Show route", true, "Draws where it is going, what it will mine and what it will place.");
    public final Toggle showOres = toggle("showOres", "Highlight ores", true, "Outlines the ores it knows about.");
    public final Toggle showMobs = toggle("showMobs", "Mark dangerous mobs", true, "Draws a ring around mobs it is avoiding.");
    public final Toggle markers = toggle("markers", "Waypoints in the world", true, "Marks the ones that have World switched on.");
    public final Slider markerRange = slider("markerRange", "Show waypoints within", 0, 0, 10000, 250, " blocks", "0 shows them from any distance.");
    public final Toggle throughWalls = toggle("throughWalls", "See through walls", true, "Draw the route and ores even behind blocks.");
    public final Toggle hud = toggle("hud", "Status panel", true, "Shows what it is doing while you play.");
    public final Choice<Corner> hudCorner = choice("hudCorner", "Panel position", Corner.TOP_LEFT, "Which corner of the screen the panel sits in.");
    public final Choice<Accent> accent = choice("accent", "Colour", Accent.AMBER, "Used for the menu, the panel and the route.");

    { group("Updates"); }
    public final Toggle autoUpdate = toggle("autoUpdate", "Update automatically", true, "Gets new versions when the game starts. They load next time.");

    public final Set<Ore> ores = EnumSet.of(Ore.DIAMOND, Ore.IRON, Ore.GOLD, Ore.COAL);
    /** Extra block ids to mine, such as minecraft:obsidian. */
    public final Set<String> extraBlocks = new TreeSet<>();
    public final List<Waypoint> waypoints = new ArrayList<>();

    private void group(String name) { groups.put(name, open = new ArrayList<>()); }

    private <S extends Setting<?>> S add(S s) {
        open.add(s);
        return s;
    }

    private Toggle toggle(String key, String name, boolean v, String help) { return add(new Toggle(key, name, v, help)); }

    private Slider slider(String key, String name, double v, double min, double max, double step, String unit, String help) {
        return add(new Slider(key, name, v, min, max, step, unit, help));
    }

    private <E extends Enum<E>> Choice<E> choice(String key, String name, E v, String help) { return add(new Choice<>(key, name, v, help)); }

    /** Whether the config file had a value for it. */
    public boolean saved(Setting<?> s) { return read.contains(s.key); }

    public JsonObject toJson() {
        JsonObject root = new JsonObject(), values = new JsonObject();
        groups.values().forEach(g -> g.forEach(s -> values.add(s.key, s.save())));
        root.add("settings", values);
        var gson = new GsonBuilder().create();
        root.add("ores", gson.toJsonTree(ores.stream().map(Enum::name).toList()));
        root.add("extraBlocks", gson.toJsonTree(extraBlocks));
        root.add("waypoints", gson.toJsonTree(waypoints));
        return root;
    }

    /** Unknown or broken entries keep their current value, so an old config never stops the game from starting. */
    public void fromJson(JsonObject root) {
        if (root.get("settings") instanceof JsonObject values)
            groups.values().forEach(g -> g.forEach(s -> attempt(() -> { if (values.has(s.key) && read.add(s.key)) s.load(values.get(s.key)); })));
        if (root.has("ores")) attempt(() -> {
            Set<Ore> read = EnumSet.noneOf(Ore.class);
            for (JsonElement e : root.getAsJsonArray("ores")) attempt(() -> read.add(Ore.valueOf(e.getAsString())));
            ores.clear();
            ores.addAll(read);
        });
        if (root.has("extraBlocks")) attempt(() -> {
            extraBlocks.clear();
            for (JsonElement e : root.getAsJsonArray("extraBlocks")) extraBlocks.add(e.getAsString());
        });
        if (root.has("waypoints")) attempt(() -> {
            waypoints.clear();
            for (JsonElement e : root.getAsJsonArray("waypoints")) attempt(() -> waypoints.add(waypoint(e.getAsJsonObject())));
        });
    }

    /** Before 1.3 they had no colour and nothing to switch on. */
    private Waypoint waypoint(JsonObject o) {
        if (!o.has("color")) o.addProperty("color", nextColor());
        for (String s : List.of("map", "marker")) if (!o.has(s)) o.addProperty(s, true);
        return new GsonBuilder().create().fromJson(o, Waypoint.class);
    }

    /** A different one for each new waypoint. */
    public int nextColor() { return COLORS[waypoints.size() % COLORS.length]; }

    /** Replaces a waypoint in its place in the list, or adds it if old is null. */
    public void put(Waypoint old, Waypoint now) {
        int at = waypoints.indexOf(old);
        if (at < 0) waypoints.add(now);
        else waypoints.set(at, now);
    }

    private static void attempt(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException ignored) {
            // keep the current value
        }
    }

    public void save(Path file) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(toJson()));
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    public void load(Path file) throws IOException {
        if (!Files.exists(file)) return;
        try {
            fromJson(JsonParser.parseString(Files.readString(file)).getAsJsonObject());
        } catch (RuntimeException e) {
            throw new IOException("Unreadable config " + file, e);
        }
    }
}
