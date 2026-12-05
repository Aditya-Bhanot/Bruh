package attrium.ru.api.module.impl.movement;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.screens.ClickGui;

public final class AutoSprint extends Module {
    public AutoSprint() {
        super("Auto Sprint", "Keeps sprint enabled while moving.", ModuleCategory.MOVEMENT);
    }

    @Override
    public void onTick(Minecraft client) {
        if (client == null || client.player == null || client.options == null || client.getWindow() == null) {
            return;
        }

        // Yield cleanly to W-Tap / S-Tap sprint resets (SprintReset & TriggerBot)
        if (attrium.ru.api.module.impl.combat.SprintReset.isResettingSprint()
                || attrium.ru.api.module.impl.combat.TriggerBot.isResettingSprint()) {
            client.options.keySprint.setDown(false);
            return;
        }

        // Priority strictly lower than AutoCrystal, AutoMace, AutoTotem, AutoPearlCatch, and ElytraHelper
        if (attrium.ru.api.module.impl.combat.MaceTarget.ActionManager.getInstance()
                .isHigherPriorityBusy(attrium.ru.api.module.impl.combat.MaceTarget.ActionManager.PRIO_LOW)) {
            return;
        }

        if (client.screen != null) {
            boolean movingForwardInGui = client.screen instanceof ClickGui
                    && isPressed(client, client.options.keyUp)
                    && !isPressed(client, client.options.keyDown);
            client.options.keySprint.setDown(movingForwardInGui);
            return;
        }

        boolean movingForward = isPressed(client, client.options.keyUp)
                && !isPressed(client, client.options.keyDown);
        client.options.keySprint.setDown(movingForward);
    }

    private boolean isPressed(Minecraft client, KeyMapping key) {
        InputConstants.Key inputKey = InputConstants.getKey(key.saveString());
        long handle = client.getWindow().handle();
        return switch (inputKey.getType()) {
            case KEYSYM -> InputConstants.isKeyDown(client.getWindow(), inputKey.getValue());
            case MOUSE -> GLFW.glfwGetMouseButton(handle, inputKey.getValue()) == GLFW.GLFW_PRESS;
            default -> false;
        };
    }
}
