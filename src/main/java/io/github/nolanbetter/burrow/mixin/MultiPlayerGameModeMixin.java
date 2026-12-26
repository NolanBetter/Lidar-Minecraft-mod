package io.github.nolanbetter.burrow.mixin;

import io.github.nolanbetter.burrow.Burrow;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Same for eating and blocking, which would stop because the use key isn't held. */
@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
    @Inject(method = "releaseUsingItem", at = @At("HEAD"), cancellable = true)
    private void burrow$keepUsing(Player player, CallbackInfo ci) {
        if (Burrow.bot() != null && Burrow.bot().working() && Burrow.bot().body.using()) ci.cancel();
    }
}
