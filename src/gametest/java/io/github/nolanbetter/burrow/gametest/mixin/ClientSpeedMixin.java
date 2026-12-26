package io.github.nolanbetter.burrow.gametest.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The client never ticks faster than 20 times a second, even when the server does. Tests are in a hurry. */
@Mixin(Minecraft.class)
abstract class ClientSpeedMixin {
    @Inject(method = "getTickTargetMillis", at = @At("HEAD"), cancellable = true)
    private void burrow$hurry(float usual, CallbackInfoReturnable<Float> result) {
        result.setReturnValue(1000F / Integer.parseInt(System.getenv().getOrDefault("BURROW_SPEED", "60")));
    }
}
