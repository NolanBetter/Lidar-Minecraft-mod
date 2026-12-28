package io.github.nolanbetter.burrow.ui;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.nolanbetter.burrow.Burrow;
import io.github.nolanbetter.burrow.bot.Bot;
import io.github.nolanbetter.burrow.bot.TravelJob;
import io.github.nolanbetter.burrow.core.MapRegion;
import io.github.nolanbetter.burrow.core.Path;
import io.github.nolanbetter.burrow.core.Pos;
import io.github.nolanbetter.burrow.core.Settings;
import io.github.nolanbetter.burrow.core.Settings.Waypoint;
import io.github.nolanbetter.burrow.map.WorldMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/** Every place you have been, with your waypoints. Click a spot to save it or to go there. */
public final class MapScreen extends Screen {
    private static final int EDGE = 8, CARD_W = 150, BACK = 0xFF0B0D11;
    private static final float INSET = 0.02F / MapRegion.SIZE;
    private static final double NEAREST = 8, FARTHEST = 0.1;

    /** Pixels of the menu per block. Remembered between openings. */
    private static double zoomTarget = 1;

    private final Screen parent;
    private final Bot bot = Burrow.bot();
    private final Settings settings = Burrow.settings();
    private final MapPictures pictures = new MapPictures();
    private final List<Control> buttons = new ArrayList<>(), choices = new ArrayList<>();
    /** The block in the middle of the screen. */
    private double x, z, zoom = zoomTarget;
    /** While zooming, the place under the mouse stays where it is. */
    private double heldX, heldZ, heldAtX, heldAtY;
    private boolean following = true;
    private boolean pressed, dragged;
    private double pressX, pressY;
    /** What was clicked: a waypoint, or a spot without a name. Null if nothing. */
    private Waypoint chosen;

