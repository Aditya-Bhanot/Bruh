package attrium.ru.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import attrium.ru.api.module.impl.visual.RenderOptimizerModule;

/**
 * Configurable World Entity Culling Mixin (Minecraft 1.21.11 Official Mappings — Sodium Compatible).
 * Reads volatile distance thresholds directly from RenderOptimizerModule with zero allocations.
 */
@Mixin(EntityRenderDispatcher.class)
public class EntityCullingMixin {

    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private <E extends Entity> void onShouldRender(
            E entity,
            Frustum frustum,
            double camX,
            double camY,
            double camZ,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (!RenderOptimizerModule.entityCullingActive) {
            return;
        }
        if (entity == null) {
            cir.setReturnValue(false);
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || entity == mc.player) {
            return;
        }

        if (entity instanceof EndCrystal) {
            return;
        }

        double dx = entity.getX() - camX;
        double dy = entity.getY() - camY;
        double dz = entity.getZ() - camZ;
        double distSq = dx * dx + dy * dy + dz * dz;

        if (entity instanceof ArmorStand) {
            if (distSq > RenderOptimizerModule.armorStandDistSq) {
                cir.setReturnValue(false);
            }
            return;
        }

        if (entity instanceof ItemEntity) {
            if (distSq > RenderOptimizerModule.itemDistSq) {
                cir.setReturnValue(false);
            }
            return;
        }

        if (entity instanceof LivingEntity living && !(entity instanceof Player)) {
            if (living.isDeadOrDying() || distSq > RenderOptimizerModule.mobDistSq) {
                cir.setReturnValue(false);
            }
        }
    }
}
