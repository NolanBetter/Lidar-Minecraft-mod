package io.github.nolanbetter.burrow.bot;

import io.github.nolanbetter.burrow.core.Settings;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** What the player carries, frozen so the planner thread can work out real mining times. */
final class Loadout {
    /** Common blocks that are fine to use for bridges and to throw away. */
    static final Set<Item> JUNK = Set.of(Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.DIRT, Items.NETHERRACK, Items.STONE,
            Items.DEEPSLATE, Items.TUFF, Items.GRANITE, Items.DIORITE, Items.ANDESITE, Items.CALCITE, Items.BASALT,
            Items.BLACKSTONE, Items.GRAVEL, Items.SAND, Items.ROTTEN_FLESH, Items.WHEAT_SEEDS, Items.POINTED_DRIPSTONE);
    static final Set<Item> BRIDGE = Set.of(Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.DIRT, Items.NETHERRACK, Items.STONE,
            Items.DEEPSLATE, Items.TUFF, Items.GRANITE, Items.DIORITE, Items.ANDESITE, Items.CALCITE, Items.BASALT, Items.BLACKSTONE);

    private record Tool(int slot, ItemStack stack, double efficiency, boolean fortune, boolean silk) {}

    private final List<Tool> tools = new ArrayList<>();
    private final double multiplier;
    private final boolean creative, saveFortune;
    private final int held;
    final int bridgeBlocks;
    final boolean hasPickaxe;

    Loadout(Player p, Settings s) {
        Inventory inv = p.getInventory();
        int blocks = 0;
        boolean pick = false;
        tools.add(new Tool(-1, ItemStack.EMPTY, 0, false, false));
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack stack = inv.getItem(i);
            if (BRIDGE.contains(stack.getItem())) blocks += stack.getCount();
            if (!stack.has(DataComponents.TOOL) || worn(stack, s)) continue;
            int eff = 0;
            boolean fortune = false, silk = false;
            for (var e : stack.getEnchantments().entrySet()) {
                if (e.getKey().is(Enchantments.EFFICIENCY)) eff = e.getIntValue();
                if (e.getKey().is(Enchantments.FORTUNE)) fortune = true;
                if (e.getKey().is(Enchantments.SILK_TOUCH)) silk = true;
            }
            tools.add(new Tool(i, stack.copy(), eff == 0 ? 0 : eff * eff + 1, fortune, silk));
            pick |= stack.isCorrectToolForDrops(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        }
        double m = p.getAttributeValue(Attributes.BLOCK_BREAK_SPEED);
        if (MobEffectUtil.hasDigSpeed(p)) m *= 1 + (MobEffectUtil.getDigSpeedAmplification(p) + 1) * 0.2;
        if (p.hasEffect(MobEffects.MINING_FATIGUE)) m *= Math.pow(0.3, p.getEffect(MobEffects.MINING_FATIGUE).getAmplifier() + 1);
        multiplier = m;
        creative = p.getAbilities().instabuild;
        bridgeBlocks = creative ? 64 : blocks;
        hasPickaxe = pick || creative;
        saveFortune = s.fortune.on();
        held = inv.getSelectedSlot();
    }

    static boolean worn(ItemStack stack, Settings s) {
        return stack.isDamageableItem() && stack.getMaxDamage() - stack.getDamageValue() <= s.toolSaver.whole();
    }

    /** Ticks to break a block with the best tool, including the pause between blocks. */
    double ticks(BlockState state) {
        double best = Double.POSITIVE_INFINITY;
        for (Tool t : tools) best = Math.min(best, ticks(state, t));
        return best;
    }

    private double ticks(BlockState state, Tool t) {
        double hardness = state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        if (hardness < 0) return Double.POSITIVE_INFINITY;
        if (creative) return 6;
        double speed = t.stack.getDestroySpeed(state);
        if (speed > 1) speed += t.efficiency;
        double progress = speed * multiplier / Math.max(hardness, 1e-6) / (harvests(state, t) ? 30 : 100);
        return progress >= 1 ? 1 : Math.ceil(1 / progress) + 6;
    }

    private static boolean harvests(BlockState state, Tool t) {
        return !state.requiresCorrectToolForDrops() || t.stack.isCorrectToolForDrops(state);
    }

    boolean canHarvest(BlockState state) {
        if (creative) return true;
        for (Tool t : tools) if (harvests(state, t)) return true;
        return false;
    }

    /** Inventory slot of the tool to use, or -1 when it makes no difference. */
    int bestSlot(BlockState state, boolean valuable) {
        Tool best = null;
        double score = Double.POSITIVE_INFINITY;
        for (Tool t : tools) {
            double v = ticks(state, t);
            if (valuable) v = v * (t.silk ? 1.5 : 1) * (t.fortune && saveFortune ? 0.4 : 1) + (harvests(state, t) ? 0 : 100_000);
            else if (saveFortune && (t.fortune || t.silk)) v *= 1.4;
            if (t.slot == held) v -= 0.5;
            else if (t.slot > 8) v += 0.25;
            if (v < score) {
                score = v;
                best = t;
            }
        }
        return best == null || creative ? -1 : best.slot;
    }
}
