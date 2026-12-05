package attrium.ru.api.module.impl.combat;

import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.ModeSetting;
import attrium.ru.api.settings.impl.NumberSetting;
import attrium.ru.manager.FriendManager;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.ThreadLocalRandom;

/**
 * GrimAC 1.21.11 Simulation-safe SprintReset (Millisecond Engine on START_CLIENT_TICK).
 * - Yields to higher-priority modules (AutoCrystal, AutoMace, AutoTotem, AutoPearlCatch, ElytraHelper).
 * - Skips W-Tap / S-Tap when the enemy's head is facing away or the enemy is running away.
 * - Millisecond sliders (0-500ms release delay, 25-500ms hold duration; 250ms randomizes to 100-350ms).
 */
public class SprintReset extends Module {

    private static SprintReset instance;
    private static boolean hooksRegistered = false;

    private final ModeSetting mode = register(new ModeSetting("Mode", "Sprint reset method.", "Smart", "WTap", "STap", "Smart"));
    private final NumberSetting chance = register(new NumberSetting("Chance (%)", "Trigger chance per valid hit.", 85.0D, 10.0D, 100.0D, 5.0D));
    private final NumberSetting releaseDelayMs = register(new NumberSetting("Release Delay (ms)", "Milliseconds to wait before releasing W (0 - 500ms).", 0.0D, 0.0D, 500.0D, 5.0D));
    private final NumberSetting holdDurationMs = register(new NumberSetting("Hold Duration (ms)", "Base milliseconds to hold the reset (25 - 500ms; 250ms randomizes to 100-350ms).", 100.0D, 25.0D, 500.0D, 5.0D));
    private final BooleanSetting randomizeDelay = register(new BooleanSetting("Randomize Delay", "Randomize Hold Duration naturally around your setting (e.g. 250ms -> 100 to 350ms).", true));
    private final NumberSetting sTapRange = register(new NumberSetting("STap Range", "Max distance for Smart mode STap.", 2.35D, 1.50D, 3.00D, 0.05D));
    private final BooleanSetting selectHits = register(new BooleanSetting("Select Hits", "Skip reset if target is in hurt frames.", true));
    private final BooleanSetting onlySprinting = register(new BooleanSetting("Only Sprinting", "Only reset while sprinting.", true));
    private final BooleanSetting onlyPlayers = register(new BooleanSetting("Only Players", "Only trigger on players.", false));

    private enum ResetAction { NONE, WTAP, STAP }
    private enum Phase { IDLE, WAITING_RELEASE, HOLDING_RESET }

    private Phase phase = Phase.IDLE;
    private ResetAction activeAction = ResetAction.NONE;
    private long phaseReleaseAtMs = 0L;
    private long phaseHoldUntilMs = 0L;
    private long plannedHoldMs = 100L;
    private boolean overridingKeys = false;
    private long lastProcessedAttackTick = -100L;

    public SprintReset() {
        super("SprintReset", "Legitimately resets sprint after hits for extra knockback.", ModuleCategory.COMBAT);
        instance = this;
        registerStaticHooksOnce();
    }

    public static SprintReset getInstance() {
        return instance;
    }

    public static boolean isResettingSprint() {
        SprintReset mod = instance;
        return mod != null && mod.isEnabled() && (mod.phase == Phase.HOLDING_RESET || mod.overridingKeys);
    }

    public static boolean isStandaloneEnabled() {
        SprintReset mod = instance;
        return mod != null && mod.isEnabled();
    }

    public static void notifyHitTarget(LivingEntity target) {
        SprintReset mod = instance;
        if (mod != null && mod.isEnabled()) {
            mod.onClientAttack(target);
        }
    }

