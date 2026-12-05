package attrium.ru.mixin;

import attrium.ru.api.module.impl.misc.NameProtectModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Overrides the local player's skin/cape/elytra texture with classic Steve
 * when NameProtect -> Hide Skin is enabled (3rd-person, 1st-person arm, 3D GUI model).
 */
@Mixin(AbstractClientPlayer.class)
public class NameProtectSkinMixin {

    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void attrium$hideLocalPlayerSkin(CallbackInfoReturnable<PlayerSkin> cir) {
        if (!NameProtectModule.isHideSkinActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || (Object) this != mc.player) {
            return;
        }
        PlayerSkin steveSkin = NameProtectModule.getDefaultSteveSkin();
        if (steveSkin != null) {
            cir.setReturnValue(steveSkin);
        }
    }
}
