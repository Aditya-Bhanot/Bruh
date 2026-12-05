package attrium.ru.api.module.impl.misc;

import attrium.ru.api.events.annotation.SubscribeEvent;
import attrium.ru.api.events.impl.DrawEvent;
import attrium.ru.api.events.impl.TickEvent;
import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.module.impl.combat.MaceTarget;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.ModeSetting;
import attrium.ru.api.settings.impl.NumberSetting;
import attrium.ru.manager.Manager;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Advanced Chestplate <-> Elytra Hotbar Macro (Minecraft 1.21.11, Millisecond Engine).
 * - Supports SwapBack To Selected Slot (1-9) or returning to previous slot.
 * - When cancelling from gliding -> non-gliding with Re-equip Elytra enabled, swaps Chestplate
 *   to stop flight, then re-equips Elytra without re-entering glide state.
 */
public class ElytraHelper extends Module {

    private static final long BASE_SWAP_COOLDOWN_MS = 100L;
    private static final long MANUAL_OVERRIDE_LOCK_MS = 350L;
    private static final long MAX_GLIDE_WAIT_MS = 800L;
    private static final long MAX_GLIDE_CANCEL_CONFIRM_MS = 200L;

    private enum SwapPhase {
        IDLE,
        WAIT_BEFORE_EQUIP,
        RETRY_EQUIP,
        WAIT_BEFORE_REEQUIP_ELYTRA,
        WAIT_BEFORE_RETURN,
        WAIT_BEFORE_GLIDE,
        WAIT_BEFORE_FIREWORK,
        RETURN_AFTER_FIREWORK
    }

    private static ElytraHelper instance;
    private static int syncedGuiBoundKey = -1;
    private static boolean callbackPressLatched = false;
    private static volatile long manualSwapLockUntilMs = 0L;
    private static volatile long autoElytraReequipGuardUntilMs = 0L;

    private static boolean reflectionInitialized = false;
    private static Method moduleKeyGetterMethod = null;
    private static Field moduleKeyField = null;

    private final BooleanSetting autoStartGlide = register(new BooleanSetting(
            "Auto Glide",
            "Automatically start Elytra glide in mid-air after equipping",
            true
    ));
    private final BooleanSetting autoFirework = register(new BooleanSetting(
            "Auto Firework",
            "Use a hotbar Firework Rocket right after mid-air glide starts",
            false
    ));
    private final BooleanSetting reEquipElytraOnCancel = register(new BooleanSetting(
            "Re-equip Elytra",
            "When swapping out of gliding state, cancels glide with Chestplate then re-equips Elytra without gliding",
            true
    ));
    private final BooleanSetting swapBackToSelectedSlot = register(new BooleanSetting(
            "SwapBack To Selected Slot",
            "Switch to a chosen hotbar slot (1-9) after swapping instead of your previous slot",
            false
    ));
    private final ModeSetting slotSelector = register(new ModeSetting(
            "Slot",
            "Target hotbar slot (1-9) switched to when SwapBack To Selected Slot is enabled",
            "1",
            "1", "2", "3", "4", "5", "6", "7", "8", "9"
    ));
    private final BooleanSetting randomization = register(new BooleanSetting(
            "Randomization",
            "Add subtle millisecond timing jitter between macro stages",
            true
    ));
    private final NumberSetting minRandomMs = register(new NumberSetting(
            "Min Random (ms)",
            "Minimum millisecond delay per stage when Randomization is enabled",
            50.0D, 0.0D, 250.0D, 5.0D
    ));
    private final NumberSetting maxRandomMs = register(new NumberSetting(
            "Max Random (ms)",
            "Maximum millisecond delay per stage when Randomization is enabled",
            100.0D, 0.0D, 250.0D, 5.0D
    ));
    private final NumberSetting savedElytraKeyCode = register(new NumberSetting(
            "_elytraHelperKeyCode",
            "Internal saved keybind code",
            -1.0D, -200.0D, 400.0D, 1.0D
    ));

