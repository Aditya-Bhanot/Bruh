package attrium.ru.api.module.impl.player;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.ModeSetting;
import attrium.ru.api.settings.impl.NumberSetting;
import attrium.ru.manager.FreelookManager;

/**
 * 100% Legit Freelook Module (Minecraft 1.21.11 Official Mojang Mappings).
 * Supports Hold-to-Freelook (default) and Toggle-on-Bind modes with zero server packet changes.
 */
public class FreeLook extends Module {
    private static volatile FreeLook instance;
    private static boolean tickHookRegistered = false;

    private final ModeSetting activationMode = register(new ModeSetting(
            "Mode",
            "Hold activates Freelook while holding the bound key; Toggle switches ON/OFF.",
            "Hold",
            "Hold", "Toggle"
    ));

    private final BooleanSetting autoThirdPerson = register(new BooleanSetting(
            "Auto Third Person",
            "Automatically switches to third-person back view while Freelook is active.",
            true
    ));

    private final BooleanSetting invertPitch = register(new BooleanSetting(
            "Invert Pitch",
            "Inverts vertical camera look while orbiting.",
            false
    ));

    private final NumberSetting sensitivity = register(new NumberSetting(
            "Sensitivity",
            "Camera orbit sensitivity multiplier (0.25 - 2.0).",
            1.00D, 0.25D, 2.00D, 0.05D
    ));

    private Object lastWorldRef = null;
    private int lastPlayerId = -1;

    public FreeLook() {
        super("Freelook", "Orbits camera freely without altering movement or rotations", ModuleCategory.VISUAL);
        instance = this;
        syncSettingsToManager();
        registerTickHookOnce();
    }

    private static void registerTickHookOnce() {
        if (tickHookRegistered) {
            return;
        }
        tickHookRegistered = true;
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            FreeLook mod = instance;
            if (mod != null) {
                mod.onStartTick(client);
            }
        });
    }

    private void onStartTick(Minecraft client) {
        syncSettingsToManager();
        if (client == null || client.player == null || client.level == null) {
            lastWorldRef = null;
            lastPlayerId = -1;
            if (FreelookManager.isFreelooking()) {
                FreelookManager.deactivate(client);
            }
            if (isEnabled()) {
                setEnabled(false);
            }
            return;
        }

        boolean worldOrRespawnChanged = (client.level != lastWorldRef) || (client.player.getId() != lastPlayerId);
        lastWorldRef = client.level;
        lastPlayerId = client.player.getId();

        if (worldOrRespawnChanged || !client.player.isAlive()) {
            if (FreelookManager.isFreelooking()) {
                FreelookManager.deactivate(client);
            }
            if (isEnabled()) {
                setEnabled(false);
            }
            return;
        }

        if (isEnabled()) {
            if (!FreelookManager.isFreelooking() && (client.screen == null || !FreelookManager.isHoldMode())) {
                FreelookManager.activate(client);
            }
            FreelookManager.tickSafety(client);
        } else if (FreelookManager.isFreelooking()) {
            FreelookManager.deactivate(client);
        }
    }

    public static FreeLook getInstance() {
        return instance;
    }

    private void syncSettingsToManager() {
        FreelookManager.setHoldMode("Hold".equalsIgnoreCase(activationMode.getValue()));
        FreelookManager.setAutoThirdPerson(Boolean.TRUE.equals(autoThirdPerson.getValue()));
        FreelookManager.setInvertPitch(Boolean.TRUE.equals(invertPitch.getValue()));
        FreelookManager.setSensitivity(sensitivity.getValue().floatValue());
    }

    @Override
    protected void onEnable() {
        syncSettingsToManager();
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.player != null && mc.level != null && mc.player.isAlive()) {
            lastWorldRef = mc.level;
            lastPlayerId = mc.player.getId();
            if (mc.screen == null || !FreelookManager.isHoldMode()) {
                FreelookManager.activate(mc);
            }
        }
    }

    @Override
    protected void onDisable() {
        syncSettingsToManager();
        FreelookManager.deactivate(Minecraft.getInstance());
    }
}
