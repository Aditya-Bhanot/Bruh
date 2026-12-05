package attrium.ru.api.module.impl.movement;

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
import attrium.ru.mixin.accessor.CarriedItemSyncInvoker;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * LungeHelper Module (Spear-Only, Millisecond Timing Engine — Minecraft 1.21.11).
 * - Yields to AutoMace only when looking downward (xRot > 0 deg).
 * - Calculates all randomization delays & timeouts in ms while executing strictly on START_CLIENT_TICK.
 */
public class LungeHelper extends Module {
    private static LungeHelper instance;

    private enum LungePhase {
        IDLE,
        HOLD_VISIBLE_SPEAR_BEFORE_SWAP_BACK
    }

    private final BooleanSetting keybindListener = register(new BooleanSetting(
            "Keybind: [NONE]",
            "Click to bind a key or mouse button for LungeHelper (ESC/DELETE to clear to NONE)",
            false
    ));

    private final BooleanSetting holdToSpam = register(new BooleanSetting(
            "Hold To Spam",
            "Continuously repeat the Spear lunge every time your attack bar reaches 100% while holding the keybind",
            false
    ));

    private final BooleanSetting swapBack = register(new BooleanSetting(
            "Swap Back",
            "Visibly return to your previously held hotbar slot after the Spear jab",
            true
    ));

    private final BooleanSetting swapBackToSelectedSlot = register(new BooleanSetting(
            "SwapBack To Selected Slot",
            "Switch to a defined hotbar slot (1-9) when you release the LungeHelper keybind",
            false
    ));

    private final ModeSetting slotSelector = register(new ModeSetting(
            "Slot",
            "Target hotbar slot (1-9) switched to upon releasing the keybind when SwapBack To Selected Slot is enabled",
            "1",
            "1", "2", "3", "4", "5", "6", "7", "8", "9"
    ));

    private final BooleanSetting randomization = register(new BooleanSetting(
            "Randomization",
            "Enable randomized millisecond delay between repeated lunges",
            true
    ));

    private final NumberSetting minRandomMs = register(new NumberSetting(
            "Min Random (ms)",
            "Minimum extra milliseconds (0 - 1000ms) to wait between repeated lunges",
            50.0D,
            0.0D,
            1000.0D,
            5.0D
    ));

    private final NumberSetting maxRandomMs = register(new NumberSetting(
            "Max Random (ms)",
            "Maximum extra milliseconds (0 - 1000ms) to wait between repeated lunges",
            100.0D,
            0.0D,
            1000.0D,
            5.0D
    ));

    private final ModeSetting cooldownSlotSelector = register(new ModeSetting(
            "Cooldown Slot",
            "Fast-recharge hotbar slot (1-9) to hold between lunges while holding the bind (e.g. empty hand or food)",
            "None",
            "None", "1", "2", "3", "4", "5", "6", "7", "8", "9"
    ));

    private final NumberSetting savedLungeKeyCode = register(new NumberSetting(
            "_lungeKeyCode",
            "Internal persisted GLFW keycode for LungeHelper keybind (default NONE = -1)",
            -1.0D,
            -200.0D,
            400.0D,
            1.0D
    ));

    private static volatile int syncedGuiBoundKey = -1;
    private static volatile boolean callbackPressLatched = false;
    private static Field cachedModuleKeyField = null;
    private static Method cachedModuleGetKeyMethod = null;
    private static boolean moduleKeyReflectionInit = false;

    private LungePhase phase = LungePhase.IDLE;
    private int initialHeldSlot = -1;
    private int activeSpearSlot = -1;
    private long spearHeldAtTick = -1L;
    private long spearSwapBackAtMs = 0L;
    private boolean lungeFiredDuringCurrentHold = false;
    private boolean pendingReleaseSwap = false;

    private boolean pendingSingleLunge = false;
    private long pendingSingleStartedAtMs = 0L;
    private boolean wasBindPressedLastTick = false;
    private boolean singleLungeFiredThisHold = false;
    private int lastProcessedStartTickId = -1;

    private long clientTickCounter = 0L;
    private long nextAllowedLungeAtMs = 0L;

    private static final long VISIBLE_SPEAR_HOLD_MS = 45L;
    private static final long MAX_PENDING_WAIT_MS = 1250L;

