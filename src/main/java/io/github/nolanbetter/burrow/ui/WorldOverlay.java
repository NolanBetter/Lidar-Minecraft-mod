package io.github.nolanbetter.burrow.ui;

import io.github.nolanbetter.burrow.Burrow;
import io.github.nolanbetter.burrow.bot.Bot;
import io.github.nolanbetter.burrow.bot.BuildJob;
import io.github.nolanbetter.burrow.bot.OreScanner.Found;
import io.github.nolanbetter.burrow.core.Path;
import io.github.nolanbetter.burrow.core.Pos;
import io.github.nolanbetter.burrow.core.Settings;
import io.github.nolanbetter.burrow.core.Step;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Draws the route, ores, mobs and builds into the world. */
public final class WorldOverlay {
    private static final int DIG = 0xFF6B6B, PLACE = 0x6EA8FF;
    private static final int MAX_STEPS = 160, MAX_ORES = 300, MAX_GHOSTS = 500;

    private WorldOverlay() {}

    public static void draw(LevelExtractionContext context) {
        Minecraft mc = Minecraft.getInstance();
        Bot bot = Burrow.bot();
        if (bot == null || mc.player == null) return;
        Vec3 eye = context.camera().position();
        Settings s = bot.settings;
        if (Burrow.preview() != null) ghosts(Burrow.preview().cells(), eye, s);
        if (bot.job() == null) return;
        if (s.showOres.on()) ores(bot, eye);
        if (s.ghost.on() && bot.job() instanceof BuildJob b) ghosts(b.cells(), eye, s);
        if (s.showPath.on() && bot.path() != null) route(bot);
        if (s.showMobs.on()) mobs(bot, context.deltaTracker().getGameTimeDeltaPartialTick(false));
        BlockPos dig = bot.digging();
        if (dig != null) show(s, Gizmos.cuboid(new AABB(dig).inflate(0.01), GizmoStyle.strokeAndFill(0xFFFFFFFF, 3, 0x30FFFFFF)));
    }

    private static void show(Settings s, GizmoProperties g) {
        if (s.throughWalls.on()) g.setAlwaysOnTop();
    }

    private static void route(Bot bot) {
        Path p = bot.path();
        Settings s = bot.settings;
        int accent = Ui.accent(), first = bot.pathIndex(), last = Math.min(p.steps().size(), first + MAX_STEPS);
        if (first >= last) return;
        List<Vec3> line = new ArrayList<>();
        line.add(point(p.steps().get(first).from()));
        for (int i = first; i < last; i++) {
            Step step = p.steps().get(i);
            line.add(point(step.to()));
            float fade = 1 - (float) (i - first) / MAX_STEPS;
            // Only the nearest blocks are filled in, otherwise a long tunnel turns the whole screen red.
            int fill = Math.max(0, 30 - (i - first) * 8);
            for (long b : step.breaks()) box(s, b, DIG, fade, fill, 0.04);
            if (step.place() != Pos.NONE) box(s, step.place(), PLACE, fade, fill, 0.02);
        }
        for (int i = 1; i < line.size(); i++) {
            float fade = 1 - 0.75F * i / MAX_STEPS;
            show(s, Gizmos.line(line.get(i - 1), line.get(i), Ui.alpha(accent, Math.round(235 * fade)), 5));
        }
        // Lights running along the route show which way it goes.
        double time = System.currentTimeMillis() / 90.0 % 8;
        for (double at = time; at < line.size() - 1; at += 8) {
            int i = (int) at;
            show(s, Gizmos.point(line.get(i).lerp(line.get(i + 1), at - i), 0xFFFFFFFF, 11));
        }
        Vec3 end = line.getLast();
        float beat = 0.45F + 0.08F * (float) Math.sin(System.currentTimeMillis() / 220.0);
        show(s, Gizmos.circle(end, beat, GizmoStyle.strokeAndFill(accent, 4, Ui.alpha(accent, 70))));
        show(s, Gizmos.line(end, end.add(0, 2.2, 0), Ui.alpha(accent, 170), 4));
        String label = Math.round(p.secondsFrom(first)) + "s" + (p.complete() ? "" : " +");
        show(s, Gizmos.billboardText(label, end.add(0, 2.5, 0), TextGizmo.Style.forColorAndCentered(accent).withScale(0.4F)));
    }

    private static Vec3 point(long c) { return new Vec3(Pos.x(c) + 0.5, Pos.y(c) + 0.12, Pos.z(c) + 0.5); }

    private static void box(Settings s, long c, int rgb, float fade, int fill, double shrink) {
        AABB b = new AABB(Pos.x(c), Pos.y(c), Pos.z(c), Pos.x(c) + 1, Pos.y(c) + 1, Pos.z(c) + 1).deflate(shrink);
        show(s, Gizmos.cuboid(b, GizmoStyle.strokeAndFill(Ui.alpha(rgb, Math.round(190 * fade)), 2, Ui.alpha(rgb, fill))));
    }

    private static void ores(Bot bot, Vec3 eye) {
        long at = Pos.pack((int) eye.x, (int) eye.y, (int) eye.z);
        int drawn = 0;
        for (List<Found> chunk : bot.scanner.found())
            for (Found f : chunk) {
                double d = Pos.distSq(f.pos(), at);
                if (d > 48 * 48 || !bot.scanner.known(f.pos())) continue;
                if (++drawn > MAX_ORES) return;
                int a = (int) (200 * (1 - Math.sqrt(d) / 60));
                AABB b = new AABB(block(f.pos())).deflate(0.06);
                show(bot.settings, Gizmos.cuboid(b, GizmoStyle.strokeAndFill(Ui.alpha(f.kind().rgb(), a), 2, Ui.alpha(f.kind().rgb(), a / 6))));
            }
    }

    private static void mobs(Bot bot, float partial) {
        for (LivingEntity e : bot.guardian.hostiles()) {
            if (e.distanceTo(bot.client().player) > 24) continue;
            boolean fighting = e == bot.guardian.target();
            int rgb = fighting ? 0xFF4D4D : 0xFFA24D;
            Vec3 feet = e.getPosition(partial).add(0, 0.05, 0);
            show(bot.settings, Gizmos.circle(feet, e.getBbWidth() * 0.5F + 0.45F, GizmoStyle.strokeAndFill(Ui.alpha(rgb, 230), fighting ? 5 : 3, Ui.alpha(rgb, 45))));
        }
    }

    private static void ghosts(Map<Long, BlockState> cells, Vec3 eye, Settings s) {
        Minecraft mc = Minecraft.getInstance();
        int rgb = Ui.accent(), drawn = 0;
        long at = Pos.pack((int) eye.x, (int) eye.y, (int) eye.z);
        for (var e : cells.entrySet()) {
            long c = e.getKey();
            if (Pos.distSq(c, at) > 48 * 48) continue;
            BlockState now = mc.level.getBlockState(block(c));
            boolean remove = e.getValue().isAir();
            if (remove ? now.canBeReplaced() : now.getBlock() == e.getValue().getBlock()) continue;
            if (++drawn > MAX_GHOSTS) return;
            int color = remove || !now.canBeReplaced() ? DIG : rgb;
            show(s, Gizmos.cuboid(new AABB(block(c)).deflate(0.03), GizmoStyle.strokeAndFill(Ui.alpha(color, 130), 1.5F, Ui.alpha(color, 12))));
        }
    }

    private static BlockPos block(long p) { return new BlockPos(Pos.x(p), Pos.y(p), Pos.z(p)); }
}
