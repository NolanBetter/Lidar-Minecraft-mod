package io.github.nolanbetter.burrow.mixin;

import io.github.nolanbetter.burrow.pvp.PvpHelp;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ParticleEngine.class)
abstract class ParticleEngineMixin {
    @Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
    private void burrow$hide(ParticleOptions p, double x, double y, double z, double dx, double dy, double dz, CallbackInfoReturnable<Particle> ci) {
        if (PvpHelp.hides(p)) ci.setReturnValue(null);
    }
}
