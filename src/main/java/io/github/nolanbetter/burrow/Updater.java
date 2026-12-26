package io.github.nolanbetter.burrow;

import io.github.nolanbetter.burrow.core.Updates;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

/** Looks for a new version in the background and tells the player when one is ready. */
public final class Updater {
    /** The dist folder of the default branch, whatever that branch is called. */
    private static final URI PUBLISHED = URI.create("https://raw.githubusercontent.com/NolanBetter/Lidar-Minecraft-mod/HEAD/dist/");

    private static final ModContainer SELF = FabricLoader.getInstance().getModContainer("burrow").orElseThrow();
    private static final String VERSION = SELF.getMetadata().getVersion().getFriendlyString();
    /** Null when not started from a jar, such as while developing. */
    private static final Updates UPDATES = jar() == null ? null : new Updates(PUBLISHED, jar(), VERSION);

    private static volatile String status = "";
    private static volatile boolean busy, ready;

    private Updater() {}

    public static String version() { return VERSION.replaceFirst("\\+.*", ""); }

    public static String status() { return status; }

    /** False while checking, and once an update is waiting for the next start. */
    public static boolean canCheck() { return UPDATES != null && !busy && !ready; }

    private static Path jar() {
        if (SELF.getOrigin().getKind() != ModOrigin.Kind.PATH) return null;
        Path p = SELF.getOrigin().getPaths().getFirst();
        return Files.isRegularFile(p) && p.getFileName().toString().endsWith(".jar") ? p : null;
    }

    static void start(Minecraft mc) {
        if (UPDATES == null) {
            status = "Not running from a jar";
            return;
        }
        try {
            for (Path p : UPDATES.tidy()) Burrow.LOG.info("Removed the old version {}", p.getFileName());
        } catch (IOException e) {
            Burrow.LOG.warn("Couldn't remove an old version, trying again next time", e);
        }
        if (Burrow.settings().autoUpdate.on()) check(mc);
    }

    public static void check(Minecraft mc) {
        if (!canCheck()) return;
        busy = true;
        status = "Checking";
        Thread.ofPlatform().daemon().name("Burrow updater").start(() -> {
            try {
                String found = UPDATES.fetch();
                ready = found != null;
                status = ready ? found.replaceFirst("\\+.*", "") + " is ready, restart to use it" : "Up to date";
                if (!ready) Burrow.LOG.info("Burrow {} is up to date", version());
                if (ready) {
                    Burrow.LOG.info("Downloaded {}, it loads on the next start", found);
                    mc.execute(() -> SystemToast.add(mc.gui.toastManager(), new SystemToast.SystemToastId(8000L),
                            Component.literal("Burrow " + found.replaceFirst("\\+.*", "") + " is ready"), Component.literal("Restart the game to use it")));
                }
            } catch (IOException | RuntimeException e) {
                status = "Couldn't check: " + (e.getMessage() == null ? "no connection" : e.getMessage());
                Burrow.LOG.warn("Couldn't look for updates", e);
            } catch (InterruptedException e) {
                status = "Stopped";
            } finally {
                busy = false;
            }
        });
    }
}
