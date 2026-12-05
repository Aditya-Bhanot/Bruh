package attrium.ru.mixin;

import attrium.ru.api.module.impl.misc.NameProtectModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Overrides PlayerInfo#getSkin() for the local player when NameProtect -> Hide Skin
 * is enabled so Tab list heads, HUD avatars, and player rendering all display classic Steve.
 */
@Mixin(PlayerInfo.class)
public class NameProtectPlayerInfoSkinMixin {

    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void attrium$hideLocalPlayerInfoSkin(CallbackInfoReturnable<PlayerSkin> cir) {
        if (!NameProtectModule.isHideSkinActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.getConnection() == null) {
            return;
        }
        if ((Object) this != mc.getConnection().getPlayerInfo(mc.player.getUUID())) {
            return;
        }
        PlayerSkin steveSkin = NameProtectModule.getDefaultSteveSkin();
        if (steveSkin != null) {
            cir.setReturnValue(steveSkin);
        }
    }
}