    private SwapPhase phase = SwapPhase.IDLE;
    private int targetArmorSlot = -1;
    private int previousHotbarSlot = -1;
    private boolean equippingElytra = false;
    private boolean cancelGlideAndReequip = false;
    private boolean queuedSwapPending = false;
    private long phaseEnteredTick = -1L;
    private long phaseReadyAtMs = 0L;
    private long reequipWaitStartedAtMs = 0L;
    private long glideStartedAtMs = 0L;
    private int lastProcessedStartTickId = -1;
    private long queuedSwapAtMs = 0L;
    private long clientTickCounter = 0L;
    private long nextAllowedSwapAtMs = 0L;
    private boolean wasBindPressedLastTick = false;
    private long lastPacketActionNanoTime = 0L;
    private boolean forcedJumpDown = false;
    private boolean releaseJumpBeforePulse = false;

    public ElytraHelper() {
        super("ElytraHelper", "Advanced hotbar Chestplate <-> Elytra + Glide/Rocket macro", ModuleCategory.MISC);
        instance = this;
        this.slotSelector.visibleWhen(this.swapBackToSelectedSlot::getValue);
        this.minRandomMs.visibleWhen(this.randomization::getValue);
        this.maxRandomMs.visibleWhen(this.randomization::getValue);
        this.savedElytraKeyCode.visibleWhen(() -> false);
        int saved = savedElytraKeyCode.getValue().intValue();
        if (saved != -1 && saved != 0) {
            syncedGuiBoundKey = saved;
        }
    }

    public static ElytraHelper getInstance() {
        if (instance == null) {
            instance = new ElytraHelper();
        }
        return instance;
    }

    public static boolean isManualSwapLockActive() {
        if (instance != null && instance.phase != SwapPhase.IDLE) {
            return true;
        }
        return System.currentTimeMillis() < manualSwapLockUntilMs;
    }

    public static void notifyAutoElytraReequipped(long guardDurationMs) {
        long until = System.currentTimeMillis() + Math.max(0L, guardDurationMs);
        if (until > autoElytraReequipGuardUntilMs) {
            autoElytraReequipGuardUntilMs = until;
        }
        if (instance != null && instance.phase == SwapPhase.IDLE) {
            instance.queuedSwapPending = false;
        }
    }

    public static boolean isAutoElytraReequipGuardActive() {
        return System.currentTimeMillis() < autoElytraReequipGuardUntilMs;
    }

    public static boolean isSwapBusy() {
        return instance != null && (instance.phase != SwapPhase.IDLE || instance.queuedSwapPending);
    }

    public static void setMacroBoundKey(int key) {
        int normalized = (key == 0 || key == GLFW.GLFW_KEY_UNKNOWN) ? -1 : key;
        syncedGuiBoundKey = normalized;
        if (instance != null) {
            instance.savedElytraKeyCode.setValue((double) normalized);
        }
    }

    public static int getMacroBoundKey() {
        if (syncedGuiBoundKey != -1) {
            return syncedGuiBoundKey;
        }
        if (instance != null) {
            int resolved = instance.resolveActiveBoundKey();
            if (resolved != -1 && resolved != 0) {
                syncedGuiBoundKey = resolved;
                return resolved;
            }
        }
        return -1;
    }

    public static void onMacroKeyPressedFromCallback(int key) {
        int bound = getMacroBoundKey();
        if (bound != -1 && key == bound) {
            callbackPressLatched = true;
        }
    }

    public static void tickMacroGlobal(Minecraft client, int guiBoundKey) {
        if (guiBoundKey != -1 && guiBoundKey != 0 && guiBoundKey != GLFW.GLFW_KEY_UNKNOWN) {
            syncedGuiBoundKey = guiBoundKey;
        }
        if (!Manager.isInStartClientTick()) {
            return;
        }
        ElytraHelper helper = getInstance();
        helper.processClientTick(client);
    }

    @Override
    protected void onDisable() {
        manualSwapLockUntilMs = 0L;
        releaseForcedJump(Minecraft.getInstance());
        resetState();
    }

    private void resetState() {
        this.phase = SwapPhase.IDLE;
        this.targetArmorSlot = -1;
        this.previousHotbarSlot = -1;
        this.equippingElytra = false;
        this.cancelGlideAndReequip = false;
        this.queuedSwapPending = false;
        this.phaseEnteredTick = -1L;
        this.phaseReadyAtMs = 0L;
        this.reequipWaitStartedAtMs = 0L;
        this.glideStartedAtMs = 0L;
        this.releaseJumpBeforePulse = false;
        callbackPressLatched = false;
    }