    public static boolean shouldSkipSprintResetForTarget(Minecraft mc, LivingEntity target) {
        if (mc == null || mc.player == null || target == null) {
            return true;
        }
        double toSelfX = mc.player.getX() - target.getX();
        double toSelfZ = mc.player.getZ() - target.getZ();
        double horizDist = Math.hypot(toSelfX, toSelfZ);
        if (horizDist < 0.05D) {
            return false;
        }
        double uToSelfX = toSelfX / horizDist;
        double uToSelfZ = toSelfZ / horizDist;

        float headYawRad = target.getYHeadRot() * ((float) Math.PI / 180.0F);
        double headDirX = -Math.sin(headYawRad);
        double headDirZ = Math.cos(headYawRad);
        double headFacingUsDot = headDirX * uToSelfX + headDirZ * uToSelfZ;
        if (headFacingUsDot < 0.0D) {
            return true;
        }

        double vx = target.getX() - target.xo;
        double vz = target.getZ() - target.zo;
        if (vx * vx + vz * vz < 1.0E-5D) {
            Vec3 dm = target.getDeltaMovement();
            vx = dm.x;
            vz = dm.z;
        }
        double awaySpeed = vx * (-uToSelfX) + vz * (-uToSelfZ);
        if (target.isSprinting() && awaySpeed > 0.04D) {
            return true;
        }
        return awaySpeed > 0.08D && target.hurtTime <= 2;
    }

