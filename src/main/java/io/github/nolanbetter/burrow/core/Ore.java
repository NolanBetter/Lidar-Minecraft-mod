package io.github.nolanbetter.burrow.core;

import java.util.List;

/** Things the miner can look for. {@code bias} is how many ticks of extra walking a more valuable ore is worth. */
public enum Ore {
    DIAMOND("Diamond", 0x4EE6D8, -59, 0, "diamond_ore", "deepslate_diamond_ore"),
    EMERALD("Emerald", 0x3BE477, 100, 0, "emerald_ore", "deepslate_emerald_ore"),
    DEBRIS("Ancient debris", 0xA8705A, 15, 0, "ancient_debris"),
    GOLD("Gold", 0xFFD84D, -16, 80, "gold_ore", "deepslate_gold_ore"),
    IRON("Iron", 0xE3B28F, 15, 100, "iron_ore", "deepslate_iron_ore", "raw_iron_block"),
    LAPIS("Lapis", 0x4A7DFF, 0, 100, "lapis_ore", "deepslate_lapis_ore"),
    REDSTONE("Redstone", 0xFF4D4D, -59, 100, "redstone_ore", "deepslate_redstone_ore"),
    COPPER("Copper", 0xF08A5D, 48, 140, "copper_ore", "deepslate_copper_ore", "raw_copper_block"),
    COAL("Coal", 0x8C8C99, 95, 140, "coal_ore", "deepslate_coal_ore"),
    QUARTZ("Nether quartz", 0xF3E9DD, 15, 100, "nether_quartz_ore"),
    NETHER_GOLD("Nether gold", 0xFFC24D, 15, 60, "nether_gold_ore"),
    LOGS("Wood", 0xB98A55, 70, 0);

    public final String label;
    public final int rgb, bestY;
    public final double bias;
    public final List<String> blocks;

    Ore(String label, int rgb, int bestY, double bias, String... blocks) {
        this.label = label;
        this.rgb = rgb;
        this.bestY = bestY;
        this.bias = bias;
        this.blocks = List.of(blocks);
    }

    public boolean nether() { return this == DEBRIS || this == QUARTZ || this == NETHER_GOLD; }
}