    public LungeHelper() {
        super("LungeHelper", "Executes timed weapon swaps for instant lunge momentum", ModuleCategory.COMBAT);
        instance = this;

        this.savedLungeKeyCode.visibleWhen(() -> false);
        this.slotSelector.visibleWhen(this.swapBackToSelectedSlot::getValue);
        this.minRandomMs.visibleWhen(this.randomization::getValue);
        this.maxRandomMs.visibleWhen(this.randomization::getValue);
        this.keybindListener.visibleWhen(() -> false);
    }

    public static LungeHelper getInstance() {
        if (instance == null) {
            instance = new LungeHelper();
        }
        return instance;
    }

    public static void setMacroBoundKey(int key) {
        int normalized = (key == 0 || key == GLFW.GLFW_KEY_UNKNOWN) ? -1 : key;
        syncedGuiBoundKey = normalized;
        if (instance != null) {
            try {
                instance.savedLungeKeyCode.setValue((double) normalized);
            } catch (Throwable ignored) {
            }
        }
    }

    public static int getMacroBoundKey() {
        if (instance != null) {
            return instance.resolveActiveBoundKey();
        }
        return syncedGuiBoundKey;
    }

    public static void onMacroKeyPressedFromCallback(int key) {
        if (key == -1 || key == 0 || key == GLFW.GLFW_KEY_UNKNOWN) {
            return;
        }
        int bound = getMacroBoundKey();
        if (bound == key) {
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
        LungeHelper mod = getInstance();
        if (mod != null) {
            mod.processClientTick(client);
        }
    }

    @Override
    protected void onEnable() {
    }

    @Override
    protected void onDisable() {
        resetState();
    }

    private void resetState() {
        this.phase = LungePhase.IDLE;
        this.initialHeldSlot = -1;
        this.activeSpearSlot = -1;
        this.spearHeldAtTick = -1L;
        this.spearSwapBackAtMs = 0L;
        this.lungeFiredDuringCurrentHold = false;
        this.pendingReleaseSwap = false;
        this.pendingSingleLunge = false;
        this.pendingSingleStartedAtMs = 0L;
        this.wasBindPressedLastTick = false;
        this.singleLungeFiredThisHold = false;
        callbackPressLatched = false;
    }

    @SubscribeEvent
    public void onDraw(DrawEvent event) {
    }

    @SubscribeEvent
    public void onTick(TickEvent.Pre event) {
    }

    public void processClientTick(Minecraft client) {
        if (!Manager.isInStartClientTick()) {
            return;
        }
        if (client == null || client.player == null || client.level == null || client.gameMode == null) {
            lastProcessedStartTickId = -1;
            resetState();
            return;
        }

        MaceTarget.ActionManager actionMgr = MaceTarget.ActionManager.getInstance();
        actionMgr.onPreTickRender(client);

        int startTickId = Manager.getStartClientTickCount();
        if (startTickId == lastProcessedStartTickId) {
            return;
        }
        lastProcessedStartTickId = startTickId;
        clientTickCounter++;
        long nowMs = System.currentTimeMillis();

        if (client.screen != null) {
            callbackPressLatched = false;
            wasBindPressedLastTick = false;
            pendingSingleLunge = false;
            if (phase != LungePhase.IDLE || lungeFiredDuringCurrentHold) {
                executeFinalReleaseSwap(client);
            }
            return;
        }

        boolean lookingDownward = client.player.getXRot() > 0.0F;
        boolean higherNonMaceBusy = attrium.ru.api.module.impl.misc.ElytraHelper.isSwapBusy()
                || actionMgr.isHigherPriorityBusy(MaceTarget.ActionManager.PRIO_AUTO_MACE);
        boolean yieldToAutoMace = lookingDownward
                && (MaceTarget.isMaceBusy() || MaceTarget.CombatStateManager.isMaceSmashLocked());
        if (higherNonMaceBusy || yieldToAutoMace) {
            return;
        } /* attrium-lunge-sync */

        boolean callbackTap = callbackPressLatched;
        callbackPressLatched = false;

        boolean keyDown = isLungeKeybindDown(client);
        boolean risingEdge = (keyDown && !wasBindPressedLastTick) || callbackTap;
        boolean fallingEdge = !keyDown && wasBindPressedLastTick;
        wasBindPressedLastTick = keyDown;

        if (risingEdge) {
            if (this.initialHeldSlot < 0 || this.initialHeldSlot > 8) {
                this.initialHeldSlot = client.player.getInventory().getSelectedSlot();
            }
            this.singleLungeFiredThisHold = false;
            this.lungeFiredDuringCurrentHold = false;
            this.pendingReleaseSwap = false;
            this.pendingSingleLunge = true;
            this.pendingSingleStartedAtMs = nowMs;
        }

        if (fallingEdge) {
            this.singleLungeFiredThisHold = false;
            if (this.lungeFiredDuringCurrentHold || this.phase != LungePhase.IDLE) {
                this.pendingReleaseSwap = true;
            }
        }

        if (phase == LungePhase.HOLD_VISIBLE_SPEAR_BEFORE_SWAP_BACK) {
            if (clientTickCounter > spearHeldAtTick && nowMs >= spearSwapBackAtMs && actionMgr.isSafePreMotionTick()) {
                if (!keyDown || pendingReleaseSwap) {
                    executeFinalReleaseSwap(client);
                } else {
                    executeMidHoldSwapBack(client);
                }
            }
            return;
        }

        if (!keyDown && pendingReleaseSwap && !pendingSingleLunge) {
            if (actionMgr.isSafePreMotionTick()) {
                executeFinalReleaseSwap(client);
            }
            return;
        }

        boolean wantsSpam = keyDown && Boolean.TRUE.equals(holdToSpam.getValue());
        boolean wantsSingle = pendingSingleLunge && !singleLungeFiredThisHold;

        if (!wantsSpam && !wantsSingle) {
            return;
        }

        if (pendingSingleLunge && (nowMs - pendingSingleStartedAtMs) > MAX_PENDING_WAIT_MS) {
            pendingSingleLunge = false;
            if (!keyDown && pendingReleaseSwap && actionMgr.isSafePreMotionTick()) {
                executeFinalReleaseSwap(client);
            }
            return;
        }

        if (client.player.isUsingItem()
                || client.player.isFallFlying()
                || client.player.isInWater()
                || client.player.isPassenger()
                || (!client.player.getAbilities().instabuild && client.player.getFoodData().getFoodLevel() <= 6)
                || !actionMgr.isSafePreMotionTick()
                || actionMgr.isSwapInProgress()
                || !actionMgr.canMutateHotbarSlotThisTick()) {
            return;
        }

        int spearSlot = findSpearHotbarSlot(client);
        if (spearSlot == -1) {
            pendingSingleLunge = false;
            return;
        }

        boolean attackReady = client.player.getAttackStrengthScale(0.5F) >= 1.0F;
        if (!attackReady || isSpearOnCooldown(client, spearSlot) || nowMs < nextAllowedLungeAtMs) {
            int cooldownSlot = getSelectedCooldownSlotIndex();
            if (cooldownSlot >= 0 && cooldownSlot < 9 && client.player.getInventory().getSelectedSlot() != cooldownSlot) {
                selectHotbarSlotWithPacket(client, cooldownSlot);
            }
            return;
        }

        executeLegitVisibleSpearLunge(client, spearSlot, nowMs);

        pendingSingleLunge = false;
        singleLungeFiredThisHold = true;
        lungeFiredDuringCurrentHold = true;
        if (!keyDown) {
            pendingReleaseSwap = true;
        }
        long extraMs = Boolean.TRUE.equals(randomization.getValue()) ? computeRandomizedDelayMs() : 0L;
        nextAllowedLungeAtMs = nowMs + Math.max(50L, extraMs);
    }

    private void executeLegitVisibleSpearLunge(Minecraft client, int spearSlot, long nowMs) {
        if (!MaceTarget.ActionManager.getInstance().canInteractThisTick()) {
            return;
        }
        if (client == null || client.player == null || client.player.connection == null) {
            return;
        }

        int currentSlot = client.player.getInventory().getSelectedSlot();
        if (initialHeldSlot < 0 || initialHeldSlot > 8) {
            initialHeldSlot = currentSlot;
        }
        activeSpearSlot = spearSlot;

        if (currentSlot != spearSlot) {
            client.player.getInventory().setSelectedSlot(spearSlot);
            if (client.gameMode != null) {
                ((CarriedItemSyncInvoker) client.gameMode).attrium$ensureHasSentCarriedItem();
            }
            MaceTarget.ActionManager.getInstance().markHotbarSlotMutated();
        }

        client.player.connection.send(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.STAB,
                BlockPos.ZERO,
                Direction.DOWN
        ));
        MaceTarget.ActionManager.getInstance().markInteractedThisTick();
        client.player.swing(InteractionHand.MAIN_HAND);
        client.player.resetAttackStrengthTicker();

        this.spearHeldAtTick = clientTickCounter;
        this.spearSwapBackAtMs = nowMs + VISIBLE_SPEAR_HOLD_MS;
        this.phase = LungePhase.HOLD_VISIBLE_SPEAR_BEFORE_SWAP_BACK;
    }

