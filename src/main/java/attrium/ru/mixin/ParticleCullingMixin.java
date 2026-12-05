package attrium.ru.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import attrium.ru.api.module.impl.visual.RenderOptimizerModule;

/**
 * Configurable World Particle Culling & Combat Particle Cap Mixin (Minecraft 1.21.11).
 * Reads volatile primitives directly from RenderOptimizerModule with zero allocations.
 */
@Mixin(ParticleEngine.class)
public class ParticleCullingMixin {

    @Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
    private void onCreateParticle(
            ParticleOptions options,
            double x,
            double y,
            double z,
            double xSpeed,
            double ySpeed,
            double zSpeed,
            CallbackInfoReturnable<Particle> cir
    ) {
        if (!RenderOptimizerModule.particleCullingActive && !RenderOptimizerModule.capCombatParticlesActive) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) {
            return;
        }

        if (RenderOptimizerModule.particleCullingActive) {
            double dx = x - mc.player.getX();
            double dy = y - mc.player.getY();
            double dz = z - mc.player.getZ();
            if ((dx * dx + dy * dy + dz * dz) > RenderOptimizerModule.particleDistSq) {
                cir.setReturnValue(null);
                return;
            }
        }

        if (RenderOptimizerModule.capCombatParticlesActive && mc.level != null) {
            if (RenderOptimizerModule.shouldThrottleParticle(options, mc.level.getGameTime())) {
                cir.setReturnValue(null);
            }
        }
    }
}
