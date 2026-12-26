package io.github.nolanbetter.burrow.mixin;

import io.github.nolanbetter.burrow.Burrow;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Without this the game cancels the bot's digging every tick, because the attack key isn't held. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void burrow$keepDigging(boolean down, CallbackInfo ci) {
        if (Burrow.bot() != null && Burrow.bot().working()) ci.cancel();
    }
}