    private static void registerStaticHooksOnce() {
        if (hooksRegistered) {
            return;
        }
        hooksRegistered = true;

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            SprintReset mod = instance;
            if (mod != null && world.isClientSide()) {
                mod.onClientAttack(entity);
            }
            return InteractionResult.PASS;
        });

        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            SprintReset mod = instance;
            if (mod != null) {
                mod.onPreMotionTick(client);
            }
        });
    }

    @Override
    protected void onEnable() {
        resetInputOverrides(Minecraft.getInstance());
    }

    @Override
    protected void onDisable() {
        resetInputOverrides(Minecraft.getInstance());
    }

    private long resolveRandomizedHoldMs() {
        long baseMs = Math.max(25L, Math.round(holdDurationMs.getValue()));
        if (!randomizeDelay.getValue()) {
            return baseMs;
        }
        // Maps 250ms (5t) -> 100ms..350ms (2t..7t), scaling proportionally for other values
        long downSpread = Math.min(150L, Math.max(25L, Math.round(baseMs * 0.60D)));
        long upSpread = baseMs >= 150L ? 100L : 50L;
        long minMs = Math.max(25L, baseMs - downSpread);
        long maxMs = Math.min(600L, baseMs + upSpread);
        return minMs >= maxMs
                ? minMs
                : ThreadLocalRandom.current().nextLong(minMs, maxMs + 1L);
    }

    private long resolveRandomizedReleaseDelayMs() {
        long baseMs = Math.max(0L, Math.round(releaseDelayMs.getValue()));
        if (!randomizeDelay.getValue() || baseMs <= 0L) {
            return baseMs;
        }
        long minMs = Math.max(0L, baseMs - 50L);
        long maxMs = Math.min(500L, baseMs + 50L);
        return ThreadLocalRandom.current().nextLong(minMs, maxMs + 1L);
    }

    private void onClientAttack(Entity target) {
        if (!isEnabled() || !(target instanceof LivingEntity living) || !living.isAlive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || mc.screen != null) {
            return;
        }
        if (MaceTarget.ActionManager.getInstance().isHigherPriorityBusy(MaceTarget.ActionManager.PRIO_LOW)) {
            return;
        }
        if (living instanceof ArmorStand) {
            return;
        }
        if (onlyPlayers.getValue() && !(living instanceof Avatar)) {
            return;
        }
        if (FriendManager.isFriend(living)
                || (living instanceof Player p && FriendManager.isFriend(p.getScoreboardName()))) {
            return;
        }
        if (onlySprinting.getValue() && !mc.player.isSprinting()) {
            return;
        }
        if (mc.player.isFallFlying() || mc.player.isInWater() || mc.player.isUsingItem()) {
            return;
        }
        if (shouldSkipSprintResetForTarget(mc, living)) {
            return;
        }

        long gameTick = mc.level.getGameTime();
        if (gameTick == lastProcessedAttackTick) {
            return;
        }
        lastProcessedAttackTick = gameTick;

        if (selectHits.getValue() && (living.hurtTime > 2 || mc.player.hurtTime >= 7)) {
            return;
        }

        if (ThreadLocalRandom.current().nextDouble(100.0D) >= chance.getValue()) {
            return;
        }

        ResetAction chosen = resolveAction(mc, living);
        if (chosen == ResetAction.NONE) {
            return;
        }

        // Schedule ms timestamps, executed strictly on START_CLIENT_TICK (never mutates keys mid-tick)
        long nowMs = System.currentTimeMillis();
        activeAction = chosen;
        plannedHoldMs = resolveRandomizedHoldMs();
        phaseReleaseAtMs = nowMs + resolveRandomizedReleaseDelayMs();
        phase = Phase.WAITING_RELEASE;
    }

    private ResetAction resolveAction(Minecraft mc, LivingEntity target) {
        String selected = mode.getValue();
        if ("WTap".equalsIgnoreCase(selected)) {
            return ResetAction.WTAP;
        }
        if ("STap".equalsIgnoreCase(selected)) {
            return ResetAction.STAP;
        }
        double dist = mc.player.distanceTo(target);
        return dist <= sTapRange.getValue() ? ResetAction.STAP : ResetAction.WTAP;
    }

    private void onPreMotionTick(Minecraft mc) {
        if (!isEnabled() || mc == null || mc.player == null || mc.level == null) {
            if (overridingKeys || phase != Phase.IDLE) {
                resetInputOverrides(mc);
            }
            return;
        }

        if (mc.screen != null
                || mc.player.isFallFlying()
                || MaceTarget.ActionManager.getInstance().isHigherPriorityBusy(MaceTarget.ActionManager.PRIO_LOW)) {
            if (overridingKeys || phase != Phase.IDLE) {
                resetInputOverrides(mc);
            }
            return;
        }

        if (phase == Phase.IDLE) {
            return;
        }

        long nowMs = System.currentTimeMillis();
        if (phase == Phase.WAITING_RELEASE) {
            if (nowMs >= phaseReleaseAtMs) {
                phase = Phase.HOLDING_RESET;
                phaseHoldUntilMs = nowMs + plannedHoldMs;
                applyInputOverride(mc, activeAction);
            }
            return;
        }

        if (phase == Phase.HOLDING_RESET) {
            if (nowMs >= phaseHoldUntilMs) {
                resetInputOverrides(mc);
            } else {
                applyInputOverride(mc, activeAction);
            }
        }
    }

    private void applyInputOverride(Minecraft mc, ResetAction action) {
        if (mc.options == null) {
            return;
        }
        overridingKeys = true;
        mc.options.keyUp.setDown(false);
        mc.options.keySprint.setDown(false);
        if (action == ResetAction.STAP) {
            mc.options.keyDown.setDown(true);
        }
    }

    private void resetInputOverrides(Minecraft mc) {
        if (overridingKeys && mc != null && mc.options != null) {
            restorePhysicalKey(mc, mc.options.keyUp);
            restorePhysicalKey(mc, mc.options.keyDown);
            restorePhysicalKey(mc, mc.options.keySprint);
        }
        overridingKeys = false;
        phase = Phase.IDLE;
        activeAction = ResetAction.NONE;
        phaseReleaseAtMs = 0L;
        phaseHoldUntilMs = 0L;
    }

    public static boolean isPhysicalKeyDown(Minecraft mc, KeyMapping mapping) {
        if (mc == null || mc.getWindow() == null || mapping == null) {
            return false;
        }
        try {
            InputConstants.Key inputKey = InputConstants.getKey(mapping.saveString());
            long handle = mc.getWindow().handle();
            if (handle == 0L) {
                return false;
            }
            return switch (inputKey.getType()) {
                case KEYSYM -> inputKey.getValue() > 0 && InputConstants.isKeyDown(mc.getWindow(), inputKey.getValue());
                case MOUSE -> inputKey.getValue() >= 0 && GLFW.glfwGetMouseButton(handle, inputKey.getValue()) == GLFW.GLFW_PRESS;
                default -> false;
            };
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void restorePhysicalKey(Minecraft mc, KeyMapping mapping) {
        if (mc == null || mapping == null) {
            return;
        }
        mapping.setDown(isPhysicalKeyDown(mc, mapping));
    }
}
