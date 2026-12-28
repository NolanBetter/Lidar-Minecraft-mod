package io.github.nolanbetter.burrow.ui;

import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.nolanbetter.burrow.Burrow;
import io.github.nolanbetter.burrow.Updater;
import io.github.nolanbetter.burrow.bot.Blueprint;
import io.github.nolanbetter.burrow.bot.Bot;
import io.github.nolanbetter.burrow.bot.MineJob;
import io.github.nolanbetter.burrow.bot.OreScanner;
import io.github.nolanbetter.burrow.bot.Schematics;
import io.github.nolanbetter.burrow.bot.TravelJob;
import io.github.nolanbetter.burrow.core.Ore;
import io.github.nolanbetter.burrow.core.Settings;
import io.github.nolanbetter.burrow.core.Settings.Waypoint;
import io.github.nolanbetter.burrow.core.Shapes;
import io.github.nolanbetter.burrow.pvp.PvpHelp;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** The menu: what to do on top of the side bar, how to do it below. */
public final class BurrowScreen extends Screen {
    private static final int SIDE = 96, HEAD = 34, FOOT = 32, PAD = 10;
    private static final List<String> TASKS = List.of("Mine", "Go to", "Build", "Map", "Waypoints");

    // Remembered between openings.
    private static String page = "Mine";
    private static Shapes shape = Shapes.ROOM;
    private static int buildW = 7, buildH = 5, buildL = 7, lift;
    private static Block material = Blocks.COBBLESTONE;

    /** Where to go back to, such as Mod Menu's list or the map. Null when opened with the key while playing. */
    private final Screen parent;
    private final Bot bot = Burrow.bot();
    private final Settings settings = Burrow.settings();
    private final List<Control> controls = new ArrayList<>();
    private final long opened = System.currentTimeMillis();
    private Map<String, Integer> nearby = Map.of();
    private int left, top, panelW, panelH, contentH;
    private double scroll, scrollTarget;
    private Control held;
    /** The waypoint being made or changed, null on every other page. */
    private Draft draft;
    private String notice = "";
    private int ticks;

    public BurrowScreen() { this((Screen) null); }

    public BurrowScreen(Screen parent) {
        super(Component.literal("Burrow"));
        this.parent = parent;
    }

    /** Opens the page to make or change a waypoint, and goes back when that is done. */
    static BurrowScreen edit(Screen parent, Waypoint p, boolean isNew) {
        BurrowScreen s = new BurrowScreen(parent);
        page = "Waypoints";
        s.draft = s.new Draft(p, isNew);
        return s;
    }

    /** The page to open next. */
    static void show(String next) { page = next; }

    /** Opens on a given page: a task or the name of a settings group. */
    public BurrowScreen(String open) {
        this();
        page = open;
    }

    @Override
    protected void init() {
        panelW = Math.min(width - 16, 470);
        panelH = Math.min(height - 16, 300);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        if (TASKS.contains(page) && !playing()) page = "Mining";
        countOres();
        build();
    }

    /** Without a world there are only settings to change. */
    private static boolean playing() { return Minecraft.getInstance().player != null; }

    private static List<String> tasks() { return playing() ? TASKS : List.of(); }

    @Override public boolean isPauseScreen() { return parent != null && !(parent instanceof MapScreen); }

