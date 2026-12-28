package io.github.nolanbetter.burrow.ui;

import io.github.nolanbetter.burrow.Burrow;
import io.github.nolanbetter.burrow.bot.Bot;
import io.github.nolanbetter.burrow.core.Settings;
import io.github.nolanbetter.burrow.core.Settings.Corner;
import io.github.nolanbetter.burrow.core.Settings.Spot;
import io.github.nolanbetter.burrow.mixin.BossBarAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.effect.MobEffectInstance;

/** The FPS counter and the status panel at the edge of the screen. */
public final class Hud {
    private static final int W = 158, EDGE = 6, FPS_H = 15;

    private Hud() {}

    public static void draw(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        Bot bot = Burrow.bot();
        if (bot == null || mc.player == null || mc.gui.screen() instanceof MapScreen) return;
        if (bot.settings.markers.on()) Marks.draw(g, mc, bot);
        boolean counter = !mc.debugEntries.isOverlayVisible() && fps(g, mc, bot.settings);
        if (!bot.settings.hud.on() || mc.gui.screen() instanceof BurrowScreen) return;
        Font f = mc.font;
        Preview preview = Burrow.preview();
        if (preview != null) hint(g, f, preview);
        long now = System.currentTimeMillis();
        List<Bot.Event> fresh = bot.events().stream().filter(e -> now - e.time() < 6000).toList();
        if (bot.job() == null && fresh.isEmpty()) return;

        List<Map.Entry<String, Integer>> counts = bot.job() == null ? List.of() : new ArrayList<>(bot.job().counts().entrySet());
        counts = counts.subList(Math.max(0, counts.size() - 6), counts.size());
        float progress = bot.job() == null ? -1 : bot.job().progress();
        int rows = (counts.size() + 1) / 2;
        int h = bot.job() == null ? 6 + fresh.size() * 11 : 40 + (progress >= 0 ? 9 : 0) + (rows > 0 ? rows * 11 + 5 : 0) + 13;
        Corner c = bot.settings.hudCorner.get();
        boolean isLeft = c == Corner.TOP_LEFT || c == Corner.BOTTOM_LEFT, isTop = c == Corner.TOP_LEFT || c == Corner.TOP_RIGHT;
        Spot spot = bot.settings.fpsSpot.get();
        // On the same side, the counter keeps its place and the panel makes room.
        boolean shared = counter && spot.col == (isLeft ? 0 : 2);
        int beside = shared && spot.row == (isTop ? 0 : 2) ? FPS_H + 4 : 0;
        int x = isLeft ? EDGE : g.guiWidth() - W - EDGE;
        int y = isTop ? top(g, mc, isLeft ? 0 : 2) + beside : g.guiHeight() - h - EDGE - beside;
        int middle = (g.guiHeight() - FPS_H) / 2;
        if (shared && spot.row == 1 && y < middle + FPS_H + 4 && y + h + 4 > middle) y = isTop ? middle + FPS_H + 4 : middle - h - 4;
        int accent = Ui.accent();
        Ui.card(g, x, y, W, h, 4, 0xD8111419, 0x50FFFFFF);
        int tx = x + 8, ty = y + 7;
        if (bot.job() == null) {
            for (Bot.Event e : fresh) {
                g.text(f, Ui.fit(f, e.text(), W - 14), x + 7, ty - 2, Ui.TEXT, false);
                ty += 11;
            }
            return;
        }
        boolean busy = !bot.guardian.status().isEmpty() && !bot.paused();
        int dot = bot.paused() ? Ui.MUTED : busy ? Ui.BAD : accent;
        float pulse = bot.paused() ? 1 : 0.6F + 0.4F * (float) Math.sin(now / 260.0);
        Ui.round(g, tx, ty + 1, 6, 6, 2, Ui.alpha(dot, Math.round(255 * pulse)));
        g.text(f, Ui.fit(f, bot.job().title(), W - 28), tx + 11, ty, Ui.TEXT, false);
        ty += 13;
        g.text(f, Ui.fit(f, bot.status(), W - 16), tx, ty, busy ? Ui.BAD : Ui.MUTED, false);
        ty += 12;
        if (progress >= 0) {
            Ui.bar(g, tx, ty, W - 16, 4, progress, accent);
            ty += 9;
        }
        if (rows > 0) {
            g.fill(tx, ty, x + W - 8, ty + 1, 0x28FFFFFF);
            ty += 5;
            for (int i = 0; i < counts.size(); i++) {
                var e = counts.get(i);
                int cx = tx + i % 2 * 73, cy = ty + i / 2 * 11;
                String n = String.valueOf(e.getValue());
                g.text(f, n, cx, cy, accent, false);
                g.text(f, Ui.fit(f, e.getKey(), 68 - f.width(n)), cx + f.width(n) + 4, cy, Ui.TEXT, false);
            }
            ty += rows * 11;
        }
        String keys = Burrow.keyName(Burrow.toggleKey) + (bot.paused() ? " continue   " : " pause   ") + Burrow.keyName(Burrow.stopKey) + " stop   "
                + Burrow.keyName(Burrow.menuKey) + " menu";
        g.text(f, Ui.fit(f, keys, W - 16), tx, y + h - 13, 0xFF6B7585, false);
    }

