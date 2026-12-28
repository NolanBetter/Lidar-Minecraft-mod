package io.github.nolanbetter.burrow.ui;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.nolanbetter.burrow.core.Settings;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** One element of a menu page. Positions are relative to the page. */
abstract class Control {
    int x, y, w, h;
    static final float GLOW = 100, SWITCH = 220, SLIDE = 45;
    static final String RESET = " Right-click to reset.";

    /** Runs from 0 to 1 while hovered or on, for soft transitions. Below 0: not drawn yet. */
    private float glow, state = -1;
    private double slid = -1;

    Control at(int x, int y, int w, int h) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        return this;
    }

    boolean over(double mx, double my) { return mx >= x && my >= y && mx < x + w && my < y + h; }

    abstract void draw(GuiGraphicsExtractor g, Font font, int mx, int my);

    /** @return true if the click was used */
    boolean click(double mx, double my, int button) { return false; }

    void drag(double mx) {}

    String tip() { return null; }

    /** Whether a right click puts it back to normal. */
    boolean resets() { return false; }

    float glow(boolean hover) { return glow = Ui.fade(glow, hover, GLOW); }

    /** Doesn't move when the page has just opened, only after a change. */
    float state(boolean on) { return Ui.ease(state = state < 0 ? (on ? 1 : 0) : Ui.fade(state, on, SWITCH)); }

    /** The same for a slider, from 0 to 1. */
    float slid(double to) { return (float) (slid = slid < 0 ? to : Ui.follow(slid, to, SLIDE)); }

    /** The white part of a slider, between the pixels if need be. */
    private static void knob(GuiGraphicsExtractor g, float x, int y, int w, int h, int r, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        Ui.round(g, 0, 0, w, h, r, color);
        g.pose().popMatrix();
    }

    /** @param s from 0 (off) to 1 (on) */
    private static void toggle(GuiGraphicsExtractor g, int x, int y, float s) {
        Ui.round(g, x, y, 22, 12, 4, Ui.mix(0xFF3A4250, Ui.accent(), s));
        int wide = 8 + Math.round(12 * s * (1 - s)); // stretches a little on the way
        knob(g, x + 2 + s * (18 - wide), y + 2, wide, 8, 3, Ui.mix(0xFFB4BCC9, 0xFFFFFFFF, s));
    }

    // ---- kinds ----

    static final class Label extends Control {
        private final Supplier<String> text;
        private final int color;

        Label(Supplier<String> text, int color) {
            this.text = text;
            this.color = color;
        }

        @Override void draw(GuiGraphicsExtractor g, Font f, int mx, int my) { g.text(f, Ui.fit(f, text.get(), w), x, y, color, false); }
    }

    static final class Button extends Control {
        private final Supplier<String> text;
        private final Runnable action;
        private final boolean primary;
        private final BooleanSupplier enabled;

        Button(Supplier<String> text, boolean primary, BooleanSupplier enabled, Runnable action) {
            this.text = text;
            this.primary = primary;
            this.enabled = enabled;
            this.action = action;
        }

        String text() { return text.get(); }

        @Override
        void draw(GuiGraphicsExtractor g, Font f, int mx, int my) {
            boolean on = enabled.getAsBoolean();
            float t = glow(on && over(mx, my));
            int fill = !on ? Ui.CARD : primary ? Ui.mix(Ui.accent(), 0xFFFFFFFF, t * 0.25F) : Ui.mix(Ui.CARD, Ui.CARD_HOVER, t);
            Ui.card(g, x, y, w, h, 3, fill, primary && on ? fill : Ui.mix(Ui.LINE, Ui.accent(), t * 0.6F));
            String s = Ui.fit(f, text.get(), w - 6);
            g.text(f, s, x + (w - f.width(s)) / 2, y + (h - 7) / 2, !on ? 0xFF5B6473 : primary ? Ui.DARK_TEXT : Ui.TEXT, false);
        }

        @Override
        boolean click(double mx, double my, int button) {
            if (!enabled.getAsBoolean()) return true;
            Ui.clickSound();
            action.run();
            return true;
        }
    }

    /** Card with an item icon that can be switched on and off. */
    static final class Tile extends Control {
        private final ItemStack icon;
        private final String label, tip;
        private final IntSupplier count;
        private final BooleanSupplier on;
        private final Runnable action;

        Tile(ItemStack icon, String label, String tip, IntSupplier count, BooleanSupplier on, Runnable action) {
            this.icon = icon;
            this.label = label;
            this.tip = tip;
            this.count = count;
            this.on = on;
            this.action = action;
        }

        @Override
        void draw(GuiGraphicsExtractor g, Font f, int mx, int my) {
            float s = state(on.getAsBoolean()), t = glow(over(mx, my));
            int fill = Ui.mix(Ui.mix(Ui.CARD, Ui.CARD_HOVER, t), Ui.mix(Ui.CARD, Ui.accent(), 0.2F), s);
            Ui.card(g, x, y, w, h, 3, fill, Ui.mix(Ui.LINE, Ui.accent(), Math.max(s, t * 0.4F)));
            g.fakeItem(icon, x + 4, y + (h - 16) / 2);
            int n = count == null ? -1 : count.getAsInt();
            int ty = n > 0 ? y + h / 2 - 9 : y + (h - 7) / 2;
            g.text(f, Ui.fit(f, label, w - 26), x + 23, ty, Ui.mix(Ui.MUTED, Ui.TEXT, Math.max(s, t)), false);
            if (n > 0) g.text(f, Ui.fit(f, n + " near", w - 26), x + 23, ty + 10, Ui.mix(0xFF667085, Ui.accent(), s), false);
        }

        @Override
        boolean click(double mx, double my, int button) {
            Ui.clickSound();
            action.run();
            return true;
        }

        @Override String tip() { return tip; }
    }

    static final class Option extends Control {
        final Settings.Setting<?> setting;
        private boolean dragging;

        Option(Settings.Setting<?> setting) { this.setting = setting; }

        private static final int CHOICE_W = 126;

        private int knobX() { return x + w - 104; }

        @Override
        void draw(GuiGraphicsExtractor g, Font f, int mx, int my) {
            boolean hover = over(mx, my);
            float t = glow(hover);
            Ui.card(g, x, y, w, h, 3, Ui.mix(Ui.CARD, Ui.CARD_HOVER, t), Ui.LINE);
            int control = setting instanceof Settings.Toggle ? 34 : setting instanceof Settings.Choice ? 134 : 112;
            g.text(f, Ui.fit(f, setting.name, w - control - 10), x + 8, y + (h - 7) / 2, Ui.TEXT, false);
            switch (setting) {
                case Settings.Toggle b -> toggle(g, x + w - 30, y + (h - 12) / 2, state(b.on()));
                case Settings.Slider d -> {
                    float v = slid((d.num() - d.min) / (d.max - d.min));
                    String s = d.text();
                    g.text(f, s, x + w - 8 - f.width(s), y + 4, Ui.accent(), false);
                    int bx = knobX(), by = y + h - 7;
                    Ui.bar(g, bx, by, 96, 3, v, Ui.accent());
                    knob(g, bx + v * 90, by - 2, 6, 7, 2, 0xFFFFFFFF);
                }
                case Settings.Choice<?> c -> {
                    int bx = x + w - 4 - CHOICE_W;
                    Ui.round(g, bx, y + 3, CHOICE_W, h - 6, 2, 0xFF11151B);
                    g.text(f, "<", bx + 4, y + (h - 7) / 2, mx < bx + CHOICE_W / 2 && hover ? Ui.accent() : Ui.MUTED, false);
                    g.text(f, ">", bx + CHOICE_W - 9, y + (h - 7) / 2, mx >= bx + CHOICE_W / 2 && hover ? Ui.accent() : Ui.MUTED, false);
                    String s = Ui.fit(f, c.get().toString(), CHOICE_W - 24);
                    g.text(f, s, bx + (CHOICE_W - f.width(s)) / 2, y + (h - 7) / 2, Ui.TEXT, false);
                }
                default -> {}
            }
        }

        @Override
        boolean click(double mx, double my, int button) {
            if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
                setting.reset();
                Ui.clickSound();
                return true;
            }
            switch (setting) {
                case Settings.Toggle b -> {
                    b.set(!b.get());
                    Ui.clickSound();
                }
                case Settings.Choice<?> c -> {
                    c.next(mx >= x + w - 4 - CHOICE_W && mx < x + w - 4 - CHOICE_W / 2 ? -1 : 1);
                    Ui.clickSound();
                }
                case Settings.Slider d -> {
                    dragging = mx >= knobX() - 6;
                    drag(mx);
                }
                default -> {}
            }
            return true;
        }

        @Override
        void drag(double mx) {
            if (dragging && setting instanceof Settings.Slider d) d.set(d.min + Math.clamp((mx - knobX()) / 96, 0, 1) * (d.max - d.min));
        }

        @Override boolean resets() { return true; }

        @Override String tip() { return setting.help + RESET; }
    }

    /** A little screen with a spot at each edge to click on. */
    static final class Picker extends Control {
        static final int HEIGHT = 50;
        private static final int W = 78, H = 42, CELL_W = 26, CELL_H = 14;

        final Settings.Choice<Settings.Spot> setting;
        private final BooleanSupplier used;

        Picker(Settings.Choice<Settings.Spot> setting, BooleanSupplier used) {
            this.setting = setting;
            this.used = used;
        }

        int spotX(Settings.Spot s) { return x + w - W - 4 + s.col * CELL_W; }

        int spotY(Settings.Spot s) { return y + 4 + s.row * CELL_H; }

        private boolean on(Settings.Spot s, double mx, double my) {
            return mx >= spotX(s) && mx < spotX(s) + CELL_W && my >= spotY(s) && my < spotY(s) + CELL_H;
        }

        @Override
        void draw(GuiGraphicsExtractor g, Font f, int mx, int my) {
            Ui.card(g, x, y, w, h, 3, Ui.mix(Ui.CARD, Ui.CARD_HOVER, glow(over(mx, my))), Ui.LINE);
            g.text(f, Ui.fit(f, setting.name, w - W - 20), x + 8, y + 14, Ui.TEXT, false);
            float s = state(used.getAsBoolean());
            int accent = Ui.mix(Ui.MUTED, Ui.accent(), s);
            g.text(f, Ui.fit(f, setting.get().toString(), w - W - 20), x + 8, y + 27, accent, false);
            Ui.card(g, x + w - W - 4, y + 4, W, H, 3, 0xFF11151B, 0xFF3A4352);
            for (Settings.Spot p : setting.options) {
                boolean chosen = p == setting.get(), hover = on(p, mx, my);
                Ui.round(g, spotX(p) + 5, spotY(p) + 4, CELL_W - 10, CELL_H - 8, 2, chosen ? accent : hover ? Ui.MUTED : 0xFF2A313D);
            }
        }

        @Override
        boolean click(double mx, double my, int button) {
            if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
                setting.reset();
                Ui.clickSound();
                return true;
            }
            for (Settings.Spot p : setting.options)
                if (on(p, mx, my)) {
                    setting.set(p);
                    Ui.clickSound();
                }
            return true;
        }

        @Override boolean resets() { return true; }

        @Override String tip() { return setting.help + RESET; }
    }

    /** Whole number with a slider, for build sizes. */
    static final class Number extends Control {
        private final String label;
        private final int min, max;
        private final IntSupplier get;
        private final java.util.function.IntConsumer set;

        Number(String label, int min, int max, IntSupplier get, java.util.function.IntConsumer set) {
            this.label = label;
            this.min = min;
            this.max = max;
            this.get = get;
            this.set = set;
        }

        @Override
        void draw(GuiGraphicsExtractor g, Font f, int mx, int my) {
            Ui.card(g, x, y, w, h, 3, Ui.mix(Ui.CARD, Ui.CARD_HOVER, glow(over(mx, my))), Ui.LINE);
            g.text(f, label, x + 6, y + 4, Ui.MUTED, false);
            String s = String.valueOf(get.getAsInt());
            g.text(f, s, x + w - 6 - f.width(s), y + 4, Ui.TEXT, false);
            float v = slid((double) (get.getAsInt() - min) / (max - min));
            Ui.bar(g, x + 6, y + h - 7, w - 12, 3, v, Ui.accent());
            knob(g, x + 6 + v * (w - 18), y + h - 9, 6, 7, 2, 0xFFFFFFFF);
        }

        @Override
        boolean click(double mx, double my, int button) {
            drag(mx);
            return true;
        }

        @Override void drag(double mx) { set.accept((int) Math.round(min + Math.clamp((mx - x - 9) / (w - 18), 0, 1) * (max - min))); }

        @Override String tip() { return "Drag, or scroll over it for single steps."; }

        void nudge(int by) { set.accept(Math.clamp(get.getAsInt() + by, min, max)); }
    }

    static final class Field extends Control {
        final EditBox box;

        Field(Font font, String hint, int maxLength) {
            box = new EditBox(font, 50, 10, Component.literal(hint));
            box.setBordered(false);
            box.setMaxLength(maxLength);
            box.setHint(Component.literal(hint).withColor(0x667085));
            box.setTextShadow(false);
            box.setTextColor(Ui.TEXT);
        }

        @Override
        void draw(GuiGraphicsExtractor g, Font f, int mx, int my) {
            Ui.card(g, x, y, w, h, 3, 0xFF0E1116, box.isFocused() ? Ui.accent() : Ui.mix(Ui.LINE, Ui.accent(), glow(over(mx, my)) * 0.5F));
            box.setX(x + 6);
            box.setY(y + (h - 8) / 2);
            box.setWidth(w - 12);
            box.extractRenderState(g, mx, my, 0);
        }

        void press(MouseButtonEvent e, boolean twice) { box.onClick(e, twice); }
    }

    /** A switch for something that isn't a setting. */
    static final class Switch extends Control {
        private final String label, help;
        private final BooleanSupplier on;
        private final Runnable flip;

        Switch(String label, String help, BooleanSupplier on, Runnable flip) {
            this.label = label;
            this.help = help;
            this.on = on;
            this.flip = flip;
        }

        @Override
        void draw(GuiGraphicsExtractor g, Font f, int mx, int my) {
            Ui.card(g, x, y, w, h, 3, Ui.mix(Ui.CARD, Ui.CARD_HOVER, glow(over(mx, my))), Ui.LINE);
            g.text(f, Ui.fit(f, label, w - 44), x + 8, y + (h - 7) / 2, Ui.TEXT, false);
            toggle(g, x + w - 30, y + (h - 12) / 2, state(on.getAsBoolean()));
        }

        @Override
        boolean click(double mx, double my, int button) {
            flip.run();
            Ui.clickSound();
            return true;
        }

        @Override String tip() { return help; }
    }

    /** A row of colours, one of them chosen. */
    static final class Colors extends Control {
        private final IntSupplier get;
        private final java.util.function.IntConsumer set;

        Colors(IntSupplier get, java.util.function.IntConsumer set) {
            this.get = get;
            this.set = set;
        }

        private int cell() { return w / Settings.COLORS.length; }

        @Override
        void draw(GuiGraphicsExtractor g, Font f, int mx, int my) {
            for (int i = 0; i < Settings.COLORS.length; i++) {
                int c = Settings.COLORS[i], cx = x + i * cell();
                boolean on = c == get.getAsInt(), hover = over(mx, my) && (mx - x) / cell() == i;
                Ui.card(g, cx, y, cell() - 3, h, 3, on || hover ? Ui.CARD_HOVER : Ui.CARD, on ? 0xFF000000 | c : Ui.LINE);
                Ui.pin(g, cx + (cell() - 3) / 2, y + h / 2, on ? 5 : 4, 0xFF000000 | c);
            }
        }

        @Override
        boolean click(double mx, double my, int button) {
            set.accept(Settings.COLORS[Math.clamp((int) ((mx - x) / cell()), 0, Settings.COLORS.length - 1)]);
            Ui.clickSound();
            return true;
        }
    }

    /** A waypoint in the list, with everything you can do to it. */
    static final class Place extends Control {
        static final int HEIGHT = 30;

        /** One of the buttons on the right. */
        private final class Part {
            final String text, tip;
            final int wide;
            final BooleanSupplier on;
            final Runnable run;
            int px;
            float lit;

            Part(String text, String tip, int wide, BooleanSupplier on, Runnable run) {
                this.text = text;
                this.tip = tip;
                this.wide = wide;
                this.on = on;
                this.run = run;
            }

            boolean over(double mx, double my) { return mx >= px && mx < px + wide && my >= y + 6 && my < y + HEIGHT - 6; }
        }

        final Settings.Waypoint at;
        private final Supplier<String> detail;
        private final Runnable edit, remove;
        private final java.util.List<Part> parts = new java.util.ArrayList<>();
        private long sure;
        private String tip;

        /** @param go null if you can't walk there from here */
        Place(Settings.Waypoint at, Supplier<String> detail, java.util.function.Consumer<Settings.Waypoint> change, Runnable go, Runnable edit, Runnable remove) {
            this.at = at;
            this.detail = detail;
            this.edit = edit;
            this.remove = remove;
            parts.add(new Part("Map", at.map() ? "Shown on the map. Click to hide it there." : "Hidden on the map. Click to show it there.", 27, at::map,
                    () -> change.accept(at.show(!at.map(), at.marker()))));
            parts.add(new Part("World", at.marker() ? "Marked in the world. Click to hide it there." : "Not marked in the world. Click to mark it.", 37, at::marker,
                    () -> change.accept(at.show(at.map(), !at.marker()))));
            if (go != null) parts.add(new Part("Go", "Walk there.", 22, null, go));
            parts.add(new Part("Edit", "Change the name, coordinates or colour.", 30, null, edit));
            parts.add(new Part("x", "Delete it.", 14, null, this::ask));
        }

        /** Deletes on the second click, so that a slip of the mouse doesn't. */
        private void ask() {
            if (System.currentTimeMillis() - sure < 3000) remove.run();
            else sure = System.currentTimeMillis();
        }

        private boolean asking() { return System.currentTimeMillis() - sure < 3000; }

        @Override
        Control at(int x, int y, int w, int h) {
            int px = x + w - 5;
            for (Part p : parts.reversed()) {
                p.px = px -= p.wide;
                px -= 3;
            }
            return super.at(x, y, w, h);
        }

        /** Where a button is on the page, for the tests. */
        int[] find(String text) {
            for (Part p : parts) if (p.text.equals(text)) return new int[]{p.px + p.wide / 2, y + HEIGHT / 2};
            return null;
        }

        @Override
        void draw(GuiGraphicsExtractor g, Font f, int mx, int my) {
            boolean hover = over(mx, my);
            Ui.card(g, x, y, w, h, 3, Ui.mix(Ui.CARD, Ui.CARD_HOVER, glow(hover)), Ui.LINE);
            Ui.pin(g, x + 11, y + h / 2, 4, 0xFF000000 | at.color());
            int room = parts.getFirst().px - x - 26;
            g.text(f, Ui.fit(f, at.name(), room), x + 21, y + 6, Ui.TEXT, false);
            boolean ask = asking();
            g.text(f, Ui.fit(f, ask ? "Click x again to delete" : detail.get(), room), x + 21, y + 17, ask ? Ui.BAD : Ui.MUTED, false);
            tip = "Click to change it.";
            for (Part p : parts) {
                boolean hot = p.over(mx, my), on = p.on != null && p.on.getAsBoolean(), go = p.text.equals("Go"), x = p.text.equals("x");
                if (hot) tip = p.tip;
                p.lit = Ui.fade(p.lit, hot, GLOW);
                int fill = go ? Ui.mix(Ui.accent(), 0xFFFFFFFF, p.lit * 0.25F) : Ui.mix(on ? Ui.mix(Ui.CARD, Ui.accent(), 0.28F) : 0xFF11151B, 0xFFFFFFFF, p.lit * 0.1F);
                if (!x) Ui.round(g, p.px, y + 8, p.wide, HEIGHT - 16, 2, fill);
                int color = go ? Ui.DARK_TEXT : x ? (hot || ask ? Ui.BAD : Ui.MUTED) : on ? Ui.accent() : p.on == null ? Ui.TEXT : 0xFF6B7585;
                g.text(f, p.text, p.px + (p.wide - f.width(p.text) + 1) / 2, y + HEIGHT / 2 - (x ? 5 : 4), color, false);
            }
        }

        @Override
        boolean click(double mx, double my, int button) {
            Ui.clickSound();
            for (Part p : parts)
                if (p.over(mx, my)) {
                    p.run.run();
                    return true;
                }
            edit.run();
            return true;
        }

        @Override String tip() { return tip; }
    }

    /** A line with a name, a detail and up to two actions. */
    static final class Row extends Control {
        private final String name;
        private final Supplier<String> detail;
        private final String go;
        private final Runnable onGo, onRemove;

        Row(String name, Supplier<String> detail, String go, Runnable onGo, Runnable onRemove) {
            this.name = name;
            this.detail = detail;
            this.go = go;
            this.onGo = onGo;
            this.onRemove = onRemove;
        }

        private int removeX() { return onRemove == null ? x + w : x + w - 18; }

        private int goX() { return go == null ? removeX() : removeX() - 42; }

        @Override
        void draw(GuiGraphicsExtractor g, Font f, int mx, int my) {
            Ui.card(g, x, y, w, h, 3, Ui.mix(Ui.CARD, Ui.CARD_HOVER, glow(over(mx, my))), Ui.LINE);
            int ty = y + (h - 7) / 2;
            String n = Ui.fit(f, name, (goX() - x) / 2 + 20);
            g.text(f, n, x + 8, ty, Ui.TEXT, false);
            int dx = x + 16 + f.width(n);
            g.text(f, Ui.fit(f, detail.get(), goX() - dx - 4), dx, ty, Ui.MUTED, false);
            if (go != null) {
                boolean hot = over(mx, my) && mx >= goX() && mx < removeX();
                Ui.round(g, goX(), y + 3, 38, h - 6, 2, hot ? Ui.mix(Ui.accent(), 0xFFFFFFFF, 0.25F) : Ui.accent());
                g.text(f, go, goX() + (38 - f.width(go)) / 2, ty, Ui.DARK_TEXT, false);
            }
            if (onRemove != null) g.text(f, "x", removeX() + 5, ty - 1, over(mx, my) && mx >= removeX() ? Ui.BAD : Ui.MUTED, false);
        }

        @Override
        boolean click(double mx, double my, int button) {
            if (onRemove != null && mx >= removeX()) onRemove.run();
            else if (go != null && mx >= goX()) onGo.run();
            else return false;
            Ui.clickSound();
            return true;
        }
    }
}
