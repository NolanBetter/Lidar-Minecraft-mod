package io.github.nolanbetter.burrow.pvp;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;

/** Remembers which hotbar slot the player chose, so a helper can borrow the hand and give it back. */
final class Slots {
    enum Loan { NONE, TOTEM, FOOD, SWORD }

    private static int own = -1, previous = -1, ours = -1, back = -1;
    private static Loan loan = Loan.NONE;

    private Slots() {}

    static void forget() {
        own = previous = ours = back = -1;
        loan = Loan.NONE;
    }

    static void tick(LocalPlayer player) {
        int now = player.getInventory().getSelectedSlot();
        if (now == ours) return;
        // The player picked a slot, which ends whatever a helper was doing.
        if (now != own) {
            previous = own;
            own = now;
        }
        loan = Loan.NONE;
        back = ours = -1;
    }

    static Loan loan() { return loan; }

    static void borrow(Inventory inv, Loan why, int slot) {
        if (loan == Loan.NONE) back = own;
        loan = why;
        select(inv, slot);
    }

    static void giveBack(Inventory inv, Loan why) {
        if (loan != why) return;
        int to = back;
        loan = Loan.NONE;
        back = -1;
        select(inv, to);
    }

    static void previous(Inventory inv) {
        if (loan != Loan.NONE || previous < 0) return;
        select(inv, previous);
        own = previous;
    }

    /** Like the player choosing the slot. */
    static void choose(Inventory inv, int slot) {
        if (slot != own) {
            previous = own;
            own = slot;
        }
        select(inv, slot);
    }

    private static void select(Inventory inv, int slot) {
        if (!Inventory.isHotbarSlot(slot) || inv.getSelectedSlot() == slot) return;
        inv.setSelectedSlot(slot);
        ours = slot;
    }

    static boolean holds(Inventory inv, int slot, Item item) { return Inventory.isHotbarSlot(slot) && inv.getItem(slot).is(item); }

    static int find(Inventory inv, Item item) {
        for (int i = 0; i < 9; i++) if (inv.getItem(i).is(item)) return i;
        return -1;
    }
}
