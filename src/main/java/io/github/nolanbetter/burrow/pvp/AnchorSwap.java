package io.github.nolanbetter.burrow.pvp;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** Place an anchor and the hand moves to glowstone. Charge it and the hand moves back to anchors. */
final class AnchorSwap {
    private static int anchors = -1, glowstone = -1;
    /** What to switch to if the click that is being handled works out. */
    private static int next = -1;
    private static Item nextItem;
    /** Where an anchor may be about to appear, or null when charging. */
    private static BlockPos[] empty;

    private AnchorSwap() {}

    static void forget() { anchors = glowstone = next = -1; }

    static void tick(LocalPlayer player) { remember(player.getInventory(), player.getInventory().getSelectedSlot()); }

    static void before(LocalPlayer player, InteractionHand hand, BlockHitResult hit) {
        next = -1;
        empty = null;
        ItemStack held = player.getItemInHand(hand);
        Inventory inv = player.getInventory();
        Level level = player.level();
        BlockPos on = hit.getBlockPos();
        if (held.is(Items.GLOWSTONE)) {
            BlockState s = level.getBlockState(on);
            if (player.isSecondaryUseActive() || !s.is(Blocks.RESPAWN_ANCHOR) || s.getValue(RespawnAnchorBlock.CHARGE) >= RespawnAnchorBlock.MAX_CHARGES) return;
            nextItem = Items.RESPAWN_ANCHOR;
            next = Slots.holds(inv, anchors, nextItem) ? anchors : Slots.find(inv, nextItem);
        } else if (held.is(Items.RESPAWN_ANCHOR)) {
            nextItem = Items.GLOWSTONE;
            next = Slots.holds(inv, glowstone, nextItem) ? glowstone : Slots.find(inv, nextItem);
            BlockPos beside = on.relative(hit.getDirection());
            empty = java.util.stream.Stream.of(on, beside).filter(p -> !anchor(level, p)).toArray(BlockPos[]::new);
        }
    }

    static void after(LocalPlayer player, boolean worked) {
        int slot = next;
        next = -1;
        if (slot < 0 || !worked || !Click.USE.ready()) return;
        // Setting off a charged anchor also counts as a click that worked, but no new anchor appears.
        if (empty != null && java.util.Arrays.stream(empty).noneMatch(p -> anchor(player.level(), p))) return;
        Inventory inv = player.getInventory();
        if (inv.getSelectedSlot() == slot || !Slots.holds(inv, slot, nextItem)) return;
        Slots.choose(inv, slot);
        remember(inv, slot);
        Click.USE.spend();
    }

    private static void remember(Inventory inv, int slot) {
        if (Slots.holds(inv, slot, Items.RESPAWN_ANCHOR)) anchors = slot;
        else if (Slots.holds(inv, slot, Items.GLOWSTONE)) glowstone = slot;
    }

    private static boolean anchor(Level level, BlockPos p) { return level.getBlockState(p).is(Blocks.RESPAWN_ANCHOR); }
}
