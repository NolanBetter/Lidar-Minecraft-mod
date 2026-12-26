package io.github.nolanbetter.burrow.pvp;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.nolanbetter.burrow.Burrow;
import io.github.nolanbetter.burrow.core.Settings;
import io.github.nolanbetter.burrow.mixin.ContainerScreenAccess;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Hotbar help for when the player fights by hand. This used to be a separate mod, Respawn Anchor Help.
 * It only picks slots, the player still does the clicking, and it keeps still while the bot is working.
 */
public final class PvpHelp {
    private static final String OLD_MOD = "respawn-anchor-help";
    private static final Set<Item> BAD_FOOD = Set.of(Items.ROTTEN_FLESH, Items.SPIDER_EYE, Items.POISONOUS_POTATO, Items.PUFFERFISH,
            Items.CHORUS_FRUIT, Items.SUSPICIOUS_STEW, Items.CHICKEN);

    private static final Map<KeyMapping, Settings.Toggle> KEYS = new LinkedHashMap<>();
    private static int totemWait = -1;
    private static boolean hadTotem, wasHurt, swordOut;

    private PvpHelp() {}

    /** With both installed every switch would happen twice, so the separate mod goes first until it is removed. */
    public static boolean replaced() { return FabricLoader.getInstance().isModLoaded(OLD_MOD); }

    private static Settings set() { return Burrow.settings(); }

    private static boolean active() { return !replaced() && Burrow.bot() != null && !Burrow.bot().working(); }

