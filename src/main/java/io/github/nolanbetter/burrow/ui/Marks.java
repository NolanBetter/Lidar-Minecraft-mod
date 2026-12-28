package io.github.nolanbetter.burrow.ui;

import io.github.nolanbetter.burrow.bot.Bot;
import io.github.nolanbetter.burrow.core.Settings;
import io.github.nolanbetter.burrow.core.Settings.Waypoint;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.Vec3;

/** Shows waypoints in the world: a sign with the name and distance, whatever is in between. */
final class Marks {
    private record Mark(Waypoint at, int x, int y, double away) {}

    private Marks() {}

    static boolean near(Waypoint p, Vec3 eye, Settings s) { return s.markerRange.num() == 0 || p.distance(eye.x, eye.y, eye.z) <= s.markerRange.num(); }

    static void draw(GuiGraphicsExtractor g, Minecraft mc, Bot bot) {
        Camera camera = mc.gameRenderer.mainCamera();
        Vec3 eye = camera.position();
        List<Mark> marks = new ArrayList<>();
        for (Waypoint p : bot.waypointsHere()) {
            double away = p.distance(eye.x, eye.y - 1.6, eye.z);
            if (!p.marker() || !near(p, eye, bot.settings) || away < 2.5) continue; // no sign in your face when you are there
            Vec3 to = new Vec3(p.x() + 0.5, p.y() + 1.5, p.z() + 0.5), way = to.subtract(eye);
            if (way.x * camera.forwardVector().x() + way.y * camera.forwardVector().y() + way.z * camera.forwardVector().z() < 0.1) continue; // behind you
            Vec3 on = mc.gameRenderer.projectPointToScreen(to);
            if (Math.abs(on.x) > 1.05 || Math.abs(on.y) > 1.05) continue;
            marks.add(new Mark(p, (int) Math.round((on.x + 1) / 2 * g.guiWidth()), (int) Math.round((1 - on.y) / 2 * g.guiHeight()), away));
        }
        // The closest one is on top, and names that would cover its name are left out.
        marks.sort(Comparator.comparingDouble(Mark::away));
        List<int[]> taken = new ArrayList<>();
        boolean[] named = new boolean[marks.size()];
        for (int i = 0; i < named.length; i++) named[i] = claim(taken, marks.get(i).x, marks.get(i).y, width(mc.font, marks.get(i)));
        for (int i = named.length - 1; i >= 0; i--) sign(g, mc.font, marks.get(i), named[i]);
    }

    private static int width(Font f, Mark m) { return f.width(m.at.name()) + f.width(" " + Ui.distance(m.away)) + 8; }

    /** Reserves the space for a name below a sign. @return false if another one is there */
    static boolean claim(List<int[]> taken, int x, int y, int w) {
        int[] box = {x - w / 2, y + 8, x + w / 2, y + 21};
        for (int[] o : taken) if (box[0] < o[2] && o[0] < box[2] && box[1] < o[3] && o[1] < box[3]) return false;
        return taken.add(box);
    }

    private static void sign(GuiGraphicsExtractor g, Font f, Mark m, boolean named) {
        double off = Math.hypot(m.x - g.guiWidth() / 2.0, m.y - g.guiHeight() / 2.0);
        int a = (int) Math.round(255 - 110 * Math.clamp((off - 30) / 60, 0, 1)); // stands out when you look at it
        Ui.pin(g, m.x, m.y, 4, Ui.alpha(m.at.color(), a));
        if (!named) return;
        int w = width(f, m), x = m.x - w / 2, y = m.y + 8;
        Ui.round(g, x, y, w, 13, 2, Ui.alpha(0x111419, a * 3 / 4));
        g.text(f, m.at.name(), x + 4, y + 3, Ui.alpha(Ui.TEXT, a), false);
        String s = Ui.distance(m.away);
        g.text(f, s, x + w - 4 - f.width(s), y + 3, Ui.alpha(m.at.color(), a), false);
    }
}
