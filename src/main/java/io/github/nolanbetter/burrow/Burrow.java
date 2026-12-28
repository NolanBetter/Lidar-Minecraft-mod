package io.github.nolanbetter.burrow;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.nolanbetter.burrow.bot.Bot;
import io.github.nolanbetter.burrow.bot.MineJob;
import io.github.nolanbetter.burrow.core.Settings;
import io.github.nolanbetter.burrow.map.WorldMap;
import io.github.nolanbetter.burrow.pvp.PvpHelp;
import io.github.nolanbetter.burrow.ui.BurrowScreen;
import io.github.nolanbetter.burrow.ui.Hud;
import io.github.nolanbetter.burrow.ui.MapScreen;
import io.github.nolanbetter.burrow.ui.Preview;
import io.github.nolanbetter.burrow.ui.WorldOverlay;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Burrow implements ClientModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("Burrow");
    private static final Settings SETTINGS = new Settings();
    private static Bot bot;
    private static Preview preview;

    public static KeyMapping menuKey, mapKey, toggleKey, stopKey;

    public static Settings settings() { return SETTINGS; }

    /** Null until the game has started. */
    public static Bot bot() { return bot; }

    public static Preview preview() { return preview; }

    public static void preview(Preview p) { preview = p; }

    @Override
    public void onInitializeClient() {
        try {
            SETTINGS.load(config());
        } catch (IOException e) {
            LOG.warn("Starting with default settings", e);
        }
        if (!SETTINGS.saved(SETTINGS.anchorSwap)) {
            try {
                if (PvpHelp.importOld(FabricLoader.getInstance().getConfigDir())) save();
            } catch (IOException e) {
                LOG.warn("Couldn't take over the settings of Respawn Anchor Help", e);
            }
        }
        KeyMapping.Category keys = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("burrow", "keys"));
        menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.burrow.menu", InputConstants.KEY_B, keys));
        mapKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.burrow.map", InputConstants.KEY_U, keys));
        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.burrow.toggle", InputConstants.KEY_N, keys));
        stopKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.burrow.stop", InputConstants.KEY_J, keys));

        PvpHelp.register();
        WorldMap.register();

        ClientLifecycleEvents.CLIENT_STARTED.register(mc -> {
            bot = new Bot(mc, SETTINGS);
            Updater.start(mc);
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
            save();
            WorldMap.shutDown();
        });
        ClientTickEvents.END_CLIENT_TICK.register(Burrow::tick);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("burrow", "status"), Hud::draw);
        LevelExtractionEvents.END_EXTRACTION.register(WorldOverlay::draw);
    }

    private static void tick(Minecraft mc) {
        if (bot == null) return;
        if (mc.player == null) {
            preview = null;
        } else {
            while (menuKey.consumeClick()) if (mc.gui.screen() == null) mc.gui.setScreen(new BurrowScreen());
            while (mapKey.consumeClick()) if (mc.gui.screen() == null) mc.gui.setScreen(new MapScreen(null));
            while (toggleKey.consumeClick()) toggle();
            while (stopKey.consumeClick()) {
                if (preview != null) preview = null;
                else bot.stop("Stopped");
            }
            if (preview != null) preview.tick(mc);
        }
        WorldMap.tick(mc, bot::mapFolder);
        PvpHelp.tick(mc);
        bot.tick();
    }

    private static void toggle() {
        if (preview != null) {
            bot.start(preview.confirm());
            preview = null;
        } else if (bot.job() == null) {
            bot.start(new MineJob());
        } else if (bot.paused()) {
            bot.resume();
        } else {
            bot.pause("Paused");
        }
    }

    public static String keyName(KeyMapping k) { return k.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT); }

    private static Path config() { return FabricLoader.getInstance().getConfigDir().resolve("burrow.json"); }

    public static Path schematics() { return FabricLoader.getInstance().getGameDir().resolve("schematics"); }

    public static void save() {
        try {
            SETTINGS.save(config());
        } catch (IOException e) {
            LOG.error("Couldn't save settings", e);
        }
    }
}