    /** @param parent where to go back to, null for the game */
    public MapScreen(Screen parent) {
        super(Component.literal("Map"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        buttons.clear();
        int right = width - EDGE, bottom = height - EDGE;
        buttons.add(new Control.Button(() -> "Close", true, () -> true, this::onClose).at(right - 50, EDGE, 50, 18));
        buttons.add(new Control.Button(() -> "Waypoints", false, () -> true, () -> {
            BurrowScreen s = new BurrowScreen(this);
            BurrowScreen.show("Waypoints");
            minecraft.gui.setScreen(s);
        }).at(right - 120, EDGE, 66, 18));
        buttons.add(new Control.Button(() -> "+", false, () -> zoomTarget < NEAREST, () -> zoom(2, width / 2.0, height / 2.0)).at(right - 18, bottom - 62, 18, 18));
        buttons.add(new Control.Button(() -> "-", false, () -> zoomTarget > FARTHEST, () -> zoom(0.5, width / 2.0, height / 2.0)).at(right - 18, bottom - 41, 18, 18));
        buttons.add(new Control.Button(() -> "Find me", false, () -> !following, () -> following = true).at(right - 50, bottom - 18, 50, 18));
        choose(chosen);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public boolean isInGameUi() { return true; }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public void removed() {
        pictures.close();
        Burrow.save();
    }

    @Override public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float a) { g.fill(0, 0, width, height, BACK); }

    // ---- places on the screen ----

    private double toX(double block) { return width / 2.0 + (block - x) * zoom; }

    private double toY(double block) { return height / 2.0 + (block - z) * zoom; }

    private double blockX(double at) { return x + (at - width / 2.0) / zoom; }

    private double blockZ(double at) { return z + (at - height / 2.0) / zoom; }

    /** Where to click for a block, for the tests. */
    public double[] find(int bx, int bz) { return new double[]{toX(bx + 0.5), toY(bz + 0.5)}; }

    /** Where to click for a button, for the tests. Null if there is none with this text. */
    public int[] find(String button) {
        for (List<Control> l : List.of(choices, buttons))
            for (Control c : l) if (c instanceof Control.Button b && b.text().equals(button)) return new int[]{c.x + c.w / 2, c.y + c.h / 2};
        return null;
    }

    private void zoom(double by, double atX, double atY) {
        double to = Math.clamp(zoomTarget * by, FARTHEST, NEAREST);
        if (to == zoomTarget) return;
        zoomTarget = to;
        heldX = blockX(atX);
        heldZ = blockZ(atY);
        heldAtX = atX;
        heldAtY = atY;
    }

    private void move() {
        if (Math.abs(zoom / zoomTarget - 1) > 0.002) {
            zoom = Math.exp(Ui.follow(Math.log(zoom), Math.log(zoomTarget), 55));
            if (Math.abs(zoom / zoomTarget - 1) <= 0.002) zoom = zoomTarget;
            x = heldX - (heldAtX - width / 2.0) / zoom;
            z = heldZ - (heldAtY - height / 2.0) / zoom;
        }
        if (following) {
            double px = minecraft.player.getX(), pz = minecraft.player.getZ();
            boolean first = x == 0 && z == 0;
            x = first ? px : Ui.follow(x, px, 60);
            z = first ? pz : Ui.follow(z, pz, 60);
        }
    }

    // ---- drawing ----

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float a) {
        if (minecraft.player == null) return;
        Ui.frame();
        move();
        ground(g);
        if (settings.showPath.on() && bot.path() != null) route(g);
        waypoints(g, mx, my);
        me(g, a);
        if (chosen != null) card(g, mx, my);
        bar(g, mx, my);
        for (Control c : buttons) c.draw(g, font, mx, my);
    }

    private void ground(GuiGraphicsExtractor g) {
        WorldMap map = WorldMap.current();
        if (map == null) return;
        pictures.frame();
        boolean far = zoom * minecraft.getWindow().getGuiScale() < 0.6;
        int s = MapRegion.SIZE, b = MapRegion.BITS;
        for (int tz = Mth.floor(blockZ(0)) >> b; tz <= Mth.floor(blockZ(height)) >> b; tz++)
            for (int tx = Mth.floor(blockX(0)) >> b; tx <= Mth.floor(blockX(width)) >> b; tx++) {
                WorldMap.Tile t = map.tile(tx, tz);
                Identifier picture = t == null ? null : pictures.of(map, t, far);
                if (picture == null) continue;
                double left = snap(toX((double) tx * s)), top = snap(toY((double) tz * s));
                g.pose().pushMatrix();
                g.pose().translate((float) left, (float) top);
                g.pose().scale((float) (snap(toX((tx + 1.0) * s)) - left) / s, (float) (snap(toY((tz + 1.0) * s)) - top) / s);
                g.blit(picture, 0, 0, s, s, INSET, 1 - INSET, INSET, 1 - INSET);
                g.pose().popMatrix();
            }
    }

    /** To whole pixels of the screen, so that there is no line between two pieces. */
    private double snap(double v) { return Math.round(v * minecraft.getWindow().getGuiScale()) / (double) minecraft.getWindow().getGuiScale(); }

    private void route(GuiGraphicsExtractor g) {
        Path p = bot.path();
        int lastX = Integer.MIN_VALUE, lastY = 0;
        for (int i = bot.pathIndex(); i < p.steps().size(); i++) {
            long to = p.steps().get(i).to();
            int px = (int) Math.round(toX(Pos.x(to) + 0.5)), py = (int) Math.round(toY(Pos.z(to) + 0.5));
            if (px == lastX && py == lastY || px < 0 || py < 0 || px > width || py > height) continue;
            g.fill(px, py, px + 2, py + 2, Ui.accent());
            lastX = px;
            lastY = py;
        }
    }

    private Waypoint under(double mx, double my) {
        Waypoint best = null;
        double nearest = 8;
        for (Waypoint p : bot.waypointsHere()) {
            double d = Math.hypot(toX(p.x() + 0.5) - mx, toY(p.z() + 0.5) - my);
            if (p.map() && d < nearest) {
                nearest = d;
                best = p;
            }
        }
        return best;
    }

    private void waypoints(GuiGraphicsExtractor g, int mx, int my) {
        Waypoint hot = overUi(mx, my) ? null : under(mx, my);
        List<int[]> taken = new ArrayList<>();
        for (Waypoint p : bot.waypointsHere()) {
            int px = (int) Math.round(toX(p.x() + 0.5)), py = (int) Math.round(toY(p.z() + 0.5));
            if (!p.map() || px < -80 || py < -20 || px > width + 80 || py > height + 20) continue;
            Ui.pin(g, px, py, p == hot || p == chosen ? 5 : 4, 0xFF000000 | p.color());
            int w = font.width(p.name()) + 8;
            if (!Marks.claim(taken, px, py, w)) continue;
            Ui.round(g, px - w / 2, py + 8, w, 13, 2, p == hot ? 0xF0252C37 : 0xC0111419);
            g.text(font, p.name(), px - w / 2 + 4, py + 11, Ui.TEXT, false);
        }
        if (chosen != null && chosen.name().isEmpty()) Ui.pin(g, (int) Math.round(toX(chosen.x() + 0.5)), (int) Math.round(toY(chosen.z() + 0.5)), 3, 0xFFFFFFFF);
    }

    /** An arrow that points where you look. */
    private void me(GuiGraphicsExtractor g, float a) {
        g.pose().pushMatrix();
        g.pose().translate((float) toX(minecraft.player.getX()), (float) toY(minecraft.player.getZ()));
        g.pose().rotate((float) Math.toRadians(minecraft.player.getViewYRot(a) + 180));
        arrow(g, 6, 0xFF101318);
        arrow(g, 4, 0xFFFFFFFF);
        g.pose().popMatrix();
    }

    private static void arrow(GuiGraphicsExtractor g, int r, int color) {
        for (int i = -r; i <= r; i++) {
            int half = (i + r) / 2 + 1, notch = Math.max(0, i - r / 2);
            g.fill(-half, i, -notch, i + 1, color);
            g.fill(notch, i, half, i + 1, color);
        }
    }

    /** What you can do with the place you clicked. */
    private void card(GuiGraphicsExtractor g, int mx, int my) {
        boolean spot = chosen.name().isEmpty();
        int px = (int) Math.round(toX(chosen.x() + 0.5)), py = (int) Math.round(toY(chosen.z() + 0.5)), h = 52;
        int cx = Math.clamp(px - CARD_W / 2, EDGE, width - CARD_W - EDGE), cy = py + (spot ? 9 : 25);
        if (cy + h > height - EDGE) cy = py - h - 9;
        cy = Math.clamp(cy, EDGE + 22, height - h - EDGE);
        Ui.card(g, cx, cy, CARD_W, h, 4, Ui.WINDOW, spot ? 0xFF303846 : 0xFF000000 | chosen.color());
        String at = chosen.x() + " " + chosen.y() + " " + chosen.z();
        String away = Ui.distance(chosen.distance(minecraft.player.getX(), minecraft.player.getY(), minecraft.player.getZ()));
        g.text(font, Ui.fit(font, spot ? at : chosen.name(), CARD_W - 16 - (spot ? font.width(away) + 6 : 0)), cx + 8, cy + 7, Ui.TEXT, false);
        if (spot) g.text(font, away, cx + CARD_W - 8 - font.width(away), cy + 7, Ui.MUTED, false);
        g.text(font, Ui.fit(font, spot ? "Save it or walk there" : at + ", " + away, CARD_W - 16), cx + 8, cy + 18, Ui.MUTED, false);
        int spare = CARD_W - 16 + 4, bx = cx + 8;
        for (Control c : choices) spare -= font.width(((Control.Button) c).text()) + 4;
        for (Control c : choices) {
            int w = font.width(((Control.Button) c).text()) + spare / choices.size();
            c.at(bx, cy + 30, w, 16).draw(g, font, mx, my);
            bx += w + 4;
        }
        cardX = cx;
        cardY = cy;
    }

    private int cardX, cardY;

    private boolean overUi(double mx, double my) {
        if (chosen != null && mx >= cardX && my >= cardY && mx < cardX + CARD_W && my < cardY + 52) return true;
        for (Control c : buttons) if (c.over(mx, my)) return true;
        return false;
    }

    private void bar(GuiGraphicsExtractor g, int mx, int my) {
        String title = BurrowScreen.dimensionName(bot.dimension());
        Ui.card(g, EDGE, EDGE, font.width(title) + 31, 18, 4, Ui.WINDOW, 0xFF303846);
        Ui.round(g, EDGE + 7, EDGE + 5, 8, 8, 2, Ui.accent());
        Ui.round(g, EDGE + 9, EDGE + 8, 4, 5, 1, Ui.SIDE);
        g.text(font, title, EDGE + 21, EDGE + 6, Ui.TEXT, false);

        int bx = Mth.floor(blockX(mx)), bz = Mth.floor(blockZ(my));
        Integer y = WorldMap.current() == null ? null : WorldMap.current().height(bx, bz);
        String s = "X " + bx + (y == null ? "" : "  Y " + y) + "  Z " + bz, hint = "Click a spot to save it";
        int w = font.width(s) + 16, room = width - 2 * EDGE - 58 - w - 12;
        Ui.card(g, EDGE, height - EDGE - 18, w, 18, 4, Ui.WINDOW, 0xFF303846);
        g.text(font, s, EDGE + 8, height - EDGE - 12, Ui.TEXT, false);
        if (chosen == null && font.width(hint) <= room) {
            Ui.round(g, EDGE + w + 6, height - EDGE - 18, font.width(hint) + 12, 18, 3, 0xA0111419);
            g.text(font, hint, EDGE + w + 12, height - EDGE - 12, Ui.MUTED, false);
        }
    }

    // ---- input ----

    private void choose(Waypoint p) {
        chosen = p;
        choices.clear();
        if (p == null) return;
        boolean spot = p.name().isEmpty();
        Control go = new Control.Button(() -> "Go", !spot, () -> true, () -> {
            bot.start(spot ? new TravelJob(p.x() + " " + p.z(), p.x(), null, p.z()) : new TravelJob(p.name(), p.x(), p.y(), p.z()));
            minecraft.gui.setScreen(null);
        });
        if (spot) {
            choices.add(new Control.Button(() -> "Save waypoint", true, () -> true, () -> edit(p, true)));
            choices.add(go);
        } else {
            choices.add(go);
            choices.add(new Control.Button(() -> "Edit", false, () -> true, () -> edit(p, false)));
            choices.add(new Control.Button(() -> "Hide", false, () -> true, () -> {
                settings.put(p, p.show(false, p.marker()));
                choose(null);
            }));
        }
    }

    private void edit(Waypoint p, boolean isNew) {
        choose(null);
        minecraft.gui.setScreen(BurrowScreen.edit(this, p, isNew));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean twice) {
        for (List<Control> l : List.of(chosen == null ? List.<Control>of() : List.copyOf(choices), List.copyOf(buttons)))
            for (Control c : l) if (c.over(e.x(), e.y())) return c.click(e.x(), e.y(), e.button());
        if (overUi(e.x(), e.y())) return true;
        pressed = true;
        dragged = false;
        pressX = e.x();
        pressY = e.y();
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (!pressed) return true;
        if (!dragged && Math.hypot(e.x() - pressX, e.y() - pressY) < 3) return true;
        if (!dragged) {
            dx = e.x() - pressX;
            dy = e.y() - pressY;
        }
        dragged = true;
        following = false;
        zoomTarget = zoom;
        x -= dx / zoom;
        z -= dy / zoom;
        return true;
    }

    /** A click that wasn't a drag picks what is there. */
    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (!pressed) return true;
        pressed = false;
        if (dragged) return true;
        Waypoint p = under(e.x(), e.y());
        if (p == null && chosen == null) {
            int bx = Mth.floor(blockX(e.x())), bz = Mth.floor(blockZ(e.y()));
            Integer ground = WorldMap.current() == null ? null : WorldMap.current().height(bx, bz);
            p = BurrowScreen.spot(bx, ground == null ? minecraft.player.getBlockY() : ground + 1, bz);
        }
        choose(p); // with something chosen, a click next to it only closes the card
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (sy != 0) zoom(Math.pow(2, Math.clamp(sy, -2, 2) / 2), following ? width / 2.0 : mx, following ? height / 2.0 : my);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (Burrow.mapKey.matches(e)) {
            minecraft.gui.setScreen(null);
            return true;
        }
        if (e.key() == InputConstants.KEY_ESCAPE && chosen != null) {
            choose(null);
            return true;
        }
        return super.keyPressed(e);
    }
}
