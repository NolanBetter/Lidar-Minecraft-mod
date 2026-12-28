package io.github.nolanbetter.burrow.ui;

import io.github.nolanbetter.burrow.Burrow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/** Colours and small drawing helpers shared by the menu and the status panel. */
final class Ui {
    static final int WINDOW = 0xF2111419, SIDE = 0xFF0C0E12, CARD = 0xFF1B2028, CARD_HOVER = 0xFF252C37, LINE = 0xFF2A313D;
    static final int TEXT = 0xFFECEEF2, MUTED = 0xFF98A2B3, DARK_TEXT = 0xFF101318, BAD = 0xFFFF7A7A, GOOD = 0xFF6EE7A0;

    /** Milliseconds since the frame before, so that transitions take as long at 1000 FPS as at 30. */
    private static float frame;
    private static long drawn;

    private Ui() {}

    /** Call once at the start of each frame. */
    static void frame() {
        long now = System.nanoTime();
        frame = Math.min(50, (now - drawn) / 1e6F);
        drawn = now;
    }

    /** Moves v towards 1 or 0. The whole way takes the given time. */
    static float fade(float v, boolean up, float millis) { return Math.clamp(v + (up ? frame : -frame) / millis, 0, 1); }

    /** Moves v quickly towards the target, slowing down at the end. */
    static double follow(double v, double target, float millis) { return target + (v - target) * Math.exp(-frame / millis); }

    /** Starts and ends gently. */
    static float ease(float t) { return t * t * (3 - 2 * t); }

    static int accent() { return 0xFF000000 | Burrow.settings().accent.get().rgb; }

    static int alpha(int rgb, int a) { return a << 24 | rgb & 0xFFFFFF; }

    static int mix(int a, int b, float t) {
        int out = 0;
        for (int s = 0; s < 32; s += 8) {
            int x = a >>> s & 255, y = b >>> s & 255;
            out |= Math.round(x + (y - x) * t) << s;
        }
        return out;
    }

    /** Filled rectangle with rounded corners, r up to 4. */
    static void round(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
        int[] inset = switch (r) {
            case 0 -> new int[]{};
            case 1 -> new int[]{1};
            case 2 -> new int[]{2, 1};
            case 3 -> new int[]{3, 1, 1};
            default -> new int[]{4, 2, 1, 1};
        };
        if (h < inset.length * 2) inset = new int[]{};
        for (int i = 0; i < inset.length; i++) {
            g.fill(x + inset[i], y + i, x + w - inset[i], y + i + 1, color);
            g.fill(x + inset[i], y + h - 1 - i, x + w - inset[i], y + h - i, color);
        }
        g.fill(x, y + inset.length, x + w, y + h - inset.length, color);
    }

    /** Rounded card with a one pixel border. */
    static void card(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int fill, int border) {
        round(g, x, y, w, h, r, border);
        round(g, x + 1, y + 1, w - 2, h - 2, Math.max(0, r - 1), fill);
    }

    /** The sign of a waypoint: a diamond with its middle at x, y. */
    static void pin(GuiGraphicsExtractor g, int x, int y, int r, int color) {
        for (int i = -r - 1; i <= r + 1; i++) g.fill(x - (r + 1 - Math.abs(i)) - 1, y + i, x + r + 2 - Math.abs(i) + 1, y + i + 1, color >>> 24 << 24 | 0x101318);
        for (int i = -r; i <= r; i++) g.fill(x - (r - Math.abs(i)), y + i, x + r + 1 - Math.abs(i), y + i + 1, i < 0 ? mix(color, color | 0xFFFFFF, 0.25F) : color);
    }

    static String distance(double blocks) { return blocks < 10000 ? Math.round(blocks) + "m" : Math.round(blocks / 100) / 10.0 + "km"; }

    static String fit(Font f, String s, int width) {
        if (f.width(s) <= width) return s;
        return f.plainSubstrByWidth(s, Math.max(0, width - f.width("..."))) + "...";
    }

    static void bar(GuiGraphicsExtractor g, int x, int y, int w, int h, float amount, int color) {
        round(g, x, y, w, h, h > 3 ? 1 : 0, 0xFF2A313D);
        int fill = Math.round(w * Math.clamp(amount, 0, 1));
        if (fill > 2) round(g, x, y, fill, h, h > 3 ? 1 : 0, color);
    }

    static void clickSound() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
    }
}
