package io.github.nolanbetter.burrow.pvp;

import java.util.function.Function;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;

/** Allows one switch per press, so holding the button down doesn't run through the whole hotbar. */
enum Click {
    USE(o -> o.keyUse), ATTACK(o -> o.keyAttack);

    private final Function<Options, KeyMapping> key;
    private boolean ready = true;

    Click(Function<Options, KeyMapping> key) { this.key = key; }

    boolean ready() { return ready; }

    void spend() { ready = false; }

    static void tick(Minecraft mc) {
        for (Click c : values()) if (!c.key.apply(mc.options).isDown()) c.ready = true;
    }
}