    private void executeMidHoldSwapBack(Minecraft client) {
        int cooldownSlot = getSelectedCooldownSlotIndex();
        if (cooldownSlot >= 0 && cooldownSlot < 9) {
            selectHotbarSlotWithPacket(client, cooldownSlot);
        } else if (Boolean.TRUE.equals(swapBack.getValue())
                && initialHeldSlot >= 0 && initialHeldSlot < 9
                && initialHeldSlot != activeSpearSlot) {
            selectHotbarSlotWithPacket(client, initialHeldSlot);
        }
        spearHeldAtTick = -1L;
        phase = LungePhase.IDLE;
    }

    private void executeFinalReleaseSwap(Minecraft client) {
        if (Boolean.TRUE.equals(swapBackToSelectedSlot.getValue())) {
            int targetSlot = getSelectedReturnSlotIndex();
            if (targetSlot >= 0 && targetSlot < 9) {
                selectHotbarSlotWithPacket(client, targetSlot);
            }
        } else if (Boolean.TRUE.equals(swapBack.getValue())
                && initialHeldSlot >= 0 && initialHeldSlot < 9) {
            selectHotbarSlotWithPacket(client, initialHeldSlot);
        }

        phase = LungePhase.IDLE;
        spearHeldAtTick = -1L;
        initialHeldSlot = -1;
        activeSpearSlot = -1;
        lungeFiredDuringCurrentHold = false;
        pendingReleaseSwap = false;
    }

