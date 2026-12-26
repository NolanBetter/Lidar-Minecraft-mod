package io.github.nolanbetter.burrow.bot;

import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

/** Finds items and moves them to where they are needed. Slots are inventory indexes, 0-8 being the hotbar. */
final class Hands {
    private final Minecraft mc;

    Hands(Minecraft mc) { this.mc = mc; }

    private Inventory inv() { return mc.player.getInventory(); }

    ItemStack stack(int slot) { return slot < 0 ? ItemStack.EMPTY : inv().getItem(slot); }

    /** False while a chest or similar is open: slots mean something else then. */
    boolean free() { return mc.player.containerMenu == mc.player.inventoryMenu; }

    int find(Predicate<ItemStack> want) { return best(s -> want.test(s) ? 1 : 0); }

    /** Slot with the highest positive score, preferring the hotbar on ties, or -1. */
    int best(ToDoubleFunction<ItemStack> score) {
        int best = -1;
        double top = 0;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack s = inv().getItem(i);
            if (s.isEmpty()) continue;
            double v = score.applyAsDouble(s);
            if (v > top) {
                top = v;
                best = i;
            }
        }
        return best;
    }

    int count(Predicate<ItemStack> want) {
        int n = 0;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) if (want.test(inv().getItem(i))) n += inv().getItem(i).getCount();
        return n;
    }

    int freeSlots() {
        int n = 0;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) if (inv().getItem(i).isEmpty()) n++;
        return n;
    }

    /** Puts the item in the main hand, fetching it from the inventory if needed. */
    boolean select(int slot) {
        if (slot < 0) return false;
        if (slot > 8) {
            if (!free()) return false;
            int to = spareHotbarSlot();
            click(slot, to, ContainerInput.SWAP);
            slot = to;
        }
        if (inv().getSelectedSlot() != slot) inv().setSelectedSlot(slot);
        return true;
    }

    /** An empty hotbar slot, else one holding blocks or loose items, so tools and weapons stay put. */
    private int spareHotbarSlot() {
        for (int i = 0; i < 9; i++) if (inv().getItem(i).isEmpty()) return i;
        for (int i = 8; i >= 0; i--) if (Loadout.JUNK.contains(inv().getItem(i).getItem())) return i;
        for (int i = 8; i >= 0; i--) if (inv().getItem(i).getItem() instanceof BlockItem) return i;
        for (int i = 8; i >= 0; i--) {
            ItemStack s = inv().getItem(i);
            if (!s.isDamageableItem() && !s.has(DataComponents.FOOD)) return i;
        }
        return 8;
    }

    void toOffhand(int slot) {
        if (slot >= 0 && free()) click(slot, Inventory.SLOT_OFFHAND, ContainerInput.SWAP);
    }

    void drop(int slot) {
        if (free()) click(slot, 1, ContainerInput.THROW);
    }

    private void click(int slot, int button, ContainerInput kind) {
        int menuSlot = slot < 9 ? slot + 36 : slot;
        mc.gameMode.handleContainerInput(mc.player.inventoryMenu.containerId, menuSlot, button, kind, mc.player);
    }
}