    @Override public boolean isInGameUi() { return playing(); }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }

    /** Back to the game, wherever this was opened from. */
    private void play() { minecraft.gui.setScreen(null); }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) countOres();
    }

    @Override
    public void removed() { Burrow.save(); }

    private void countOres() {
        if (!playing()) return;
        Map<String, Integer> n = new HashMap<>();
        for (List<OreScanner.Found> l : bot.scanner.found()) for (OreScanner.Found f : l) if (bot.scanner.known(f.pos())) n.merge(f.kind().label(), 1, Integer::sum);
        nearby = n;
    }

    // ---- pages ----

    private int inner() { return panelW - SIDE - PAD * 2 - 4; }

    private int viewH() { return panelH - HEAD - FOOT; }

    private void open(String p) {
        if (p.equals("Map")) {
            minecraft.gui.setScreen(parent instanceof MapScreen ? parent : new MapScreen(this));
            return;
        }
        draft = null;
        page = p;
        scroll = scrollTarget = 0;
        notice = "";
        build();
    }

    private void build() {
        controls.clear();
        clearWidgets();
        held = null;
        int end = switch (page) {
            case "Mine" -> mine();
            case "Go to" -> travel();
            case "Build" -> construct();
            case "Waypoints" -> draft == null ? places() : draft.build();
            case "PvP" -> pvp();
            case "Updates" -> updates();
            default -> options(settings.groups.get(page), 0);
        };
        contentH = end + 4;
        scrollTarget = Math.clamp(scrollTarget, 0, Math.max(0, contentH - viewH()));
    }

    private <C extends Control> C add(C c, int x, int y, int w, int h) {
        c.at(x, y, w, h);
        controls.add(c);
        if (c instanceof Control.Field f) addWidget(f.box);
        return c;
    }

    private int heading(String text, int y) {
        add(new Control.Label(() -> text, Ui.MUTED), 1, y, inner(), 9);
        return y + 13;
    }

    private int options(List<Settings.Setting<?>> list, int y) {
        for (Settings.Setting<?> s : list) {
            boolean spot = s == settings.fpsSpot;
            int h = spot ? Control.Picker.HEIGHT : 22;
            add(spot ? new Control.Picker(settings.fpsSpot, settings.fps::on) : new Control.Option(s), 0, y, inner(), h);
            y += h + 3;
        }
        return y;
    }

    private int pvp() {
        int y = 0;
        if (PvpHelp.replaced()) {
            add(new Control.Label(() -> "Respawn Anchor Help is still installed, so these are off.", Ui.BAD), 1, 0, inner(), 9);
            add(new Control.Label(() -> "Delete its jar from your mods folder to use them.", Ui.BAD), 1, 11, inner(), 9);
            y = 28;
        }
        return options(settings.groups.get(page), y);
    }

    private int updates() {
        int y = options(settings.groups.get(page), 0);
        add(new Control.Row("Burrow " + Updater.version(), Updater::status, null, null, null), 0, y, inner(), 22);
        add(new Control.Button(() -> "Check now", false, Updater::canCheck, () -> Updater.check(minecraft)), 0, y + 25, inner(), 20);
        return y + 48;
    }

    /** Where to click a setting on the open page, or null if it isn't in view. */
    public int[] find(Settings.Setting<?> setting) {
        for (Control c : controls)
            if (c instanceof Control.Option o && o.setting == setting && c.y >= scroll && c.y + c.h <= scroll + viewH())
                return new int[]{left + SIDE + PAD + c.x + c.w - 20, top + HEAD + c.y + c.h / 2 - (int) scroll};
        return null;
    }

    /** Where to click a button of the page or below it, or null. */
    public int[] button(String text) {
        for (Control c : controls) if (c instanceof Control.Button b && b.text().equals(text)) return new int[]{left + SIDE + PAD + c.x + c.w / 2, top + HEAD + c.y + c.h / 2 - (int) scroll};
        int right = left + panelW - PAD;
        for (Action a : actions()) {
            right -= BUTTON_W;
            if (a.text.equals(text)) return new int[]{right + BUTTON_W / 2, top + panelH - FOOT + 16};
            right -= 5;
        }
        return null;
    }

    /** Where to click to open a page. */
    public int[] tab(String page) {
        for (Tab t : tabs()) if (t.name.equals(page)) return new int[]{left + SIDE / 2, t.y + row() / 2};
        return null;
    }

    /** Where to click to put the FPS counter in a spot, or null if the little screen isn't in view. */
    public int[] find(Settings.Spot spot) {
        for (Control c : controls)
            if (c instanceof Control.Picker p && c.y >= scroll && c.y + c.h <= scroll + viewH())
                return new int[]{left + SIDE + PAD + p.spotX(spot) + 13, top + HEAD + p.spotY(spot) + 7 - (int) scroll};
        return null;
    }

    private int mine() {
        int cols = Math.max(2, inner() / 104), w = (inner() - (cols - 1) * 4) / cols, y = 0, i = 0;
        for (Ore o : Ore.values()) {
            add(new Control.Tile(icon(o), o.label, null, () -> nearby.getOrDefault(o.label, 0), () -> settings.ores.contains(o), () -> {
                if (!settings.ores.remove(o)) settings.ores.add(o);
            }), i % cols * (w + 4), y + i / cols * 30, w, 27);
            i++;
        }
        y += (i + cols - 1) / cols * 30 + 6;
        y = heading("Any other block", y);
        Control.Field f = add(new Control.Field(font, "obsidian", 60), 0, y, inner() - 58, 20);
        add(new Control.Button(() -> "Add", false, () -> !f.box.getValue().isBlank(), () -> {
            Block b = OreScanner.find(f.box.getValue());
            if (b == null || b == Blocks.AIR) {
                notice = "There is no block called " + f.box.getValue().trim();
                return;
            }
            settings.extraBlocks.add(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(b).toString());
            open("Mine");
            scrollTarget = scroll = 9999;
            build();
        }), inner() - 54, y, 54, 20);
        y += 24;
        for (String id : List.copyOf(settings.extraBlocks)) {
            Block b = OreScanner.find(id);
            String name = b == null ? id : b.getName().getString();
            add(new Control.Row(name, () -> nearby.getOrDefault(name, 0) + " near", null, null, () -> {
                settings.extraBlocks.remove(id);
                build();
            }), 0, y, inner(), 20);
            y += 23;
        }
        return y;
    }

    private static ItemStack icon(Ore o) {
        Item i = switch (o) {
            case DIAMOND -> Items.DIAMOND;
            case EMERALD -> Items.EMERALD;
            case DEBRIS -> Items.ANCIENT_DEBRIS;
            case GOLD -> Items.RAW_GOLD;
            case IRON -> Items.RAW_IRON;
            case LAPIS -> Items.LAPIS_LAZULI;
            case REDSTONE -> Items.REDSTONE;
            case COPPER -> Items.RAW_COPPER;
            case COAL -> Items.COAL;
            case QUARTZ -> Items.QUARTZ;
            case NETHER_GOLD -> Items.GOLD_NUGGET;
            case LOGS -> Items.OAK_LOG;
        };
        return new ItemStack(i);
    }

    private int travel() {
        int y = heading("Coordinates. Leave Y empty for any height.", 0), w = (inner() - 66) / 3;
        Control.Field fx = add(new Control.Field(font, "X", 9), 0, y, w, 20);
        Control.Field fy = add(new Control.Field(font, "Y", 5), w + 4, y, w, 20);
        Control.Field fz = add(new Control.Field(font, "Z", 9), (w + 4) * 2, y, w, 20);
        add(new Control.Button(() -> "Go", true, () -> number(fx) != null && number(fz) != null && (fy.box.getValue().isBlank() || number(fy) != null), () -> {
            int x = number(fx), z = number(fz);
            Integer h = number(fy);
            start(new TravelJob(x + (h == null ? " " : " " + h + " ") + z, x, h, z));
        }), inner() - 54, y, 54, 20);
        y = heading("Your waypoints here", y + 28);
        for (Waypoint p : bot.waypointsHere()) {
            add(new Control.Row(p.name(), () -> p.x() + " " + p.y() + " " + p.z() + ", "
                    + Math.round(Math.sqrt(minecraft.player.distanceToSqr(p.x() + 0.5, p.y(), p.z() + 0.5))) + " away", "Go",
                    () -> start(new TravelJob(p.name(), p.x(), p.y(), p.z())), null), 0, y, inner(), 20);
            y += 23;
        }
        add(new Control.Button(() -> "New or change", false, () -> true, () -> open("Waypoints")), 0, y, inner(), 20);
        return y + 23;
    }

    /** All waypoints of this world, those of the current dimension first. */
    private int places() {
        int y = 0;
        Control.Field name = add(new Control.Field(font, "Name for this spot, like Home", 24), 0, y, inner() - 58, 20);
        add(new Control.Button(() -> "Save", false, () -> !name.box.getValue().isBlank(), () -> {
            bot.saveWaypoint(name.box.getValue().trim());
            build();
        }), inner() - 54, y, 54, 20);
        add(new Control.Button(() -> "Type in the coordinates", false, () -> true, () -> {
            draft = new Draft(spot(minecraft.player.getBlockX(), minecraft.player.getBlockY(), minecraft.player.getBlockZ()), true);
            scroll = scrollTarget = 0;
            build();
        }), 0, y + 23, inner(), 20);
        y += 50;
        Map<String, List<Waypoint>> byDimension = new java.util.LinkedHashMap<>();
        String here = bot.dimension();
        byDimension.put(here, bot.waypointsHere());
        for (Waypoint p : bot.waypoints()) if (!p.dimension().equals(here)) byDimension.computeIfAbsent(p.dimension(), k -> new ArrayList<>()).add(p);
        for (var e : byDimension.entrySet()) {
            boolean near = e.getKey().equals(here);
            y = heading(dimensionName(e.getKey()) + (near ? ", where you are" : "") + (e.getValue().isEmpty() ? ": nothing saved yet" : ""), y);
            for (Waypoint p : e.getValue()) {
                add(new Control.Place(p, () -> p.x() + " " + p.y() + " " + p.z() + (near ? ", " + Ui.distance(p.distance(minecraft.player.getX(), minecraft.player.getY(), minecraft.player.getZ())) : ""), now -> {
                    settings.put(p, now);
                    build();
                }, near ? () -> start(new TravelJob(p.name(), p.x(), p.y(), p.z())) : null, () -> {
                    draft = new Draft(p, false);
                    build();
                }, () -> {
                    settings.waypoints.remove(p);
                    build();
                }), 0, y, inner(), Control.Place.HEIGHT);
                y += Control.Place.HEIGHT + 3;
            }
            y += 4;
        }
        return y;
    }

    /** A new waypoint without a name yet. */
    static Waypoint spot(int x, int y, int z) {
        return new Waypoint("", Burrow.bot().worldId(), Burrow.bot().dimension(), x, y, z, Burrow.settings().nextColor(), true, true);
    }

    static String dimensionName(String id) {
        return switch (id) {
            case "minecraft:overworld" -> "Overworld";
            case "minecraft:the_nether" -> "Nether";
            case "minecraft:the_end" -> "The End";
            default -> id.substring(id.indexOf(':') + 1).replace('_', ' ');
        };
    }

    /** The page with everything about one waypoint. */
    private final class Draft {
        private final Waypoint old;
        private final boolean isNew;
        private String name, x, y, z;
        private int color;
        private boolean map, marker, sure;
        private Control.Field fn, fx, fy, fz;

        Draft(Waypoint old, boolean isNew) {
            this.old = old;
            this.isNew = isNew;
            name = old.name();
            x = String.valueOf(old.x());
            y = String.valueOf(old.y());
            z = String.valueOf(old.z());
            color = old.color();
            map = old.map();
            marker = old.marker();
        }

        private Control.Field field(String hint, int max, String value, java.util.function.Consumer<String> to, int at, int top, int w) {
            Control.Field f = add(new Control.Field(font, hint, max), at, top, w, 20);
            f.box.setValue(value);
            f.box.setResponder(to);
            return f;
        }

        int build() {
            int at = heading("Name", 0);
            fn = field("Home", 24, name, s -> name = s, 0, at, inner());
            setFocused(fn.box); // ready to type
            at = heading("X, Y and Z", at + 26);
            int w = (inner() - 78) / 3;
            fx = field("X", 9, x, s -> x = s, 0, at, w);
            fy = field("Y", 5, y, s -> y = s, w + 4, at, w);
            fz = field("Z", 9, z, s -> z = s, (w + 4) * 2, at, w);
            add(new Control.Button(() -> "Here", false, () -> true, () -> {
                fx.box.setValue(String.valueOf(minecraft.player.getBlockX()));
                fy.box.setValue(String.valueOf(minecraft.player.getBlockY()));
                fz.box.setValue(String.valueOf(minecraft.player.getBlockZ()));
            }), inner() - 66, at, 66, 20);
            at += 26;
            add(new Control.Colors(() -> color, c -> color = c), 0, at, inner(), 20);
            at += 26;
            add(new Control.Switch("Show on the map", "You can still find it in the list when this is off.", () -> map, () -> map = !map), 0, at, inner(), 22);
            add(new Control.Switch("Show in the world", "A sign with the name and distance that you see from anywhere.", () -> marker, () -> marker = !marker), 0, at + 25, inner(), 22);
            return at + 50;
        }

        boolean ready() { return !name.isBlank() && number(fx) != null && number(fy) != null && number(fz) != null; }

        void save() {
            if (!ready()) {
                notice = name.isBlank() ? "It needs a name" : "Coordinates are whole numbers";
                return;
            }
            settings.put(isNew ? null : old, new Waypoint(name.trim(), old.world(), old.dimension(), number(fx), number(fy), number(fz), color, map, marker));
            done();
        }

        /** Only on the second click. */
        void delete() {
            if (!sure) {
                sure = true;
                return;
            }
            settings.waypoints.remove(old);
            done();
        }

        /** Back to the map if it was opened from there, otherwise to the list. */
        void done() {
            draft = null;
            notice = "";
            if (parent instanceof MapScreen) onClose();
            else BurrowScreen.this.build();
        }
    }

    /** Where to click a button of a waypoint in the list, or null. */
    public int[] find(String waypoint, String button) {
        for (Control c : controls)
            if (c instanceof Control.Place p && p.at.name().equals(waypoint) && c.y + c.h <= scroll + viewH()) {
                int[] at = p.find(button);
                return at == null ? null : new int[]{left + SIDE + PAD + at[0], top + HEAD + at[1] - (int) scroll};
            }
        return null;
    }

    private static Integer number(Control.Field f) {
        try {
            int n = Integer.parseInt(f.box.getValue().trim());
            return Math.abs((long) n) > 29_999_999 ? null : n;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private int construct() {
        int cols = Math.max(2, inner() / 104), w = (inner() - (cols - 1) * 4) / cols, y = heading("Shape", 0), i = 0;
        for (Shapes s : Shapes.values()) {
            add(new Control.Tile(icon(s), s.label, s.help, null, () -> shape == s, () -> shape = s), i % cols * (w + 4), y + i / cols * 25, w, 22);
            i++;
        }
        y = heading("Size", y + (i + cols - 1) / cols * 25 + 4);
        int n = (inner() - 12) / 4;
        add(new Control.Number("Width", 1, 48, () -> buildW, v -> buildW = v), 0, y, n, 24);
        add(new Control.Number("Height", 1, 48, () -> buildH, v -> buildH = v), n + 4, y, n, 24);
        add(new Control.Number("Length", 1, 48, () -> buildL, v -> buildL = v), (n + 4) * 2, y, n, 24);
        add(new Control.Number("Raise", -16, 16, () -> lift, v -> lift = v), (n + 4) * 3, y, n, 24);
        y = heading("Block, from your inventory", y + 31);
        Set<Block> blocks = new LinkedHashSet<>();
        for (int s = 0; s < 36; s++)
            if (minecraft.player.getInventory().getItem(s).getItem() instanceof BlockItem b) blocks.add(b.getBlock());
        if (blocks.isEmpty()) blocks.add(material);
        if (!blocks.contains(material)) material = blocks.iterator().next();
        i = 0;
        for (Block b : blocks) {
            int count = minecraft.player.getInventory().countItem(b.asItem());
            add(new Control.Tile(new ItemStack(b), b.getName().getString(), "You have " + count, null, () -> material == b, () -> material = b),
                    i % cols * (w + 4), y + i / cols * 25, w, 22);
            i++;
        }
        y += (i + cols - 1) / cols * 25 + 4;
        y = heading("Schematic files (.schem, .litematic, .nbt)", y + 4);
        Path folder = Burrow.schematics();
        for (Path p : Schematics.list(folder)) {
            add(new Control.Row(p.getFileName().toString(), () -> "", "Place", () -> {
                try {
                    Schematics.Loaded l = Schematics.load(p);
                    preview(l.blueprint());
                    if (!l.unknown().isEmpty()) minecraft.gui.hud.setOverlayMessage(Component.literal("Left out, this game doesn't have them: " + String.join(", ", l.unknown())), false);
                } catch (IOException e) {
                    notice = "Can't open it: " + e.getMessage();
                }
            }, null), 0, y, inner(), 20);
            y += 23;
        }
        add(new Control.Button(() -> "Open schematics folder", false, () -> true, () -> Blaze3D.openPath(folder)), 0, y, inner(), 20);
        return y + 23;
    }

    private static ItemStack icon(Shapes s) {
        return new ItemStack(switch (s) {
            case WALL -> Items.COBBLESTONE_WALL;
            case FLOOR -> Items.SMOOTH_STONE_SLAB;
            case ROOM -> Items.OAK_DOOR;
            case BLOCK -> Items.STONE;
            case CYLINDER -> Items.QUARTZ_PILLAR;
            case DOME -> Items.TURTLE_HELMET;
            case SPHERE -> Items.SLIME_BALL;
            case PYRAMID -> Items.SANDSTONE;
            case STAIRS -> Items.STONE_BRICK_STAIRS;
            case BRIDGE -> Items.OAK_FENCE;
            case CLEAR -> Items.TNT;
        });
    }

    private void preview(Blueprint b) {
        Burrow.preview(new Preview(b, lift));
        play();
    }

    private void start(io.github.nolanbetter.burrow.bot.Job job) {
        bot.start(job);
        play();
    }

    // ---- drawing ----

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float a) {
        Ui.frame();
        if (!playing() && page.equals("Display")) Hud.fps(g, minecraft, settings); // the game itself draws it in a world
        float in = Math.min(1, (System.currentTimeMillis() - opened) / 160F);
        int slide = Math.round((1 - in) * (1 - in) * 14);
        g.pose().pushMatrix();
        g.pose().translate(0, slide);
        scroll = Ui.follow(scroll, scrollTarget, 40);
        if (Math.abs(scrollTarget - scroll) < 0.5) scroll = scrollTarget;

        Ui.card(g, left, top, panelW, panelH, 4, Ui.WINDOW, 0xFF303846);
        Ui.round(g, left + 1, top + 1, SIDE, panelH - 2, 3, Ui.SIDE);
        side(g, mx, my);

        int cx = left + SIDE + PAD, cy = top + HEAD;
        g.text(font, title(), cx, top + 12, Ui.TEXT, false);
        String sub = notice.isEmpty() ? subtitle() : notice;
        int room = inner() - font.width(title()) - 12;
        String fitted = Ui.fit(font, sub, room);
        g.text(font, fitted, cx + inner() - font.width(fitted), top + 12, notice.isEmpty() ? Ui.MUTED : Ui.BAD, false);

        int vy = my - cy + (int) scroll, vx = mx - cx;
        boolean inside = mx >= cx && mx < cx + inner() + 6 && my >= cy && my < cy + viewH();
        g.enableScissor(cx - 1, cy - 1, cx + inner() + 1, cy + viewH());
        g.pose().pushMatrix();
        g.pose().translate(cx, cy - (int) scroll);
        String tip = null;
        for (Control c : controls) {
            if (c.y + c.h < scroll - 2 || c.y > scroll + viewH() + 2) continue;
            c.draw(g, font, inside ? vx : -999, inside ? vy : -999);
            if (inside && c.over(vx, vy)) tip = c.tip();
        }
        g.pose().popMatrix();
        g.disableScissor();
        if (contentH > viewH()) {
            int track = viewH() - 4, size = Math.max(16, track * viewH() / contentH);
            int at = (int) ((track - size) * scroll / (contentH - viewH()));
            Ui.round(g, cx + inner() + 4, cy + 1 + at, 3, size, 1, 0xFF3A4352);
        }
        foot(g, mx, my, tip);
        g.pose().popMatrix();
    }

    private String title() {
        return switch (page) {
            case "Mine" -> "What to mine";
            case "Go to" -> "Go somewhere";
            case "Build" -> "Build something";
            case "Waypoints" -> draft == null ? page : draft.isNew ? "New waypoint" : "Change waypoint";
            default -> page;
        };
    }

    private String subtitle() {
        return switch (page) {
            case "Mine" -> settings.xray.on() ? "Counts include hidden ores" : "Counts only ores you've seen";
            case "Go to" -> "You're at " + minecraft.player.blockPosition().toShortString();
            case "Waypoints" -> draft != null && !draft.old.dimension().equals(bot.dimension()) ? dimensionName(draft.old.dimension()) : "You're at " + minecraft.player.blockPosition().toShortString();
            case "Build" -> buildW + " x " + buildH + " x " + buildL;
            default -> "";
        };
    }

    private record Tab(String name, int y) {}

    private List<Tab> tabs() {
        List<Tab> out = new ArrayList<>();
        int y = top + 28, row = row();
        for (String s : tasks()) {
            out.add(new Tab(s, y));
            y += row;
        }
        y += row - 1;
        for (String s : settings.groups.keySet()) {
            out.add(new Tab(s, y));
            y += row;
        }
        return out;
    }

    /** Height of a line in the side bar. Shrinks so that everything fits on a small screen. */
    private int row() { return Math.min(18, (panelH - 32) / (tasks().size() + 1 + settings.groups.size())); }

    private void side(GuiGraphicsExtractor g, int mx, int my) {
        Ui.round(g, left + 10, top + 11, 8, 8, 2, Ui.accent());
        Ui.round(g, left + 12, top + 14, 4, 5, 1, Ui.SIDE);
        g.text(font, "Burrow", left + 23, top + 12, Ui.TEXT, false);
        int h = row() - 1;
        g.text(font, "Settings", left + 11, top + 28 + tasks().size() * row() + (h - 7) / 2, 0xFF5B6473, false);
        for (Tab t : tabs()) {
            boolean on = t.name.equals(page), hover = overTab(t, mx, my);
            if (on) Ui.round(g, left + 5, t.y, SIDE - 9, h, 3, Ui.mix(Ui.SIDE, Ui.accent(), 0.22F));
            else if (hover) Ui.round(g, left + 5, t.y, SIDE - 9, h, 3, Ui.CARD);
            if (on) Ui.round(g, left + 5, t.y + (h - 8) / 2, 2, 8, 0, Ui.accent());
            g.text(font, t.name, left + 12, t.y + (h - 7) / 2, on || hover ? Ui.TEXT : Ui.MUTED, false);
        }
    }

    private boolean overTab(Tab t, double mx, double my) { return mx >= left + 5 && mx < left + SIDE - 3 && my >= t.y && my < t.y + row() - 1; }

    private record Action(String text, boolean primary, Runnable run) {}

    private List<Action> actions() {
        List<Action> out = new ArrayList<>();
        if (draft != null) {
            out.add(new Action("Save", true, draft::save));
            out.add(new Action("Cancel", false, draft::done));
            if (!draft.isNew) out.add(new Action(draft.sure ? "Really?" : "Delete", false, draft::delete));
        } else if (bot.job() != null) {
            out.add(new Action("Stop", false, () -> bot.stop("Stopped")));
            if (bot.paused()) out.add(new Action("Continue", true, () -> {
                bot.resume();
                play();
            }));
            else out.add(new Action("Pause", true, () -> bot.pause("Paused")));
        } else if (parent != null && (!TASKS.contains(page) || parent instanceof MapScreen)) {
            out.add(new Action("Done", true, this::onClose));
        } else if (page.equals("Build")) {
            out.add(new Action("Place it", true, () -> preview(Blueprint.shape(shape, buildW, buildH, buildL, material))));
        } else if (!List.of("Go to", "Waypoints", "Updates").contains(page) && (!settings.ores.isEmpty() || !settings.extraBlocks.isEmpty())) {
            out.add(new Action("Start mining", true, () -> start(new MineJob())));
        }
        return out;
    }

    private static final int BUTTON_W = 78;

    private void foot(GuiGraphicsExtractor g, int mx, int my, String tip) {
        int y = top + panelH - FOOT, x = left + SIDE + PAD, right = left + panelW - PAD;
        g.fill(left + SIDE + 1, y, left + panelW - 1, y + 1, Ui.LINE);
        for (Action a : actions()) {
            right -= BUTTON_W;
            boolean hover = mx >= right && mx < right + BUTTON_W && my >= y + 7 && my < y + 26;
            int fill = a.primary ? (hover ? Ui.mix(Ui.accent(), 0xFFFFFFFF, 0.25F) : Ui.accent()) : hover ? Ui.CARD_HOVER : Ui.CARD;
            Ui.card(g, right, y + 7, BUTTON_W, 19, 3, fill, a.primary ? fill : Ui.LINE);
            g.text(font, a.text, right + (BUTTON_W - font.width(a.text)) / 2, y + 13, a.primary ? Ui.DARK_TEXT : Ui.TEXT, false);
            right -= 5;
        }
        int room = right - x - 4;
        if (tip == null) {
            g.text(font, Ui.fit(font, playing() ? bot.status() : "Changes are saved by themselves", room), x, y + 13, Ui.MUTED, false);
            return;
        }
        var lines = font.split(Component.literal(tip), room);
        if (lines.size() > 2 && tip.endsWith(Control.RESET)) lines = font.split(Component.literal(tip.substring(0, tip.length() - Control.RESET.length())), room);
        int ty = y + (lines.size() > 1 ? 7 : 13);
        for (int i = 0; i < Math.min(2, lines.size()); i++) g.text(font, lines.get(i), x, ty + i * 10, Ui.MUTED, false);
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean twice) {
        double mx = e.x(), my = e.y();
        int cx = left + SIDE + PAD, cy = top + HEAD, foot = top + panelH - FOOT;
        boolean main = e.button() == InputConstants.MOUSE_BUTTON_LEFT;
        if (!main && e.button() != InputConstants.MOUSE_BUTTON_RIGHT) return true;
        if (main) for (Tab t : tabs())
            if (overTab(t, mx, my)) {
                Ui.clickSound();
                open(t.name);
                return true;
            }
        int right = left + panelW - PAD;
        if (main) for (Action a : actions()) {
            right -= BUTTON_W;
            if (mx >= right && mx < right + BUTTON_W && my >= foot + 7 && my < foot + 26) {
                Ui.clickSound();
                a.run.run();
                return true;
            }
            right -= 5;
        }
        setFocused(null);
        if (my < cy || my >= foot) return true;
        double vx = mx - cx, vy = my - cy + scroll;
        for (Control c : List.copyOf(controls)) {
            if (!c.over(vx, vy)) continue;
            if (!main && !c.resets()) return true; // the right button only resets settings
            if (c instanceof Control.Field f) {
                setFocused(f.box);
                f.press(new MouseButtonEvent(vx, vy, e.buttonInfo()), twice);
                return true;
            }
            if (c.click(vx, vy, e.button())) held = c;
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (held != null) held.drag(e.x() - left - SIDE - PAD);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        held = null;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        double vx = mx - left - SIDE - PAD, vy = my - top - HEAD + scroll;
        for (Control c : controls)
            if (c instanceof Control.Number n && n.over(vx, vy)) {
                n.nudge(sy > 0 ? 1 : -1);
                return true;
            }
        scrollTarget = Math.clamp(scrollTarget - sy * 28, 0, Math.max(0, contentH - viewH()));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (draft != null && (e.key() == InputConstants.KEY_RETURN || e.key() == InputConstants.KEY_ESCAPE)) {
            if (e.key() == InputConstants.KEY_RETURN) draft.save();
            else draft.done();
            return true;
        }
        if (getFocused() == null && Burrow.menuKey.matches(e)) {
            onClose();
            return true;
        }
        return super.keyPressed(e);
    }
}