    private void selectHotbarSlotWithPacket(Minecraft client, int targetSlot) {
        if (client == null || client.player == null || client.player.getInventory() == null) {
            return;
        }
        if (targetSlot < 0 || targetSlot >= 9) {
            return;
        }
        if (client.player.getInventory().getSelectedSlot() != targetSlot) {
            client.player.getInventory().setSelectedSlot(targetSlot);
            MaceTarget.ActionManager.getInstance().markHotbarSlotMutated();
        }
    }

    private int findSpearHotbarSlot(Minecraft client) {
        if (client == null || client.player == null || client.player.getInventory() == null) {
            return -1;
        }
        int bestEnchantedFallback = -1;
        int plainFallback = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = client.player.getInventory().getItem(i);
            if (!isSpearItem(stack)) {
                continue;
            }
            for (var holder : stack.getEnchantments().keySet()) {
                if (holder.getRegisteredName().toLowerCase(Locale.ROOT).contains("lunge")) {
                    return i;
                }
            }
            if (!stack.getEnchantments().isEmpty() && bestEnchantedFallback == -1) {
                bestEnchantedFallback = i;
            } else if (plainFallback == -1) {
                plainFallback = i;
            }
        }
        return bestEnchantedFallback != -1 ? bestEnchantedFallback : plainFallback;
    }

    private boolean isSpearItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        try {
            if (stack.get(DataComponents.PIERCING_WEAPON) != null) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        Object key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (key != null) {
            String path = key.toString().toLowerCase(Locale.ROOT);
            if (path.contains("spear")) {
                return true;
            }
        }
        return false;
    }

    private boolean isSpearOnCooldown(Minecraft client, int spearSlot) {
        if (client == null || client.player == null || spearSlot < 0 || spearSlot >= 9) {
            return false;
        }
        ItemStack spear = client.player.getInventory().getItem(spearSlot);
        return !spear.isEmpty() && client.player.getCooldowns().isOnCooldown(spear);
    }

    private long computeRandomizedDelayMs() {
        long a = Math.max(0L, Math.round(minRandomMs.getValue()));
        long b = Math.max(0L, Math.round(maxRandomMs.getValue()));
        long lo = Math.min(a, b);
        long hi = Math.max(a, b);
        if (hi <= 0L) {
            return 0L;
        }
        return lo == hi ? lo : ThreadLocalRandom.current().nextLong(lo, hi + 1L);
    }

    private int getSelectedReturnSlotIndex() {
        try {
            int parsed = Integer.parseInt(slotSelector.getValue().trim());
            if (parsed >= 1 && parsed <= 9) {
                return parsed - 1;
            }
        } catch (NumberFormatException ignored) {
        }
        return 0;
    }

    private int getSelectedCooldownSlotIndex() {
        String val = cooldownSlotSelector.getValue();
        if (val == null || "None".equalsIgnoreCase(val.trim())) {
            return -1;
        }
        try {
            int parsed = Integer.parseInt(val.trim());
            if (parsed >= 1 && parsed <= 9) {
                return parsed - 1;
            }
        } catch (NumberFormatException ignored) {
        }
        return -1;
    }

    private static void initModuleKeyReflectionOnce() {
        if (moduleKeyReflectionInit) {
            return;
        }
        moduleKeyReflectionInit = true;
        try {
            for (Method m : Module.class.getDeclaredMethods()) {
                String n = m.getName().toLowerCase(Locale.ROOT);
                if (m.getParameterCount() == 0 && m.getReturnType() == int.class
                        && (n.contains("key") || n.contains("bind"))) {
                    m.setAccessible(true);
                    cachedModuleGetKeyMethod = m;
                    break;
                }
            }
            for (Field f : Module.class.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) && f.getType() == int.class) {
                    f.setAccessible(true);
                    cachedModuleKeyField = f;
                    String fn = f.getName().toLowerCase(Locale.ROOT);
                    if (fn.contains("key") || fn.contains("bind")) {
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private int resolveActiveBoundKey() {
        if (syncedGuiBoundKey != -1 && syncedGuiBoundKey != 0 && syncedGuiBoundKey != GLFW.GLFW_KEY_UNKNOWN) {
            return syncedGuiBoundKey;
        }
        initModuleKeyReflectionOnce();
        try {
            if (cachedModuleGetKeyMethod != null) {
                Object v = cachedModuleGetKeyMethod.invoke(this);
                if (v instanceof Number n) {
                    int k = n.intValue();
                    if (k != -1 && k != 0 && k != GLFW.GLFW_KEY_UNKNOWN) {
                        return k;
                    }
                }
            }
            if (cachedModuleKeyField != null) {
                int k = cachedModuleKeyField.getInt(this);
                if (k != -1 && k != 0 && k != GLFW.GLFW_KEY_UNKNOWN) {
                    return k;
                }
            }
        } catch (Throwable ignored) {
        }
        int saved = (int) Math.round(savedLungeKeyCode.getValue());
        if (saved != -1 && saved != 0 && saved != GLFW.GLFW_KEY_UNKNOWN) {
            return saved;
        }
        return -1;
    }

    private boolean isLungeKeybindDown(Minecraft client) {
        if (client == null || client.getWindow() == null) {
            return false;
        }
        int code = resolveActiveBoundKey();
        if (code == -1 || code == 0 || code == GLFW.GLFW_KEY_UNKNOWN) {
            return false;
        }
        long windowHandle = client.getWindow().handle();
        if (windowHandle == 0L) {
            return false;
        }
        if (code < -1) {
            int btn = code <= -100 ? (-100 - code) : (-10 - code);
            return btn >= 0 && btn <= GLFW.GLFW_MOUSE_BUTTON_8
                    && GLFW.glfwGetMouseButton(windowHandle, btn) == GLFW.GLFW_PRESS;
        }
        if (code >= GLFW.GLFW_KEY_SPACE && code <= GLFW.GLFW_KEY_LAST) {
            return InputConstants.isKeyDown(client.getWindow(), code)
                    || GLFW.glfwGetKey(windowHandle, code) == GLFW.GLFW_PRESS;
        }
        return false;
    }
}
