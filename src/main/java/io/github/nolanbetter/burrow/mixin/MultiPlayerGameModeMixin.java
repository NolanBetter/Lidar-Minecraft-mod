package io.github.nolanbetter.burrow.mixin;

import io.github.nolanbetter.burrow.Burrow;
import io.github.nolanbetter.burrow.pvp.PvpHelp;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
    /** Like digging: eating and blocking would stop because the use key isn't held. */
    @Inject(method = "releaseUsingItem", at = @At("HEAD"), cancellable = true)
    private void burrow$keepUsing(Player player, CallbackInfo ci) {
        if (Burrow.bot() != null && Burrow.bot().working() && Burrow.bot().body.using()) ci.cancel();
    }

    @Inject(method = "useItemOn", at = @At("HEAD"))
    private void burrow$beforeUseOn(LocalPlayer player, InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> ci) { PvpHelp.beforeUseOn(player, hand, hit); }

    @Inject(method = "useItemOn", at = @At("RETURN"))
    private void burrow$afterUseOn(LocalPlayer player, InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> ci) { PvpHelp.afterUseOn(player, ci.getReturnValue()); }

    @Inject(method = "useItem", at = @At("RETURN"))
    private void burrow$afterUse(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> ci) { PvpHelp.afterUse(player, hand, ci.getReturnValue()); }

    @Inject(method = "attack", at = @At("RETURN"))
    private void burrow$afterAttack(Player player, Entity target, CallbackInfo ci) { PvpHelp.afterAttack(player, target); }
}