    @SubscribeEvent
    public void onDraw(DrawEvent event) {
    }

    @SubscribeEvent
    public void onTick(TickEvent.Pre event) {
    }

    private void processClientTick(Minecraft client) {
        if (!Manager.isInStartClientTick()) {
            return;
        }
        if (client == null || client.player == null || client.level == null || client.gameMode == null) {
            lastProcessedStartTickId = -1;
            releaseForcedJump(client);
            resetState();
            return;
        }

        MaceTarget.ActionManager.getInstance().onPreTickRender(client);

        int startTickId = Manager.getStartClientTickCount();
        if (startTickId == lastProcessedStartTickId) {
            return;
        }
        lastProcessedStartTickId = startTickId;
        clientTickCounter++;

        if (forcedJumpDown) {
            releaseForcedJump(client);
        }

        if (client.screen != null) {
            if (phase != SwapPhase.IDLE
                    && canSendPacketThisTick()
                    && MaceTarget.ActionManager.getInstance().canMutateHotbarSlotThisTick()) {
                int returnSlot = resolveReturnSlot();
                if (returnSlot >= 0 && returnSlot < 9) {
                    selectSlotSynced(client, returnSlot);
                }
            }
            resetState();
            wasBindPressedLastTick = false;
            return;
        }

        long nowMs = System.currentTimeMillis();
        if (queuedSwapPending && (nowMs - queuedSwapAtMs) > 450L) {
            queuedSwapPending = false;
        }

        boolean keyDown = isMacroKeyDown(client);
        boolean callbackTap = callbackPressLatched;
        callbackPressLatched = false;
        boolean risingEdge = callbackTap || (keyDown && !wasBindPressedLastTick);
        wasBindPressedLastTick = keyDown;

        if (risingEdge) {
            if (isAutoElytraReequipGuardActive()) {
                queuedSwapPending = false;
            } else {
                queuedSwapPending = true;
                queuedSwapAtMs = nowMs;
                manualSwapLockUntilMs = nowMs + MANUAL_OVERRIDE_LOCK_MS;
            }
        }

        if (phase != SwapPhase.IDLE) {
            if (!canSendPacketThisTick()) {
                return;
            }
            advanceMacro(client, nowMs);
            return;
        }

        if (queuedSwapPending
                && nowMs >= nextAllowedSwapAtMs
                && !client.player.isUsingItem()
                && canSendPacketThisTick()) {
            if (MaceTarget.ActionManager.getInstance().isSwapInProgress()
                    || !MaceTarget.ActionManager.getInstance().canMutateHotbarSlotThisTick()) {
                return;
            }
            if (isAutoElytraReequipGuardActive()) {
                queuedSwapPending = false;
                return;
            }
            queuedSwapPending = false;
            startSwapMacro(client, nowMs);
        }
    }

    private void startSwapMacro(Minecraft client, long nowMs) {
        boolean wearingElytra = client.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
        boolean wasGliding = wearingElytra && client.player.isFallFlying();
        int slot = wearingElytra ? findBestChestplateSlot(client) : findBestElytraSlot(client);
        if (slot < 0 || slot >= 9) {
            return;
        }

        this.equippingElytra = !wearingElytra;
        this.cancelGlideAndReequip = wasGliding && Boolean.TRUE.equals(reEquipElytraOnCancel.getValue());
        this.targetArmorSlot = slot;
        this.previousHotbarSlot = client.player.getInventory().getSelectedSlot();
        this.phaseEnteredTick = clientTickCounter;
        this.phaseReadyAtMs = nowMs + 45L;
        manualSwapLockUntilMs = nowMs + MANUAL_OVERRIDE_LOCK_MS;

        selectSlotSynced(client, slot);
        this.phase = SwapPhase.WAIT_BEFORE_EQUIP;
    }