    public static void register() {
        if (replaced()) return;
        KeyMapping.Category group = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("burrow", "pvp"));
        Settings s = set();
        // The ids are those of the separate mod, so keys that were set there still work.
        key("swap", s.anchorSwap, group);
        key("explosions", s.hideExplosions, group);
        key("totems", s.hideTotems, group);
        key("totemswap", s.totemSwap, group);
        key("shield", s.shieldFallback, group);
        key("totemclick", s.totemClickInventory, group);
        key("totemhand", s.totemClickHand, group);
        key("totemreturn", s.totemReturn, group);
        key("sword", s.swordSwap, group);
        key("foodswap", s.foodSwap, group);
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (screen instanceof AbstractContainerScreen<?>) ScreenMouseEvents.allowMouseClick(screen).register((on, e) -> !equipFromInventory((AbstractContainerScreen<?>) on, e.button()));
        });
    }

    private static void key(String id, Settings.Toggle toggle, KeyMapping.Category group) {
        KEYS.put(KeyMappingHelper.registerKeyMapping(new KeyMapping("key." + OLD_MOD + "." + id, InputConstants.UNKNOWN.getValue(), group)), toggle);
    }

    /** Takes over the settings of the separate mod. @return false if there are none */
    public static boolean importOld(Path configDir) throws IOException {
        Path file = configDir.resolve(OLD_MOD + ".properties");
        if (!Files.isRegularFile(file)) return false;
        Properties old = new Properties();
        try (Reader r = Files.newBufferedReader(file)) {
            old.load(r);
        } catch (IllegalArgumentException e) {
            throw new IOException("Unreadable " + file, e);
        }
        Settings s = set();
        Map.of("anchor-swap-back", s.anchorSwap, "hide-explosion-particles", s.hideExplosions, "hide-totem-particles", s.hideTotems,
                "totem-swap-assist", s.totemSwap, "totem-shield-fallback", s.shieldFallback, "totem-right-click-inventory", s.totemClickInventory,
                "totem-right-click-in-hand", s.totemClickHand, "totem-return-after-equip", s.totemReturn, "sword-swap-on-hit", s.swordSwap,
                "food-swap-assist", s.foodSwap).forEach((k, t) -> {
            if (old.containsKey(k)) t.set(Boolean.parseBoolean(old.getProperty(k).trim()));
        });
        number(old, "totem-swap-delay-ticks", s.totemDelay, 1);
        number(old, "food-health-threshold", s.foodHearts, 0.5);
        return true;
    }

    private static void number(Properties old, String key, Settings.Slider to, double scale) {
        try {
            if (old.containsKey(key)) to.set(Integer.parseInt(old.getProperty(key).trim()) * scale);
        } catch (NumberFormatException e) {
            // keep the normal value
        }
    }

    public static void tick(Minecraft mc) {
        for (var e : KEYS.entrySet()) {
            boolean pressed = false;
            while (e.getKey().consumeClick()) pressed = true;
            if (!pressed) continue;
            Settings.Toggle t = e.getValue();
            t.set(!t.on());
            Burrow.save();
            mc.gui.hud.setOverlayMessage(Component.literal(t.name + ": ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(t.on() ? "on" : "off").withStyle(t.on() ? ChatFormatting.GREEN : ChatFormatting.RED)), false);
        }
        LocalPlayer player = mc.player;
        if (player == null || !active()) {
            Slots.forget();
            AnchorSwap.forget();
            totemWait = -1;
            hadTotem = wasHurt = swordOut = false;
            return;
        }
        Click.tick(mc);
        Slots.tick(player);
        AnchorSwap.tick(player);
        totem(player);
        food(player);
        if (Slots.loan() != Slots.Loan.SWORD) swordOut = false;
    }

    private static void totem(LocalPlayer player) {
        Inventory inv = player.getInventory();
        if (player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            hadTotem = true;
            totemWait = -1;
            Slots.giveBack(inv, Slots.Loan.TOTEM);
            return;
        }
        if (hadTotem) totemWait = set().totemDelay.whole();
        hadTotem = false;
        if (totemWait < 0 || totemWait-- > 0 || !set().totemSwap.on()) return;
        int slot = Slots.find(inv, Items.TOTEM_OF_UNDYING);
        if (slot < 0 && set().shieldFallback.on()) slot = Slots.find(inv, Items.SHIELD);
        if (slot >= 0) Slots.borrow(inv, Slots.Loan.TOTEM, slot);
    }

    private static void food(LocalPlayer player) {
        Inventory inv = player.getInventory();
        boolean hurt = set().foodSwap.on() && player.getHealth() > 0 && player.getHealth() <= set().foodHearts.num() * 2;
        if (hurt == wasHurt) return;
        wasHurt = hurt;
        if (!hurt) {
            Slots.giveBack(inv, Slots.Loan.FOOD);
        } else if (Slots.loan() != Slots.Loan.TOTEM) {
            int slot = bestFood(inv);
            if (slot >= 0) Slots.borrow(inv, Slots.Loan.FOOD, slot);
        }
    }

    private static int bestFood(Inventory inv) {
        int best = -1;
        float top = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack s = inv.getItem(i);
            FoodProperties f = s.get(DataComponents.FOOD);
            if (f == null || BAD_FOOD.contains(s.getItem()) || f.nutrition() + f.saturation() <= top) continue;
            top = f.nutrition() + f.saturation();
            best = i;
        }
        return best;
    }

    /** @return true if the click was a right-click on a totem and has been dealt with */
    private static boolean equipFromInventory(AbstractContainerScreen<?> screen, int button) {
        if (button != InputConstants.MOUSE_BUTTON_RIGHT || !active() || !set().totemClickInventory.on()) return false;
        ContainerScreenAccess access = (ContainerScreenAccess) screen;
        Slot slot = access.burrow$hoveredSlot();
        if (slot == null || !slot.getItem().is(Items.TOTEM_OF_UNDYING)) return false;
        access.burrow$slotClicked(slot, slot.index, Inventory.SLOT_OFFHAND, ContainerInput.SWAP);
        return true;
    }

    // ---- called by the mixins ----

    public static void beforeUseOn(LocalPlayer player, InteractionHand hand, BlockHitResult hit) {
        if (active() && set().anchorSwap.on()) AnchorSwap.before(player, hand, hit);
    }

    public static void afterUseOn(LocalPlayer player, InteractionResult result) { AnchorSwap.after(player, active() && result != null && result.consumesAction()); }

    /** A right-click with a totem in hand that did nothing else puts it in the off hand. */
    public static void afterUse(Player player, InteractionHand hand, InteractionResult result) {
        Minecraft mc = Minecraft.getInstance();
        if (!active() || !set().totemClickHand.on() || hand != InteractionHand.MAIN_HAND || result != null && result.consumesAction()) return;
        if (!player.getItemInHand(hand).is(Items.TOTEM_OF_UNDYING) || !Click.USE.ready() || player.isSpectator() || mc.getConnection() == null) return;
        mc.getConnection().send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
        if (set().totemReturn.on()) Slots.previous(player.getInventory());
        Click.USE.spend();
    }

    /** One hit on a player brings out the sword, the next puts it away. */
    public static void afterAttack(Player player, Entity target) {
        if (!active() || !set().swordSwap.on() || !(target instanceof Player) || !Click.ATTACK.ready()) return;
        Inventory inv = player.getInventory();
        if (swordOut) {
            swordOut = false;
            Slots.giveBack(inv, Slots.Loan.SWORD);
        } else {
            int slot = 0;
            while (slot < 9 && !inv.getItem(slot).is(ItemTags.SWORDS)) slot++;
            if (slot == 9 || slot == inv.getSelectedSlot()) return;
            swordOut = true;
            Slots.borrow(inv, Slots.Loan.SWORD, slot);
        }
        Click.ATTACK.spend();
    }

    public static boolean hides(ParticleOptions p) {
        if (replaced()) return false;
        var type = p.getType();
        return set().hideExplosions.on() && (type == ParticleTypes.EXPLOSION || type == ParticleTypes.EXPLOSION_EMITTER)
                || set().hideTotems.on() && type == ParticleTypes.TOTEM_OF_UNDYING;
    }
}
