package attrium.ru.api.module.impl.movement;

import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.ModeSetting;

/**
 * Single centralized MoveFix module used by every silent-rotation feature
 * (AutoMace, SilentAura, Aura, AutoPearlCatch, AutoCrystal, RotationManager).
 */
public final class MoveFix extends Module {
    private static MoveFix instance;

    private final ModeSetting mode = register(new ModeSetting(
            "Mode",
            "Silent rotates your WASD inputs to keep moving toward your camera; Strict moves along the silent server rotation.",
            "Silent",
            "Silent", "Strict"
    ));

    private final BooleanSetting elytraFix = register(new BooleanSetting(
            "Elytra Fix",
            "Aligns Elytra flight physics with silent server rotations.",
            true
    ));

    public MoveFix() {
        super("MoveFix", "Aligns movement, jumping, and Elytra physics with silent rotations.", ModuleCategory.MOVEMENT);
        instance = this;
    }

    public static MoveFix getInstance() {
        if (instance == null) {
            instance = new MoveFix();
        }
        return instance;
    }

    public static boolean isActive() {
        return instance != null && instance.isEnabled();
    }

    public static boolean isSilentInputFix() {
        return isActive() && "Silent".equalsIgnoreCase(instance.mode.getValue());
    }

    public static boolean isStrictMode() {
        return isActive() && "Strict".equalsIgnoreCase(instance.mode.getValue());
    }

    public static boolean isElytraFixActive() {
        return isActive() && Boolean.TRUE.equals(instance.elytraFix.getValue());
    }
}