    private void advanceMacro(Minecraft client, long nowMs) {
        MaceTarget.ActionManager actionMgr = MaceTarget.ActionManager.getInstance();
        switch (phase) {
            case WAIT_BEFORE_EQUIP -> {
                if (clientTickCounter <= phaseEnteredTick || nowMs < phaseReadyAtMs) {
                    return;
                }
                if (targetArmorSlot >= 0 && targetArmorSlot < 9) {
                    if (client.player.getInventory().getSelectedSlot() != targetArmorSlot) {
                        if (!actionMgr.canMutateHotbarSlotThisTick()) {
                            return;
                        }
                        selectSlotSynced(client, targetArmorSlot);
                        phaseEnteredTick = clientTickCounter;
                        phaseReadyAtMs = nowMs + 45L;
                        return;
                    }
                    if (!actionMgr.canInteractThisTick()) {
                        return;
                    }
                    InteractionResult res = client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
                    actionMgr.markInteractedThisTick();
                    markPacketActionSent();
                    boolean flipped = client.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA) == equippingElytra;
                    if (flipped || res.consumesAction()) {
                        phaseEnteredTick = clientTickCounter;
                        if (cancelGlideAndReequip) {
                            manualSwapLockUntilMs = nowMs + MANUAL_OVERRIDE_LOCK_MS;
                            reequipWaitStartedAtMs = nowMs;
                            phaseReadyAtMs = nowMs + Math.max(50L, computeReturnDelayMs());
                            phase = SwapPhase.WAIT_BEFORE_REEQUIP_ELYTRA;
                        } else {
                            phaseReadyAtMs = nowMs + computeReturnDelayMs();
                            phase = SwapPhase.WAIT_BEFORE_RETURN;
                        }
                    } else {
                        phaseEnteredTick = clientTickCounter;
                        phaseReadyAtMs = nowMs + 120L;
                        phase = SwapPhase.RETRY_EQUIP;
                    }
                } else {
                    finishMacroCooldown(nowMs);
                }
            }
            case RETRY_EQUIP -> {
                if (clientTickCounter <= phaseEnteredTick || nowMs < phaseReadyAtMs) {
                    return;
                }
                if (targetArmorSlot >= 0 && targetArmorSlot < 9) {
                    boolean flipped = client.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA) == equippingElytra;
                    ItemStack slotStack = client.player.getInventory().getItem(targetArmorSlot);
                    boolean slotStillExpected = equippingElytra
                            ? slotStack.is(Items.ELYTRA)
                            : getChestplateTier(slotStack) > 0;
                    if (!flipped && slotStillExpected) {
                        if (client.player.getInventory().getSelectedSlot() != targetArmorSlot) {
                            if (!actionMgr.canMutateHotbarSlotThisTick()) {
                                return;
                            }
                            selectSlotSynced(client, targetArmorSlot);
                            phaseEnteredTick = clientTickCounter;
                            phaseReadyAtMs = nowMs + 45L;
                            return;
                        }
                        if (!actionMgr.canInteractThisTick()) {
                            return;
                        }
                        client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
                        actionMgr.markInteractedThisTick();
                        markPacketActionSent();
                    }
                }
                phaseEnteredTick = clientTickCounter;
                boolean chestHasChestplateNow = !client.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
                if (cancelGlideAndReequip && chestHasChestplateNow) {
                    manualSwapLockUntilMs = nowMs + MANUAL_OVERRIDE_LOCK_MS;
                    reequipWaitStartedAtMs = nowMs;
                    phaseReadyAtMs = nowMs + Math.max(50L, computeReturnDelayMs());
                    phase = SwapPhase.WAIT_BEFORE_REEQUIP_ELYTRA;
                } else {
                    phaseReadyAtMs = nowMs + 45L;
                    phase = SwapPhase.WAIT_BEFORE_RETURN;
                }
            }
            case WAIT_BEFORE_REEQUIP_ELYTRA -> {
                // Re-equip Elytra AFTER glide has cancelled, without pulsing jump or entering glide state
                if (clientTickCounter <= phaseEnteredTick || nowMs < phaseReadyAtMs) {
                    return;
                }
                if (client.player.isFallFlying() && (nowMs - reequipWaitStartedAtMs) < MAX_GLIDE_CANCEL_CONFIRM_MS) {
                    return;
                }
                if (client.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
                    cancelGlideAndReequip = false;
                    equippingElytra = false;
                    phaseEnteredTick = clientTickCounter;
                    phaseReadyAtMs = nowMs + 45L;
                    phase = SwapPhase.WAIT_BEFORE_RETURN;
                    return;
                }
                int elytraSlot = (targetArmorSlot >= 0 && targetArmorSlot < 9
                        && client.player.getInventory().getItem(targetArmorSlot).is(Items.ELYTRA))
                        ? targetArmorSlot
                        : findBestElytraSlot(client);
                if (elytraSlot < 0 || elytraSlot >= 9) {
                    cancelGlideAndReequip = false;
                    equippingElytra = false;
                    phaseEnteredTick = clientTickCounter;
                    phaseReadyAtMs = nowMs + 45L;
                    phase = SwapPhase.WAIT_BEFORE_RETURN;
                    return;
                }
                if (client.player.getInventory().getSelectedSlot() != elytraSlot) {
                    if (!actionMgr.canMutateHotbarSlotThisTick()) {
                        return;
                    }
                    selectSlotSynced(client, elytraSlot);
                    phaseEnteredTick = clientTickCounter;
                    phaseReadyAtMs = nowMs + 45L;
                    return;
                }
                if (!actionMgr.canInteractThisTick()) {
                    return;
                }
                client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
                actionMgr.markInteractedThisTick();
                markPacketActionSent();

                // Explicitly keep equippingElytra=false so WAIT_BEFORE_RETURN does NOT trigger Auto Glide / Firework
                cancelGlideAndReequip = false;
                equippingElytra = false;
                manualSwapLockUntilMs = nowMs + MANUAL_OVERRIDE_LOCK_MS;
                phaseEnteredTick = clientTickCounter;
                phaseReadyAtMs = nowMs + computeReturnDelayMs();
                phase = SwapPhase.WAIT_BEFORE_RETURN;
            }
            case WAIT_BEFORE_RETURN -> {
                if (clientTickCounter <= phaseEnteredTick || nowMs < phaseReadyAtMs) {
                    return;
                }
                int returnSlot = resolveReturnSlot();
                if (returnSlot >= 0 && returnSlot < 9
                        && client.player.getInventory().getSelectedSlot() != returnSlot) {
                    if (!actionMgr.canMutateHotbarSlotThisTick()) {
                        return;
                    }
                    selectSlotSynced(client, returnSlot);
                }
                manualSwapLockUntilMs = nowMs + MANUAL_OVERRIDE_LOCK_MS;
                if (equippingElytra && Boolean.TRUE.equals(autoStartGlide.getValue()) && !client.player.onGround()) {
                    phaseEnteredTick = clientTickCounter;
                    glideStartedAtMs = nowMs;
                    phaseReadyAtMs = nowMs + 95L;
                    releaseJumpBeforePulse = client.options != null && client.options.keyJump.isDown();
                    phase = SwapPhase.WAIT_BEFORE_GLIDE;
                } else {
                    finishMacroCooldown(nowMs);
                }
            }
            case WAIT_BEFORE_GLIDE -> {
                if (client.player.onGround() || (nowMs - glideStartedAtMs) > MAX_GLIDE_WAIT_MS) {
                    finishMacroCooldown(nowMs);
                    return;
                }
                if (client.player.isFallFlying()) {
                    if (Boolean.TRUE.equals(autoFirework.getValue()) && findHotbarItem(client, Items.FIREWORK_ROCKET) >= 0) {
                        phaseEnteredTick = clientTickCounter;
                        phaseReadyAtMs = nowMs + 45L;
                        phase = SwapPhase.WAIT_BEFORE_FIREWORK;
                    } else {
                        finishMacroCooldown(nowMs);
                    }
                    return;
                }
                if (nowMs < phaseReadyAtMs) {
                    return;
                }
                tryStartAirGlide(client);
            }
            case WAIT_BEFORE_FIREWORK -> {
                if (clientTickCounter <= phaseEnteredTick || nowMs < phaseReadyAtMs) {
                    return;
                }
                int fwSlot = findHotbarItem(client, Items.FIREWORK_ROCKET);
                if (fwSlot >= 0 && fwSlot < 9
                        && client.player.isFallFlying()
                        && client.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
                    if (client.player.getInventory().getSelectedSlot() != fwSlot) {
                        if (!actionMgr.canMutateHotbarSlotThisTick()) {
                            return;
                        }
                        selectSlotSynced(client, fwSlot);
                        phaseEnteredTick = clientTickCounter;
                        phaseReadyAtMs = nowMs + 45L;
                        return;
                    }
                    if (!actionMgr.canInteractThisTick()) {
                        return;
                    }
                    client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
                    actionMgr.markInteractedThisTick();
                    markPacketActionSent();
                    phaseEnteredTick = clientTickCounter;
                    phaseReadyAtMs = nowMs + 45L;
                    phase = SwapPhase.RETURN_AFTER_FIREWORK;
                } else {
                    finishMacroCooldown(nowMs);
                }
            }
            case RETURN_AFTER_FIREWORK -> {
                if (clientTickCounter <= phaseEnteredTick || nowMs < phaseReadyAtMs) {
                    return;
                }
                int returnSlot = resolveReturnSlot();
                if (returnSlot >= 0 && returnSlot < 9
                        && client.player.getInventory().getSelectedSlot() != returnSlot) {
                    if (!actionMgr.canMutateHotbarSlotThisTick()) {
                        return;
                    }
                    selectSlotSynced(client, returnSlot);
                }
                finishMacroCooldown(nowMs);
            }
            default -> finishMacroCooldown(nowMs);
        }
    }

    private int resolveReturnSlot() {
        if (Boolean.TRUE.equals(swapBackToSelectedSlot.getValue())) {
            try {
                int parsed = Integer.parseInt(slotSelector.getValue().trim());
                if (parsed >= 1 && parsed <= 9) {
                    return parsed - 1;
                }
            } catch (NumberFormatException ignored) {
            }
            return 0;
        }
        return previousHotbarSlot;
    }

    private void finishMacroCooldown(long nowMs) {
        long jitterMs = Boolean.TRUE.equals(randomization.getValue()) ? computeReturnDelayMs() : 0L;
        nextAllowedSwapAtMs = nowMs + BASE_SWAP_COOLDOWN_MS + jitterMs;
        resetState();
    }

    private boolean tryStartAirGlide(Minecraft client) {
        if (!equippingElytra || !Boolean.TRUE.equals(autoStartGlide.getValue())) {
            return false;
        }
        if (client.player == null || client.options == null) {
            return false;
        }
        ItemStack chest = client.player.getItemBySlot(EquipmentSlot.CHEST);
        if (chest.isEmpty() || !chest.is(Items.ELYTRA) || chest.getDamageValue() >= chest.getMaxDamage() - 1) {
            return false;
        }
        if (client.player.onGround()
                || client.player.isFallFlying()
                || client.player.isInWater()
                || client.player.isInLava()
                || client.player.isPassenger()
                || client.player.onClimbable()
                || client.player.getAbilities().flying
                || client.player.hasEffect(MobEffects.LEVITATION)
                || client.player.hurtTime > 0) {
            return false;
        }
        if (client.player.getDeltaMovement().y >= -0.08D || client.player.fallDistance < 0.25F) {
            return false;
        }
        if (releaseJumpBeforePulse) {
            client.options.keyJump.setDown(false);
            releaseJumpBeforePulse = false;
            return false;
        }
        client.options.keyJump.setDown(true);
        forcedJumpDown = true;
        return true;
    }

    private void releaseForcedJump(Minecraft client) {
        if (forcedJumpDown && client != null && client.options != null) {
            client.options.keyJump.setDown(false);
        }
        forcedJumpDown = false;
    }

    private boolean canSendPacketThisTick() {
        MaceTarget.ActionManager mgr = MaceTarget.ActionManager.getInstance();
        return mgr.isSafePreMotionTick()
                && (System.nanoTime() - lastPacketActionNanoTime) >= 12_000_000L;
    }

    private void markPacketActionSent() {
        lastPacketActionNanoTime = System.nanoTime();
    }

    private void selectSlotSynced(Minecraft client, int targetSlot) {
        if (client == null || client.player == null || client.gameMode == null || targetSlot < 0 || targetSlot >= 9) {
            return;
        }
        if (client.player.getInventory().getSelectedSlot() != targetSlot) {
            client.player.getInventory().setSelectedSlot(targetSlot);
            MaceTarget.ActionManager.getInstance().markHotbarSlotMutated();
            markPacketActionSent();
        }
    }

    private long computeReturnDelayMs() {
        if (!Boolean.TRUE.equals(randomization.getValue())) {
            return 45L;
        }
        long a = Math.max(0L, Math.round(minRandomMs.getValue()));
        long b = Math.max(0L, Math.round(maxRandomMs.getValue()));
        long lo = Math.min(a, b);
        long hi = Math.max(a, b);
        long sampled = (lo == hi) ? lo : ThreadLocalRandom.current().nextLong(lo, hi + 1L);
        return Math.max(45L, sampled);
    }

    private int findHotbarItem(Minecraft client, Item item) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = client.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.is(item)) {
                return i;
            }
        }
        return -1;
    }

    private int findBestElytraSlot(Minecraft client) {
        int brokenFallback = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = client.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.is(Items.ELYTRA)) {
                if (stack.getDamageValue() < stack.getMaxDamage() - 1) {
                    return i;
                }
                if (brokenFallback == -1) {
                    brokenFallback = i;
                }
            }
        }
        return brokenFallback;
    }

    private int findBestChestplateSlot(Minecraft client) {
        int bestSlot = -1;
        int bestTier = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = client.player.getInventory().getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            int tier = getChestplateTier(stack);
            if (tier > bestTier) {
                bestTier = tier;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    private int getChestplateTier(ItemStack stack) {
        if (stack.is(Items.ELYTRA)) {
            return -1;
        }
        String id = stack.getItem().toString().toLowerCase(Locale.ROOT);
        if (!id.contains("chestplate") && !stack.is(ItemTags.CHEST_ARMOR)) {
            return -1;
        }
        if (id.contains("netherite")) return 6;
        if (id.contains("diamond")) return 5;
        if (id.contains("iron")) return 4;
        if (id.contains("chainmail")) return 3;
        if (id.contains("golden") || id.contains("copper")) return 2;
        if (id.contains("leather")) return 1;
        return 1;
    }

    private int resolveActiveBoundKey() {
        if (syncedGuiBoundKey != -1) {
            return syncedGuiBoundKey;
        }
        initModuleKeyReflectionOnce();
        try {
            if (moduleKeyGetterMethod != null) {
                Object val = moduleKeyGetterMethod.invoke(this);
                if (val instanceof Integer k && k != 0 && k != GLFW.GLFW_KEY_UNKNOWN) {
                    return k;
                }
            } else if (moduleKeyField != null) {
                int k = moduleKeyField.getInt(this);
                if (k != 0 && k != GLFW.GLFW_KEY_UNKNOWN) {
                    return k;
                }
            }
        } catch (Throwable ignored) {
        }
        int saved = savedElytraKeyCode.getValue().intValue();
        return (saved == 0 || saved == GLFW.GLFW_KEY_UNKNOWN) ? -1 : saved;
    }

    private static void initModuleKeyReflectionOnce() {
        if (reflectionInitialized) {
            return;
        }
        reflectionInitialized = true;
        for (Method m : Module.class.getDeclaredMethods()) {
            String n = m.getName().toLowerCase(Locale.ROOT);
            if (m.getParameterCount() == 0 && (m.getReturnType() == int.class || m.getReturnType() == Integer.class)
                    && (n.contains("key") || n.contains("bind"))) {
                m.setAccessible(true);
                moduleKeyGetterMethod = m;
                return;
            }
        }
        for (Field f : Module.class.getDeclaredFields()) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (f.getType() == int.class && (n.contains("key") || n.contains("bind"))) {
                f.setAccessible(true);
                moduleKeyField = f;
                return;
            }
        }
    }

    private boolean isMacroKeyDown(Minecraft client) {
        int code = resolveActiveBoundKey();
        if (code == -1 || code == 0 || code == GLFW.GLFW_KEY_UNKNOWN) {
            return false;
        }
        long handle = client.getWindow().handle();
        if (code < -1) {
            int mouseBtn = code <= -100 ? (-100 - code) : (-10 - code);
            return mouseBtn >= 0 && mouseBtn <= GLFW.GLFW_MOUSE_BUTTON_LAST
                    && GLFW.glfwGetMouseButton(handle, mouseBtn) == GLFW.GLFW_PRESS;
        }
        if (code >= GLFW.GLFW_KEY_SPACE && code <= GLFW.GLFW_KEY_LAST) {
            return InputConstants.isKeyDown(client.getWindow(), code)
                    || GLFW.glfwGetKey(handle, code) == GLFW.GLFW_PRESS;
        }
        return false;
    }
}