    /** Draws the counter, also as a sample in the menu. @return false if it is switched off */
    static boolean fps(GuiGraphicsExtractor g, Minecraft mc, Settings s) {
        if (!s.fps.on()) return false;
        Spot at = s.fpsSpot.get();
        String n = String.valueOf(mc.getFps());
        int w = mc.font.width(n) + mc.font.width(" FPS") + 12;
        int x = switch (at.col) {
            case 0 -> EDGE;
            case 1 -> (g.guiWidth() - w) / 2;
            default -> g.guiWidth() - w - EDGE;
        };
        int y = switch (at.row) {
            case 0 -> top(g, mc, at.col);
            case 1 -> (g.guiHeight() - FPS_H) / 2;
            default -> g.guiHeight() - FPS_H - (at.col == 1 ? 74 : EDGE); // in the middle there are the hotbar, hearts and messages
        };
        Ui.card(g, x, y, w, FPS_H, 3, 0xD8111419, 0x50FFFFFF);
        g.text(mc.font, n, x + 6, y + 4, Ui.accent(), false);
        g.text(mc.font, " FPS", x + 6 + mc.font.width(n), y + 4, Ui.MUTED, false);
        return true;
    }

    /** The first free line at the top of the screen, below boss bars in the middle and effect icons on the right. */
    private static int top(GuiGraphicsExtractor g, Minecraft mc, int col) {
        if (mc.player == null) return EDGE;
        if (col == 1) {
            int bars = ((BossBarAccess) mc.gui.hud.getBossOverlay()).burrow$events().size();
            return bars == 0 ? EDGE : Math.min(12 + bars * 19 - 9, g.guiHeight() / 3 + 14);
        }
        int rows = 0;
        if (col == 2) for (MobEffectInstance e : mc.player.getActiveEffects()) if (e.showIcon()) rows = Math.max(rows, e.getEffect().value().isBeneficial() ? 1 : 2);
        return rows == 0 ? EDGE : rows * 26 + 3;
    }

    private static void hint(GuiGraphicsExtractor g, Font f, Preview p) {
        String s = "Look where you want the " + p.name().toLowerCase(java.util.Locale.ROOT) + ".  " + Burrow.keyName(Burrow.toggleKey) + " to build,  "
                + Burrow.keyName(Burrow.stopKey) + " to cancel";
        int w = f.width(s) + 16, x = (g.guiWidth() - w) / 2, y = g.guiHeight() - 72;
        if (Burrow.settings().fps.on() && Burrow.settings().fpsSpot.get() == Spot.BOTTOM_CENTER) y -= FPS_H + 6;
        Ui.card(g, x, y, w, 19, 4, 0xE0111419, Ui.accent());
        g.text(f, s, x + 8, y + 6, Ui.TEXT, false);
    }
}
