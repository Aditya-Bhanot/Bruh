package attrium.ru.api.module.impl.combat;





import attrium.ru.mixin.accessor.CarriedItemSyncInvoker;
import attrium.ru.api.module.impl.misc.ElytraHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Avatar;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.Locale;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import attrium.ru.api.events.annotation.SubscribeEvent;
import attrium.ru.api.events.impl.DrawEvent;
import attrium.ru.api.events.impl.PlayerTravelEvent;
import attrium.ru.api.events.impl.RotationUpdateEvent;
import attrium.ru.api.events.impl.WorldRenderEvent;
import attrium.ru.api.events.types.EventPhase;
import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.module.impl.combat.aura.Angle;
import attrium.ru.api.module.impl.combat.aura.AngleConfig;
import attrium.ru.api.module.impl.combat.aura.AngleConnection;
import attrium.ru.api.module.impl.combat.aura.MathAngle;
import attrium.ru.api.module.impl.combat.aura.impl.RotateConstructor;
import attrium.ru.api.module.impl.combat.aura.util.MathUtils;
import attrium.ru.api.module.impl.combat.aura.util.StopWatch;
import attrium.ru.api.module.impl.combat.aura.util.TaskPriority;
import attrium.ru.api.module.impl.movement.ElytraTarget;
import attrium.ru.api.settings.Setting;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.ModeSetting;
import attrium.ru.api.settings.impl.MultiModeSetting;
import attrium.ru.api.settings.impl.NumberSetting;
import attrium.ru.api.settings.impl.RangeSetting;
import attrium.ru.utils.inventory.lookup.InventoryUtils;
import attrium.ru.utils.render.Render3D;
import attrium.ru.utils.repository.friend.FriendUtils;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * GrimAC-Safe Fast Legit Hotbar AutoMace Controller (Mojang 1.21.11 Official Mappings):
 * 1. Zero Simulation, Zero BadPacketsJ, & Zero Post Flags:
 *    - Pre-tick hotbar slot transitions run at ClientTickEvents.START_CLIENT_TICK (before Minecraft.handleKeybinds()
 *      and before LocalPlayer.aiStep()).
 *    - Camera rotation updates in Legit and Strict modes run strictly in DrawEvent (DrawEvent.Layer.GAME)
 *      before the client tick begins—never between LocalPlayer.aiStep() (Entity.moveRelative) and
 *      LocalPlayer.sendPosition(), so movement physics and packet rotations match 100%.
 * 2. Zero False Aim / Unequip When Jumping Near Enemy:
 *    - Normal jumping reaches at most 1.252 blocks. AutoMace strictly requires fallDistance >= 1.60m (or active
 *      isFallFlying() Elytra/Rocket glide with speed >= 0.68 or altitude >= 1.6m) before aiming or unequipping.
 * 3. Click-to-Bind "Toggle Bind: [NONE]" to turn AutoMace ON/OFF with any key or mouse button.
 */
public class MaceTarget extends Module {
    private final net.minecraft.core.BlockPos.MutableBlockPos attriumScratchBlockPos = new net.minecraft.core.BlockPos.MutableBlockPos();
    private static MaceTarget instance;

    private static final int TARGET_WIREFRAME_COLOR = 0xAA5EF2D6;
    private static final double INNER_20_PERCENT_HALF_RATIO = 0.10D;
    private static final double MIN_FAR_ROTATION_DEG_PER_TICK = 40.0D;
    private static final double MAX_FAR_ROTATION_DEG_PER_TICK = 60.0D;
    private static final double PD_DECELERATION_CONE_DEGREES = 32.0D;
    private static final double MIN_NON_GLIDE_FALL_BLOCKS = 1.50D;
    private static final int HOTBAR_SCAN_INTERVAL_TICKS = 4;

    /**
     * GrimAC-Safe Legit Hotbar ActionManager:
     * Executes hotbar slot changes at START_CLIENT_TICK (before Minecraft.handleKeybinds() and LocalPlayer.aiStep()).
     */
    public static final class ActionManager {
        private static final ActionManager INSTANCE = new ActionManager();

        public enum ActionPriority {
            CRITICAL(0),
            AUTO_ELYTRA_UNEQUIP(1),
            AUTO_MACE_STRIKE(2),
            COMBAT(2),
            AUTO_ELYTRA_EQUIP(3),
            MOVEMENT(3),
            UTILITY(4);

            private final int rank;

            ActionPriority(int rank) {
                this.rank = rank;
            }

            public int getRank() {
                return rank;
            }

            public boolean outranks(ActionPriority other) {
                return other == null || this.rank < other.rank;
            }

            public boolean outranksOrEquals(ActionPriority other) {
                return other == null || this.rank <= other.rank;
            }
        }

        private enum ConsolidatedSwapStage {
            IDLE,
            WAIT_FOR_KEYBIND_USE,
            WAIT_TO_RESTORE
        }

        private static final double GLOBAL_MIN_CPS = 11.0D;
        private static final double GLOBAL_MAX_CPS = 15.0D;
        private static final long CRITICAL_LOCK_FAILSAFE_MS = 350L;
        private static final long GENERAL_LOCK_FAILSAFE_MS = 400L;

        private volatile ActionPriority activeLockPriority = null;
        private volatile String activeLockOwnerName = "";
        private volatile long lockAcquiredAtMs = 0L;

        private ConsolidatedSwapStage swapStage = ConsolidatedSwapStage.IDLE;
        private ActionPriority queuedSwapPriority = null;
        private int targetHotbarSlot = -1;
        private int restoreHotbarSlot = -1;
        private int stageStartTick = -100;
        private long stageStartTimeMs = 0L;
        private boolean wasWearingElytraAtStart = false;
        private boolean inTickPhase = false;

        private int lastInteractionTick = -100;
        private long lastInteractionTimeMs = 0L;
        private long currentMinInteractionIntervalMs = 65L;

        private int clientTickCounter = 0;
        private long lastPreTickNanoTime = 0L;
        private long prevClientTickIntervalNs = 50_000_000L;
        private boolean catchUpTickActive = false;
        private int cachedTargetsTick = -100;
        private int cachedTargetMask = -1;
        private int lastPreTickHandled = -100;
        private int lastObservedPlayerId = -1;
        private int consecutiveCatchUpSkips = 0;
        private int lastObservedPlayerTickCount = -1;
        private int lastSlotMutationTick = -100;
        private boolean insideStartClientTick = false;
        private boolean hasQueuedExternalSwap = false;
        private int queuedExternalPreferredSlot = -1;
        private boolean queuedExternalUseCurrentSlot = false;

        /**
         * Returns false on back-to-back lag catch-up ticks (< 28ms apart) where Minecraft.runTick()
         * runs multiple ticks without pumping Pong packets, preventing GrimAC Post flags.
         */
        public boolean isSafePreMotionTick() {
            return !catchUpTickActive;
        }

        public boolean canMutateHotbarSlotThisTick() {
            return !catchUpTickActive && clientTickCounter > lastSlotMutationTick;
        }

        public boolean canMutateSlotForDirectAttack() {
            return clientTickCounter > lastSlotMutationTick;
        }


        public void markHotbarSlotMutated() {
            lastSlotMutationTick = clientTickCounter;
        }
        private final List<LivingEntity> validTargetsMutable = new ArrayList<>(32);
        private List<LivingEntity> validTargetsView = Collections.emptyList();
        private int lastSwapAdvancedTick = -100;
        public static final int PRIO_ELYTRA = 600;
        public static final int PRIO_TOTEM = 550;
        public static final int PRIO_PEARL_CATCH = 500;
        public static final int PRIO_AUTO_MACE = 400;
        public static final int PRIO_LUNGE = 350;
        public static final int PRIO_COMBAT_MID = 300;
        public static final int PRIO_AURA = 200;
        public static final int PRIO_LOW = 100;

        
        private int lastRotationTick = -100;
        private int lastRotationPriority = -1;

        public boolean canInteractThisTick() {
            return lastInteractionTick != clientTickCounter;
        }

        public void markInteractedThisTick() {
            lastInteractionTick = clientTickCounter;
        }

        public boolean canClaimRotationThisTick(int priority) {
            return lastRotationTick != clientTickCounter || priority >= lastRotationPriority;
        }

        public boolean claimRotationThisTick(int priority) {
            if (!canClaimRotationThisTick(priority)) {
                return false;
            }
            lastRotationTick = clientTickCounter;
            lastRotationPriority = priority;
            return true;
        }

        public boolean isHigherPriorityBusy(int myPriority) {
            if (myPriority < PRIO_ELYTRA && (attrium.ru.api.module.impl.misc.ElytraHelper.isSwapBusy() || isSwapInProgress())) {
                return true;
            }
            if (myPriority < PRIO_TOTEM && AutoTotem.isTotemBusy()) {
                return true;
            }
            if (myPriority < PRIO_PEARL_CATCH && AutoPearlCatch.isMacroBusy()) {
                return true;
            }
            if (myPriority < PRIO_AUTO_MACE && MaceTarget.isMaceBusy()) {
                return true;
            }
            if (myPriority < PRIO_COMBAT_MID && AutoCrystal.isCrystalBusy()) {
                return true;
            }
            return false;
        }

        private int losCacheTick = -100;
        private int losCacheCount = 0;
        private final int[] losCacheIds = new int[24];
        private final boolean[] losCacheVals = new boolean[24];

        private static final List<Item> CHESTPLATES = List.of(
                Items.NETHERITE_CHESTPLATE,
                Items.DIAMOND_CHESTPLATE,
                Items.IRON_CHESTPLATE,
                Items.CHAINMAIL_CHESTPLATE,
                Items.GOLDEN_CHESTPLATE,
                Items.LEATHER_CHESTPLATE
        );

        private ActionManager() {
        }

        public static ActionManager getInstance() {
            return INSTANCE;
        }

        public int getClientTick() {
            return clientTickCounter;
        }

        /**
         * Runs at ClientTickEvents.START_CLIENT_TICK (HEAD of Minecraft.tick(), BEFORE handleKeybinds() & aiStep()).
         * Increments clientTickCounter strictly once per client tick so START_CLIENT_TICK, onPlayerTravel,
         * and onRotationUpdate all observe the exact same tick number throughout the entire tick!
         */
        public synchronized void onPreTickRender(Minecraft client) {
            inTickPhase = false;
            if (client == null || client.player == null || client.level == null) {
                resetAll();
                return;
            }
            checkWorldOrRespawnReset(client);

            int curPlayerTick = client.player.tickCount;
            if (curPlayerTick != lastPreTickHandled) {
                long nowNs = System.nanoTime();
                long deltaNs = lastPreTickNanoTime == 0L ? 50_000_000L : (nowNs - lastPreTickNanoTime);
                if (deltaNs < 12_000_000L && consecutiveCatchUpSkips < 1) {
                    catchUpTickActive = true;
                    consecutiveCatchUpSkips++;
                } else {
                    catchUpTickActive = false;
                    consecutiveCatchUpSkips = 0;
                }
                clientTickCounter++;
                lastPreTickNanoTime = nowNs;
                lastPreTickHandled = curPlayerTick;
                // Invalidate per-tick LOS cache on new tick (zero allocation)
                losCacheTick = clientTickCounter;
                losCacheCount = 0;
            }

            if (client.screen != null) {
                abortActiveConsolidatedSwap(client);
                return;
            }
            checkLockTimeouts();
            if (lastSwapAdvancedTick != clientTickCounter) {
                lastSwapAdvancedTick = clientTickCounter;
                advanceSwapBeforeKeybinds(client);
            }
            insideStartClientTick = true;
            try {
                if (hasQueuedExternalSwap && !isSwapInProgress() && client.screen == null && !catchUpTickActive) {
                    boolean useCurrent = queuedExternalUseCurrentSlot;
                    int prefSlot = queuedExternalPreferredSlot;
                    hasQueuedExternalSwap = false;
                    queuedExternalUseCurrentSlot = false;
                    queuedExternalPreferredSlot = -1;
                    if (useCurrent) {
                        int cur = client.player.getInventory().getSelectedSlot();
                        submitFastTwoTickArmorSwap(client, ActionPriority.AUTO_ELYTRA_UNEQUIP, "ElytraHelper_USE", cur, cur, true);
                    } else {
                        executeLegitArmorSwapFromSlot(prefSlot);
                    }
                }
            } finally {
                insideStartClientTick = false;
            }
        }

        public synchronized void ensureTickSynchronized(Minecraft client) {
            if (client == null || client.player == null || client.level == null) {
                resetAll();
                return;
            }
            if (client.screen != null) {
                abortActiveConsolidatedSwap(client);
                return;
            }

            checkWorldOrRespawnReset(client);
            checkLockTimeouts();
            detectCriticalSurvivalLock(client);

            int currentMask = MaceTarget.getTargetSelectionMask();
            if (cachedTargetsTick != clientTickCounter || cachedTargetMask != currentMask) {
                cachedTargetsTick = clientTickCounter;
                cachedTargetMask = currentMask;
                rebuildValidTargetsCacheOncePerTick(client);
                // NEVER advance hotbar swaps here (ensureTickSynchronized can be called from DrawEvent!)
            }
        }

        private void checkWorldOrRespawnReset(Minecraft client) {
            int playerId = client.player.getId();
            int playerTick = client.player.tickCount;
            if (playerId != lastObservedPlayerId
                    || (lastObservedPlayerTickCount >= 0 && playerTick < lastObservedPlayerTickCount)) {
                lastObservedPlayerId = playerId;
                resetAll();
            }
            lastObservedPlayerTickCount = playerTick;
        }

        private void detectCriticalSurvivalLock(Minecraft client) {
            if (client.player == null) {
                return;
            }
            boolean criticalHealthEating = (client.player.getHealth() + client.player.getAbsorptionAmount() <= 8.0F)
                    && client.player.isUsingItem()
                    && (client.player.getUseItem().has(DataComponents.FOOD)
                    || client.player.getUseItem().getItem() == Items.GOLDEN_APPLE
                    || client.player.getUseItem().getItem() == Items.ENCHANTED_GOLDEN_APPLE);

            if (criticalHealthEating) {
                acquireLock(ActionPriority.CRITICAL, "SurvivalAutoHeal");
            } else if (activeLockPriority == ActionPriority.CRITICAL && "SurvivalAutoHeal".equals(activeLockOwnerName)) {
                releaseLock(ActionPriority.CRITICAL, "SurvivalAutoHeal");
            }
        }

        private void checkLockTimeouts() {
            long now = System.currentTimeMillis();
            if (swapStage != ConsolidatedSwapStage.IDLE && (now - stageStartTimeMs) > 600L) {
                completeConsolidatedSwap();
            }
            if (activeLockPriority == null) {
                return;
            }
            long elapsed = now - lockAcquiredAtMs;
            long limit = activeLockPriority == ActionPriority.CRITICAL ? CRITICAL_LOCK_FAILSAFE_MS : GENERAL_LOCK_FAILSAFE_MS;
            if (elapsed > limit && swapStage == ConsolidatedSwapStage.IDLE) {
                activeLockPriority = null;
                activeLockOwnerName = "";
            }
        }

        public synchronized boolean acquireLock(ActionPriority priority, String ownerName) {
            checkLockTimeouts();
            if (activeLockPriority != null && !priority.outranksOrEquals(activeLockPriority)) {
                return false;
            }
            if (activeLockPriority != null && priority.outranks(activeLockPriority) && swapStage != ConsolidatedSwapStage.IDLE) {
                abortActiveConsolidatedSwap(Minecraft.getInstance());
            }
            activeLockPriority = priority;
            activeLockOwnerName = ownerName != null ? ownerName : priority.name();
            lockAcquiredAtMs = System.currentTimeMillis();
            return true;
        }

        public synchronized void releaseLock(ActionPriority priority, String ownerName) {
            if (activeLockPriority == priority
                    && (ownerName == null || ownerName.isEmpty() || ownerName.equals(activeLockOwnerName))) {
                if (swapStage == ConsolidatedSwapStage.IDLE) {
                    activeLockPriority = null;
                    activeLockOwnerName = "";
                }
            }
        }

        public synchronized void forceReleaseAllLocks() {
            activeLockPriority = null;
            activeLockOwnerName = "";
            lockAcquiredAtMs = 0L;
        }

        public boolean isBlockedByHigherPriority(ActionPriority requesterPriority) {
            checkLockTimeouts();
            if (activeLockPriority == null) {
                return false;
            }
            return activeLockPriority.outranks(requesterPriority);
        }

        public ActionPriority getActiveLockPriority() {
            checkLockTimeouts();
            return activeLockPriority;
        }

        public boolean isSwapInProgress() {
            return swapStage != ConsolidatedSwapStage.IDLE;
        }

        public boolean isNonUnequipSwapInProgress() {
            return swapStage != ConsolidatedSwapStage.IDLE
                    && queuedSwapPriority != ActionPriority.AUTO_ELYTRA_UNEQUIP;
        }

        public boolean isLocked() {
            checkLockTimeouts();
            return activeLockPriority != null || swapStage != ConsolidatedSwapStage.IDLE;
        }

        public synchronized boolean canDispatchInteraction(Minecraft client, ActionPriority priority) {
            if (client == null || client.player == null || client.screen != null) {
                return false;
            }
            if (client.player.isUsingItem()) {
                return false;
            }
            if (isBlockedByHigherPriority(priority)) {
                return false;
            }
            if (catchUpTickActive || clientTickCounter == lastInteractionTick) {
                return false;
            }
            long now = System.currentTimeMillis();
            return (now - lastInteractionTimeMs) >= currentMinInteractionIntervalMs;
        }

        public synchronized boolean canDispatchGuaranteedFollowup(Minecraft client, ActionPriority priority) {
            if (client == null || client.player == null || client.screen != null) {
                return false;
            }
            if (client.player.isUsingItem() || isBlockedByHigherPriority(priority)) {
                return false;
            }
            if (catchUpTickActive || clientTickCounter == lastInteractionTick) {
                return false;
            }
            return true;
        }

        public synchronized void recordInteractionDispatched(Minecraft client) {
            lastInteractionTick = clientTickCounter;
            lastInteractionTimeMs = System.currentTimeMillis();
            double cps = ThreadLocalRandom.current().nextDouble(GLOBAL_MIN_CPS, GLOBAL_MAX_CPS);
            currentMinInteractionIntervalMs = Math.round(1000.0D / cps);
        }

        public synchronized boolean submitFastTwoTickUnequip(
                Minecraft client,
                int chestplateHotbarSlot,
                int restoreSlotAfterUnequip,
                boolean clickSim
        ) {
            return submitFastTwoTickArmorSwap(
                    client,
                    ActionPriority.AUTO_ELYTRA_UNEQUIP,
                    "AutoElytra_UNEQUIP",
                    chestplateHotbarSlot,
                    restoreSlotAfterUnequip,
                    clickSim
            );
        }

        public synchronized boolean submitFastTwoTickArmorSwap(
                Minecraft client,
                ActionPriority priority,
                String ownerName,
                int armorHotbarSlot,
                int restoreSlotAfterEquip,
                boolean clickSim
        ) {
            if (ElytraHelper.isSwapBusy() || AutoPearlCatch.isMacroBusy()) {
                return false;
            }
            if (client == null || client.player == null || client.gameMode == null || client.screen != null) {
                return false;
            }
            if (armorHotbarSlot < 0 || armorHotbarSlot > 8) {
                return false;
            }
            if (client.player.isUsingItem() || !canMutateHotbarSlotThisTick()) {
                return false;
            }
            if (isBlockedByHigherPriority(priority)) {
                return false;
            }
            if (swapStage != ConsolidatedSwapStage.IDLE && queuedSwapPriority != null) {
                if (!priority.outranks(queuedSwapPriority)) {
                    return false;
                }
                abortActiveConsolidatedSwap(client);
            }

            acquireLock(priority, ownerName);
            this.queuedSwapPriority = priority;
            this.targetHotbarSlot = armorHotbarSlot;
            this.restoreHotbarSlot = (restoreSlotAfterEquip >= 0 && restoreSlotAfterEquip <= 8)
                    ? restoreSlotAfterEquip
                    : client.player.getInventory().getSelectedSlot();
            this.wasWearingElytraAtStart = isWearingElytra(client);

            if (priority != ActionPriority.AUTO_ELYTRA_UNEQUIP) {
                clearSilentRotationForUseItem();
            }

            // Let gameMode.useItem() sync carried slot once via ensureHasSentCarriedItem() (fixes BadPackets)
            if (client.player.getInventory().getSelectedSlot() != armorHotbarSlot) {
                client.player.getInventory().setSelectedSlot(armorHotbarSlot);
            }
            markHotbarSlotMutated();

            if (client.gameMode != null) {
                client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
                markInteractedThisTick();
            }

            this.stageStartTick = clientTickCounter;
            this.stageStartTimeMs = System.currentTimeMillis();
            this.swapStage = ConsolidatedSwapStage.WAIT_TO_RESTORE;
            return true;
        }

        public synchronized boolean submitConsolidatedSwap(
                Minecraft client,
                ActionPriority priority,
                String ownerName,
                int targetSlot,
                int restoreSlot,
                boolean rightClickUseOnEquip,
                boolean clickSim,
                Runnable onSlotReady
        ) {
            if (rightClickUseOnEquip && onSlotReady == null) {
                return submitFastTwoTickArmorSwap(client, priority, ownerName, targetSlot, restoreSlot, clickSim);
            }
            if (client == null || client.player == null || client.screen != null || targetSlot < 0 || targetSlot > 8) {
                return false;
            }
            if (client.player.isUsingItem() || isBlockedByHigherPriority(priority)) {
                return false;
            }
            if (client.player.getInventory().getSelectedSlot() != targetSlot) {
                client.player.getInventory().setSelectedSlot(targetSlot);
            }
            if (onSlotReady != null) {
                onSlotReady.run();
            }
            return true;
        }

        private void advanceSwapBeforeKeybinds(Minecraft client) {
            if (swapStage == ConsolidatedSwapStage.IDLE || client.player == null) {
                return;
            }
            if (client.screen != null || client.player.isUsingItem()) {
                completeConsolidatedSwap();
                return;
            }

            int ticksElapsed = clientTickCounter - stageStartTick;
            boolean armorChanged = isWearingElytra(client) != wasWearingElytraAtStart;

            if (swapStage == ConsolidatedSwapStage.WAIT_TO_RESTORE) {
                boolean unequipReady = (queuedSwapPriority == ActionPriority.AUTO_ELYTRA_UNEQUIP
                        && !client.player.isFallFlying());
                // Wait 1 tick for useItem processing; don't stall to Tick 2 on fast dives once glide is cancelled
                if (ticksElapsed < 1 || (!armorChanged && !unequipReady && ticksElapsed < 2)) {
                    if (targetHotbarSlot >= 0 && targetHotbarSlot <= 8
                            && client.player.getInventory().getSelectedSlot() != targetHotbarSlot) {
                        client.player.getInventory().setSelectedSlot(targetHotbarSlot);
                    }
                    return;
                }

                if (restoreHotbarSlot >= 0 && restoreHotbarSlot <= 8
                        && restoreHotbarSlot != targetHotbarSlot
                        && client.player.getInventory().getSelectedSlot() != restoreHotbarSlot) {
                    client.player.getInventory().setSelectedSlot(restoreHotbarSlot);
                    markHotbarSlotMutated();
                }
                completeConsolidatedSwap();
            }
        }

        private static boolean isWearingElytra(Minecraft client) {
            if (client == null || client.player == null) {
                return false;
            }
            return InventoryUtils.isElytraEquipped()
                    || client.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
        }

        private static void clearSilentRotationForUseItem() {
            try {
                if (AngleConnection.INSTANCE.getRotation() != null) {
                    AngleConnection.INSTANCE.startReturning();
                }
            } catch (Throwable ignored) {
            }
        }

        public static boolean executeLegitChestSlotToggle() {
            return executeLegitArmorSwapFromSlot(-1);
        }

        public static boolean executeLegitArmorSwapFromSlot(int preferredSlot) {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.player == null || mc.gameMode == null || mc.screen != null || mc.player.isUsingItem()) {
                return false;
            }

            ActionManager mgr = getInstance();
            if (mgr.isSwapInProgress()) {
                return true;
            }
            if (!mgr.insideStartClientTick) {
                mgr.hasQueuedExternalSwap = true;
                mgr.queuedExternalUseCurrentSlot = false;
                mgr.queuedExternalPreferredSlot = preferredSlot;
                return true;
            }

            int hotbarSlot = -1;
            if (preferredSlot >= 0 && preferredSlot <= 8) {
                hotbarSlot = preferredSlot;
            } else if (preferredSlot >= 36 && preferredSlot <= 44) {
                hotbarSlot = preferredSlot - 36;
            } else {
                boolean wearingElytra = isWearingElytra(mc);
                if (wearingElytra) {
                    int bestScore = -1;
                    for (int i = 0; i < 9; i++) {
                        ItemStack stack = mc.player.getInventory().getItem(i);
                        if (stack.isEmpty() || stack.is(Items.ELYTRA)) {
                            continue;
                        }
                        if (stack.is(ItemTags.CHEST_ARMOR) || CHESTPLATES.contains(stack.getItem())) {
                            int score = getChestScore(stack.getItem());
                            if (score > bestScore) {
                                bestScore = score;
                                hotbarSlot = i;
                            }
                        }
                    }
                } else {
                    for (int i = 0; i < 9; i++) {
                        ItemStack stack = mc.player.getInventory().getItem(i);
                        if (!stack.isEmpty() && stack.is(Items.ELYTRA)
                                && (stack.getMaxDamage() - stack.getDamageValue() > 2)) {
                            hotbarSlot = i;
                            break;
                        }
                    }
                }
            }

            if (hotbarSlot >= 0 && hotbarSlot <= 8) {
                int currentSlot = mc.player.getInventory().getSelectedSlot();
                return mgr.submitFastTwoTickArmorSwap(
                        mc,
                        ActionPriority.AUTO_ELYTRA_UNEQUIP,
                        "ElytraHelper_LEGIT",
                        hotbarSlot,
                        currentSlot,
                        true
                );
            }
            return false;
        }

        public static boolean onInventoryUtilsSelectSlot(int slot) {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.player == null || slot < 0 || slot > 8) {
                return false;
            }
            return getInstance().isSwapInProgress();
        }

        public static boolean interceptElytraHelperUseItem(Minecraft mc, InteractionHand hand) {
            if (mc == null || mc.player == null || mc.gameMode == null || mc.screen != null || mc.player.isUsingItem()) {
                return false;
            }
            ActionManager mgr = getInstance();
            if (mgr.isSwapInProgress()) {
                return true;
            }
            if (!mgr.insideStartClientTick) {
                mgr.hasQueuedExternalSwap = true;
                mgr.queuedExternalUseCurrentSlot = true;
                mgr.queuedExternalPreferredSlot = -1;
                return true;
            }
            int currentSlot = mc.player.getInventory().getSelectedSlot();
            return mgr.submitFastTwoTickArmorSwap(
                    mc,
                    ActionPriority.AUTO_ELYTRA_UNEQUIP,
                    "ElytraHelper_USE",
                    currentSlot,
                    currentSlot,
                    true
            );
        }

        public static boolean shouldSuppressCloseScreen() {
            return true;
        }

        private static int getChestScore(Item item) {
            if (item == Items.NETHERITE_CHESTPLATE) return 6;
            if (item == Items.DIAMOND_CHESTPLATE) return 5;
            if (item == Items.IRON_CHESTPLATE) return 4;
            if (item == Items.CHAINMAIL_CHESTPLATE) return 3;
            if (item == Items.GOLDEN_CHESTPLATE) return 2;
            if (item == Items.LEATHER_CHESTPLATE) return 1;
            return 1;
        }

        private void abortActiveConsolidatedSwap(Minecraft client) {
            completeConsolidatedSwap();
        }

        private void completeConsolidatedSwap() {
            ActionPriority finishedPriority = queuedSwapPriority;
            swapStage = ConsolidatedSwapStage.IDLE;
            queuedSwapPriority = null;
            targetHotbarSlot = -1;
            restoreHotbarSlot = -1;
            stageStartTick = -100;
            if (finishedPriority != null && activeLockPriority == finishedPriority) {
                activeLockPriority = null;
                activeLockOwnerName = "";
            }
        }

        private void rebuildValidTargetsCacheOncePerTick(Minecraft client) {
            validTargetsMutable.clear();
            if (client.player == null || client.level == null) {
                validTargetsView = Collections.emptyList();
                return;
            }

            double px = client.player.getX();
            double py = client.player.getY();
            double pz = client.player.getZ();
            final double maxScanDistSqr = 36.0D * 36.0D;

            int mask = MaceTarget.getTargetSelectionMask();
            boolean onlyPlayers = (mask & 1) != 0 && (mask & 6) == 0;

            // Public-server fast path: iterate only client.level.players() (disabled in singleplayer so Mannequin Avatars are scanned)
            if (onlyPlayers && !client.isLocalServer()) {
                var players = client.level.players();
                for (int i = 0, size = players.size(); i < size; i++) {
                    Player p = players.get(i);
                    if (p == client.player || !p.isAlive() || p.getHealth() <= 0.0F) {
                        continue;
                    }
                    double dx = p.getX() - px;
                    double dy = p.getY() - py;
                    double dz = p.getZ() - pz;
                    if ((dx * dx + dy * dy + dz * dz) > maxScanDistSqr) {
                        continue;
                    }
                    if (MaceTarget.isEntityAllowedByAutoMaceTargets(client, p)) {
                        validTargetsMutable.add(p);
                    }
                }
                validTargetsView = validTargetsMutable;
                return;
            }

            for (Entity entity : client.level.entitiesForRendering()) {
                if (!(entity instanceof LivingEntity living) || living == client.player || !living.isAlive()) {
                    continue;
                }
                double dx = living.getX() - px;
                double dy = living.getY() - py;
                double dz = living.getZ() - pz;
                if ((dx * dx + dy * dy + dz * dz) > maxScanDistSqr) {
                    continue;
                }
                if (MaceTarget.isEntityAllowedByAutoMaceTargets(client, living)) {
                    validTargetsMutable.add(living);
                }
            }

            validTargetsView = validTargetsMutable;
        }

        public List<LivingEntity> getValidTargets(Minecraft client) {
            ensureTickSynchronized(client);
            return validTargetsView;
        }

        public LivingEntity getNearestVisibleTarget(Minecraft client, double maxRange, boolean ignoreFriends) {
            ensureTickSynchronized(client);
            if (client == null || client.player == null || validTargetsView.isEmpty()) {
                return null;
            }

            double maxRangeSqr = maxRange * maxRange;
            double eyeX = client.player.getX();
            double eyeY = client.player.getEyeY();
            double eyeZ = client.player.getZ();

            LivingEntity best = null;
            double bestDistSqr = Double.MAX_VALUE;

            for (int i = 0, size = validTargetsView.size(); i < size; i++) {
                LivingEntity candidate = validTargetsView.get(i);
                if (!candidate.isAlive() || !MaceTarget.isEntityAllowedByAutoMaceTargets(client, candidate)) {
                    continue;
                }
                if (ignoreFriends && isWhitelistedFriend(client, candidate)) {
                    continue;
                }

                AABB box = candidate.getBoundingBox();
                double dx = eyeX - Mth.clamp(eyeX, box.minX, box.maxX);
                double dy = eyeY - Mth.clamp(eyeY, box.minY, box.maxY);
                double dz = eyeZ - Mth.clamp(eyeZ, box.minZ, box.maxZ);
                double distSqr = dx * dx + dy * dy + dz * dz;

                if (distSqr > maxRangeSqr || distSqr >= bestDistSqr) {
                    continue;
                }
                if (!hasLineOfSight(client, candidate)) {
                    continue;
                }

                bestDistSqr = distSqr;
                best = candidate;
            }

            return best;
        }

        public static boolean isWhitelistedFriend(Minecraft client, Entity entity) {
            if (attrium.ru.manager.FriendManager.isFriend(entity)) {
                return true;
            }
            if (!(entity instanceof Player player)) {
                return false;
            }
            if (FriendUtils.isFriend(player.getName().getString())) {
                return true;
            }
            return client != null && client.player != null && client.player.isAlliedTo(player);
        }

        public static boolean hasLineOfSight(Minecraft client, LivingEntity target) {
            if (client == null || client.player == null || client.level == null || target == null) {
                return false;
            }
            ActionManager mgr = INSTANCE;
            int curTick = mgr.clientTickCounter;
            int tid = target.getId();
            if (mgr.losCacheTick == curTick) {
                for (int i = 0; i < mgr.losCacheCount; i++) {
                    if (mgr.losCacheIds[i] == tid) {
                        return mgr.losCacheVals[i];
                    }
                }
            } else {
                mgr.losCacheTick = curTick;
                mgr.losCacheCount = 0;
            }

            Vec3 eyePos = client.player.getEyePosition(1.0F);
            AABB box = target.getBoundingBox();
            boolean visible;
            if (box.contains(eyePos)) {
                visible = true;
            } else {
                // Single fast COLLIDER raycast to upper-torso/center (checks head top only if center is blocked by low cover)
                Vec3 center = new Vec3((box.minX + box.maxX) * 0.5D, box.minY + box.getYsize() * 0.65D, (box.minZ + box.maxZ) * 0.5D);
                BlockHitResult hit = client.level.clip(new ClipContext(
                        eyePos, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, client.player
                ));
                if (hit.getType() == HitResult.Type.MISS) {
                    visible = true;
                } else {
                    Vec3 headTop = new Vec3(center.x, box.maxY - 0.12D, center.z);
                    BlockHitResult headHit = client.level.clip(new ClipContext(
                            eyePos, headTop, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, client.player
                    ));
                    visible = headHit.getType() == HitResult.Type.MISS;
                }
            }

            if (mgr.losCacheCount < mgr.losCacheIds.length) {
                mgr.losCacheIds[mgr.losCacheCount] = tid;
                mgr.losCacheVals[mgr.losCacheCount] = visible;
                mgr.losCacheCount++;
            }
            return visible;
        }

        public static boolean verifyStrict3mAttackRaycast(Minecraft client, LivingEntity target, double requestedReach) {
            Vec3 defaultLook = (client != null && client.player != null) ? client.player.getViewVector(1.0F) : null;
            return verifyStrict3mAttackRaycast(client, target, requestedReach, defaultLook);
        }

        public static boolean verifyStrict3mAttackRaycast(
                Minecraft client,
                LivingEntity target,
                double requestedReach,
                Vec3 customLookVec
        ) {
            if (client == null || client.player == null || client.level == null || target == null || !target.isAlive()) {
                return false;
            }
            // Strict vanilla 3.0m reach cap for Mace attacks (prevents GrimAC 3.01 Reach flags)
            double legalReach = Math.min(3.0D, Math.max(1.0D, requestedReach));
            Vec3 eyePos = client.player.getEyePosition(1.0F);
            Vec3 lookVec = customLookVec != null ? customLookVec.normalize() : client.player.getViewVector(1.0F);
            Vec3 rayEnd = eyePos.add(lookVec.scale(legalReach));

            AABB targetBox = target.getBoundingBox();
            if (targetBox.contains(eyePos)) {
                return true;
            }

            Optional<Vec3> hitOpt = targetBox.clip(eyePos, rayEnd);
            if (hitOpt.isEmpty()) {
                return false;
            }

            Vec3 hitPoint = hitOpt.get();
            if (eyePos.distanceToSqr(hitPoint) > (legalReach * legalReach)) {
                return false;
            }

            BlockHitResult blockHit = client.level.clip(new ClipContext(
                    eyePos,
                    hitPoint,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    client.player
            ));
            return blockHit.getType() == HitResult.Type.MISS;
        }

        /**
         * Dedicated raycast for Minecraft 1.21.11 Spear attacks (Action.STAB / Charge, up to 4.3m reach).
         */
        public static boolean verifySpearJabRaycast(
                Minecraft client,
                LivingEntity target,
                double requestedReach,
                Vec3 customLookVec
        ) {
            if (client == null || client.player == null || client.level == null || target == null || !target.isAlive()) {
                return false;
            }
            double legalReach = Math.min(4.5D, Math.max(1.5D, requestedReach));
            Vec3 eyePos = client.player.getEyePosition(1.0F);
            Vec3 lookVec = customLookVec != null ? customLookVec.normalize() : client.player.getViewVector(1.0F);
            Vec3 rayEnd = eyePos.add(lookVec.scale(legalReach));

            AABB targetBox = target.getBoundingBox();
            if (targetBox.contains(eyePos)) {
                return true;
            }

            Optional<Vec3> hitOpt = targetBox.clip(eyePos, rayEnd);
            if (hitOpt.isEmpty()) {
                return false;
            }

            Vec3 hitPoint = hitOpt.get();
            if (eyePos.distanceToSqr(hitPoint) > (legalReach * legalReach)) {
                return false;
            }

            BlockHitResult blockHit = client.level.clip(new ClipContext(
                    eyePos,
                    hitPoint,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    client.player
            ));
            return blockHit.getType() == HitResult.Type.MISS;
        }

        public synchronized void resetAll() {
            activeLockPriority = null;
            activeLockOwnerName = "";
            lockAcquiredAtMs = 0L;
            swapStage = ConsolidatedSwapStage.IDLE;
            queuedSwapPriority = null;
            targetHotbarSlot = -1;
            restoreHotbarSlot = -1;
            stageStartTick = -100;
            lastInteractionTick = -100;
            lastSlotMutationTick = -100;
            cachedTargetsTick = -100;
            lastSwapAdvancedTick = -100;
            losCacheTick = -100;
            losCacheCount = 0;
            lastPreTickHandled = -100;
            lastPreTickNanoTime = 0L;
            catchUpTickActive = false;
            consecutiveCatchUpSkips = 0;
            lastObservedPlayerTickCount = -1;
            validTargetsMutable.clear();
            validTargetsView = Collections.emptyList();
        }
    }

    /**
     * Bridge adapter delegating to ActionManager.
     */
    public static final class CombatStateManager {
        private static int lockAcquiredTick = -100;

        private CombatStateManager() {
        }

        public static void acquireMaceSmashLock() {
            Minecraft mc = Minecraft.getInstance();
            if (ActionManager.getInstance().acquireLock(ActionManager.ActionPriority.AUTO_MACE_STRIKE, "AutoMace_STRIKE")) {
                lockAcquiredTick = (mc != null && mc.player != null) ? mc.player.tickCount : -100;
            }
        }

        public static void releaseMaceSmashLock() {
            ActionManager.getInstance().releaseLock(ActionManager.ActionPriority.AUTO_MACE_STRIKE, "AutoMace_STRIKE");
            lockAcquiredTick = -100;
        }

        public static boolean tryAcquireElytraAscentLock() {
            return ActionManager.getInstance().acquireLock(ActionManager.ActionPriority.AUTO_ELYTRA_EQUIP, "AutoElytra_EQUIP");
        }

        public static void releaseElytraLock() {
            ActionManager.getInstance().releaseLock(ActionManager.ActionPriority.AUTO_ELYTRA_UNEQUIP, "AutoElytra_UNEQUIP");
            ActionManager.getInstance().releaseLock(ActionManager.ActionPriority.AUTO_ELYTRA_EQUIP, "AutoElytra_EQUIP");
        }

        public static boolean isMaceSmashLocked() {
            checkStaleMaceLock();
            return ActionManager.getInstance().getActiveLockPriority() == ActionManager.ActionPriority.AUTO_MACE_STRIKE;
        }

        public static boolean isElytraAscentLocked() {
            ActionManager.ActionPriority active = ActionManager.getInstance().getActiveLockPriority();
            return active == ActionManager.ActionPriority.AUTO_ELYTRA_UNEQUIP
                    || active == ActionManager.ActionPriority.AUTO_ELYTRA_EQUIP;
        }

        public static void checkStaleMaceLock() {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.player == null || !mc.player.isAlive()) {
                if (ActionManager.getInstance().getActiveLockPriority() == ActionManager.ActionPriority.AUTO_MACE_STRIKE) {
                    ActionManager.getInstance().forceReleaseAllLocks();
                }
                lockAcquiredTick = -100;
                return;
            }
            boolean inSpearGrace = MaceTarget.isInActiveSpearTwoPopGrace(mc);
            if (mc.player.onGround() && !inSpearGrace) {
                if (ActionManager.getInstance().getActiveLockPriority() == ActionManager.ActionPriority.AUTO_MACE_STRIKE) {
                    ActionManager.getInstance().forceReleaseAllLocks();
                }
                lockAcquiredTick = -100;
                return;
            }
            int maxTicks = inSpearGrace ? 16 : 8;
            if (lockAcquiredTick != -100 && (mc.player.tickCount - lockAcquiredTick) > maxTicks) {
                ActionManager.getInstance().forceReleaseAllLocks();
                lockAcquiredTick = -100;
            }
        }

        public static void reset() {
            lockAcquiredTick = -100;
            ActionManager.getInstance().resetAll();
        }
    }

    // Click-to-Bind Module Toggle Bind Setting
    private final BooleanSetting bindToggleKey = register(new BooleanSetting(
            "Toggle Bind: [NONE]",
            "Click this, then press any key or mouse button to bind AutoMace ON/OFF toggle (ESC/BACKSPACE clears).",
            false));

    // Synchronized Target Selection (Controls both AutoMace and AutoElytra)
    private final MultiModeSetting targets = register(new MultiModeSetting(
            "Targets",
            "Select which entity types AutoMace and AutoElytra will activate on (automatically synced to AutoElytra).",
            new String[]{"Players", "Mobs", "Animals"},
            "Players"
    ));

    // Core Targeting & Swing Settings
    private final NumberSetting swingRange = register(new NumberSetting(
            "Swing Range", "Maximum distance to swing and attack with the mace (capped at 3.0m vanilla reach).", 3.0D, 1.0D, 3.0D, 0.05D));
    private final NumberSetting aimRange = register(new NumberSetting(
            "Aim Range", "Maximum range to acquire and track targets.", 12.0D, 1.0D, 20.0D, 0.1D));
    private final NumberSetting maceFov = register(new NumberSetting(
            "Mace FOV", "Field of view cone in degrees for target acquisition.", 120.0D, 1.0D, 360.0D, 1.0D));
    private final RangeSetting targetSwitchDelayRangeMs = register(new RangeSetting(
            "Target Switch (ms)", "Randomized millisecond range to stay locked on a target before switching.", 300.0D, 550.0D, 0.0D, 1500.0D, 25.0D, "ms"));
    private final NumberSetting aimInAir = register(new NumberSetting(
            "Aim In Air", "Minimum fall distance required before airborne aiming begins.", 1.5D, 0.0D, 10.0D, 0.1D));

    private final BooleanSetting autoSwitch = register(new BooleanSetting(
            "Auto Switch", "Automatically switch hotbar slot to the dynamically cached mace.", true));
    private final BooleanSetting swapBack = register(new BooleanSetting(
            "Swap Back", "Restore previous weapon slot after attacking.", true));
    private final RangeSetting swapBackDelayMs = register(new RangeSetting(
            "Smash SwapBack (ms)", "Randomized millisecond range before swapping back after a falling mace smash.", 50.0D, 120.0D, 0.0D, 500.0D, 5.0D, "ms"));
    private final BooleanSetting breachSwap = register(new BooleanSetting(
            "Breach Swap", "Swaps to a Breach-enchanted Mace on normal ground hits and jump-crits only (never while falling for a mace smash).", true));
    private final RangeSetting breachSwapBackDelayMs = register(new RangeSetting(
            "Breach SwapBack (ms)", "Randomized millisecond range before swapping back after a ground/crit Breach Swap.", 60.0D, 145.0D, 0.0D, 500.0D, 5.0D, "ms"));
    private final NumberSetting breachSwapChance = register(new NumberSetting(
            "Breach Chance (%)", "Percentage chance to execute Breach Swap on eligible ground/crit hits for natural session variance.", 92.0D, 10.0D, 100.0D, 1.0D));
    private final NumberSetting breachMinCharge = register(new NumberSetting(
            "Breach Min Charge", "Minimum weapon attack charge (0.0 - 1.0) required before Breach Swapping.", 0.75D, 0.0D, 1.0D, 0.05D));
    private final BooleanSetting skipBreachOnKb = register(new BooleanSetting(
            "Skip Breach On KB", "Skips Breach Swap while taking knockback (hurtTime > 0) for natural consistency under pressure.", true));
    private final BooleanSetting breachMicroTwitch = register(new BooleanSetting(
            "Breach Micro-Twitch", "Adds a subtle GCD-snapped crosshair micro-twitch on Breach Swap without aiming at targets.", true));

    private final ModeSetting aimMode = register(new ModeSetting(
            "Aim Mode", "Tracking algorithm: Legit (PD + 20% deadzone), Strict (instant center lock), or Silent.", "Legit", "Legit", "Strict", "Silent"));

    private final NumberSetting aimSpeed = register(new NumberSetting(
            "Aim Speed", "Angular rotation speed during Legit elastic aiming.", 50.0D, 1.0D, 100.0D, 0.5D));
    private final NumberSetting aimSmooth = register(new NumberSetting(
            "Aim Smooth", "Smoothing damping factor applied to Legit aim interpolation.", 0.00D, 0.00D, 10.00D, 0.01D));
    private final NumberSetting silentAimSpeed = register(new NumberSetting(
            "Silent Aim Speed", "Angular rotation speed for Legit-style Silent Aim (40 default).", 40.0D, 1.0D, 100.0D, 0.5D));
    private final NumberSetting silentAimSmooth = register(new NumberSetting(
            "Silent Aim Smooth", "Smoothing damping factor for Legit-style Silent Aim (10 default).", 10.0D, 0.0D, 10.0D, 0.1D));
    private final NumberSetting minFallDist = register(new NumberSetting(
            "Min Fall Dist", "Minimum fall distance required to trigger a mace slam (>1.25m normal jump).", 1.5D, 0.0D, 20.0D, 0.1D));
    private final RangeSetting cooldownRangeMs = register(new RangeSetting(
            "Cooldown (ms)", "Randomized millisecond cooldown range between mace slam sequences.", 85.0D, 140.0D, 0.0D, 1000.0D, 5.0D, "ms"));
    private final RangeSetting maceSwapDelayRangeMs = register(new RangeSetting(
            "Mace Swap Delay (ms)", "Randomized millisecond delay range after switching to mace before attacking.", 0.0D, 25.0D, 0.0D, 500.0D, 5.0D, "ms"));
    private final BooleanSetting advancedTuning = register(new BooleanSetting(
            "Advanced Tuning", "Show timing distribution curve, outlier variance, hysteresis, and aim heuristic controls.", false));
    private final ModeSetting timingCurve = register(new ModeSetting(
            "Timing Curve", "Gaussian clusters delays naturally around the middle of your range; Uniform spreads evenly.", "Gaussian", "Gaussian", "Uniform"));
    private final NumberSetting outlierChancePct = register(new NumberSetting(
            "Outlier Chance (%)", "Chance to inject an occasional slower human-like hesitation delay.", 8.0D, 0.0D, 35.0D, 1.0D));
    private final NumberSetting stickyHysteresis = register(new NumberSetting(
            "Sticky Hysteresis (m)", "How much closer another enemy must be before AutoMace switches targets.", 1.25D, 0.0D, 4.0D, 0.1D));
    private final NumberSetting aimJitter = register(new NumberSetting(
            "Aim Jitter", "Subtle micro-rotation jitter amplitude during tracking.", 0.14D, 0.0D, 0.50D, 0.02D));
    private final NumberSetting minDiveAngleDeg = register(new NumberSetting(
            "Min Dive Angle", "Minimum Elytra dive pitch angle in degrees before airborne aiming activates.", 40.0D, 10.0D, 80.0D, 1.0D));
    private final NumberSetting preHitAimLockSec = register(new NumberSetting(
            "Pre-Hit Aim Lock (s)", "Seconds before impact to lock out accidental mouse drift (0.0 disables).", 1.0D, 0.0D, 2.0D, 0.1D));
    private final BooleanSetting strictRaycast = register(new BooleanSetting(
            "Strict 3.0m Raycast", "Verify vanilla 3.0m hitbox raycast before dispatching Mace attacks.", true));
    private final NumberSetting attrSwapLeadTicks = register(new NumberSetting(
            "Attr Swap Lead (t)", "Velocity lead in ticks beyond Swing Range for Attribute Swap Mace pre-select (0.0 holds until inside range).", 1.15D, 0.0D, 4.0D, 0.05D));
    private final NumberSetting spearTwoPopMaxReach = register(new NumberSetting(
            "2-Pop Max Reach", "Reach cap in blocks for Spear 2-Pop Mace follow-up (4.5 = full Spear reach; 3.0 for strict GrimAC).", 4.50D, 2.80D, 4.50D, 0.05D));
    private final RangeSetting spearTwoPopDelayRangeMs = register(new RangeSetting(
            "2-Pop Delay (ms)", "Randomized ms delay before Spear 2-Pop Mace hit (0-5ms fires same-tick; 50-120ms for stricter servers).", 0.0D, 5.0D, 0.0D, 250.0D, 5.0D, "ms"));

    private final BooleanSetting stunSlam = register(new BooleanSetting(
            "Stun Slam", "Break target shield with an axe before executing the mace slam.", true));
    private final BooleanSetting properStunslam = register(new BooleanSetting(
            "ProperStunslam", "Verify target is actively blocking with a shield before stun-slamming.", false));
    private final BooleanSetting onlyOnNonGlide = register(new BooleanSetting(
            "Only On NonGlide", "Only aim and attack when not actively gliding with an Elytra.", false));
    private final BooleanSetting weaponOnly = register(new BooleanSetting(
            "Weapon Only", "Only activate targeting and attacks while holding a weapon.", false));
    private final BooleanSetting clickSim = register(new BooleanSetting(
            "ClickSim", "Simulate client mouse click and hand swing during attacks.", true));
    private final BooleanSetting ignoreFriends = register(new BooleanSetting(
            "Ignore Friends", "Ignore players registered in the friend list.", true));
    private final BooleanSetting targetEsp = register(new BooleanSetting(
            "Target ESP", "Render a minimal single-pass wireframe outline on the active target.", true));

    private final BooleanSetting attributeSwap = register(new BooleanSetting(
            "Attribute Swap",
            "Keeps your current hotbar slot after Elytra unequip and swaps to Mace on the exact attack tick (C09 + Attack).",
            true));
    private final BooleanSetting spearTwoPop = register(new BooleanSetting(
            "Spear 2-Pop",
            "Attribute-swap Double Pop: as soon as Spear hits, swaps to Density Mace and triggers a legit vanilla attack click using Spear reach (server validates).",
            false));
    private final BooleanSetting spearElytraMaceBeta = register(new BooleanSetting(
            "Spear Elytra Mace (Beta)",
            "Beta Elytra dive combo: switches to Spear for an opening hit, cancels glide, then smashes with Mace on a configurable cooldown in seconds.",
            false));
    private final NumberSetting spearElytraCooldownSec = register(new NumberSetting(
            "Spear Elytra CD (s)",
            "Cooldown in seconds between Spear Elytra Mace (Beta) combos.",
            3.0D, 0.0D, 30.0D, 0.1D));
    private final ModeSetting spearElytraStyle = register(new ModeSetting(
            "Spear Elytra Style",
            "Charge -> Mace unequips Elytra into free-fall Spear Charge then smashes; Jab -> Mace jabs while gliding first.",
            "Charge -> Mace", "Charge -> Mace", "Jab -> Mace"));
    private final NumberSetting spearUnequipDist = register(new NumberSetting(
            "Spear Unequip Dist",
            "Base distance (blocks) to unequip Elytra into Spear Charge (auto-scaled by dive speed & ping).",
            6.5D, 3.5D, 12.0D, 0.25D));
    private final NumberSetting spearReleaseDist = register(new NumberSetting(
            "Spear Release Dist",
            "Proactive distance (blocks) to release Spear Charge for the Mace smash on 50ms+ ping servers.",
            3.0D, 2.0D, 4.5D, 0.1D));

    private final NumberSetting savedToggleKeyCode = register(new NumberSetting(
            "_amToggleKeyCode",
            "Internal saved GLFW keycode for AutoMace Toggle Bind.",
            -1.0D,
            -100.0D,
            400.0D,
            1.0D));

    private enum SmashSequenceState {
        IDLE,
        STEP_1_AXE_STUN_ATTACK,
        STEP_2_SELECT_MACE_AFTER_STUN,
        STEP_SPEAR_ELYTRA_UNEQUIP,
        STEP_SPEAR_ELYTRA_CHARGE,
        STEP_SPEAR_ELYTRA_MACE_STRIKE,
        STEP_SPEAR_2POP_WAIT_MACE,
        STEP_1_MACE_SMASH_ATTACK,
        STEP_2_SWAPBACK_RESTORE
    }

    private final StopWatch cooldownTimer = new StopWatch();
    private final StopWatch stateTickTimer = new StopWatch();
    private final SilentPdRotateConstructor silentRotateConstructor = new SilentPdRotateConstructor();

    private LivingEntity target;
    private long targetLockedAtMs = 0L;
    private SmashSequenceState smashState = SmashSequenceState.IDLE;
    private int stateCommittedTick = -100;
    private int savedHotbarSlot = -1;
    private int targetMaceSlot = -1;
    private int lastTargetScanTick = -100;
    private int lastObservedPlayerId = -1;
    private int lastActiveGlideDiveTick = -100;
    private int postUnequipSmashEndTick = -100;
    private int groundedAfterDiveTicks = 0;
    private double airbornePeakY = Double.NaN;
    private boolean silentRotationActive = false;
    private String lastActiveAimMode = "Legit";

    private static boolean breachSwapHookRegistered = false;
    private long swapBackReadyAtMs = 0L;
    private boolean breachSwapBackOnly = false;
    private int lastBreachSwapTick = -100;
    private long activeCooldownDurationMs = 100L;
    private long activeMaceSwapDelayMs = 0L;
    private long currentTargetSwitchDelayMs = 400L;

    private boolean pendingLegitStartAttack = false;
    private int pendingLegitStartAttackTick = -100;
    private int pendingLegitStartAttackMaceSlot = -1;
    private LivingEntity pendingLegitStartAttackTarget = null;

    private int cachedMaceSlot = -1;
    private int cachedBreachMaceSlot = -1;
    private int cachedBreachEnchantSlot = -1;
    private int cachedDensityWindMaceSlot = -1;
    private int cachedAxeSlot = -1;
    private int cachedSpearSlot = -1;
    private long nextSpearElytraMaceAllowedMs = 0L;
    private boolean spearElytraComboActive = false;
    private boolean spearAutoHoldingUse = false;
    private int spearElytraChargeTicks = 0;
    private int spearElytraChargeStartTick = -100;
    private int lastInventoryScanTick = -100;

    private static volatile boolean betaManualAimLocked = false;
    private long betaManualAimLockUntilMs = 0L;
    private boolean hasLastBetaAppliedRot = false;
    private float lastBetaAppliedYaw = 0.0F;
    private float lastBetaAppliedPitch = 0.0F;
    private int betaTrackedTargetId = -1;
    private double betaEnemyVx = 0.0D;
    private double betaEnemyVy = 0.0D;
    private double betaEnemyVz = 0.0D;
    private double betaLastEnemyX = Double.NaN;
    private double betaLastEnemyY = Double.NaN;
    private double betaLastEnemyZ = Double.NaN;
    private int betaEnemyVelTick = -100;
    private double spearTwoPopPeakFallDist = 0.0D;
    private boolean spearWasChargingLastTick = false;
    private int spearChargeTicks = 0;
    private int lastAirborneDropTick = -100;
    private double lastAirbornePeakFallDist = 0.0D;

    private int spearTwoPopReadyTick = -100;
    private long spearTwoPopReadyAtMs = 0L;
    private long spearTwoPopSampledDelayMs = 0L;
    private int spearTrackTargetId = -1;
    private int spearTrackPrevHurtTime = 0;
    private float spearTrackPrevHealth = -1.0F;
    private int lastSpearAutoPopTick = -100;
    private float spearTrackPrevAbsorption = 0.0F;
    private int spearSuppressKeyUseUntilTick = -100;

    private double prevYawError = 0.0D;
    private double prevPitchError = 0.0D;
    private boolean hasPrevError = false;
    private boolean hitboxLocked = false;
    private int hitboxLockedTargetId = -1;
    private long lastSmoothFrameNs = 0L;
    private final BlockPos.MutableBlockPos cobwebScanCursor = attriumScratchBlockPos;
    private int cachedLiquidCheckTick = -100;
    private boolean cachedLiquidBlocked = false;
    private int cachedUnderFeetCheckTick = -100;
    private boolean cachedUnderFeetClear = false;

    private boolean wasTogglePressed = false;
    private boolean waitingForToggleMouseRelease = false;
    private boolean wasListeningToggle = false;
    private int lastDisplayedToggleKey = Integer.MIN_VALUE;

    public MaceTarget() {
        super("AutoMace", "Switches to Mace mid-fall for high-damage smash hits", ModuleCategory.COMBAT);
        instance = this;
        savedToggleKeyCode.visibleWhen(() -> false);
        aimSpeed.visibleWhen(() -> "Legit".equalsIgnoreCase(aimMode.getValue()));
        aimSmooth.visibleWhen(() -> "Legit".equalsIgnoreCase(aimMode.getValue()));
        silentAimSpeed.visibleWhen(() -> "Silent".equalsIgnoreCase(aimMode.getValue()));
        silentAimSmooth.visibleWhen(() -> "Silent".equalsIgnoreCase(aimMode.getValue()));
        spearElytraCooldownSec.visibleWhen(spearElytraMaceBeta::getValue);
        spearElytraStyle.visibleWhen(spearElytraMaceBeta::getValue);
        spearUnequipDist.visibleWhen(() -> spearElytraMaceBeta.getValue() && "Charge -> Mace".equalsIgnoreCase(spearElytraStyle.getValue()));
        spearReleaseDist.visibleWhen(() -> spearElytraMaceBeta.getValue() && "Charge -> Mace".equalsIgnoreCase(spearElytraStyle.getValue()));
        swapBackDelayMs.visibleWhen(swapBack::getValue);
        breachSwapBackDelayMs.visibleWhen(() -> breachSwap.getValue() && swapBack.getValue());
        breachSwapChance.visibleWhen(breachSwap::getValue);
        breachMinCharge.visibleWhen(breachSwap::getValue);
        skipBreachOnKb.visibleWhen(breachSwap::getValue);
        breachMicroTwitch.visibleWhen(breachSwap::getValue);
        timingCurve.visibleWhen(advancedTuning::getValue);
        outlierChancePct.visibleWhen(advancedTuning::getValue);
        stickyHysteresis.visibleWhen(advancedTuning::getValue);
        aimJitter.visibleWhen(advancedTuning::getValue);
        minDiveAngleDeg.visibleWhen(advancedTuning::getValue);
        preHitAimLockSec.visibleWhen(advancedTuning::getValue);
        strictRaycast.visibleWhen(advancedTuning::getValue);
        attrSwapLeadTicks.visibleWhen(advancedTuning::getValue);
        spearTwoPopMaxReach.visibleWhen(advancedTuning::getValue);
        spearTwoPopDelayRangeMs.visibleWhen(advancedTuning::getValue);
        bindToggleKey.visibleWhen(() -> {
            pollToggleBindCapture();
            return true;
        });
        refreshToggleBindLabel();
        registerBreachSwapHookOnce();

        // Consolidated pre-keybind & pre-motion execution at HEAD of Minecraft.tick() (prevents BadPackets/Post)
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            pollToggleBindCapture();
            pollModuleToggleBind(client);
            if (client != null && client.player != null && client.level != null) {
                ActionManager.getInstance().onPreTickRender(client);
            }
            if (!isEnabled() || client == null || client.player == null || client.level == null) {
                return;
            }

            checkWorldOrRespawnChange(client);
            CombatStateManager.checkStaleMaceLock();

            if (!client.player.isAlive() || client.player.getHealth() <= 0.0F || client.screen != null || isPlayerInCobweb(client)) {
                releaseAutoSpearUse(client);
                if (smashState != SmashSequenceState.IDLE) {
                    executeSafeLegitSwapBack(client);
                    smashState = SmashSequenceState.IDLE;
                }
                CombatStateManager.releaseMaceSmashLock();
                releaseCameraAndClearTargetLock();
                return;
            }

            if (isRightClickUseOrSwapActive(client)) {
                suspendSilentRotation();
            }

            trackGlideAndDiveWindow(client);
            updateAirbornePeak(client);
            updateDynamicMaceCacheAt4Hz(client, false);

            if (smashState == SmashSequenceState.STEP_2_SWAPBACK_RESTORE) {
                handleScheduledSwapBackTick(client);
                return;
            }

            if (client.player.onGround()) {
                groundedAfterDiveTicks++;
                int spearGroundGrace = getSpearTwoPopGroundGraceTicks(client);
                if ((smashState == SmashSequenceState.STEP_SPEAR_2POP_WAIT_MACE
                        || smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_UNEQUIP
                        || smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_CHARGE
                        || smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_MACE_STRIKE)
                        && groundedAfterDiveTicks <= spearGroundGrace) {
                    processSmashSequenceStateMachine(client);
                    return;
                }
                // High-ping landing Spear 2-Pop: catch a Spear hit registering right as the player touches down
                if ((spearTwoPop.getValue() || (spearElytraMaceBeta.getValue() && (isSpearElytraMaceReady(client) || spearElytraComboActive)))
                        && smashState == SmashSequenceState.IDLE
                        && groundedAfterDiveTicks <= spearGroundGrace
                        && isSpearStack(client.player.getMainHandItem())
                        && wasRecentlyDroppingForSpear2Pop()) {
                    if (target == null || !isEntityAllowedByTargetSelection(client, target)) {
                        findTargetFromPreFilteredCache(client);
                    }
                    if (target != null && isEntityAllowedByTargetSelection(client, target) && !isWearingElytra(client)) {
                        double gDist = getPrecisionDistanceToTarget(client, target);
                        boolean hitOnLanding = detectSpearHitOnTarget(client, target, gDist);
                        if (hitOnLanding && cooldownTimer.finished(activeCooldownDurationMs)) {
                            if (spearElytraMaceBeta.getValue() && !spearElytraComboActive) {
                                spearElytraComboActive = true;
                                startSpearElytraMaceCooldown();
                            }
                            boolean needsSep = client.player.isUsingItem();
                            beginSpearTwoPopMaceFollowup(client, target, needsSep);
                            return;
                        }
                    }
                }
                if (isInMidOrPostUnequipSmash(client) && groundedAfterDiveTicks <= 3) {
                    if (smashState != SmashSequenceState.IDLE) {
                        processSmashSequenceStateMachine(client);
                        return;
                    }
                    if (target == null || !isEntityAllowedByTargetSelection(client, target)) {
                        findTargetFromPreFilteredCache(client);
                    }
                    if (target != null && isEntityAllowedByTargetSelection(client, target) && !isWearingElytra(client)
                            && !ActionManager.getInstance().isSwapInProgress()
                            && getPrecisionDistanceToTarget(client, target) <= swingRange.getValue()
                            && cooldownTimer.finished(activeCooldownDurationMs)) {
                        if (!"Silent".equalsIgnoreCase(aimMode.getValue())
                                && !ActionManager.verifyStrict3mAttackRaycast(client, target, swingRange.getValue(), client.player.getViewVector(1.0F))) {
                            alignCameraOntoHitboxForStrike(client, target);
                        }
                        initiateSmashSequence(client, target);
                        return;
                    }
                    if (groundedAfterDiveTicks <= 2) {
                        return;
                    }
                }
                if (smashState != SmashSequenceState.IDLE && ActionManager.getInstance().getClientTick() > stateCommittedTick) {
                    executeSafeLegitSwapBack(client);
                    smashState = SmashSequenceState.IDLE;
                }
                releaseAutoSpearUse(client);
                postUnequipSmashEndTick = -100;
                lastActiveGlideDiveTick = -100;
                spearTwoPopPeakFallDist = 0.0D;
                spearTwoPopReadyAtMs = 0L;
        spearTwoPopSampledDelayMs = 0L;
        spearElytraComboActive = false;
                CombatStateManager.releaseMaceSmashLock();
                releaseCameraAndClearTargetLock();
                return;
            } else {
                groundedAfterDiveTicks = 0;
            }

            if (ActionManager.getInstance().isBlockedByHigherPriority(ActionManager.ActionPriority.AUTO_MACE_STRIKE)) {
                return;
            }

            if (smashState != SmashSequenceState.IDLE) {
                processSmashSequenceStateMachine(client);
                return;
            }

            if (!canEngageModule(client)) {
                CombatStateManager.releaseMaceSmashLock();
                releaseCameraAndClearTargetLock();
                return;
            }

            if (lastTargetScanTick != client.player.tickCount) {
                lastTargetScanTick = client.player.tickCount;
                findTargetFromPreFilteredCache(client);
            }

            if (target == null || !isEntityAllowedByTargetSelection(client, target) || !ActionManager.hasLineOfSight(client, target)) {
                CombatStateManager.releaseMaceSmashLock();
                releaseCameraAndClearTargetLock();
                return;
            }

            double distToTarget = getPrecisionDistanceToTarget(client, target);
            if (isWearingElytra(client)) {
                if (tryStartGlidingSpearElytraCombo(client, target, distToTarget)) {
                    return;
                }
                ElytraTarget autoElytra = ElytraTarget.getInstance();
                if (autoElytra != null && autoElytra.isEnabled()) {
                    autoElytra.syncTargetAndVelocity(target);
                    if (autoElytra.shouldTriggerPriority1Unequip(target)) {
                        yieldToPriority1AutoElytraUnequip(client);
                    }
                } else {
                    boolean genuineDive = isInElytraOrRocketDive(client)
                            || (client.player.getDeltaMovement().y < -0.12D
                            && getEffectiveFallDistance(client) >= minFallDist.getValue());
                    if (genuineDive && distToTarget <= 2.7D) {
                        yieldToPriority1AutoElytraUnequip(client);
                    }
                }
                if ("Silent".equalsIgnoreCase(aimMode.getValue())
                        && !isRightClickUseOrSwapActive(client)
                        && shouldAimAtTarget(client)
                        && canSafelyAimForMace(client)) {
                    queueSilentServerRotation(computeExactCenterAimAngle(client, target));
                }
                return;
            }

            if ("Silent".equalsIgnoreCase(aimMode.getValue())) {
                if (!isRightClickUseOrSwapActive(client) && shouldAimAtTarget(client) && canSafelyAimForMace(client)) {
                    queueSilentServerRotation(computeExactCenterAimAngle(client, target));
                }
            } else if (distToTarget <= swingRange.getValue() + 2.5D) {
                boolean holdingSpearNow = isSpearStack(client.player.getMainHandItem());
                boolean rayOnTarget = holdingSpearNow
                        ? ActionManager.verifySpearJabRaycast(client, target, 4.4D, client.player.getViewVector(1.0F))
                        : ActionManager.verifyStrict3mAttackRaycast(client, target, swingRange.getValue(), client.player.getViewVector(1.0F));
                if (!rayOnTarget) {
                    alignCameraOntoHitboxForStrike(client, target);
                    lastBetaAppliedYaw = client.player.getYRot();
                    lastBetaAppliedPitch = client.player.getXRot();
                    hasLastBetaAppliedRot = true;
                }
            }

            boolean betaSpearDiveEnabled = spearElytraMaceBeta.getValue()
                    && isInElytraOrRocketDive(client)
                    && (isSpearElytraMaceReady(client) || spearElytraComboActive);
            if ((spearTwoPop.getValue() || betaSpearDiveEnabled) && isSpearStack(client.player.getMainHandItem())) {
                updateBetaEnemyVelocityOncePerTick(client, target);
                boolean spearHitLanded = detectSpearHitOnTarget(client, target, distToTarget);
                if (spearHitLanded && isFallingForSmash(client) && cooldownTimer.finished(activeCooldownDurationMs)) {
                    if (betaSpearDiveEnabled && !spearElytraComboActive) {
                        spearElytraComboActive = true;
                        startSpearElytraMaceCooldown();
                    }
                    // Enforce 1-tick separation if ending an active Spear charge (zero NoSlow/BadPackets flags)
                    boolean needsSep = client.player.isUsingItem();
                    beginSpearTwoPopMaceFollowup(client, target, needsSep);
                    return;
                }
                // While charging a Spear, wait for charge contact instead of swapping to Mace early
                if (client.player.isUsingItem()) {
                    return;
                }
                // Direct drop Spear jab (2.0m-4.25m): fire Action.STAB first, then Mace after dynamic 1-2 tick delay
                if (!ActionManager.getInstance().isSwapInProgress()
                        && isFallingForSmash(client)
                        && distToTarget >= 2.0D && distToTarget <= 4.25D
                        && cooldownTimer.finished(activeCooldownDurationMs)) {
                    if (tryFireSpearJabOpeningHit(client, target)) {
                        if (betaSpearDiveEnabled && !spearElytraComboActive) {
                            spearElytraComboActive = true;
                            startSpearElytraMaceCooldown();
                        }
                        beginSpearTwoPopMaceFollowup(client, target, true);
                        return;
                    }
                }
            } else {
                resetSpearHitTracker();
            }

            if (!ActionManager.getInstance().isSwapInProgress()
                    && !isManualInputBlockingSwap(client)
                    && isFallingForSmash(client)
                    && distToTarget <= swingRange.getValue()
                    && cooldownTimer.finished(activeCooldownDurationMs)) {
                initiateSmashSequence(client, target);
            }
        });
    }

    /** True while AutoMace is actively locking, diving, or executing a smash sequence. */
    public static boolean isMaceBusy() {
        MaceTarget inst = getInstance();
        if (inst == null || !inst.isEnabled()) {
            return false;
        }
        return inst.target != null || (inst.smashState != SmashSequenceState.IDLE && !inst.breachSwapBackOnly);
    }

    private static void registerBreachSwapHookOnce() {
        if (breachSwapHookRegistered) {
            return;
        }
        breachSwapHookRegistered = true;
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            MaceTarget mod = instance;
            if (mod != null && world.isClientSide() && entity instanceof LivingEntity living) {
                mod.onBreachSwapAttack(player, living);
            }
            return InteractionResult.PASS;
        });
    }

    public static void onDirectPlayerAttackHead(Player player, Entity targetEntity) {
        MaceTarget mod = instance;
        if (mod != null && player != null && targetEntity instanceof LivingEntity living) {
            mod.onBreachSwapAttack(player, living);
        }
    }

    /**
     * Called at @At("HEAD") of Minecraft.startAttack() (strictly AFTER GameRenderer.pick(1.0F) with Spear reach
     * and BEFORE startAttack() checks PIERCING_WEAPON or calls gameMode.attack()).
     * Returns true ONLY to cancel startAttack() when our automated click missed targetEntity.
     */
    public static boolean onStartAttackHead(Minecraft client) {
        MaceTarget mod = instance;
        if (mod == null || !mod.isEnabled() || !mod.pendingLegitStartAttack) {
            return false;
        }
        mod.pendingLegitStartAttack = false;
        int curTick = ActionManager.getInstance().getClientTick();
        if (curTick != mod.pendingLegitStartAttackTick) {
            mod.pendingLegitStartAttackTarget = null;
            mod.pendingLegitStartAttackMaceSlot = -1;
            return false;
        }
        LivingEntity expectedTarget = mod.pendingLegitStartAttackTarget;
        int maceSlot = mod.pendingLegitStartAttackMaceSlot;
        mod.pendingLegitStartAttackTarget = null;
        mod.pendingLegitStartAttackMaceSlot = -1;

        if (client == null || client.player == null || client.gameMode == null || client.screen != null
                || expectedTarget == null || !expectedTarget.isAlive()
                || mod.isWhitelistedFriend(client, expectedTarget)
                || mod.isPlayerInCobweb(client)
                || client.player.isUsingItem()
                || client.player.isFallFlying()
                || mod.isWearingElytra(client)) {
            return true;
        }

        // Only allow the attack when vanilla pick() (computed using Spear or Mace legit reach) actually hit expectedTarget
        if (!(client.hitResult instanceof EntityHitResult ehr) || ehr.getEntity() != expectedTarget) {
            return true;
        }
        double twoPopReachCap = mod.spearTwoPopMaxReach.getValue();
        if (mod.smashState == SmashSequenceState.STEP_SPEAR_2POP_WAIT_MACE
                && twoPopReachCap < 4.49D
                && mod.getPrecisionDistanceToTarget(client, expectedTarget) > twoPopReachCap) {
            return true;
        }

        if (maceSlot >= 0 && maceSlot <= 8 && client.player.getInventory().getSelectedSlot() != maceSlot) {
            mod.selectHotbarSlotLegit(client, maceSlot);
        }
        ((CarriedItemSyncInvoker) client.gameMode).attrium$ensureHasSentCarriedItem();
        ActionManager.getInstance().recordInteractionDispatched(client);
        mod.resetSmashCooldown();
        mod.transitionToSwapBackRestore(client);
        return false;
    }

    public static boolean shouldDeferAutoElytraUnequip() {
        MaceTarget mod = instance;
        if (mod == null || !mod.isEnabled() || !mod.spearElytraMaceBeta.getValue()) {
            return false;
        }
        // In Charge -> Mace mode (clip mechanic), we WANT early unequip straight into Spear Charge!
        if (mod.isChargeElytraSpearMode()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || !mc.player.isFallFlying() || mod.target == null || !mod.target.isAlive()) {
            return false;
        }
        if (mod.smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_UNEQUIP) {
            return true;
        }
        if (!mod.spearElytraComboActive && mod.isSpearElytraMaceReady(mc) && mod.isGlidingTowardTarget(mc, mod.target)) {
            double d = mod.getPrecisionDistanceToTarget(mc, mod.target);
            return d >= 2.0D && d <= 8.5D;
        }
        return false;
    }


    private long sampleHumanizedRangeMs(RangeSetting setting) {
        boolean gaussian = !"Uniform".equalsIgnoreCase(timingCurve.getValue());
        return setting.sampleHumanizedMs(gaussian, outlierChancePct.getValue());
    }

    private void resetSmashCooldown() {
        cooldownTimer.reset();
        activeCooldownDurationMs = sampleHumanizedRangeMs(cooldownRangeMs);
    }

    private void applyBreachSwapMicroTwitch(Minecraft client) {
        if (!breachMicroTwitch.getValue() || client == null || client.player == null) {
            return;
        }
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        double rawYaw = (rng.nextBoolean() ? 1.0D : -1.0D) * rng.nextDouble(0.12D, 0.32D);
        double rawPitch = (rng.nextBoolean() ? 1.0D : -1.0D) * rng.nextDouble(0.08D, 0.24D);
        double gcd = MathUtils.computeGcd();
        if (gcd > 1.0E-5D) {
            rawYaw = Math.round(rawYaw / gcd) * gcd;
            rawPitch = Math.round(rawPitch / gcd) * gcd;
        }
        client.player.setYRot(client.player.getYRot() + (float) rawYaw);
        client.player.setXRot(Mth.clamp(client.player.getXRot() + (float) rawPitch, -89.5F, 89.5F));
    }

    private void onBreachSwapAttack(Player player, LivingEntity victim) {
        if (!isEnabled() || !breachSwap.getValue() || !autoSwitch.getValue()) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.player == null || client.player != player
                || client.level == null || client.gameMode == null || client.screen != null) {
            return;
        }
        ActionManager actionMgr = ActionManager.getInstance();
        int curTick = actionMgr.getClientTick();
        if (curTick == lastBreachSwapTick) {
            return;
        }
        if (smashState == SmashSequenceState.STEP_2_SWAPBACK_RESTORE && breachSwapBackOnly) {
            if (player.getInventory().getSelectedSlot() != targetMaceSlot) {
                smashState = SmashSequenceState.IDLE;
                breachSwapBackOnly = false;
                savedHotbarSlot = -1;
                targetMaceSlot = -1;
            } else {
                return;
            }
        }
        if (smashState != SmashSequenceState.IDLE) {
            return;
        }
        if (player.isUsingItem() || player.isFallFlying() || isPlayerInCobweb(client)) {
            return;
        }
        if (skipBreachOnKb.getValue() && player.hurtTime > 0) {
            return;
        }
        if (breachMinCharge.getValue() > 0.0D && player.getAttackStrengthScale(0.5F) < breachMinCharge.getValue().floatValue()) {
            return;
        }
        if (actionMgr.isHigherPriorityBusy(ActionManager.PRIO_AUTO_MACE)
                || actionMgr.isSwapInProgress()
                || !actionMgr.canMutateSlotForDirectAttack()) {
            return;
        }
        // Strictly normal ground hits & jump-crits ONLY (< 1.50m fall). Never Breach Swap on falling smashes.
        if (isInElytraOrRocketDive(client)
                || isInMidOrPostUnequipSmash(client)
                || isFallingForSmash(client)
                || getEffectiveFallDistance(client) >= MIN_NON_GLIDE_FALL_BLOCKS) {
            return;
        }
        if (!isEntityAllowedByTargetSelection(client, victim)) {
            return;
        }
        if (getPrecisionDistanceToTarget(client, victim) > 4.6D) {
            return;
        }

        ItemStack held = player.getMainHandItem();
        if (isMaceStack(held) || !isHoldingWeapon(held)) {
            return;
        }

        double chance = breachSwapChance.getValue();
        if (chance < 100.0D && ThreadLocalRandom.current().nextDouble(100.0D) >= chance) {
            lastBreachSwapTick = curTick;
            return;
        }

        if (cachedBreachEnchantSlot < 0 || cachedBreachEnchantSlot > 8
                || !hasBreachEnchantment(player.getInventory().getItem(cachedBreachEnchantSlot))) {
            updateDynamicMaceCacheAt4Hz(client, true);
        }
        int breachSlot = cachedBreachEnchantSlot;
        int currentSlot = player.getInventory().getSelectedSlot();
        if (breachSlot < 0 || breachSlot > 8 || breachSlot == currentSlot) {
            return;
        }

        // Single-tick Breach Swap: flush C09(BreachMace) right before ServerboundInteractPacket. Never aims!
        lastBreachSwapTick = curTick;
        savedHotbarSlot = currentSlot;
        targetMaceSlot = breachSlot;
        selectHotbarSlotLegit(client, breachSlot);
        ((CarriedItemSyncInvoker) client.gameMode).attrium$ensureHasSentCarriedItem();
        applyBreachSwapMicroTwitch(client);

        if (swapBack.getValue()) {
            stateCommittedTick = curTick;
            swapBackReadyAtMs = System.currentTimeMillis() + computeRandomizedSwapBackDelayMs(true);
            stateTickTimer.reset();
            breachSwapBackOnly = true;
            smashState = SmashSequenceState.STEP_2_SWAPBACK_RESTORE;
        } else {
            savedHotbarSlot = -1;
            targetMaceSlot = -1;
        }
    }

    private long computeRandomizedSwapBackDelayMs() {
        return computeRandomizedSwapBackDelayMs(false);
    }

    private long computeRandomizedSwapBackDelayMs(boolean isBreachSwap) {
        return sampleHumanizedRangeMs(isBreachSwap ? breachSwapBackDelayMs : swapBackDelayMs);
    }

    private void handleScheduledSwapBackTick(Minecraft client) {
        if (client == null || client.player == null) {
            breachSwapBackOnly = false;
            smashState = SmashSequenceState.IDLE;
            CombatStateManager.releaseMaceSmashLock();
            return;
        }
        // If the player or a higher-priority module manually switched off the Mace during the wait, do not yank them back
        if (targetMaceSlot >= 0 && targetMaceSlot <= 8
                && client.player.getInventory().getSelectedSlot() != targetMaceSlot) {
            savedHotbarSlot = -1;
            targetMaceSlot = -1;
            swapBackReadyAtMs = 0L;
            breachSwapBackOnly = false;
            smashState = SmashSequenceState.IDLE;
            CombatStateManager.releaseMaceSmashLock();
            return;
        }
        ActionManager actionMgr = ActionManager.getInstance();
        int curTick = actionMgr.getClientTick();
        long nowMs = System.currentTimeMillis();
        if (curTick > stateCommittedTick && nowMs >= swapBackReadyAtMs) {
            if (actionMgr.isHigherPriorityBusy(ActionManager.PRIO_AUTO_MACE)
                    || !actionMgr.canMutateHotbarSlotThisTick()) {
                return;
            }
            executeSafeLegitSwapBack(client);
            swapBackReadyAtMs = 0L;
            breachSwapBackOnly = false;
            smashState = SmashSequenceState.IDLE;
            CombatStateManager.releaseMaceSmashLock();
        }
    }

    public static MaceTarget getInstance() {
        return instance;
    }

    public static boolean isManualAimLocked() {
        return instance != null
                && instance.isEnabled()
                && betaManualAimLocked
                && System.currentTimeMillis() <= instance.betaManualAimLockUntilMs;
    }

    public static boolean isInActiveSpearTwoPopGrace(Minecraft client) {
        MaceTarget mod = instance;
        if (mod == null || !mod.isEnabled() || (!mod.spearTwoPop.getValue() && !mod.spearElytraMaceBeta.getValue())) {
            return false;
        }
        return (mod.smashState == SmashSequenceState.STEP_SPEAR_2POP_WAIT_MACE
                || mod.smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_UNEQUIP
                || mod.smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_CHARGE
                || mod.smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_MACE_STRIKE)
                && mod.groundedAfterDiveTicks <= mod.getSpearTwoPopGroundGraceTicks(client);
    }

    private boolean isChargeElytraSpearMode() {
        return spearElytraMaceBeta.getValue() && !"Jab -> Mace".equalsIgnoreCase(spearElytraStyle.getValue());
    }

    private void releaseAutoSpearUse(Minecraft client) {
        if (spearAutoHoldingUse) {
            spearAutoHoldingUse = false;
            if (client != null && client.options != null) {
                client.options.keyUse.setDown(false);
            }
        }
    }

    /**
     * Clip-accurate Elytra -> Chestplate -> Spear Charge -> Density Mace opener (50ms ping tuned):
     * - Charge -> Mace (Default): Unequips Elytra into hotbar Chestplate at velocity+ping-scaled distance (~6-9m),
     *   hands off straight to Spear on Tick +1, auto-holds RMB to Spear Charge in free-fall, then releases RMB and
     *   smashes with Density Mace right on contact.
     * - Jab -> Mace: Gliding Spear Jab -> Tick +1 Unequip -> Tick +2 Mace Smash.
     */
    private boolean tryStartGlidingSpearElytraCombo(Minecraft client, LivingEntity candidate, double distToTarget) {
        if (client == null || client.player == null || candidate == null || !client.player.isFallFlying()) {
            return false;
        }
        if (!isSpearElytraMaceReady(client) || spearElytraComboActive || ActionManager.getInstance().isSwapInProgress()) {
            return false;
        }
        if (!isGlidingTowardTarget(client, candidate)) {
            return false;
        }
        int spearSlot = resolveSpearSlot(client);
        int maceSlot = resolveMaceSlot(client);
        if (spearSlot < 0 || spearSlot > 8 || maceSlot < 0 || maceSlot > 8 || spearSlot == maceSlot) {
            return false;
        }

        updateBetaEnemyVelocityOncePerTick(client, candidate);
        double closingSpeed = Math.max(0.0D, computeRelativeClosingSpeed(client, candidate));
        double diveAngleDeg = getPlayerDiveAngleDeg(client);

        if (isChargeElytraSpearMode()) {
            double pingTicks = Mth.clamp(getLocalPingMs(client) / 50.0D, 0.0D, 3.0D);
            double dynamicUnequipDist = Mth.clamp(
                    spearUnequipDist.getValue() + Math.max(0.0D, closingSpeed - 0.65D) * (2.2D + pingTicks * 0.45D),
                    4.2D, 13.0D
            );
            boolean steepOrFastDive = diveAngleDeg >= 15.0D || closingSpeed >= 0.35D || distToTarget <= 5.0D;

            // Keep Silent Aim tracking smoothly as we enter the dive cone
            if ("Silent".equalsIgnoreCase(aimMode.getValue())
                    && distToTarget <= dynamicUnequipDist + 3.5D
                    && !isRightClickUseOrSwapActive(client)
                    && shouldAimAtTarget(client)
                    && canSafelyAimForMace(client)) {
                queueSilentServerRotation(computeExactCenterAimAngle(client, candidate));
            }

            if (steepOrFastDive && distToTarget <= dynamicUnequipDist && cooldownTimer.finished(activeCooldownDurationMs)) {
                int chestSlot = findHotbarChestplateFallback(client);
                if (chestSlot != -1 && ActionManager.getInstance().canMutateHotbarSlotThisTick()) {
                    int curSlot = client.player.getInventory().getSelectedSlot();
                    if (savedHotbarSlot == -1 && curSlot != spearSlot && curSlot != maceSlot && curSlot != chestSlot) {
                        savedHotbarSlot = curSlot;
                    }
                    // Tick 0: Equip Chestplate (cancels Elytra into high-speed free-fall) & hand off straight to Spear on Tick +1!
                    boolean started = ActionManager.getInstance().submitFastTwoTickUnequip(
                            client,
                            chestSlot,
                            spearSlot,
                            clickSim.getValue()
                    );
                    if (started) {
                        int curTick = ActionManager.getInstance().getClientTick();
                        spearElytraComboActive = true;
                        startSpearElytraMaceCooldown();
                        spearTwoPopPeakFallDist = Math.max(getEffectiveFallDistance(client), lastAirbornePeakFallDist);
                        targetMaceSlot = maceSlot;
                        spearElytraChargeTicks = 0;
                        spearElytraChargeStartTick = curTick;
                        CombatStateManager.acquireMaceSmashLock();
                        lastActiveGlideDiveTick = curTick;
                        postUnequipSmashEndTick = Math.max(postUnequipSmashEndTick, curTick + 28);
                        stateCommittedTick = curTick;
                        stateTickTimer.reset();
                        smashState = SmashSequenceState.STEP_SPEAR_ELYTRA_CHARGE;
                        return true;
                    }
                }
            }
            return false;
        }

        // Legacy Jab -> Mace mode
        if (distToTarget <= 8.5D) {
            int curSlot = client.player.getInventory().getSelectedSlot();
            if (curSlot != spearSlot && ActionManager.getInstance().canMutateHotbarSlotThisTick()) {
                if (savedHotbarSlot == -1) {
                    savedHotbarSlot = curSlot;
                }
                selectHotbarSlotLegit(client, spearSlot);
            } else if (curSlot == spearSlot) {
                if (!"Silent".equalsIgnoreCase(aimMode.getValue()) && distToTarget <= 5.5D) {
                    if (!ActionManager.verifySpearJabRaycast(client, candidate, 4.4D, client.player.getViewVector(1.0F))) {
                        alignCameraOntoHitboxForStrike(client, candidate);
                    }
                } else if ("Silent".equalsIgnoreCase(aimMode.getValue())
                        && !isRightClickUseOrSwapActive(client)
                        && shouldAimAtTarget(client)
                        && canSafelyAimForMace(client)) {
                    queueSilentServerRotation(computeExactCenterAimAngle(client, candidate));
                }

                boolean spearHitNow = detectSpearHitOnTarget(client, candidate, distToTarget)
                        || (!client.player.isUsingItem()
                        && distToTarget >= 2.0D && distToTarget <= 4.35D
                        && cooldownTimer.finished(activeCooldownDurationMs)
                        && tryFireSpearJabOpeningHit(client, candidate, true));
                if (spearHitNow) {
                    spearElytraComboActive = true;
                    startSpearElytraMaceCooldown();
                    spearTwoPopPeakFallDist = Math.max(getEffectiveFallDistance(client), lastAirbornePeakFallDist);
                    if (client.options != null) {
                        client.options.keyUse.setDown(false);
                    }
                    if (client.player.isUsingItem() && client.gameMode != null) {
                        client.gameMode.releaseUsingItem(client.player);
                    }
                    int curTick = ActionManager.getInstance().getClientTick();
                    spearSuppressKeyUseUntilTick = curTick + 4;
                    CombatStateManager.acquireMaceSmashLock();
                    lastActiveGlideDiveTick = curTick;
                    postUnequipSmashEndTick = Math.max(postUnequipSmashEndTick, curTick + 25);
                    stateCommittedTick = curTick;
                    stateTickTimer.reset();
                    smashState = SmashSequenceState.STEP_SPEAR_ELYTRA_UNEQUIP;
                    return true;
                }
            }
            if (distToTarget >= 2.0D) {
                return true;
            }
        }
        return false;
    }

    private int resolveSpearSlot(Minecraft client) {
        if (client == null || client.player == null) {
            return -1;
        }
        if (cachedSpearSlot >= 0 && cachedSpearSlot <= 8
                && isSpearStack(client.player.getInventory().getItem(cachedSpearSlot))) {
            return cachedSpearSlot;
        }
        updateDynamicMaceCacheAt4Hz(client, true);
        return cachedSpearSlot;
    }

    private boolean isSpearElytraMaceReady(Minecraft client) {
        if (!isEnabled() || !spearElytraMaceBeta.getValue() || !autoSwitch.getValue()
                || client == null || client.player == null) {
            return false;
        }
        if (System.currentTimeMillis() < nextSpearElytraMaceAllowedMs) {
            return false;
        }
        int spearSlot = resolveSpearSlot(client);
        int maceSlot = resolveMaceSlot(client);
        if (spearSlot < 0 || spearSlot > 8 || maceSlot < 0 || maceSlot > 8 || spearSlot == maceSlot) {
            return false;
        }
        ElytraTarget autoElytra = ElytraTarget.getInstance();
        return findHotbarChestplateFallback(client) != -1 || (autoElytra != null && autoElytra.isEnabled());
    }

    private void startSpearElytraMaceCooldown() {
        long cdMs = Math.max(0L, Math.round(spearElytraCooldownSec.getValue() * 1000.0D));
        nextSpearElytraMaceAllowedMs = System.currentTimeMillis() + cdMs;
    }

    public double getRemainingSpearElytraCooldownSec() {
        long remMs = nextSpearElytraMaceAllowedMs - System.currentTimeMillis();
        return remMs > 0L ? (remMs / 1000.0D) : 0.0D;
    }

    private int getLocalPingMs(Minecraft client) {
        try {
            if (client != null && client.player != null && client.getConnection() != null) {
                PlayerInfo info = client.getConnection().getPlayerInfo(client.player.getUUID());
                if (info != null) {
                    return Math.max(0, info.getLatency());
                }
            }
        } catch (Throwable ignored) {
        }
        return 50;
    }

    private int getSpearTwoPopGroundGraceTicks(Minecraft client) {
        int pingMs = getLocalPingMs(client);
        return Mth.clamp(3 + (int) Math.ceil(pingMs / 50.0D), 4, 10);
    }

    private boolean wasRecentlyDroppingForSpear2Pop() {
        int curTick = ActionManager.getInstance().getClientTick();
        return (curTick - lastAirborneDropTick) <= 10 && lastAirbornePeakFallDist >= Math.max(1.40D, minFallDist.getValue());
    }

    public static boolean isAutoMaceEnabled() {
        return instance != null && instance.isEnabled();
    }

    public static boolean canExecuteStrike() {
        if (instance == null || !instance.isEnabled()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        return instance.isMidSlamSequence() || instance.isInMidOrPostUnequipSmash(mc);
    }

    public LivingEntity getTarget() {
        return target;
    }

    public LivingEntity getActiveTarget() {
        return target;
    }

    public boolean isMidSlamSequence() {
        return smashState != SmashSequenceState.IDLE || CombatStateManager.isMaceSmashLocked();
    }

    public boolean isInStrikeMutexLockout() {
        return smashState != SmashSequenceState.IDLE || CombatStateManager.isMaceSmashLocked();
    }

    public int getPreferredMaceHotbarSlot() {
        return cachedMaceSlot;
    }

    public boolean isInMidOrPostUnequipSmash(Minecraft client) {
        if (client == null || client.player == null || breachSwapBackOnly || smashState == SmashSequenceState.STEP_2_SWAPBACK_RESTORE) {
            return false;
        }
        int curTick = ActionManager.getInstance().getClientTick();
        return smashState != SmashSequenceState.IDLE
                || (!isWearingElytra(client) && (curTick <= postUnequipSmashEndTick || (curTick - lastActiveGlideDiveTick) <= 3));
    }

    /**
     * Called by AutoElytra when unequipping the Elytra for a smash:
     * Locks the target and activates the 25-tick post-unequip smash window WITHOUT switching to the Mace early,
     * preserving the player's current weapon/hand attack cooldown until the exact hit tick (Mace Cooldown Swap)!
     */
    public void notifyElytraUnequippedForSmash(Minecraft client, int currentHotbarSlot, LivingEntity diveTarget) {
        if (!isEnabled() || client == null || client.player == null) {
            return;
        }
        int maceSlot = resolveMaceSlot(client);
        if (maceSlot == -1 && !isMaceStack(client.player.getMainHandItem())) {
            return;
        }
        if (diveTarget != null && diveTarget.isAlive()) {
            if (this.target != diveTarget) {
                this.targetLockedAtMs = System.currentTimeMillis();
            }
            this.target = diveTarget;
        }
        if (savedHotbarSlot == -1 && currentHotbarSlot >= 0 && currentHotbarSlot <= 8 && currentHotbarSlot != maceSlot) {
            savedHotbarSlot = currentHotbarSlot;
        }
        targetMaceSlot = maceSlot;
        int curTick = ActionManager.getInstance().getClientTick();
        lastActiveGlideDiveTick = curTick;
        postUnequipSmashEndTick = curTick + 28;
        CombatStateManager.acquireMaceSmashLock();

        // Sync with AutoElytra handoff: if Charge -> Mace combo is off cooldown, arm Spear Charge immediately!
        if (isChargeElytraSpearMode()
                && !spearElytraComboActive
                && smashState == SmashSequenceState.IDLE
                && isSpearElytraMaceReady(client)
                && diveTarget != null
                && cooldownTimer.finished(activeCooldownDurationMs)) {
            int spearSlot = resolveSpearSlot(client);
            if (spearSlot >= 0 && spearSlot <= 8) {
                spearElytraComboActive = true;
                startSpearElytraMaceCooldown();
                spearTwoPopPeakFallDist = Math.max(getEffectiveFallDistance(client), lastAirbornePeakFallDist);
                spearElytraChargeTicks = 0;
                spearElytraChargeStartTick = curTick;
                stateCommittedTick = curTick;
                stateTickTimer.reset();
                smashState = SmashSequenceState.STEP_SPEAR_ELYTRA_CHARGE;
            }
        }
    }

    public int resolveOptimalMaceSlotForHandoff(Minecraft client, LivingEntity diveTarget, int fallbackSlot) {
        if (!isEnabled() || !autoSwitch.getValue() || client == null || client.player == null || diveTarget == null) {
            return fallbackSlot;
        }
        // Spear Elytra Mace (Beta): hand off Chestplate -> Spear when cooldown (s) is ready
        if (!spearElytraComboActive && isSpearElytraMaceReady(client)) {
            int spearSlot = resolveSpearSlot(client);
            if (spearSlot >= 0 && spearSlot <= 8) {
                if (savedHotbarSlot == -1 && fallbackSlot >= 0 && fallbackSlot <= 8 && fallbackSlot != spearSlot) {
                    savedHotbarSlot = fallbackSlot;
                }
                return spearSlot;
            }
        }
        // Preserve Spear in hand so the player lands the Spear hit first before AutoMace swaps to Mace
        if ((spearTwoPop.getValue() || spearElytraMaceBeta.getValue()) && fallbackSlot >= 0 && fallbackSlot <= 8
                && isSpearStack(client.player.getInventory().getItem(fallbackSlot))) {
            return fallbackSlot;
        }
        int maceSlot = resolveMaceSlot(client);
        if (maceSlot < 0 || maceSlot > 8) {
            return fallbackSlot;
        }

        double dist = getPrecisionDistanceToTarget(client, diveTarget);
        double speed = client.player.getDeltaMovement().length();
        targetMaceSlot = maceSlot;

        // Attribute Swap: stay on the player's current hotbar slot (never force-swap to Sword)
        // until AutoMace sends C09(Mace) + Attack on the exact impact tick.
        if (attributeSwap.getValue()) {
            boolean hasAirborneBuffer = dist > (swingRange.getValue() + speed * attrSwapLeadTicks.getValue());
            if (hasAirborneBuffer) {
                if (savedHotbarSlot == -1 && fallbackSlot >= 0 && fallbackSlot <= 8 && fallbackSlot != maceSlot) {
                    savedHotbarSlot = fallbackSlot;
                }
                return fallbackSlot;
            }
        }

        // Direct Chestplate -> Mace handoff when Attribute Swap is off or impact is 1 tick away
        double handoffRange = diveTarget.onGround()
                ? Math.max(7.5D, swingRange.getValue() + speed * 3.2D)
                : Math.max(5.5D, swingRange.getValue() + speed * 2.8D);
        if (dist <= handoffRange) {
            if (savedHotbarSlot == -1 && fallbackSlot >= 0 && fallbackSlot <= 8 && fallbackSlot != maceSlot) {
                savedHotbarSlot = fallbackSlot;
            }
            return maceSlot;
        }
        return fallbackSlot;
    }

    public int prepareDirectMaceHandoffSlot(Minecraft client, int currentHotbarSlot, LivingEntity diveTarget) {
        notifyElytraUnequippedForSmash(client, currentHotbarSlot, diveTarget);
        return currentHotbarSlot;
    }

    @Override
    protected void onEnable() {
        resetAllStates();
        refreshToggleBindLabel();
    }

    @Override
    protected void onDisable() {
        // Never mutate hotbar slot from GUI/render thread onDisable (prevents GrimAC Post flags)
        releaseAutoSpearUse(Minecraft.getInstance());
        suspendSilentRotation();
        CombatStateManager.releaseMaceSmashLock();
        resetAllStates();
        refreshToggleBindLabel();
    }

    private void checkWorldOrRespawnChange(Minecraft client) {
        if (client.player == null) {
            return;
        }
        int currentId = client.player.getId();
        if (currentId != lastObservedPlayerId || client.player.tickCount < lastTargetScanTick) {
            lastObservedPlayerId = currentId;
            CombatStateManager.reset();
            resetAllStates();
            lastTargetScanTick = client.player.tickCount;
            lastInventoryScanTick = -100;
            updateDynamicMaceCacheAt4Hz(client, true);
        }
    }

    private void updateDynamicMaceCacheAt4Hz(Minecraft client, boolean forceImmediate) {
        if (client.player == null || client.screen != null) {
            return;
        }
        int currentTick = client.player.tickCount;
        if (!forceImmediate && (currentTick - lastInventoryScanTick) < HOTBAR_SCAN_INTERVAL_TICKS) {
            return;
        }
        lastInventoryScanTick = currentTick;

        int bestMaceSlot = -1;
        int bestMaceScore = -1;
        int bestBreachSlot = -1;
        int bestBreachScore = -1;
        int bestBreachEnchantSlot = -1;
        int bestBreachEnchantScore = -1;
        int bestDensityWindSlot = -1;
        int bestDensityWindScore = -1;
        int firstAxeSlot = -1;
        int bestSpearSlot = -1;
        int bestSpearScore = -1;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = client.player.getInventory().getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            if (isMaceStack(stack)) {
                int generalScore = scoreMaceEnchantments(stack);
                if (generalScore > bestMaceScore) {
                    bestMaceScore = generalScore;
                    bestMaceSlot = slot;
                }
                int breachScore = scoreBreachMace(stack);
                if (breachScore > bestBreachScore) {
                    bestBreachScore = breachScore;
                    bestBreachSlot = slot;
                }
                if (hasBreachEnchantment(stack) && breachScore > bestBreachEnchantScore) {
                    bestBreachEnchantScore = breachScore;
                    bestBreachEnchantSlot = slot;
                }
                int densityWindScore = scoreDensityWindMace(stack);
                if (densityWindScore > bestDensityWindScore) {
                    bestDensityWindScore = densityWindScore;
                    bestDensityWindSlot = slot;
                }
            } else if (isSpearStack(stack)) {
                int spearScore = scoreSpearEnchantments(stack);
                if (spearScore > bestSpearScore) {
                    bestSpearScore = spearScore;
                    bestSpearSlot = slot;
                }
            } else if (firstAxeSlot == -1 && (stack.getItem() instanceof AxeItem || stack.is(ItemTags.AXES))) {
                firstAxeSlot = slot;
            }
        }

        cachedMaceSlot = bestMaceSlot;
        cachedBreachMaceSlot = bestBreachSlot;
        cachedBreachEnchantSlot = bestBreachEnchantSlot;
        cachedDensityWindMaceSlot = bestDensityWindSlot;
        cachedAxeSlot = firstAxeSlot;
        cachedSpearSlot = bestSpearSlot;
    }

    private boolean hasBreachEnchantment(ItemStack stack) {
        if (!isMaceStack(stack)) {
            return false;
        }
        ItemEnchantments enchantments = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchantments.entrySet()) {
            if (entry.getIntValue() <= 0) {
                continue;
            }
            String reg = entry.getKey().getRegisteredName();
            if (reg != null && reg.toLowerCase(Locale.ROOT).contains("breach")) {
                return true;
            }
            String str = entry.getKey().toString();
            if (str != null && str.toLowerCase(Locale.ROOT).contains("breach")) {
                return true;
            }
        }
        return false;
    }

    private int scoreBreachMace(ItemStack stack) {
        int breach = 0;
        int windBurst = 0;
        int density = 0;
        ItemEnchantments enchantments = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchantments.entrySet()) {
            String id = entry.getKey().getRegisteredName().toLowerCase();
            int level = entry.getIntValue();
            if (id.contains("breach")) {
                breach = level;
            } else if (id.contains("wind_burst")) {
                windBurst = level;
            } else if (id.contains("density")) {
                density = level;
            }
        }
        // Strictly prioritize Breach for < 3 block fall hits
        return 100 + (breach * 120) + (windBurst * 20) + (density * 5);
    }

    private int scoreDensityWindMace(ItemStack stack) {
        int density = 0;
        int windBurst = 0;
        int breach = 0;
        ItemEnchantments enchantments = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchantments.entrySet()) {
            String id = entry.getKey().getRegisteredName().toLowerCase(Locale.ROOT);
            int level = entry.getIntValue();
            if (id.contains("density")) {
                density = level;
            } else if (id.contains("wind_burst")) {
                windBurst = level;
            } else if (id.contains("breach")) {
                breach = level;
            }
        }
        int densityPresenceBonus = density > 0 ? 1000 : 0;
        int synergyBonus = (density > 0 && windBurst > 0) ? 500 : 0;
        return 100 + densityPresenceBonus + synergyBonus + (density * 60) + (windBurst * 45) + (breach * 5);
    }

    private int scoreSpearEnchantments(ItemStack stack) {
        int score = 100;
        ItemEnchantments enchantments = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchantments.entrySet()) {
            String id = entry.getKey().getRegisteredName().toLowerCase(Locale.ROOT);
            int level = entry.getIntValue();
            if (id.contains("lunge")) {
                score += level * 60;
            } else {
                score += level * 15;
            }
        }
        return score;
    }

    private int scoreMaceEnchantments(ItemStack stack) {
        int score = 100;
        ItemEnchantments enchantments = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchantments.entrySet()) {
            String id = entry.getKey().getRegisteredName().toLowerCase();
            int level = entry.getIntValue();
            if (id.contains("density")) {
                score += level * 30;
            } else if (id.contains("breach")) {
                score += level * 25;
            } else if (id.contains("wind_burst")) {
                score += level * 20;
            }
        }
        return score;
    }

    /**
     * DrawEvent (Strictly on DrawEvent.Layer.GAME, between ticks BEFORE Minecraft.tick()):
     * - Updates Legit PD and Strict camera rotation ONLY here so that inside Minecraft.tick(),
     *   handleKeybinds(), LocalPlayer.aiStep() (Entity.moveRelative), and LocalPlayer.sendPosition()
     *   all use the exact same (yRot, xRot) -> zero Simulation and zero BadPacketsJ flags!
     */
    @SubscribeEvent
    public void onDraw(DrawEvent event) {
        pollToggleBindCapture();

        if (!isEnabled() || event.getLayer() != DrawEvent.Layer.GAME) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.level == null || client.screen != null) {
            lastSmoothFrameNs = 0L;
            releaseBetaManualAimLock();
        spearTwoPopReadyTick = -100;
        lastSpearAutoPopTick = -100;
        spearSuppressKeyUseUntilTick = -100;
        spearTwoPopPeakFallDist = 0.0D;
        lastAirborneDropTick = -100;
        lastAirbornePeakFallDist = 0.0D;
        resetSpearHitTracker();
            return;
        }

        trackGlideAndDiveWindow(client);

        if (breachSwapBackOnly || smashState == SmashSequenceState.STEP_2_SWAPBACK_RESTORE
                || isGroundedOrAscendingLockout(client) || !canEngageModule(client)) {
            resetKinematicAimState();
            return;
        }

        if (target == null || !isEntityAllowedByTargetSelection(client, target) || !ActionManager.hasLineOfSight(client, target)) {
            findTargetFromPreFilteredCache(client);
        }

        if (target == null
                || !isEntityAllowedByTargetSelection(client, target)
                || !shouldAimAtTarget(client)) {
            resetKinematicAimState();
            return;
        }

        updateBetaEnemyVelocityOncePerTick(client, target);
        updateBetaOneSecondAimLock(client, target);

        if ("Silent".equalsIgnoreCase(aimMode.getValue())) {
            lastSmoothFrameNs = 0L;
            return;
        }

        long nowNs = System.nanoTime();
        double frameTicks = lastSmoothFrameNs == 0L
                ? (1.0D / 3.0D)
                : Mth.clamp((nowNs - lastSmoothFrameNs) / 50_000_000.0D, 0.05D, 1.00D);
        lastSmoothFrameNs = nowNs;

        if (!canSafelyAimForMace(client)) {
            suspendSilentRotation();
            releaseBetaManualAimLock();
            lastSmoothFrameNs = 0L;
            return;
        }

        if ("Strict".equalsIgnoreCase(aimMode.getValue())) {
            suspendSilentRotation();
            if (isManualAimLocked() && hasLastBetaAppliedRot) {
                client.player.setYRot(lastBetaAppliedYaw);
                client.player.setXRot(lastBetaAppliedPitch);
            }
            applyStrictCenterLock(client, target);
            lastBetaAppliedYaw = client.player.getYRot();
            lastBetaAppliedPitch = client.player.getXRot();
            hasLastBetaAppliedRot = true;
        } else {
            suspendSilentRotation();
            // Enforce 1s pre-impact manual aim lockout by rejecting manual player mouse drift
            if (isManualAimLocked() && hasLastBetaAppliedRot) {
                client.player.setYRot(lastBetaAppliedYaw);
                client.player.setXRot(lastBetaAppliedPitch);
            }
            applyBetaElasticAim(client, target, frameTicks);
            lastBetaAppliedYaw = client.player.getYRot();
            lastBetaAppliedPitch = client.player.getXRot();
            hasLastBetaAppliedRot = true;
        }
    }

    @SubscribeEvent
    public void onRotationUpdate(RotationUpdateEvent event) {
        if (!isEnabled() || event.getPhase() != EventPhase.PRE) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.level == null) {
            resetAllStates();
            return;
        }
        if (!client.player.isAlive() || client.player.getHealth() <= 0.0F || client.screen != null
                || isPlayerInCobweb(client) || breachSwapBackOnly || smashState == SmashSequenceState.STEP_2_SWAPBACK_RESTORE) {
            releaseCameraAndClearTargetLock();
            return;
        }
        if (client.player.onGround()) {
            if (!isInMidOrPostUnequipSmash(client) || (smashState == SmashSequenceState.STEP_SPEAR_2POP_WAIT_MACE ? groundedAfterDiveTicks > getSpearTwoPopGroundGraceTicks(client) : groundedAfterDiveTicks > 3)) {
                releaseCameraAndClearTargetLock();
            }
            return;
        }
        if (!canEngageModule(client)
                || target == null
                || !isEntityAllowedByTargetSelection(client, target)
                || !ActionManager.hasLineOfSight(client, target)) {
            releaseCameraAndClearTargetLock();
            return;
        }
        // Strictly silent rotation updates only (zero mid-tick slot mutations)
        if ("Silent".equalsIgnoreCase(aimMode.getValue()) && shouldAimAtTarget(client) && canSafelyAimForMace(client)) {
            if (isRightClickUseOrSwapActive(client)) {
                suspendSilentRotation();
            } else {
                Angle exactCenterAngle = computeExactCenterAimAngle(client, target);
                queueSilentServerRotation(exactCenterAngle);
            }
        } else {
            suspendSilentRotation();
        }
    }

    @SubscribeEvent
    public void onPlayerTravel(PlayerTravelEvent event) {
        // All swaps and attacks run strictly in START_CLIENT_TICK to prevent BadPackets/Post flags
    }

    /**
     * Tracks ONLY genuine Elytra / Firework Rocket flight dives (mc.player.isFallFlying() == true),
     * NEVER normal ground jumps while merely wearing an Elytra!
     */
    /**
     * Checks whether the player is intentionally flying TOWARD the target (not flying away or climbing into the sky).
     */
    public boolean isGlidingTowardTarget(Minecraft client, LivingEntity candidate) {
        if (client.player == null || candidate == null) {
            return false;
        }
        Vec3 vel = client.player.getDeltaMovement();
        double dist = getPrecisionDistanceToTarget(client, candidate);

        // Always allow targeting when within close strike/pre-hit range (<= 4.2m) unless pitching steeply into the sky
        if (dist <= swingRange.getValue() + 1.25D) {
            return !(client.player.getXRot() < -25.0F && vel.y > 0.15D);
        }

        // If pitching upward into the sky to rocket away, NEVER lock aim!
        if (client.player.getXRot() < -15.0F && vel.y > 0.06D) {
            return false;
        }

        Vec3 eyePos = client.player.getEyePosition(1.0F);
        Vec3 targetCenter = getExactBoundingBoxCenter(candidate.getBoundingBox());
        Vec3 toTarget = targetCenter.subtract(eyePos);
        double centerDist = toTarget.length();
        if (centerDist < 1.0E-4D) {
            return true;
        }
        Vec3 unitToTarget = toTarget.scale(1.0D / centerDist);

        // Steep vertical dive over a standing/below target: vertical descent IS closing on the target even if
        // small horizontal drift makes horizontal dot negative — never drop lock right above a standing enemy!
        double horizDist = Math.hypot(toTarget.x, toTarget.z);
        double verticalAbove = client.player.getY() - candidate.getY();
        if (horizDist <= 2.6D && verticalAbove >= 0.4D && vel.y < -0.15D) {
            return true;
        }

        if (horizDist > 0.45D) {
            Vec3 unitHorizToTarget = new Vec3(toTarget.x / horizDist, 0.0D, toTarget.z / horizDist);
            Vec3 lookVec = client.player.getViewVector(1.0F);
            Vec3 horizLook = new Vec3(lookVec.x, 0.0D, lookVec.z);
            if (horizLook.lengthSqr() > 1.0E-4D) {
                double horizLookDot = horizLook.normalize().dot(unitHorizToTarget);
                if (horizLookDot < 0.15D) {
                    return false;
                }
            }
            Vec3 horizVel = new Vec3(vel.x, 0.0D, vel.z);
            if (horizVel.lengthSqr() > 0.01D) {
                double horizClosing = horizVel.dot(unitHorizToTarget);
                if (horizClosing < -0.10D) {
                    return false;
                }
            }
        }

        double closingSpeed = vel.dot(unitToTarget);
        return closingSpeed > -0.02D || vel.y < -0.08D;
    }

    private void trackGlideAndDiveWindow(Minecraft client) {
        if (client.player == null) {
            return;
        }
        if (client.player.isInWater() || client.player.isInLava() || isPlayerInCobweb(client)) {
            lastActiveGlideDiveTick = -100;
            postUnequipSmashEndTick = -100;
            return;
        }
        if (client.player.isFallFlying()) {
            Vec3 vel = client.player.getDeltaMovement();
            boolean climbingAway = client.player.getXRot() < -15.0F && vel.y > 0.06D;
            if (!climbingAway && (vel.length() >= 0.35D || getEffectiveFallDistance(client) >= 0.5D)) {
                lastActiveGlideDiveTick = ActionManager.getInstance().getClientTick();
            }
        } else if (!client.player.onGround() && client.player.getDeltaMovement().y < -0.08D
                && getEffectiveFallDistance(client) >= Math.max(MIN_NON_GLIDE_FALL_BLOCKS, minFallDist.getValue())) {
            lastActiveGlideDiveTick = ActionManager.getInstance().getClientTick();
        }
    }

    private boolean isInElytraOrRocketDive(Minecraft client) {
        if (client.player == null) {
            return false;
        }
        // Once the Elytra has been unequipped for a smash, stay active for the full post-unequip smash window!
        if (isInMidOrPostUnequipSmash(client)) {
            return true;
        }
        if (client.player.onGround()) {
            return false;
        }
        if (client.player.isFallFlying()) {
            if (target != null && !isGlidingTowardTarget(client, target)) {
                return false;
            }
            double speed = client.player.getDeltaMovement().length();
            double effectiveFall = getEffectiveFallDistance(client);
            double altOverTarget = target != null ? (client.player.getY() - target.getY()) : 0.0D;
            return speed >= 0.35D || effectiveFall >= minFallDist.getValue() || altOverTarget >= minFallDist.getValue();
        }
        return !isWearingElytra(client) && (ActionManager.getInstance().getClientTick() - lastActiveGlideDiveTick) <= 25;
    }

    private boolean isRightClickUseOrSwapActive(Minecraft client) {
        if (client == null || client.player == null) {
            return false;
        }
        if (isChargingSpearForTwoPop(client)) {
            return ActionManager.getInstance().isNonUnequipSwapInProgress();
        }
        return ActionManager.getInstance().isNonUnequipSwapInProgress()
                || client.player.isUsingItem()
                || (client.options != null && client.options.keyUse.isDown());
    }

    private void preSelectWeaponBeforeStrikeZone(Minecraft client, LivingEntity targetEntity) {
        int maceSlot = resolveMaceSlot(client);
        if (maceSlot == -1) {
            return;
        }
        int currentSlot = client.player.getInventory().getSelectedSlot();
        int desiredSlot = (shouldTriggerStunSlam(client, targetEntity) && cachedAxeSlot != -1)
                ? cachedAxeSlot
                : maceSlot;

        if (currentSlot != desiredSlot) {
            if (savedHotbarSlot == -1) {
                savedHotbarSlot = currentSlot;
            }
            targetMaceSlot = maceSlot;
            selectHotbarSlotLegit(client, desiredSlot);
        }
    }

    private void yieldToPriority1AutoElytraUnequip(Minecraft client) {
        CombatStateManager.releaseMaceSmashLock();
        ElytraTarget autoElytra = ElytraTarget.getInstance();
        if (autoElytra != null && autoElytra.isEnabled()) {
            autoElytra.ensureUnequippedBeforeMaceAttack(target);
            return;
        }

        if (client != null && client.player != null && !ActionManager.getInstance().isSwapInProgress()) {
            int chestSlot = findHotbarChestplateFallback(client);
            if (chestSlot != -1) {
                int currentSlot = client.player.getInventory().getSelectedSlot();
                int nextSlot = prepareDirectMaceHandoffSlot(client, currentSlot, target);
                ActionManager.getInstance().submitFastTwoTickUnequip(
                        client,
                        chestSlot,
                        nextSlot,
                        clickSim.getValue()
                );
            }
        }
    }

    private int findHotbarChestplateFallback(Minecraft client) {
        int bestSlot = -1;
        int bestScore = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack s = client.player.getInventory().getItem(i);
            if (s.isEmpty() || s.is(Items.ELYTRA)) {
                continue;
            }
            if (s.is(ItemTags.CHEST_ARMOR) || ActionManager.CHESTPLATES.contains(s.getItem())) {
                int score = ActionManager.getChestScore(s.getItem());
                if (score > bestScore) {
                    bestScore = score;
                    bestSlot = i;
                }
            }
        }
        return bestSlot;
    }

    /**
     * True 1-Tick Mace Cooldown Swap Execution:
     * Keeps the player on their current weapon/hand slot (preserving 100% charged attack cooldown)
     * until verifyStrict3mAttackRaycast confirms the crosshair is on the target hitbox right now.
     * Only on the exact tick the attack will fire does it switch to the Mace and strike immediately!
     */
    private void initiateSmashSequence(Minecraft client, LivingEntity targetEntity) {
        if (isWearingElytra(client)) {
            yieldToPriority1AutoElytraUnequip(client);
            return;
        }

        int maceSlot = resolveMaceSlot(client);
        int currentSlot = client.player.getInventory().getSelectedSlot();
        boolean holdingAnyMace = isMaceStack(client.player.getMainHandItem());
        boolean holdingDesiredMace = holdingAnyMace && (maceSlot == -1 || currentSlot == maceSlot);

        if (!holdingDesiredMace && (!autoSwitch.getValue() || maceSlot == -1)) {
            if (!holdingAnyMace) {
                return;
            }
        }

        Vec3 activeLookVec = "Silent".equalsIgnoreCase(aimMode.getValue()) && AngleConnection.INSTANCE.getCurrentAngle() != null
                ? AngleConnection.INSTANCE.getCurrentAngle().toVector()
                : client.player.getViewVector(1.0F);

        if (strictRaycast.getValue()) {
            if (!ActionManager.verifyStrict3mAttackRaycast(client, targetEntity, swingRange.getValue(), activeLookVec)) {
                return;
            }
        } else if (getPrecisionDistanceToTarget(client, targetEntity) > swingRange.getValue()
                || !ActionManager.hasLineOfSight(client, targetEntity)) {
            return;
        }
        if (!ActionManager.getInstance().canDispatchInteraction(client, ActionManager.ActionPriority.AUTO_MACE_STRIKE)) {
            return;
        }

        CombatStateManager.acquireMaceSmashLock();
        if (savedHotbarSlot == -1) {
            savedHotbarSlot = currentSlot;
        }
        targetMaceSlot = (maceSlot != -1 && autoSwitch.getValue()) ? maceSlot : (holdingAnyMace ? currentSlot : maceSlot);

        boolean useAxeStunFirst = shouldTriggerStunSlam(client, targetEntity);
        if (useAxeStunFirst && cachedAxeSlot != -1) {
            if (currentSlot != cachedAxeSlot && !ActionManager.getInstance().canMutateHotbarSlotThisTick()) {
                return;
            }
            selectHotbarSlotLegit(client, cachedAxeSlot);
            if (client.gameMode != null) {
                ((CarriedItemSyncInvoker) client.gameMode).attrium$ensureHasSentCarriedItem();
            }
            if (performThrottledAttack(client, targetEntity)) {
                stateCommittedTick = ActionManager.getInstance().getClientTick();
                stateTickTimer.reset();
                smashState = SmashSequenceState.STEP_2_SELECT_MACE_AFTER_STUN;
            } else {
                stateCommittedTick = ActionManager.getInstance().getClientTick();
                stateTickTimer.reset();
                smashState = SmashSequenceState.STEP_1_AXE_STUN_ATTACK;
            }
            return;
        }

        // Spear 2-Pop: fire real 1.21.11 Spear Action.STAB if outside the 2.0m jab deadzone; if <2.0m smash directly with Mace
        if (spearTwoPop.getValue() && isSpearStack(client.player.getMainHandItem()) && targetMaceSlot != -1 && autoSwitch.getValue()) {
            double dist = getPrecisionDistanceToTarget(client, targetEntity);
            if (dist >= 2.0D && tryFireSpearJabOpeningHit(client, targetEntity)) {
                beginSpearTwoPopMaceFollowup(client, targetEntity, true);
                return;
            }
        }

        boolean needMaceSwitch = targetMaceSlot != -1 && currentSlot != targetMaceSlot && autoSwitch.getValue();
        if (needMaceSwitch) {
            if (!ActionManager.getInstance().canMutateHotbarSlotThisTick()) {
                stateCommittedTick = ActionManager.getInstance().getClientTick();
                stateTickTimer.reset();
                smashState = SmashSequenceState.STEP_1_MACE_SMASH_ATTACK;
                return;
            }
            selectHotbarSlotLegit(client, targetMaceSlot);
            // Attribute Swap packet order: flush C09(Mace) immediately before Attack on the exact same tick
            if (client.gameMode != null) {
                ((CarriedItemSyncInvoker) client.gameMode).attrium$ensureHasSentCarriedItem();
            }
        }

        activeMaceSwapDelayMs = sampleHumanizedRangeMs(maceSwapDelayRangeMs);
        if (attributeSwap.getValue() || activeMaceSwapDelayMs <= 0L || holdingDesiredMace || isInElytraOrRocketDive(client)) {
            if (performThrottledAttack(client, targetEntity)) {
                resetSmashCooldown();
                transitionToSwapBackRestore(client);
                return;
            }
        }

        stateCommittedTick = ActionManager.getInstance().getClientTick();
        stateTickTimer.reset();
        smashState = SmashSequenceState.STEP_1_MACE_SMASH_ATTACK;
    }

    /**
     * Runs strictly at START_CLIENT_TICK (before handleKeybinds & LocalPlayer.aiStep) when the player is
     * already inside <= 3.2m strike range of an enemy and the camera ray is slightly outside the hitbox.
     * Steps the camera onto the hitbox within a safe <= 34 deg GCD-quantized turn so the hit never misses!
     */
    private void alignCameraOntoHitboxForStrike(Minecraft client, LivingEntity targetEntity) {
        if (client.player == null || targetEntity == null) {
            return;
        }
        Angle centerAngle = computeExactCenterAimAngle(client, targetEntity);
        float currentYaw = client.player.getYRot();
        float currentPitch = client.player.getXRot();
        float yawDelta = Mth.wrapDegrees(centerAngle.getYaw() - currentYaw);
        float pitchDelta = centerAngle.getPitch() - currentPitch;
        double angularDist = Math.hypot(yawDelta, pitchDelta);
        if (angularDist > 95.0D || angularDist < 0.02D) {
            return;
        }

        boolean steepAbove = client.player.getEyeY() > targetEntity.getBoundingBox().maxY + 0.2D
                && getPrecisionDistanceToTarget(client, targetEntity) <= 3.6D;
        double maxSnapDeg = steepAbove ? 65.0D : 45.0D;
        double scale = angularDist > maxSnapDeg ? (maxSnapDeg / angularDist) : 1.0D;
        float nextYaw = currentYaw + (float) (yawDelta * scale);
        float nextPitch = Mth.clamp(currentPitch + (float) (pitchDelta * scale), -89.5F, 89.5F);

        double gcd = MathUtils.computeGcd();
        if (gcd > 0.0D) {
            float g = (float) gcd;
            nextYaw = currentYaw + Math.round((nextYaw - currentYaw) / g) * g;
            nextPitch = Mth.clamp(currentPitch + Math.round((nextPitch - currentPitch) / g) * g, -89.5F, 89.5F);
        }

        client.player.setYRot(nextYaw);
        client.player.setXRot(nextPitch);
        hitboxLocked = true;
        hitboxLockedTargetId = targetEntity.getId();
    }

    private void applyStrictCenterLock(Minecraft client, LivingEntity targetEntity) {
        Angle currentCamera = MathAngle.cameraAngle();
        if (isCrosshairInsideInner20PercentDeadzone(client, targetEntity, currentCamera)) {
            return;
        }
        Angle centerAngle = computeExactCenterAimAngle(client, targetEntity);
        float currentYaw = client.player.getYRot();
        float currentPitch = client.player.getXRot();
        float yawDelta = Mth.wrapDegrees(centerAngle.getYaw() - currentYaw);
        float pitchDelta = centerAngle.getPitch() - currentPitch;

        float nextYaw = currentYaw + yawDelta;
        float nextPitch = Mth.clamp(currentPitch + pitchDelta, -89.5F, 89.5F);

        double gcd = MathUtils.computeGcd();
        if (gcd > 0.0D) {
            nextYaw = currentYaw + Math.round((nextYaw - currentYaw) / (float) gcd) * (float) gcd;
            nextPitch = Mth.clamp(currentPitch + Math.round((nextPitch - currentPitch) / (float) gcd) * (float) gcd, -89.5F, 89.5F);
        }

        client.player.setYRot(nextYaw);
        client.player.setXRot(nextPitch);
    }

    /**
     * Zero-Overshoot PD Aim with Hard Hitbox Lock:
     * 1. Zero Inertia Overshoot: Never carries momentum past the target center, so the crosshair
     *    NEVER slides through or away from the enemy's hitbox.
     * 2. Hard Hitbox Containment: Once the crosshair ray enters the enemy's bounding box, it is
     *    clamped inside the enemy's safe inner core so your falling/diving velocity can never pull
     *    the crosshair off a standing enemy's hitbox.
     */
    private void applyLegitPdSmoothAim(Minecraft client, LivingEntity targetEntity, double tickFraction) {
        if (hitboxLockedTargetId != targetEntity.getId()) {
            hitboxLocked = false;
            hitboxLockedTargetId = targetEntity.getId();
        }

        Vec3 eyePos = client.player.getEyePosition(1.0F);
        AABB fullBox = targetEntity.getBoundingBox();
        Angle currentCamera = MathAngle.cameraAngle();
        float currentYaw = client.player.getYRot();
        float currentPitch = client.player.getXRot();
        double gcd = MathUtils.computeGcd();
        float gcdStep = gcd > 0.0D ? (float) gcd : 0.05F;

        Angle centerAngle = computeExactCenterAimAngle(client, targetEntity);
        double yawError = Mth.wrapDegrees(centerAngle.getYaw() - currentYaw);
        double pitchError = centerAngle.getPitch() - currentPitch;
        double angularDistance = Math.hypot(yawError, pitchError);

        boolean currentlyInsideBox = doesRayIntersectBox(eyePos, currentCamera, fullBox, aimRange.getValue() + 2.0D);
        if (currentlyInsideBox) {
            hitboxLocked = true;
        }

        // Inside the inner 20% center deadzone: NEVER drift away!
        // Only apply a gentle center-keeping correction when falling/moving close to the enemy so parallax never slides it out.
        if (isCrosshairInsideInner20PercentDeadzone(client, targetEntity, currentCamera)) {
            hasPrevError = false;
            prevYawError = 0.0D;
            prevPitchError = 0.0D;
            if (angularDistance > 0.8D && getPrecisionDistanceToTarget(client, targetEntity) <= 5.0D) {
                double holdScale = Mth.clamp(tickFraction * 0.45D, 0.10D, 0.50D);
                float holdYaw = currentYaw + (float) (yawError * holdScale);
                float holdPitch = Mth.clamp(currentPitch + (float) (pitchError * holdScale), -89.5F, 89.5F);
                if (gcd > 0.0D) {
                    holdYaw = currentYaw + Math.round((holdYaw - currentYaw) / gcdStep) * gcdStep;
                    holdPitch = Mth.clamp(currentPitch + Math.round((holdPitch - currentPitch) / gcdStep) * gcdStep, -89.5F, 89.5F);
                }
                client.player.setYRot(holdYaw);
                client.player.setXRot(holdPitch);
            }
            return;
        }

        if (angularDistance < 0.04D) {
            return;
        }

        // Anti-180 Whip Guard: Only skip if we already flew past the enemy (> 105 deg behind us) and are moving away
        if (angularDistance > 105.0D) {
            Vec3 toTarget = getExactBoundingBoxCenter(fullBox).subtract(eyePos).normalize();
            double closingSpeed = client.player.getDeltaMovement().dot(toTarget);
            if (closingSpeed < -0.05D && getPrecisionDistanceToTarget(client, targetEntity) > 2.8D) {
                resetKinematicAimState();
                return;
            }
        }

        double distToTarget = getPrecisionDistanceToTarget(client, targetEntity);
        boolean isCloseStrikeWindow = distToTarget <= 4.5D;

        double userSpeedRatio = Mth.clamp(aimSpeed.getValue() / 50.0D, 0.35D, 1.50D);
        double maxSpeedPerTick = Mth.lerp(
                Mth.clamp(angularDistance / 40.0D, 0.0D, 1.0D),
                MIN_FAR_ROTATION_DEG_PER_TICK,
                isCloseStrikeWindow ? 64.0D : MAX_FAR_ROTATION_DEG_PER_TICK
        ) * userSpeedRatio;

        double distNorm = Mth.clamp(angularDistance / PD_DECELERATION_CONE_DEGREES, isCloseStrikeWindow ? 0.35D : 0.14D, 1.0D);
        double smoothDecelCurve = distNorm * (2.0D - distNorm);
        // When close (<= 4.5m), keep tracking responsive enough to counter our own falling/diving speed so aim never slides off!
        double hitboxProximityScale = currentlyInsideBox ? (isCloseStrikeWindow ? 0.65D : 0.45D) : 1.0D;

        double smoothFactor = Mth.clamp(aimSmooth.getValue() / 10.0D, 0.0D, 0.85D);
        double kp = Mth.clamp((0.72D * smoothDecelCurve * hitboxProximityScale) * (1.0D - smoothFactor * 0.45D), 0.22D, 0.88D);
        double kd = 0.16D + smoothFactor * 0.14D;

        double dYaw = hasPrevError ? (yawError - prevYawError) : 0.0D;
        double dPitch = hasPrevError ? (pitchError - prevPitchError) : 0.0D;
        prevYawError = yawError;
        prevPitchError = pitchError;
        hasPrevError = true;

        // Only allow derivative term to DAMP movement, never amplify or push opposite to error!
        double pdYaw = kp * yawError;
        if (dYaw * yawError < 0.0D) {
            pdYaw += kd * dYaw * 0.5D;
            if (pdYaw * yawError < 0.0D) {
                pdYaw = kp * yawError * 0.35D;
            }
        }
        double pdPitch = kp * pitchError;
        if (dPitch * pitchError < 0.0D) {
            pdPitch += kd * dPitch * 0.5D;
            if (pdPitch * pitchError < 0.0D) {
                pdPitch = kp * pitchError * 0.35D;
            }
        }

        double rawYawStep = pdYaw * (tickFraction * 2.2D);
        double rawPitchStep = pdPitch * (tickFraction * 2.2D);

        double maxStepThisFrame = maxSpeedPerTick * smoothDecelCurve * hitboxProximityScale * tickFraction;
        double yawWeight = Math.abs(yawError) / angularDistance;
        double pitchWeight = Math.abs(pitchError) / angularDistance;
        double maxYawStep = Math.max(0.35D, maxStepThisFrame * yawWeight);
        double maxPitchStep = Math.max(0.30D, maxStepThisFrame * pitchWeight);

        double clampedYawStep = Mth.clamp(rawYawStep, -maxYawStep, maxYawStep);
        double clampedPitchStep = Mth.clamp(rawPitchStep, -maxPitchStep, maxPitchStep);

        // Strict zero-overshoot clamp: step can NEVER exceed remaining error!
        if (Math.abs(clampedYawStep) > Math.abs(yawError)) {
            clampedYawStep = yawError;
        }
        if (Math.abs(clampedPitchStep) > Math.abs(pitchError)) {
            clampedPitchStep = pitchError;
        }

        float nextYaw = currentYaw + (float) clampedYawStep;
        float nextPitch = Mth.clamp(currentPitch + (float) clampedPitchStep, -89.5F, 89.5F);

        // Hard Hitbox Containment: If the crosshair was already inside the enemy hitbox (hitboxLocked),
        // never allow player fall/dive parallax to let the ray slide outside the shrunk hitbox!
        if (hitboxLocked) {
            AABB safeCoreBox = fullBox.deflate(
                    Math.min(0.10D, fullBox.getXsize() * 0.18D),
                    Math.min(0.12D, fullBox.getYsize() * 0.12D),
                    Math.min(0.10D, fullBox.getZsize() * 0.18D)
            );
            Angle candidateAngle = new Angle(nextYaw, nextPitch);
            if (!doesRayIntersectBox(eyePos, candidateAngle, safeCoreBox, aimRange.getValue() + 2.0D)) {
                nextYaw = currentYaw + (float) (yawError * 0.85D);
                nextPitch = Mth.clamp(currentPitch + (float) (pitchError * 0.85D), -89.5F, 89.5F);
            }
        }

        if (gcd > 0.0D) {
            nextYaw = currentYaw + Math.round((nextYaw - currentYaw) / gcdStep) * gcdStep;
            nextPitch = Mth.clamp(currentPitch + Math.round((nextPitch - currentPitch) / gcdStep) * gcdStep, -89.5F, 89.5F);
        }

        client.player.setYRot(nextYaw);
        client.player.setXRot(nextPitch);
    }

    private void queueSilentServerRotation(Angle targetAngle) {
        ActionManager.getInstance().claimRotationThisTick(ActionManager.PRIO_AUTO_MACE);
        silentRotationActive = true;
        AngleConnection.INSTANCE.rotateTo(
                new Angle.VecRotation(targetAngle, targetAngle.toVector()),
                target,
                2,
                new AngleConfig(silentRotateConstructor, true, true),
                TaskPriority.HIGH_IMPORTANCE_1,
                this
        );
    }

    private void suspendSilentRotation() {
        if (silentRotationActive) {
            AngleConnection.INSTANCE.startReturning();
            silentRotationActive = false;
        }
    }

    private boolean isCrosshairInsideInner20PercentDeadzone(Minecraft client, LivingEntity entity, Angle currentAngle) {
        Vec3 eyePos = client.player.getEyePosition(1.0F);
        AABB fullBox = entity.getBoundingBox();
        Vec3 exactCenter = getExactBoundingBoxCenter(fullBox);

        double innerHalfX = fullBox.getXsize() * INNER_20_PERCENT_HALF_RATIO;
        double innerHalfY = fullBox.getYsize() * INNER_20_PERCENT_HALF_RATIO;
        double innerHalfZ = fullBox.getZsize() * INNER_20_PERCENT_HALF_RATIO;

        AABB inner20PercentBox = new AABB(
                exactCenter.x - innerHalfX, exactCenter.y - innerHalfY, exactCenter.z - innerHalfZ,
                exactCenter.x + innerHalfX, exactCenter.y + innerHalfY, exactCenter.z + innerHalfZ
        );

        return doesRayIntersectBox(eyePos, currentAngle, inner20PercentBox, aimRange.getValue() + 2.0D);
    }

    private Vec3 getExactBoundingBoxCenter(AABB box) {
        return new Vec3(
                (box.minX + box.maxX) * 0.5D,
                box.minY + (box.getYsize() * 0.62D),
                (box.minZ + box.maxZ) * 0.5D
        );
    }

    private double getPlayerDiveAngleDeg(Minecraft client) {
        if (client == null || client.player == null) {
            return 0.0D;
        }
        Vec3 v = client.player.getDeltaMovement();
        return Math.toDegrees(Math.atan2(-v.y, Math.hypot(v.x, v.z)));
    }

    private double getEffectiveBetaApproachAngleDeg(Minecraft client, LivingEntity entity) {
        double playerAngle = getPlayerDiveAngleDeg(client);
        double enemyAngle = 0.0D;
        if (entity != null && entity.isFallFlying()) {
            double eHoriz = Math.hypot(betaEnemyVx, betaEnemyVz);
            if (eHoriz > 1.0E-4D || Math.abs(betaEnemyVy) > 1.0E-4D) {
                enemyAngle = Math.toDegrees(Math.atan2(-betaEnemyVy, eHoriz));
            }
        }
        if (client != null && client.player != null && client.player.isFallFlying()) {
            // If both are gliding steeply, respect the steeper dive angle; otherwise use player's dive angle
            return Math.max(playerAngle, enemyAngle >= 55.0D ? enemyAngle : 0.0D);
        }
        if (entity != null && entity.isFallFlying() && enemyAngle >= 55.0D) {
            return enemyAngle;
        }
        return Math.max(playerAngle, enemyAngle);
    }

    /**
     * Vertical hitbox aim height ratio for Beta mode:
     * - 70 deg or steeper -> Chest (0.56)
     * - 40 deg or shallower -> Head / Upper Chest (0.78)
     * - Smoothly interpolated between 40 deg and 70 deg.
     */
    private double computeBetaAimYRatio(Minecraft client, LivingEntity entity) {
        double angleDeg = getEffectiveBetaApproachAngleDeg(client, entity);
        double t = Mth.clamp((angleDeg - 40.0D) / 30.0D, 0.0D, 1.0D);
        return Mth.lerp(t, 0.78D, 0.56D);
    }

    private Vec3 getBetaDynamicAnchor(Minecraft client, LivingEntity entity) {
        AABB box = entity.getBoundingBox();
        double yRatio = computeBetaAimYRatio(client, entity);
        return new Vec3(
                (box.minX + box.maxX) * 0.5D,
                box.minY + (box.getYsize() * yRatio),
                (box.minZ + box.maxZ) * 0.5D
        );
    }

    private void updateBetaEnemyVelocityOncePerTick(Minecraft client, LivingEntity entity) {
        if (client == null || client.player == null || entity == null || !entity.isAlive()) {
            betaTrackedTargetId = -1;
            betaEnemyVx = 0.0D;
            betaEnemyVy = 0.0D;
            betaEnemyVz = 0.0D;
            betaLastEnemyX = Double.NaN;
            betaLastEnemyY = Double.NaN;
            betaLastEnemyZ = Double.NaN;
            return;
        }
        int curTick = client.player.tickCount;
        if (curTick == betaEnemyVelTick && entity.getId() == betaTrackedTargetId) {
            return;
        }
        betaEnemyVelTick = curTick;

        double x = entity.getX();
        double y = entity.getY();
        double z = entity.getZ();
        if (entity.getId() != betaTrackedTargetId || Double.isNaN(betaLastEnemyX)) {
            betaTrackedTargetId = entity.getId();
            betaLastEnemyX = x;
            betaLastEnemyY = y;
            betaLastEnemyZ = z;
            Vec3 dm = entity.getDeltaMovement();
            betaEnemyVx = dm.x;
            betaEnemyVy = dm.y;
            betaEnemyVz = dm.z;
            return;
        }

        double rawVx = x - betaLastEnemyX;
        double rawVy = y - betaLastEnemyY;
        double rawVz = z - betaLastEnemyZ;
        betaLastEnemyX = x;
        betaLastEnemyY = y;
        betaLastEnemyZ = z;

        double speedSq = rawVx * rawVx + rawVy * rawVy + rawVz * rawVz;
        if (speedSq > 16.0D) {
            betaEnemyVx = 0.0D;
            betaEnemyVy = 0.0D;
            betaEnemyVz = 0.0D;
            return;
        }
        if (speedSq < 1.0E-8D) {
            Vec3 dm = entity.getDeltaMovement();
            if (dm.lengthSqr() > 1.0E-5D) {
                rawVx = dm.x;
                rawVy = dm.y;
                rawVz = dm.z;
            }
        }
        betaEnemyVx = 0.45D * rawVx + 0.55D * betaEnemyVx;
        betaEnemyVy = 0.45D * rawVy + 0.55D * betaEnemyVy;
        betaEnemyVz = 0.45D * rawVz + 0.55D * betaEnemyVz;
    }

    /**
     * Engages manual player aim lock during the final 1.0 second before impact so player mouse
     * movement cannot accidentally pull the crosshair off target right before the smash.
     */
    private void updateBetaOneSecondAimLock(Minecraft client, LivingEntity entity) {
        if (client == null || client.player == null || entity == null) {
            releaseBetaManualAimLock();
            return;
        }
        double lockWindowSec = preHitAimLockSec.getValue();
        if (lockWindowSec <= 0.01D) {
            releaseBetaManualAimLock();
            return;
        }
        if (client.player.isFallFlying() && getPlayerDiveAngleDeg(client) < minDiveAngleDeg.getValue()) {
            releaseBetaManualAimLock();
            return;
        }

        double ex = client.player.getX();
        double ey = client.player.getEyeY();
        double ez = client.player.getZ();
        AABB box = entity.getBoundingBox();
        double rx = Mth.clamp(ex, box.minX, box.maxX) - ex;
        double ry = Mth.clamp(ey, box.minY, box.maxY) - ey;
        double rz = Mth.clamp(ez, box.minZ, box.maxZ) - ez;
        double dist = Math.sqrt(rx * rx + ry * ry + rz * rz);

        Vec3 pVel = client.player.getDeltaMovement();
        double relVx = pVel.x - betaEnemyVx;
        double relVy = pVel.y - betaEnemyVy;
        double relVz = pVel.z - betaEnemyVz;
        double closingBlocksPerTick = dist > 1.0E-4D
                ? (relVx * rx + relVy * ry + relVz * rz) / dist
                : 1.0D;

        double closingBlocksPerSec = closingBlocksPerTick * 20.0D;
        double ttiSeconds = closingBlocksPerSec > 0.5D
                ? Math.max(0.0D, dist - 2.5D) / closingBlocksPerSec
                : Double.POSITIVE_INFINITY;

        if (ttiSeconds <= lockWindowSec || dist <= swingRange.getValue() + 1.5D || isInMidOrPostUnequipSmash(client)) {
            betaManualAimLocked = true;
            betaManualAimLockUntilMs = System.currentTimeMillis() + 150L;
        } else {
            releaseBetaManualAimLock();
        }
    }

    private void releaseBetaManualAimLock() {
        betaManualAimLocked = false;
        betaManualAimLockUntilMs = 0L;
        hasLastBetaAppliedRot = false;
    }

    /**
     * Beta Organic Elastic Hitbox Aim:
     * - Aims at Chest (70 deg+) or Upper Chest/Head (40 deg) with subtle natural movement (never static).
     * - Inside the hitbox interior, pull force is very light; as the crosshair nears the hitbox edge,
     *   a nonlinear spring force (u^2.5) ramps up sharply to pull aim smoothly back inside.
     */
    private void applyBetaElasticAim(Minecraft client, LivingEntity targetEntity, double tickFraction) {
        Vec3 eyePos = client.player.getEyePosition(1.0F);
        AABB box = targetEntity.getBoundingBox();
        Vec3 anchor = getBetaDynamicAnchor(client, targetEntity);

        double ex = eyePos.x, ey = eyePos.y, ez = eyePos.z;
        double distToBox = getPrecisionDistanceToTarget(client, targetEntity);
        boolean steepAboveStanding = ey > box.maxY + 0.25D && distToBox <= 4.8D;

        // When diving steeply from above a standing target, bias anchor toward upper head-chest so 3.0m reach triggers immediately
        double anchorX = anchor.x;
        double anchorY = steepAboveStanding ? Math.max(anchor.y, box.maxY - 0.22D) : anchor.y;
        double anchorZ = anchor.z;

        float currentYaw = client.player.getYRot();
        float currentPitch = client.player.getXRot();
        double gcd = MathUtils.computeGcd();
        float gcdStep = gcd > 0.0D ? (float) gcd : 0.05F;

        double distToAnchor = Math.sqrt(
                (anchorX - ex) * (anchorX - ex)
                + (anchorY - ey) * (anchorY - ey)
                + (anchorZ - ez) * (anchorZ - ez)
        );
        Vec3 lookDir = client.player.getViewVector(1.0F);
        double projX = ex + lookDir.x * distToAnchor;
        double projY = ey + lookDir.y * distToAnchor;
        double projZ = ez + lookDir.z * distToAnchor;

        double halfW = Math.max(0.24D, (box.maxX - box.minX) * 0.5D);
        double horizErr = Math.hypot(projX - anchorX, projZ - anchorZ);
        double normH = horizErr / halfW;

        double normV;
        if (projY >= anchorY) {
            double upperSpan = Math.max(0.20D, box.maxY - anchorY);
            normV = (projY - anchorY) / upperSpan;
        } else {
            double lowerSpan = Math.max(0.25D, anchorY - box.minY);
            normV = (anchorY - projY) / lowerSpan;
        }
        double edgeRatio = Math.max(normH, normV);

        // Smoothly fade organic wander to 0 inside 4.2m so aim never drifts off a standing 0.6m hitbox before impact
        double distWanderFade = Mth.clamp((distToBox - 3.6D) / 2.4D, 0.0D, 1.0D);
        double wanderScale = Mth.clamp(1.0D - Math.max(0.0D, edgeRatio - 0.55D) * 1.8D, 0.0D, 1.0D) * distWanderFade;
        double aimX = anchorX;
        double aimY = anchorY;
        double aimZ = anchorZ;
        if (wanderScale > 0.01D) {
            double tSec = System.nanoTime() * 1.0E-9D;
            aimX = Mth.clamp(anchorX + Math.sin(tSec * 2.4D) * (halfW * 0.26D) * wanderScale, box.minX + 0.08D, box.maxX - 0.08D);
            aimY = Mth.clamp(anchorY + Math.cos(tSec * 1.85D + 0.9D) * (box.getYsize() * 0.09D) * wanderScale, box.minY + 0.12D, box.maxY - 0.08D);
            aimZ = Mth.clamp(anchorZ + Math.cos(tSec * 2.9D + 0.4D) * (halfW * 0.26D) * wanderScale, box.minZ + 0.08D, box.maxZ - 0.08D);
        }

        // Pure AABB reach check (zero level.clip per render frame!)
        double maxReach = Math.min(3.0D, swingRange.getValue());
        if (distToBox <= maxReach) {
            double dxA = aimX - ex, dyA = aimY - ey, dzA = aimZ - ez;
            double lenA = Math.sqrt(dxA * dxA + dyA * dyA + dzA * dzA);
            if (lenA > maxReach) {
                // Clamp directly to closest interior point inside the 3.0m sphere (crucial when diving over a standing head)
                aimX = Mth.clamp(ex, box.minX + 0.08D, box.maxX - 0.08D);
                aimY = Mth.clamp(ey, box.minY + 0.12D, box.maxY - 0.08D);
                aimZ = Mth.clamp(ez, box.minZ + 0.08D, box.maxZ - 0.08D);
            }
        }

        Angle desiredAngle = MathAngle.fromTo(eyePos, new Vec3(aimX, aimY, aimZ)).adjustSensitivity();
        double yawError = Mth.wrapDegrees(desiredAngle.getYaw() - currentYaw);
        double pitchError = desiredAngle.getPitch() - currentPitch;
        double angularDist = Math.hypot(yawError, pitchError);
        if (angularDist < 0.04D) {
            return;
        }

        // Elastic restoring force: light interior far out, strong parallax-proof lock inside final 4.6m strike zone
        double pullGain;
        if (edgeRatio < 0.35D) {
            pullGain = 0.09D;
        } else if (edgeRatio < 1.0D) {
            double u = (edgeRatio - 0.35D) / 0.65D;
            pullGain = 0.09D + 0.86D * (u * u * Math.sqrt(u));
        } else {
            pullGain = 0.96D;
        }

        if (distToBox <= 4.6D) {
            double closeFactor = Mth.clamp((4.6D - distToBox) / 1.8D, 0.0D, 1.0D);
            double minClosePull = Mth.lerp(closeFactor, 0.32D, targetEntity.onGround() ? 0.86D : 0.68D);
            pullGain = Math.max(pullGain, minClosePull);
        }

        double userSpeedRatio = Mth.clamp(aimSpeed.getValue() / 50.0D, 0.35D, 1.60D);
        double smoothDamp = 1.0D - Mth.clamp(aimSmooth.getValue() / 10.0D, 0.0D, 0.70D) * 0.45D;
        double baseMaxDeg = distToBox <= 4.2D ? 72.0D : Mth.lerp(Mth.clamp(edgeRatio, 0.0D, 1.0D), 16.0D, 66.0D);
        double maxDegPerTick = baseMaxDeg * userSpeedRatio;

        double stepFactor = Mth.clamp(pullGain * smoothDamp * tickFraction * 2.2D, 0.05D, 1.0D);
        double stepYaw = yawError * stepFactor;
        double stepPitch = pitchError * stepFactor;

        double maxStepThisFrame = maxDegPerTick * tickFraction;
        double stepMag = Math.hypot(stepYaw, stepPitch);
        if (stepMag > maxStepThisFrame && stepMag > 1.0E-5D) {
            double scale = maxStepThisFrame / stepMag;
            stepYaw *= scale;
            stepPitch *= scale;
        }

        if (Math.abs(stepYaw) > Math.abs(yawError)) stepYaw = yawError;
        if (Math.abs(stepPitch) > Math.abs(pitchError)) stepPitch = pitchError;

        float nextYaw = currentYaw + (float) stepYaw;
        float nextPitch = Mth.clamp(currentPitch + (float) stepPitch, -89.5F, 89.5F);

        if (gcd > 0.0D) {
            nextYaw = currentYaw + Math.round((nextYaw - currentYaw) / gcdStep) * gcdStep;
            nextPitch = Mth.clamp(currentPitch + Math.round((nextPitch - currentPitch) / gcdStep) * gcdStep, -89.5F, 89.5F);
        }

        client.player.setYRot(nextYaw);
        client.player.setXRot(nextPitch);
    }

    private Angle computeExactCenterAimAngle(Minecraft client, LivingEntity entity) {
        Vec3 actualEye = client.player.getEyePosition(1.0F);
        AABB box = entity.getBoundingBox();
        Vec3 exactCenter = getBetaDynamicAnchor(client, entity);

        double maxReach = Math.min(3.0D, swingRange.getValue());
        double dist = getPrecisionDistanceToTarget(client, entity);
        if (actualEye.y > box.maxY + 0.25D && dist <= maxReach + 1.4D) {
            exactCenter = new Vec3(exactCenter.x, Math.max(exactCenter.y, box.maxY - 0.18D), exactCenter.z);
        }

        if (dist <= maxReach) {
            // Pure AABB clip check (zero world block raycast overhead; LOS is already tick-cached)
            double dx = exactCenter.x - actualEye.x;
            double dy = exactCenter.y - actualEye.y;
            double dz = exactCenter.z - actualEye.z;
            if ((dx * dx + dy * dy + dz * dz) <= (maxReach * maxReach)) {
                return MathAngle.fromTo(actualEye, exactCenter).adjustSensitivity();
            }
            AABB safeCore = box.deflate(
                    Math.min(0.10D, box.getXsize() * 0.16D),
                    Math.min(0.10D, box.getYsize() * 0.08D),
                    Math.min(0.10D, box.getZsize() * 0.16D)
            );
            Vec3 closestInCore = new Vec3(
                    Mth.clamp(actualEye.x, safeCore.minX, safeCore.maxX),
                    Mth.clamp(actualEye.y, safeCore.minY, safeCore.maxY),
                    Mth.clamp(actualEye.z, safeCore.minZ, safeCore.maxZ)
            );
            return MathAngle.fromTo(actualEye, closestInCore).adjustSensitivity();
        }

        return MathAngle.fromTo(actualEye, exactCenter).adjustSensitivity();
    }

    private void processSmashSequenceStateMachine(Minecraft client) {
        if (client.player == null) {
            CombatStateManager.releaseMaceSmashLock();
            smashState = SmashSequenceState.IDLE;
            return;
        }

        if (smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_UNEQUIP) {
            int curTick = ActionManager.getInstance().getClientTick();
            if (target == null || !target.isAlive() || isWhitelistedFriend(client, target)) {
                spearElytraComboActive = false;
                transitionToSwapBackRestore(client);
                return;
            }
            if (curTick <= spearSuppressKeyUseUntilTick && client.options != null) {
                client.options.keyUse.setDown(false);
            }
            // Wait strictly until Tick T+1 (next tick after Spear hit)
            if (curTick <= stateCommittedTick) {
                return;
            }
            int maceSlot = resolveMaceSlot(client);
            if (maceSlot < 0 || maceSlot > 8) {
                spearElytraComboActive = false;
                transitionToSwapBackRestore(client);
                return;
            }
            targetMaceSlot = maceSlot;

            if (isWearingElytra(client)) {
                if (!ActionManager.getInstance().isSwapInProgress()) {
                    int chestSlot = findHotbarChestplateFallback(client);
                    boolean started = false;
                    if (chestSlot != -1) {
                        // Tick T+1: Equip Chestplate (unequip Elytra) & schedule Tick T+2 swap straight to Density Mace
                        started = ActionManager.getInstance().submitFastTwoTickUnequip(
                                client,
                                chestSlot,
                                maceSlot,
                                clickSim.getValue()
                        );
                    } else {
                        ElytraTarget autoElytra = ElytraTarget.getInstance();
                        if (autoElytra != null && autoElytra.isEnabled()) {
                            autoElytra.ensureUnequippedBeforeMaceAttack(target);
                            started = true;
                        }
                    }
                    if (started) {
                        stateCommittedTick = curTick; // Tick T+1 committed -> hit on Tick T+2
                        stateTickTimer.reset();
                        smashState = SmashSequenceState.STEP_SPEAR_ELYTRA_MACE_STRIKE;
                        return;
                    }
                }
                if (stateTickTimer.finished(450.0D)) {
                    spearElytraComboActive = false;
                    transitionToSwapBackRestore(client);
                }
                return;
            }
            // Already unequipped -> strike on next tick
            stateCommittedTick = curTick;
            stateTickTimer.reset();
            smashState = SmashSequenceState.STEP_SPEAR_ELYTRA_MACE_STRIKE;
            return;
        }

        if (smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_MACE_STRIKE) {
            int curTick = ActionManager.getInstance().getClientTick();
            if (target == null || !target.isAlive() || isWhitelistedFriend(client, target)) {
                spearElytraComboActive = false;
                transitionToSwapBackRestore(client);
                return;
            }
            if (curTick <= spearSuppressKeyUseUntilTick && client.options != null) {
                client.options.keyUse.setDown(false);
            }
            if (client.player.isUsingItem() && client.gameMode != null) {
                client.gameMode.releaseUsingItem(client.player);
            }
            // Wait strictly until Tick T+2 (next tick after Elytra unequip) and until armor swap finishes
            if (curTick <= stateCommittedTick || ActionManager.getInstance().isSwapInProgress()) {
                return;
            }
            if (isWearingElytra(client)) {
                if (stateTickTimer.finished(450.0D)) {
                    spearElytraComboActive = false;
                    transitionToSwapBackRestore(client);
                }
                return;
            }

            int maceSlot = resolveMaceSlot(client);
            if (maceSlot < 0 || maceSlot > 8) {
                maceSlot = targetMaceSlot;
            }
            if (maceSlot < 0 || maceSlot > 8) {
                spearElytraComboActive = false;
                transitionToSwapBackRestore(client);
                return;
            }

            // Tick T+2: Swap to Density Mace and hit on the exact SAME tick
            if (client.player.getInventory().getSelectedSlot() != maceSlot) {
                selectHotbarSlotLegit(client, maceSlot);
            }
            if (client.gameMode != null) {
                ((CarriedItemSyncInvoker) client.gameMode).attrium$ensureHasSentCarriedItem();
            }

            releaseAutoSpearUse(client);
            double distNow = getPrecisionDistanceToTarget(client, target);
            if ("Silent".equalsIgnoreCase(aimMode.getValue())) {
                queueSilentServerRotation(computeExactCenterAimAngle(client, target));
                if (performThrottledAttack(client, target)) {
                    resetSmashCooldown();
                    transitionToSwapBackRestore(client);
                    return;
                }
            } else {
                alignCameraOntoHitboxForStrike(client, target);
                if (distNow <= swingRange.getValue()
                        && ActionManager.verifyStrict3mAttackRaycast(client, target, swingRange.getValue(), client.player.getViewVector(1.0F))
                        && performThrottledAttack(client, target)) {
                    resetSmashCooldown();
                    transitionToSwapBackRestore(client);
                    return;
                }
                if (armLegitStartAttackSwap(client, target, maceSlot)) {
                    return;
                }
            }

            if (stateTickTimer.finished(500.0D)) {
                spearElytraComboActive = false;
                transitionToSwapBackRestore(client);
            }
            return;
        }

        if (isWearingElytra(client)) {
            smashState = SmashSequenceState.IDLE;
            yieldToPriority1AutoElytraUnequip(client);
            return;
        }

        switch (smashState) {
            case STEP_1_AXE_STUN_ATTACK -> {
                if (target == null || !target.isAlive() || isWhitelistedFriend(client, target)) {
                    transitionToSwapBackRestore(client);
                    return;
                }
                double dist = getPrecisionDistanceToTarget(client, target);
                if (dist <= swingRange.getValue() && performThrottledAttack(client, target)) {
                    stateCommittedTick = ActionManager.getInstance().getClientTick();
                    stateTickTimer.reset();
                    smashState = SmashSequenceState.STEP_2_SELECT_MACE_AFTER_STUN;
                } else if (client.player.onGround() || stateTickTimer.finished(200.0D)) {
                    transitionToSwapBackRestore(client);
                }
            }

            case STEP_2_SELECT_MACE_AFTER_STUN -> {
                if (target == null || !target.isAlive() || isWhitelistedFriend(client, target)) {
                    transitionToSwapBackRestore(client);
                    return;
                }
                int maceSlot = targetMaceSlot != -1 ? targetMaceSlot : cachedMaceSlot;
                if (maceSlot != -1) {
                    selectHotbarSlotLegit(client, maceSlot);
                }
                double dist = getPrecisionDistanceToTarget(client, target);
                if (dist <= swingRange.getValue() && performThrottledAttack(client, target)) {
                    resetSmashCooldown();
                    transitionToSwapBackRestore(client);
                } else {
                    stateCommittedTick = ActionManager.getInstance().getClientTick();
                    stateTickTimer.reset();
                    smashState = SmashSequenceState.STEP_1_MACE_SMASH_ATTACK;
                }
            }

            case STEP_SPEAR_2POP_WAIT_MACE -> {
                if (target == null || !target.isAlive() || isWhitelistedFriend(client, target)) {
                    transitionToSwapBackRestore(client);
                    return;
                }
                int curTick = ActionManager.getInstance().getClientTick();
                if (curTick <= spearSuppressKeyUseUntilTick && client.options != null) {
                    client.options.keyUse.setDown(false);
                }
                if (client.player.isUsingItem() && client.gameMode != null) {
                    client.gameMode.releaseUsingItem(client.player);
                }

                // Keep tracking smoothly while waiting for 2-Pop Delay (ms) or 2-Pop Max Reach
                if ("Silent".equalsIgnoreCase(aimMode.getValue())) {
                    queueSilentServerRotation(computeExactCenterAimAngle(client, target));
                } else {
                    alignCameraOntoHitboxForStrike(client, target);
                }

                long nowMs = System.currentTimeMillis();
                double maxTwoPopReach = spearTwoPopMaxReach.getValue();
                double curDist = getPrecisionDistanceToTarget(client, target);
                boolean delayElapsed = nowMs >= spearTwoPopReadyAtMs;
                boolean withinReachCap = maxTwoPopReach >= 4.49D || curDist <= maxTwoPopReach;

                int maceSlot = resolveMaceSlot(client);
                if (maceSlot == -1) {
                    maceSlot = targetMaceSlot;
                }

                if (delayElapsed && withinReachCap && maceSlot >= 0 && maceSlot <= 8) {
                    if ("Silent".equalsIgnoreCase(aimMode.getValue())) {
                        if (trySilentSpearAttributeSwapAttack(client, target, maceSlot)) {
                            resetSmashCooldown();
                            transitionToSwapBackRestore(client);
                            return;
                        }
                    } else {
                        armLegitStartAttackSwap(client, target, maceSlot);
                    }
                }

                double maxWaitMs = Math.max(550.0D, (double) spearTwoPopSampledDelayMs + 400.0D);
                int maxWaitTicks = getSpearTwoPopGroundGraceTicks(client) + 3 + (int) Math.ceil(spearTwoPopSampledDelayMs / 50.0D);
                if (curTick > spearTwoPopReadyTick + maxWaitTicks || stateTickTimer.finished(maxWaitMs)) {
                    transitionToSwapBackRestore(client);
                }
            }

            case STEP_1_MACE_SMASH_ATTACK -> {
                if (target == null || !target.isAlive() || isWhitelistedFriend(client, target)) {
                    transitionToSwapBackRestore(client);
                    return;
                }
                int maceSlot = targetMaceSlot != -1 ? targetMaceSlot : resolveMaceSlot(client);
                if (maceSlot != -1 && client.player.getInventory().getSelectedSlot() != maceSlot) {
                    if (!ActionManager.getInstance().canMutateHotbarSlotThisTick()) {
                        return;
                    }
                    selectHotbarSlotLegit(client, maceSlot);
                    if (client.gameMode != null) {
                        ((CarriedItemSyncInvoker) client.gameMode).attrium$ensureHasSentCarriedItem();
                    }
                }
                double requiredDelayMs = (attributeSwap.getValue() || isInElytraOrRocketDive(client)) ? 0.0D : (double) activeMaceSwapDelayMs;
                if (requiredDelayMs > 0.0D && !stateTickTimer.finished(requiredDelayMs)) {
                    return;
                }
                double dist = getPrecisionDistanceToTarget(client, target);
                if (dist <= swingRange.getValue() && performThrottledAttack(client, target)) {
                    resetSmashCooldown();
                    transitionToSwapBackRestore(client);
                } else if (client.player.onGround() || stateTickTimer.finished(250.0D)) {
                    transitionToSwapBackRestore(client);
                }
            }

            case STEP_2_SWAPBACK_RESTORE -> handleScheduledSwapBackTick(client);

            default -> {
                smashState = SmashSequenceState.IDLE;
                CombatStateManager.releaseMaceSmashLock();
            }
        }
    }

    private void selectHotbarSlotLegit(Minecraft client, int slot) {
        if (client.player == null || slot < 0 || slot > 8) {
            return;
        }
        if (client.player.getInventory().getSelectedSlot() != slot) {
            client.player.getInventory().setSelectedSlot(slot);
            ActionManager.getInstance().markHotbarSlotMutated();
        }
    }

    private void transitionToSwapBackRestore(Minecraft client) {
        releaseAutoSpearUse(client);
        postUnequipSmashEndTick = -100;
        lastActiveGlideDiveTick = -100;
        spearElytraComboActive = false;
        suspendSilentRotation();
        resetKinematicAimState();
        ElytraTarget autoElytra = ElytraTarget.getInstance();
        if (autoElytra != null && autoElytra.isEnabled()) {
            autoElytra.enterState3RecoveryLock();
        }
        if (!swapBack.getValue()) {
            savedHotbarSlot = -1;
            targetMaceSlot = -1;
            smashState = SmashSequenceState.IDLE;
            CombatStateManager.releaseMaceSmashLock();
            return;
        }
        stateCommittedTick = ActionManager.getInstance().getClientTick();
        swapBackReadyAtMs = System.currentTimeMillis() + computeRandomizedSwapBackDelayMs();
        breachSwapBackOnly = false;
        stateTickTimer.reset();
        smashState = SmashSequenceState.STEP_2_SWAPBACK_RESTORE;
    }

    private void executeSafeLegitSwapBack(Minecraft client) {
        if (client == null || client.player == null || client.player.isUsingItem()) {
            savedHotbarSlot = -1;
            return;
        }

        int returnSlot = savedHotbarSlot >= 0 && savedHotbarSlot <= 8
                ? savedHotbarSlot
                : -1;

        if (returnSlot >= 0 && returnSlot <= 8) {
            selectHotbarSlotLegit(client, returnSlot);
        }
        savedHotbarSlot = -1;
        targetMaceSlot = -1;
    }

    private boolean performThrottledAttack(Minecraft client, LivingEntity targetEntity) {
        if (client.player == null || client.gameMode == null || targetEntity == null || client.screen != null) {
            return false;
        }
        if (isWhitelistedFriend(client, targetEntity)) {
            return false;
        }
        if (client.player.isUsingItem() || client.player.isFallFlying() || isWearingElytra(client)) {
            return false;
        }

        Vec3 activeLookVec = "Silent".equalsIgnoreCase(aimMode.getValue()) && AngleConnection.INSTANCE.getCurrentAngle() != null
                ? AngleConnection.INSTANCE.getCurrentAngle().toVector()
                : client.player.getViewVector(1.0F);

        if (strictRaycast.getValue()) {
            if (!ActionManager.verifyStrict3mAttackRaycast(client, targetEntity, swingRange.getValue(), activeLookVec)) {
                return false;
            }
        } else if (getPrecisionDistanceToTarget(client, targetEntity) > swingRange.getValue()
                || !ActionManager.hasLineOfSight(client, targetEntity)) {
            return false;
        }
        if (!ActionManager.getInstance().canDispatchInteraction(client, ActionManager.ActionPriority.AUTO_MACE_STRIKE)) {
            return false;
        }

        if (!isPlayerInCobweb(client)) {
            client.gameMode.attack(client.player, targetEntity);
        client.player.swing(InteractionHand.MAIN_HAND);
        }
        ActionManager.getInstance().recordInteractionDispatched(client);
        return true;
    }

    /**
     * Prevents aiming or attacking when grounded or ascending on a normal jump,
     * while allowing genuine Elytra / Rocket Mace dives.
     */
    // [ATTRIUM-MASTER-MACE-COBWEB-FIXED]
    private final net.minecraft.core.BlockPos.MutableBlockPos cobwebProbePos = new net.minecraft.core.BlockPos.MutableBlockPos();
    private int lastCobwebCheckTick = -1;
    private boolean cachedInCobweb = false;

    private boolean isPlayerInCobweb(Minecraft client) {
        if (client == null || client.player == null || client.level == null) {
            return false;
        }
        int tick = client.player.tickCount;
        if (tick == lastCobwebCheckTick) {
            return cachedInCobweb;
        }
        lastCobwebCheckTick = tick;
        AABB box = client.player.getBoundingBox();
        int minX = Mth.floor(box.minX - 0.05D);
        int maxX = Mth.floor(box.maxX + 0.05D);
        int minY = Mth.floor(box.minY - 0.05D);
        int maxY = Mth.floor(box.maxY + 0.05D);
        int minZ = Mth.floor(box.minZ - 0.05D);
        int maxZ = Mth.floor(box.maxZ + 0.05D);
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    cobwebProbePos.set(x, y, z);
                    if (client.level.getBlockState(cobwebProbePos).is(net.minecraft.world.level.block.Blocks.COBWEB)) {
                        cachedInCobweb = true;
                        return true;
                    }
                }
            }
        }
        cachedInCobweb = false;
        return false;
    }

    private boolean isGroundedOrAscendingLockout(Minecraft client) {
        if (client.player == null) {
            return true;
        }
        if (client.player.isInWater()
                || client.player.isInLava()
                || client.player.getAbilities().flying
                || isPlayerInCobweb(client)) {
            return true;
        }
        if (breachSwapBackOnly || smashState == SmashSequenceState.STEP_2_SWAPBACK_RESTORE) {
            return true;
        }
        // Keep aim & attack alive across touchdown for high-ping Spear -> Mace & Spear Elytra Mace drops
        if ((smashState == SmashSequenceState.STEP_SPEAR_2POP_WAIT_MACE
                || smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_UNEQUIP
                || smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_CHARGE
                || smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_MACE_STRIKE)
                && groundedAfterDiveTicks <= getSpearTwoPopGroundGraceTicks(client)) {
            return false;
        }
        // Never aim while ascending (e.g. Wind Burst upward launch or Rocket climb)
        if (client.player.getDeltaMovement().y >= -0.04D) {
            return true;
        }
        if (isInMidOrPostUnequipSmash(client) && (!client.player.onGround() || groundedAfterDiveTicks <= 3)) {
            return false;
        }
        if (client.player.onGround()) {
            return true;
        }
        if (isInElytraOrRocketDive(client)) {
            return false;
        }
        return client.player.getDeltaMovement().y >= -0.05D;
    }

    private void releaseCameraAndClearTargetLock() {
        suspendSilentRotation();
        resetKinematicAimState();
        target = null;
        targetLockedAtMs = 0L;
    }

    /**
     * Never engages on a normal 1.252-block jump!
     * Requires either an active Elytra/Rocket dive OR >= 1.60m fall distance.
     */
    private boolean canEngageModule(Minecraft client) {
        if (client.player == null || client.level == null || isGroundedOrAscendingLockout(client)) {
            return false;
        }
        if (onlyOnNonGlide.getValue() && client.player.isFallFlying()) {
            return false;
        }
        if (weaponOnly.getValue() && !isHoldingWeapon(client.player.getMainHandItem())) {
            return false;
        }
        if (smashState != SmashSequenceState.IDLE) {
            return true;
        }

        boolean holdingMace = isMaceStack(client.player.getMainHandItem());
        if (!holdingMace && cachedMaceSlot == -1) {
            updateDynamicMaceCacheAt4Hz(client, true);
            holdingMace = isMaceStack(client.player.getMainHandItem());
            if (!holdingMace && cachedMaceSlot == -1) {
                return false;
            }
        }

        if (isInElytraOrRocketDive(client)) {
            return true;
        }

        double minRequiredFall = Math.max(MIN_NON_GLIDE_FALL_BLOCKS, Math.max(minFallDist.getValue(), aimInAir.getValue()));
        return getEffectiveFallDistance(client) >= minRequiredFall;
    }

    private boolean isManualInputBlockingSwap(Minecraft client) {
        if (client.player == null || client.options == null) {
            return false;
        }
        if (isChargingSpearForTwoPop(client)) {
            return false;
        }
        if (client.player.isUsingItem() && client.options.keyUse.isDown()) {
            return true;
        }
        if (client.options.keyUse.isDown()) {
            Item mainItem = client.player.getMainHandItem().getItem();
            Item offItem = client.player.getOffhandItem().getItem();
            return mainItem == Items.GOLDEN_APPLE
                    || mainItem == Items.ENCHANTED_GOLDEN_APPLE
                    || mainItem == Items.WIND_CHARGE
                    || offItem == Items.GOLDEN_APPLE
                    || offItem == Items.ENCHANTED_GOLDEN_APPLE;
        }
        return false;
    }

    private boolean isWhitelistedFriend(Minecraft client, Entity entity) {
        return ignoreFriends.getValue() && ActionManager.isWhitelistedFriend(client, entity);
    }

    /**
     * Returns a bitmask of currently selected Target categories in AutoMace (Players=1, Mobs=2, Animals=4)
     * so ActionManager and AutoElytra stay 100% synchronized in real time when the user changes Targets.
     */
    public static int getTargetSelectionMask() {
        MaceTarget mod = getInstance();
        if (mod == null || mod.targets == null) {
            return 1; // Default: Players
        }
        int mask = 0;
        if (mod.targets.isSelected("Players")) mask |= 1;
        if (mod.targets.isSelected("Mobs")) mask |= 2;
        if (mod.targets.isSelected("Animals")) mask |= 4;
        if (mod.ignoreFriends != null && mod.ignoreFriends.getValue()) mask |= 8;
        return mask;
    }

    /**
     * Global synchronized target filter used by AutoMace, ActionManager, and AutoElytra.
     * Selecting Mobs or Animals in AutoMace automatically makes both AutoMace and AutoElytra work on them.
     */
    public static boolean isEntityAllowedByAutoMaceTargets(Minecraft client, LivingEntity living) {
        MaceTarget mod = getInstance();
        if (mod != null) {
            return mod.isEntityAllowedByTargetSelection(client, living);
        }
        if (client == null || client.player == null || living == null || living == client.player || !living.isAlive() || living.getHealth() <= 0.0F) {
            return false;
        }
        if (living instanceof ArmorStand) {
            return false;
        }
        if (living instanceof Player player) {
            return !AntiBot.shouldIgnore(player) && !ActionManager.isWhitelistedFriend(client, player);
        }
        return false;
    }

    /**
     * Evaluates whether a LivingEntity matches the user-selected Targets in AutoMace ("Players", "Mobs", "Animals").
     * Note: In Minecraft 1.21.11, Animal extends Mob, so Animal is checked BEFORE Mob.
     */
    public boolean isEntityAllowedByTargetSelection(Minecraft client, LivingEntity living) {
        if (client == null || client.player == null || living == null || living == client.player || !living.isAlive() || living.getHealth() <= 0.0F) {
            return false;
        }
        if (living instanceof ArmorStand) {
            return false;
        }
        boolean singleplayer = client.isLocalServer();
        if (living instanceof Player player) {
            if (!targets.isSelected("Players")) {
                return false;
            }
            if (!singleplayer && AntiBot.shouldIgnore(player)) {
                return false;
            }
            return !isWhitelistedFriend(client, player);
        }
        if (living instanceof Avatar) {
            return targets.isSelected("Players");
        }
        if (living instanceof Animal) {
            return targets.isSelected("Animals");
        }
        if (living instanceof Mob) {
            return targets.isSelected("Mobs");
        }
        return false;
    }

    @SubscribeEvent
    public void onWorldRender(WorldRenderEvent event) {
        if (!isEnabled() || !targetEsp.getValue() || target == null || !target.isAlive()) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.level == null || isGroundedOrAscendingLockout(client)) {
            return;
        }
        if (client.player.distanceToSqr(target) <= 4096.0D) {
            Render3D.drawBox(target.getBoundingBox(), TARGET_WIREFRAME_COLOR, 1.0F, true, false, false);
        }
    }

    private void resetKinematicAimState() {
        hasPrevError = false;
        prevYawError = 0.0D;
        prevPitchError = 0.0D;
        hitboxLocked = false;
        hitboxLockedTargetId = -1;
        lastSmoothFrameNs = 0L;
        releaseBetaManualAimLock();
    }

    private void updateAirbornePeak(Minecraft client) {
        if (client.player == null) {
            airbornePeakY = Double.NaN;
            return;
        }
        if (client.player.onGround() || client.player.isInWater() || client.player.isInLava() || isPlayerInCobweb(client)) {
            airbornePeakY = client.player.getY();
        } else {
            double y = client.player.getY();
            if (Double.isNaN(airbornePeakY) || y > airbornePeakY) {
                airbornePeakY = y;
            }
            double fallNow = getEffectiveFallDistance(client);
            if (client.player.getDeltaMovement().y < -0.06D || client.player.isFallFlying() || fallNow >= 1.25D) {
                lastAirborneDropTick = ActionManager.getInstance().getClientTick();
                lastAirbornePeakFallDist = Math.max(fallNow, client.player.isFallFlying() ? 2.5D : 0.0D);
            }
        }
    }

    private double getEffectiveFallDistance(Minecraft client) {
        if (client.player == null) {
            return 0.0D;
        }
        double vanillaFall = client.player.fallDistance;
        double trackedFall = Double.isNaN(airbornePeakY) ? 0.0D : Math.max(0.0D, airbornePeakY - client.player.getY());
        return Math.max(vanillaFall, trackedFall);
    }

    private boolean shouldAimAtTarget(Minecraft client) {
        if (target == null || client.player == null || isGroundedOrAscendingLockout(client) || isWhitelistedFriend(client, target)) {
            return false;
        }
        if (!ActionManager.hasLineOfSight(client, target)) {
            return false;
        }
        if (getPrecisionDistanceToTarget(client, target) > aimRange.getValue()) {
            return false;
        }
        if (breachSwapBackOnly || smashState == SmashSequenceState.STEP_2_SWAPBACK_RESTORE) {
            return false;
        }
        if (smashState == SmashSequenceState.STEP_SPEAR_2POP_WAIT_MACE
                || smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_UNEQUIP
                || smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_CHARGE
                || smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_MACE_STRIKE) {
            return true;
        }
        if (client.player.isFallFlying()) {
            if (getPlayerDiveAngleDeg(client) < 40.0D) {
                return false;
            }
            return isGlidingTowardTarget(client, target);
        }
        if (isInMidOrPostUnequipSmash(client) || isInElytraOrRocketDive(client)) {
            return true;
        }
        double requiredFall = Math.max(MIN_NON_GLIDE_FALL_BLOCKS, Math.max(minFallDist.getValue(), aimInAir.getValue()));
        return getEffectiveFallDistance(client) >= requiredFall;
    }

    private boolean isFallingForSmash(Minecraft client) {
        if (client.player == null || isGroundedOrAscendingLockout(client)) {
            return false;
        }
        if (onlyOnNonGlide.getValue() && client.player.isFallFlying()) {
            return false;
        }
        if (isInElytraOrRocketDive(client)) {
            return true;
        }
        return getEffectiveFallDistance(client) >= Math.max(MIN_NON_GLIDE_FALL_BLOCKS, minFallDist.getValue());
    }

    private boolean doesRayIntersectBox(Vec3 origin, Angle angle, AABB box, double maxDist) {
        if (box.contains(origin)) {
            return true;
        }
        Vec3 dir = angle.toVector();
        Vec3 end = origin.add(dir.scale(maxDist));
        Optional<Vec3> hit = box.clip(origin, end);
        return hit.isPresent();
    }

    private boolean shouldTriggerStunSlam(Minecraft client, LivingEntity targetEntity) {
        if (!stunSlam.getValue()) {
            return false;
        }
        boolean blocking = isTargetBlockingWithShield(targetEntity);
        if (properStunslam.getValue()) {
            return blocking && isTargetFacingPlayer(client, targetEntity);
        }
        return blocking;
    }

    private boolean isTargetBlockingWithShield(LivingEntity entity) {
        if (entity == null) {
            return false;
        }
        if (entity.isBlocking()) {
            return true;
        }
        return entity.isUsingItem() && entity.getUseItem().getItem() == Items.SHIELD;
    }

    private boolean isTargetFacingPlayer(Minecraft client, LivingEntity targetEntity) {
        Vec3 toPlayer = client.player.position().subtract(targetEntity.position());
        toPlayer = new Vec3(toPlayer.x, 0.0D, toPlayer.z).normalize();
        Vec3 targetLook = targetEntity.getViewVector(1.0F);
        targetLook = new Vec3(targetLook.x, 0.0D, targetLook.z).normalize();
        return toPlayer.dot(targetLook) > 0.0D;
    }

    private int resolveMaceSlot(Minecraft client) {
        if (client == null || client.player == null) {
            return -1;
        }
        boolean needRefresh = cachedDensityWindMaceSlot == -1
                || (cachedDensityWindMaceSlot >= 0
                && !isMaceStack(client.player.getInventory().getItem(cachedDensityWindMaceSlot)));
        if (needRefresh) {
            updateDynamicMaceCacheAt4Hz(client, true);
        }
        if (cachedDensityWindMaceSlot >= 0 && cachedDensityWindMaceSlot <= 8
                && isMaceStack(client.player.getInventory().getItem(cachedDensityWindMaceSlot))) {
            return cachedDensityWindMaceSlot;
        }
        if (cachedMaceSlot >= 0 && cachedMaceSlot <= 8
                && isMaceStack(client.player.getInventory().getItem(cachedMaceSlot))) {
            return cachedMaceSlot;
        }
        updateDynamicMaceCacheAt4Hz(client, true);
        return cachedMaceSlot;
    }

    private boolean isWearingElytra(Minecraft client) {
        if (client == null || client.player == null) {
            return false;
        }
        // In Dynamic Intercept (Beta), wearing an inactive Elytra after flight-cancel still allows full Mace smash
        if (ElytraTarget.isBetaDynamicInterceptEnabled()) {
            return client.player.isFallFlying();
        }
        return InventoryUtils.isElytraEquipped()
                || client.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
    }

    private boolean isMaceStack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        return stack.getItem() == Items.MACE;
    }

    private boolean isSpearStack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        try {
            if (stack.get(DataComponents.PIERCING_WEAPON) != null) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            Object key = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (key != null && key.toString().toLowerCase(Locale.ROOT).contains("spear")) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private boolean isChargingSpearForTwoPop(Minecraft client) {
        if (smashState == SmashSequenceState.STEP_SPEAR_ELYTRA_CHARGE) {
            return true;
        }
        return (spearTwoPop.getValue() || spearElytraMaceBeta.getValue())
                && client != null
                && client.player != null
                && client.player.isUsingItem()
                && isSpearStack(client.player.getUseItem());
    }



    private void resetSpearHitTracker() {
        spearTrackTargetId = -1;
        spearTrackPrevHurtTime = 0;
        spearWasChargingLastTick = false;
        spearChargeTicks = 0;
    }

    /**
     * Detects when a Spear charge hit or manual Spear hit just connected on the target while dropping.
     */
    private boolean tryFireSpearJabOpeningHit(Minecraft client, LivingEntity candidate) {
        return tryFireSpearJabOpeningHit(client, candidate, false);
    }

    private boolean tryFireSpearJabOpeningHit(Minecraft client, LivingEntity candidate, boolean allowWhileGliding) {
        if (client == null || client.player == null || client.player.connection == null || candidate == null) {
            return false;
        }
        if (!isSpearStack(client.player.getMainHandItem())) {
            return false;
        }
        if (client.player.isUsingItem() || (!allowWhileGliding && (client.player.isFallFlying() || isWearingElytra(client)))) {
            return false;
        }
        ActionManager actionMgr = ActionManager.getInstance();
        if (!actionMgr.isSafePreMotionTick()
                || !actionMgr.canDispatchGuaranteedFollowup(client, ActionManager.ActionPriority.AUTO_MACE_STRIKE)) {
            return false;
        }
        if (client.player.getAttackStrengthScale(0.5F) < 0.95F) {
            return false;
        }
        Vec3 activeLookVec = "Silent".equalsIgnoreCase(aimMode.getValue()) && AngleConnection.INSTANCE.getCurrentAngle() != null
                ? AngleConnection.INSTANCE.getCurrentAngle().toVector()
                : client.player.getViewVector(1.0F);
        if (!ActionManager.verifySpearJabRaycast(client, candidate, 4.3D, activeLookVec)) {
            if (!"Silent".equalsIgnoreCase(aimMode.getValue())) {
                alignCameraOntoHitboxForStrike(client, candidate);
            }
            if (!ActionManager.verifySpearJabRaycast(client, candidate, 4.3D, client.player.getViewVector(1.0F))) {
                return false;
            }
        }
        if (client.gameMode != null) {
            ((CarriedItemSyncInvoker) client.gameMode).attrium$ensureHasSentCarriedItem();
        }
        client.player.connection.send(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.STAB,
                BlockPos.ZERO,
                Direction.DOWN
        ));
        client.player.swing(InteractionHand.MAIN_HAND);
        client.player.resetAttackStrengthTicker();
        actionMgr.recordInteractionDispatched(client);
        lastSpearAutoPopTick = actionMgr.getClientTick();
        return true;
    }

    private double computeRelativeClosingSpeed(Minecraft client, LivingEntity candidate) {
        if (client == null || client.player == null || candidate == null) {
            return 0.0D;
        }
        double ex = client.player.getX();
        double ey = client.player.getEyeY();
        double ez = client.player.getZ();
        AABB box = candidate.getBoundingBox();
        double rx = Mth.clamp(ex, box.minX, box.maxX) - ex;
        double ry = Mth.clamp(ey, box.minY, box.maxY) - ey;
        double rz = Mth.clamp(ez, box.minZ, box.maxZ) - ez;
        double dist = Math.sqrt(rx * rx + ry * ry + rz * rz);
        if (dist < 1.0E-4D) {
            return client.player.getDeltaMovement().length();
        }
        Vec3 pVel = client.player.getDeltaMovement();
        return ((pVel.x - betaEnemyVx) * rx + (pVel.y - betaEnemyVy) * ry + (pVel.z - betaEnemyVz) * rz) / dist;
    }

    /**
     * Health-independent Spear hit detector (works on servers that spoof or hide entity HP):
     * 1. HurtAnimation rising edge (target.hurtTime >= 7, cannot be spoofed by AntiHealthIndicator)
     * 2. Manual Spear left-click swing toward target within 4.5m
     * 3. Proactive Spear-charge contact for high-ping players (detects charge intersection without waiting for RTT)
     */
    private boolean detectSpearHitOnTarget(Minecraft client, LivingEntity candidate, double distToTarget) {
        if (client == null || client.player == null || candidate == null || !candidate.isAlive()) {
            resetSpearHitTracker();
            return false;
        }
        int curTick = ActionManager.getInstance().getClientTick();
        int curHurtTime = candidate.hurtTime;

        boolean chargingNow = client.player.isUsingItem() && isSpearStack(client.player.getUseItem());
        if (chargingNow) {
            spearChargeTicks++;
        } else {
            spearChargeTicks = 0;
        }
        spearWasChargingLastTick = chargingNow;

        boolean firstTrackTick = candidate.getId() != spearTrackTargetId;
        if (firstTrackTick) {
            spearTrackTargetId = candidate.getId();
            spearTrackPrevHurtTime = curHurtTime;
        }

        boolean hurtSpike = !firstTrackTick && curHurtTime > spearTrackPrevHurtTime && curHurtTime >= 6;
        boolean manualSpearSwing = !chargingNow
                && client.player.swinging
                && client.player.swingTime <= 1
                && distToTarget <= 4.55D;

        boolean proactiveChargeHit = false;
        if (chargingNow && spearChargeTicks >= 2) {
            double closingSpeed = computeRelativeClosingSpeed(client, candidate);
            double pSpeed = client.player.getDeltaMovement().length();
            if (Math.max(closingSpeed, pSpeed) >= 0.22D) {
                double contactDist = Mth.clamp(2.85D + Math.max(0.0D, closingSpeed) * 1.15D, 2.85D, 4.15D);
                if (distToTarget <= contactDist) {
                    Vec3 look = "Silent".equalsIgnoreCase(aimMode.getValue()) && AngleConnection.INSTANCE.getCurrentAngle() != null
                            ? AngleConnection.INSTANCE.getCurrentAngle().toVector()
                            : client.player.getViewVector(1.0F);
                    if (ActionManager.verifySpearJabRaycast(client, candidate, contactDist + 0.35D, look)) {
                        proactiveChargeHit = true;
                    }
                }
            }
        }

        spearTrackPrevHurtTime = curHurtTime;

        if ((curTick - lastSpearAutoPopTick) <= 5) {
            return false;
        }
        double maxDetectDist = Math.max(4.65D, swingRange.getValue() + 1.65D);
        if (distToTarget <= maxDetectDist && (hurtSpike || manualSpearSwing || proactiveChargeHit)) {
            lastSpearAutoPopTick = curTick;
            return true;
        }
        return false;
    }

    /**
     * Velocity-scaled dynamic delay engine:
     * - Slow (< 0.60 b/t):   2 ticks
     * - Medium (0.60-1.15):  1 tick
     * - Fast (>= 1.15 b/t):  0 ticks (or 1 tick if separating from same-tick STAB/ReleaseUse)
     * Automatically steps down delay if forward motion would carry the player outside 2.90m reach.
     */
    private int computeDynamicSpearTwoPopDelayTicks(
            Minecraft client,
            LivingEntity targetEntity,
            boolean needsOneTickSeparation
    ) {
        if (client == null || client.player == null || targetEntity == null) {
            return needsOneTickSeparation ? 1 : 2;
        }
        updateBetaEnemyVelocityOncePerTick(client, targetEntity);
        double closingSpeed = computeRelativeClosingSpeed(client, targetEntity);
        double playerSpeed = client.player.getDeltaMovement().length();
        double effectiveSpeed = Math.max(closingSpeed, playerSpeed);

        int delay;
        if (effectiveSpeed < 0.60D) {
            delay = 2;
        } else if (effectiveSpeed < 1.15D) {
            delay = 1;
        } else {
            delay = 0;
        }

        // Reach-exit safety override: step down delay if velocity would carry us out of 2.90m reach
        double safeReach = Math.min(2.90D, swingRange.getValue() - 0.08D);
        while (delay > (needsOneTickSeparation ? 1 : 0)) {
            double predDist = getPredictedDistanceToTarget(client, targetEntity, (double) delay);
            if (predDist > safeReach) {
                delay--;
            } else {
                break;
            }
        }

        return needsOneTickSeparation ? Math.max(1, delay) : Math.max(0, delay);
    }

    /**
     * Releases Spear charge if active, then executes the Mace smash after 0 ticks (same tick) or 2 ticks.
     */
    private void beginSpearTwoPopMaceFollowup(Minecraft client, LivingEntity targetEntity) {
        beginSpearTwoPopMaceFollowup(client, targetEntity, false);
    }

    private void beginSpearTwoPopMaceFollowup(
            Minecraft client,
            LivingEntity targetEntity,
            boolean needsOneTickSeparation
    ) {
        if (client == null || client.player == null || targetEntity == null || !autoSwitch.getValue()) {
            return;
        }
        spearTwoPopPeakFallDist = Math.max(getEffectiveFallDistance(client), lastAirbornePeakFallDist);

        int maceSlot = resolveMaceSlot(client);
        if (maceSlot < 0 || maceSlot > 8) {
            return;
        }

        int currentSlot = client.player.getInventory().getSelectedSlot();
        if (savedHotbarSlot == -1 && currentSlot != maceSlot) {
            savedHotbarSlot = currentSlot;
        }
        targetMaceSlot = maceSlot;

        int curTick = ActionManager.getInstance().getClientTick();
        boolean wasUsingItem = client.player.isUsingItem();

        if (client.options != null) {
            client.options.keyUse.setDown(false);
        }
        if (wasUsingItem && client.gameMode != null) {
            client.gameMode.releaseUsingItem(client.player);
        }

        long sampledDelayMs = sampleHumanizedRangeMs(spearTwoPopDelayRangeMs);
        boolean fireSameTick = sampledDelayMs <= 5L;
        spearTwoPopSampledDelayMs = fireSameTick ? 0L : sampledDelayMs;
        spearTwoPopReadyAtMs = System.currentTimeMillis() + spearTwoPopSampledDelayMs;
        spearSuppressKeyUseUntilTick = curTick + Math.max(3, (int) Math.ceil(spearTwoPopSampledDelayMs / 50.0D) + 2);

        CombatStateManager.acquireMaceSmashLock();
        lastActiveGlideDiveTick = curTick;
        postUnequipSmashEndTick = Math.max(postUnequipSmashEndTick, curTick + 25);
        spearTwoPopReadyTick = curTick;
        stateCommittedTick = curTick;
        stateTickTimer.reset();
        smashState = SmashSequenceState.STEP_SPEAR_2POP_WAIT_MACE;

        double maxTwoPopReach = spearTwoPopMaxReach.getValue();
        boolean withinReachCap = maxTwoPopReach >= 4.49D
                || getPrecisionDistanceToTarget(client, targetEntity) <= maxTwoPopReach;

        if ("Silent".equalsIgnoreCase(aimMode.getValue())) {
            queueSilentServerRotation(computeExactCenterAimAngle(client, targetEntity));
            if (fireSameTick && withinReachCap && trySilentSpearAttributeSwapAttack(client, targetEntity, maceSlot)) {
                resetSmashCooldown();
                transitionToSwapBackRestore(client);
            }
        } else {
            alignCameraOntoHitboxForStrike(client, targetEntity);
            if (fireSameTick && withinReachCap) {
                armLegitStartAttackSwap(client, targetEntity, maceSlot);
            }
        }
    }

    /**
     * Arms a legit vanilla KeyMapping.click(keyAttack) consumed by handleKeybinds() -> startAttack() on THIS tick.
     * Because selectedSlot remains on the Spear until startAttack() HEAD, Minecraft's own GameRenderer.pick(1.0F)
     * computes client.hitResult using the Spear's legit reach, then startAttack() HEAD swaps to Density Mace + C09.
     */
    private boolean armLegitStartAttackSwap(Minecraft client, LivingEntity targetEntity, int maceSlot) {
        if (client == null || client.player == null || client.gameMode == null
                || client.options == null || targetEntity == null || client.screen != null) {
            return false;
        }
        if (isWhitelistedFriend(client, targetEntity) || isPlayerInCobweb(client)) {
            return false;
        }
        if (client.player.isUsingItem() || client.player.isFallFlying() || isWearingElytra(client)) {
            return false;
        }
        if (maceSlot < 0 || maceSlot > 8) {
            return false;
        }
        pendingLegitStartAttack = true;
        pendingLegitStartAttackTick = ActionManager.getInstance().getClientTick();
        pendingLegitStartAttackMaceSlot = maceSlot;
        pendingLegitStartAttackTarget = targetEntity;
        KeyMapping.click(InputConstants.getKey(client.options.keyAttack.saveString()));
        return true;
    }

    private boolean trySilentSpearAttributeSwapAttack(Minecraft client, LivingEntity targetEntity, int maceSlot) {
        if (client == null || client.player == null || client.gameMode == null
                || targetEntity == null || client.screen != null) {
            return false;
        }
        if (isWhitelistedFriend(client, targetEntity) || isPlayerInCobweb(client)) {
            return false;
        }
        if (client.player.isUsingItem() || client.player.isFallFlying() || isWearingElytra(client)) {
            return false;
        }
        Vec3 lookVec = AngleConnection.INSTANCE.getCurrentAngle() != null
                ? AngleConnection.INSTANCE.getCurrentAngle().toVector()
                : client.player.getViewVector(1.0F);
        if (!ActionManager.verifySpearJabRaycast(client, targetEntity, spearTwoPopMaxReach.getValue(), lookVec)) {
            return false;
        }
        if (client.player.getInventory().getSelectedSlot() != maceSlot) {
            selectHotbarSlotLegit(client, maceSlot);
        }
        ((CarriedItemSyncInvoker) client.gameMode).attrium$ensureHasSentCarriedItem();
        client.gameMode.attack(client.player, targetEntity);
        client.player.swing(InteractionHand.MAIN_HAND);
        ActionManager.getInstance().recordInteractionDispatched(client);
        return true;
    }

    /**
     * Legit Attribute-Swap Double Pop Attack:
     * - Never runs a custom reach calculation or sends a forged attack packet directly.
     * - Only fires when Minecraft's own vanilla client.hitResult (picked with Spear reach) is on targetEntity.
     * - Switches to Density Mace, flushes C09, and queues a real KeyMapping.click(keyAttack) consumed by
     *   vanilla Minecraft.handleKeybinds() -> startAttack() on this exact tick so the server decides validity.
     */


    private boolean performSpearTwoPopMaceAttack(Minecraft client, LivingEntity targetEntity, boolean allowZeroTickSameTick) {
        if (client.player == null || client.gameMode == null || targetEntity == null || client.screen != null) {
            return false;
        }
        if (isWhitelistedFriend(client, targetEntity)) {
            return false;
        }
        if (client.player.isUsingItem() || client.player.isFallFlying() || isWearingElytra(client)) {
            return false;
        }
        if (!ActionManager.getInstance().isSafePreMotionTick()) {
            return false;
        }
        Vec3 activeLookVec = "Silent".equalsIgnoreCase(aimMode.getValue()) && AngleConnection.INSTANCE.getCurrentAngle() != null
                ? AngleConnection.INSTANCE.getCurrentAngle().toVector()
                : client.player.getViewVector(1.0F);

        if (!ActionManager.verifyStrict3mAttackRaycast(client, targetEntity, swingRange.getValue(), activeLookVec)) {
            return false;
        }
        if (!allowZeroTickSameTick
                && !ActionManager.getInstance().canDispatchInteraction(client, ActionManager.ActionPriority.AUTO_MACE_STRIKE)) {
            return false;
        }

        if (!isPlayerInCobweb(client)) {
            client.gameMode.attack(client.player, targetEntity);
        client.player.swing(InteractionHand.MAIN_HAND);
        }
        ActionManager.getInstance().recordInteractionDispatched(client);
        return true;
    }

    private boolean isHoldingWeapon(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        return isMaceStack(stack)
                || isSpearStack(stack)
                || stack.getItem() instanceof AxeItem
                || stack.getItem() instanceof TridentItem
                || stack.is(ItemTags.SWORDS)
                || stack.is(ItemTags.AXES);
    }

    private double getPrecisionDistanceToTarget(Minecraft client, LivingEntity entity) {
        double eyeX = client.player.getX();
        double eyeY = client.player.getEyeY();
        double eyeZ = client.player.getZ();
        AABB box = entity.getBoundingBox();
        double dx = eyeX - Mth.clamp(eyeX, box.minX, box.maxX);
        double dy = eyeY - Mth.clamp(eyeY, box.minY, box.maxY);
        double dz = eyeZ - Mth.clamp(eyeZ, box.minZ, box.maxZ);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private double getPredictedDistanceToTarget(Minecraft client, LivingEntity entity, double leadTicks) {
        Vec3 eye = client.player.getEyePosition(1.0F).add(client.player.getDeltaMovement().scale(leadTicks));
        AABB box = entity.getBoundingBox();
        double dx = eye.x - Mth.clamp(eye.x, box.minX, box.maxX);
        double dy = eye.y - Mth.clamp(eye.y, box.minY, box.maxY);
        double dz = eye.z - Mth.clamp(eye.z, box.minZ, box.maxZ);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private boolean isCurrentTargetStillValid(
            Minecraft client,
            LivingEntity current,
            double maxRange,
            double maxFov
    ) {
        if (current == null || !current.isAlive() || !isEntityAllowedByTargetSelection(client, current)) {
            return false;
        }
        double dist = getPrecisionDistanceToTarget(client, current);
        if (dist > maxRange + 1.0D) {
            return false;
        }
        if (maxFov < 360.0D) {
            Angle angleToTarget = MathAngle.calculateAngle(getExactBoundingBoxCenter(current.getBoundingBox()));
            double fovDiff = MathAngle.difference(MathAngle.cameraAngle(), angleToTarget);
            if (fovDiff > (maxFov * 0.5D) + 12.0D) {
                return false;
            }
        }
        if (!ActionManager.hasLineOfSight(client, current)) {
            return false;
        }
        if (client.player.isFallFlying() && !isGlidingTowardTarget(client, current)) {
            return false;
        }
        return true;
    }

    private void findTargetFromPreFilteredCache(Minecraft client) {
        if (isGroundedOrAscendingLockout(client)) {
            target = null;
            targetLockedAtMs = 0L;
            return;
        }

        // Preserve locked target throughout any active smash or post-unequip window so aim never drops mid-smash!
        if ((isInMidOrPostUnequipSmash(client) || smashState != SmashSequenceState.IDLE)
                && target != null && target.isAlive()
                && isEntityAllowedByTargetSelection(client, target)
                && getPrecisionDistanceToTarget(client, target) <= aimRange.getValue() + 2.0D) {
            return;
        }

        double maxRange = aimRange.getValue();
        double maxRangeSqr = maxRange * maxRange;
        double maxFov = maceFov.getValue();
        long nowMs = System.currentTimeMillis();
        boolean currentValid = isCurrentTargetStillValid(client, target, maxRange, maxFov);
        if (currentValid) {
            if (targetLockedAtMs <= 0L) {
                targetLockedAtMs = nowMs;
                currentTargetSwitchDelayMs = sampleHumanizedRangeMs(targetSwitchDelayRangeMs);
            }
            // Hold lock on current valid target until sampled Target Switch (ms) delay has elapsed
            if ((nowMs - targetLockedAtMs) < currentTargetSwitchDelayMs) {
                return;
            }
        }

        List<LivingEntity> candidates = ActionManager.getInstance().getValidTargets(client);
        if (candidates.isEmpty()) {
            target = null;
            targetLockedAtMs = 0L;
            return;
        }

        double eyeX = client.player.getX();
        double eyeY = client.player.getEyeY();
        double eyeZ = client.player.getZ();

        LivingEntity bestTarget = null;
        double bestDistSqr = Double.MAX_VALUE;

        for (int i = 0, size = candidates.size(); i < size; i++) {
            LivingEntity living = candidates.get(i);
            if (!isEntityAllowedByTargetSelection(client, living)) {
                continue;
            }

            AABB box = living.getBoundingBox();
            double dx = eyeX - Mth.clamp(eyeX, box.minX, box.maxX);
            double dy = eyeY - Mth.clamp(eyeY, box.minY, box.maxY);
            double dz = eyeZ - Mth.clamp(eyeZ, box.minZ, box.maxZ);
            double distSqr = dx * dx + dy * dy + dz * dz;

            if (distSqr > maxRangeSqr || distSqr >= bestDistSqr) {
                continue;
            }

            if (maxFov < 360.0D) {
                Angle angleToTarget = MathAngle.calculateAngle(getExactBoundingBoxCenter(box));
                double fovDiff = MathAngle.difference(MathAngle.cameraAngle(), angleToTarget);
                if (fovDiff > maxFov * 0.5D) {
                    continue;
                }
            }

            if (!ActionManager.hasLineOfSight(client, living)) {
                continue;
            }

            // When gliding with Elytra/Rockets, skip targets you are looking away from or flying away from
            if (client.player.isFallFlying() && !isGlidingTowardTarget(client, living)) {
                continue;
            }

            bestDistSqr = distSqr;
            bestTarget = living;
        }

        // Hysteresis: when multiple enemies are nearby, require the new target to be meaningfully closer
        // (>= 1.25m closer, or inside immediate Swing Range while the current target is still far)
        if (currentValid && bestTarget != null && bestTarget != target) {
            double currentDist = getPrecisionDistanceToTarget(client, target);
            double bestDist = Math.sqrt(bestDistSqr);
            boolean urgentStrikeSwap = bestDist <= swingRange.getValue()
                    && currentDist > (swingRange.getValue() + 1.5D);
            double hyst = Math.max(0.0D, stickyHysteresis.getValue());
            if (!urgentStrikeSwap && (bestDist + hyst) >= currentDist) {
                return;
            }
        }

        if (bestTarget != target) {
            target = bestTarget;
            targetLockedAtMs = bestTarget != null ? nowMs : 0L;
            currentTargetSwitchDelayMs = bestTarget != null ? sampleHumanizedRangeMs(targetSwitchDelayRangeMs) : 0L;
            if (bestTarget != null) {
                hasPrevError = false;
                hitboxLocked = false;
                hitboxLockedTargetId = -1;
            }
        }
    }

    private void resetAllStates() {
        smashState = SmashSequenceState.IDLE;
        stateCommittedTick = -100;
        savedHotbarSlot = -1;
        targetMaceSlot = -1;
        lastTargetScanTick = -100;
        lastInventoryScanTick = -100;
        lastActiveGlideDiveTick = -100;
        postUnequipSmashEndTick = -100;
        swapBackReadyAtMs = 0L;
        breachSwapBackOnly = false;
        lastBreachSwapTick = -100;
        activeCooldownDurationMs = sampleHumanizedRangeMs(cooldownRangeMs);
        activeMaceSwapDelayMs = 0L;
        currentTargetSwitchDelayMs = 0L;
        lastBreachSwapTick = -100;
        pendingLegitStartAttack = false;
        pendingLegitStartAttackTick = -100;
        pendingLegitStartAttackMaceSlot = -1;
        pendingLegitStartAttackTarget = null;
        cachedMaceSlot = -1;
        cachedBreachMaceSlot = -1;
        cachedBreachEnchantSlot = -1;
        cachedDensityWindMaceSlot = -1;
        cachedAxeSlot = -1;
        cachedSpearSlot = -1;
        releaseAutoSpearUse(Minecraft.getInstance());
        spearElytraComboActive = false;
        spearElytraChargeTicks = 0;
        spearElytraChargeStartTick = -100;
        nextSpearElytraMaceAllowedMs = 0L;
        betaTrackedTargetId = -1;
        betaEnemyVx = 0.0D;
        betaEnemyVy = 0.0D;
        betaEnemyVz = 0.0D;
        betaLastEnemyX = Double.NaN;
        betaLastEnemyY = Double.NaN;
        betaLastEnemyZ = Double.NaN;
        releaseBetaManualAimLock();
        airbornePeakY = Double.NaN;
        silentRotationActive = false;
        resetKinematicAimState();
        target = null;
        targetLockedAtMs = 0L;
    }

    // =========================================================================
    // Click-to-Bind Module Toggle Bind System
    // =========================================================================
    private void pollModuleToggleBind(Minecraft client) {
        if (client == null || client.player == null || client.screen != null || bindToggleKey.getValue()) {
            wasTogglePressed = true;
            return;
        }
        int toggleCode = (int) Math.round(savedToggleKeyCode.getValue());
        boolean isDown = isBoundInputDown(toggleCode);
        if (isDown && !wasTogglePressed) {
            setEnabled(!isEnabled());
        }
        wasTogglePressed = isDown;
    }

    private void pollToggleBindCapture() {
        long windowHandle = GLFW.glfwGetCurrentContext();
        if (windowHandle == 0L) {
            return;
        }

        if (bindToggleKey.getValue()) {
            if (!wasListeningToggle) {
                wasListeningToggle = true;
                waitingForToggleMouseRelease = true;
                updateSettingName(bindToggleKey, "Toggle Bind: [Press any key...]");
            }
            if (waitingForToggleMouseRelease) {
                if (GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS
                        && GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_RIGHT) != GLFW.GLFW_PRESS) {
                    waitingForToggleMouseRelease = false;
                }
                return;
            }
            Integer captured = pollFirstPressedKeyOrMouse(windowHandle);
            if (captured != null) {
                savedToggleKeyCode.setValue((double) captured);
                bindToggleKey.setValue(false);
                wasListeningToggle = false;
                wasTogglePressed = true;
                lastDisplayedToggleKey = Integer.MIN_VALUE;
                refreshToggleBindLabel();
            }
            return;
        } else if (wasListeningToggle) {
            wasListeningToggle = false;
            lastDisplayedToggleKey = Integer.MIN_VALUE;
            refreshToggleBindLabel();
        }

        refreshToggleBindLabel();
    }

    private void refreshToggleBindLabel() {
        int code = (int) Math.round(savedToggleKeyCode.getValue());
        if (!bindToggleKey.getValue() && code != lastDisplayedToggleKey) {
            lastDisplayedToggleKey = code;
            updateSettingName(bindToggleKey, "Toggle Bind: [" + formatKeyCode(code) + "]");
        }
    }

    private Integer pollFirstPressedKeyOrMouse(long windowHandle) {
        if (GLFW.glfwGetKey(windowHandle, GLFW.GLFW_KEY_ESCAPE) == GLFW.GLFW_PRESS
                || GLFW.glfwGetKey(windowHandle, GLFW.GLFW_KEY_DELETE) == GLFW.GLFW_PRESS
                || GLFW.glfwGetKey(windowHandle, GLFW.GLFW_KEY_BACKSPACE) == GLFW.GLFW_PRESS) {
            return -1;
        }
        for (int btn = GLFW.GLFW_MOUSE_BUTTON_MIDDLE; btn <= GLFW.GLFW_MOUSE_BUTTON_8; btn++) {
            if (GLFW.glfwGetMouseButton(windowHandle, btn) == GLFW.GLFW_PRESS) {
                return -10 - btn;
            }
        }
        for (int key = GLFW.GLFW_KEY_SPACE; key <= GLFW.GLFW_KEY_LAST; key++) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE) {
                continue;
            }
            if (GLFW.glfwGetKey(windowHandle, key) == GLFW.GLFW_PRESS) {
                return key;
            }
        }
        return null;
    }

    private boolean isBoundInputDown(int code) {
        if (code == -1) {
            return false;
        }
        long windowHandle = GLFW.glfwGetCurrentContext();
        if (windowHandle == 0L) {
            return false;
        }
        if (code <= -10) {
            int btn = -10 - code;
            return btn >= 0 && btn <= GLFW.GLFW_MOUSE_BUTTON_8
                    && GLFW.glfwGetMouseButton(windowHandle, btn) == GLFW.GLFW_PRESS;
        }
        return code >= GLFW.GLFW_KEY_SPACE && code <= GLFW.GLFW_KEY_LAST
                && GLFW.glfwGetKey(windowHandle, code) == GLFW.GLFW_PRESS;
    }

    private String formatKeyCode(int code) {
        if (code == -1) {
            return "NONE";
        }
        if (code <= -10) {
            int btn = -10 - code;
            return switch (btn) {
                case GLFW.GLFW_MOUSE_BUTTON_MIDDLE -> "MMB";
                case GLFW.GLFW_MOUSE_BUTTON_4 -> "MOUSE4";
                case GLFW.GLFW_MOUSE_BUTTON_5 -> "MOUSE5";
                default -> "MOUSE" + (btn + 1);
            };
        }
        if (code >= GLFW.GLFW_KEY_A && code <= GLFW.GLFW_KEY_Z) {
            return String.valueOf((char) code);
        }
        if (code >= GLFW.GLFW_KEY_0 && code <= GLFW.GLFW_KEY_9) {
            return String.valueOf((char) code);
        }
        try {
            if (GLFW.glfwGetCurrentContext() != 0L) {
                String glfwName = GLFW.glfwGetKeyName(code, 0);
                if (glfwName != null && !glfwName.isBlank()) {
                    return glfwName.toUpperCase();
                }
            }
        } catch (Throwable ignored) {
        }
        return switch (code) {
            case GLFW.GLFW_KEY_SPACE -> "SPACE";
            case GLFW.GLFW_KEY_LEFT_SHIFT -> "LSHIFT";
            case GLFW.GLFW_KEY_RIGHT_SHIFT -> "RSHIFT";
            case GLFW.GLFW_KEY_LEFT_CONTROL -> "LCTRL";
            case GLFW.GLFW_KEY_RIGHT_CONTROL -> "RCTRL";
            case GLFW.GLFW_KEY_LEFT_ALT -> "LALT";
            case GLFW.GLFW_KEY_RIGHT_ALT -> "RALT";
            case GLFW.GLFW_KEY_CAPS_LOCK -> "CAPSLOCK";
            case GLFW.GLFW_KEY_TAB -> "TAB";
            default -> "KEY_" + code;
        };
    }

    private void updateSettingName(Setting<?> setting, String newLabel) {
        if (setting == null || newLabel == null) {
            return;
        }
        Class<?> cls = setting.getClass();
        while (cls != null && cls != Object.class) {
            for (Field field : cls.getDeclaredFields()) {
                if (field.getType() == String.class) {
                    try {
                        field.setAccessible(true);
                        Object val = field.get(setting);
                        if (val instanceof String s && s.startsWith("Toggle Bind")) {
                            field.set(setting, newLabel);
                            return;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            cls = cls.getSuperclass();
        }
    }

    private final class SilentPdRotateConstructor extends RotateConstructor {
        private SilentPdRotateConstructor() {
            super("SilentPdMace");
        }

        @Override
        public Angle limitAngleChange(Angle currentAngle, Angle targetAngle, Vec3 vec3d, Entity entity) {
            double tSec = System.nanoTime() * 1.0E-9D;
            double jitterAmp = Math.max(0.0D, aimJitter.getValue());
            float microYaw = jitterAmp <= 1.0E-4D ? 0.0F : (float) (Math.sin(tSec * 11.3D) * jitterAmp + ThreadLocalRandom.current().nextGaussian() * (jitterAmp * 0.28D));
            float microPitch = jitterAmp <= 1.0E-4D ? 0.0F : (float) (Math.cos(tSec * 13.1D) * (jitterAmp * 0.85D) + ThreadLocalRandom.current().nextGaussian() * (jitterAmp * 0.28D));

            Minecraft client = Minecraft.getInstance();
            float currentYaw = currentAngle.getYaw();
            float currentPitch = currentAngle.getPitch();
            double speedVal = silentAimSpeed.getValue();
            double smoothVal = silentAimSmooth.getValue();

            // Exact Legit-mode elastic hitbox tracking algorithm running on silent server rotations
            if (client != null && client.player != null && entity instanceof LivingEntity living) {
                Vec3 eyePos = client.player.getEyePosition(1.0F);
                AABB box = living.getBoundingBox();
                Vec3 anchor = getBetaDynamicAnchor(client, living);

                double ex = eyePos.x, ey = eyePos.y, ez = eyePos.z;
                double distToBox = getPrecisionDistanceToTarget(client, living);
                boolean steepAboveStanding = ey > box.maxY + 0.25D && distToBox <= 4.8D;

                double anchorX = anchor.x;
                double anchorY = steepAboveStanding ? Math.max(anchor.y, box.maxY - 0.22D) : anchor.y;
                double anchorZ = anchor.z;

                double distToAnchor = Math.sqrt(
                        (anchorX - ex) * (anchorX - ex)
                        + (anchorY - ey) * (anchorY - ey)
                        + (anchorZ - ez) * (anchorZ - ez)
                );
                Vec3 curDir = currentAngle.toVector();
                double projX = ex + curDir.x * distToAnchor;
                double projY = ey + curDir.y * distToAnchor;
                double projZ = ez + curDir.z * distToAnchor;

                double halfW = Math.max(0.24D, (box.maxX - box.minX) * 0.5D);
                double horizErr = Math.hypot(projX - anchorX, projZ - anchorZ);
                double normH = horizErr / halfW;

                double normV;
                if (projY >= anchorY) {
                    double upperSpan = Math.max(0.20D, box.maxY - anchorY);
                    normV = (projY - anchorY) / upperSpan;
                } else {
                    double lowerSpan = Math.max(0.25D, anchorY - box.minY);
                    normV = (anchorY - projY) / lowerSpan;
                }
                double edgeRatio = Math.max(normH, normV);

                // Smoothly fade organic wander to 0 inside 4.2m just like Legit mode
                double distWanderFade = Mth.clamp((distToBox - 3.6D) / 2.4D, 0.0D, 1.0D);
                double wanderScale = Mth.clamp(1.0D - Math.max(0.0D, edgeRatio - 0.55D) * 1.8D, 0.0D, 1.0D) * distWanderFade;
                double aimX = anchorX;
                double aimY = anchorY;
                double aimZ = anchorZ;
                if (wanderScale > 0.01D) {
                    aimX = Mth.clamp(anchorX + Math.sin(tSec * 2.4D) * (halfW * 0.26D) * wanderScale, box.minX + 0.08D, box.maxX - 0.08D);
                    aimY = Mth.clamp(anchorY + Math.cos(tSec * 1.85D + 0.9D) * (box.getYsize() * 0.09D) * wanderScale, box.minY + 0.12D, box.maxY - 0.08D);
                    aimZ = Mth.clamp(anchorZ + Math.cos(tSec * 2.9D + 0.4D) * (halfW * 0.26D) * wanderScale, box.minZ + 0.08D, box.maxZ - 0.08D);
                }

                double maxReach = Math.min(3.0D, swingRange.getValue());
                if (distToBox <= maxReach) {
                    double dxA = aimX - ex, dyA = aimY - ey, dzA = aimZ - ez;
                    double lenA = Math.sqrt(dxA * dxA + dyA * dyA + dzA * dzA);
                    if (lenA > maxReach) {
                        aimX = Mth.clamp(ex, box.minX + 0.08D, box.maxX - 0.08D);
                        aimY = Mth.clamp(ey, box.minY + 0.12D, box.maxY - 0.08D);
                        aimZ = Mth.clamp(ez, box.minZ + 0.08D, box.maxZ - 0.08D);
                    }
                }

                Angle desiredAngle = MathAngle.fromTo(eyePos, new Vec3(aimX, aimY, aimZ)).adjustSensitivity();
                double yawError = Mth.wrapDegrees((desiredAngle.getYaw() + microYaw) - currentYaw);
                double pitchError = (desiredAngle.getPitch() + microPitch) - currentPitch;
                double angularDist = Math.hypot(yawError, pitchError);
                if (angularDist < 0.04D) {
                    return currentAngle;
                }

                double pullGain;
                if (edgeRatio < 0.35D) {
                    pullGain = 0.09D;
                } else if (edgeRatio < 1.0D) {
                    double u = (edgeRatio - 0.35D) / 0.65D;
                    pullGain = 0.09D + 0.86D * (u * u * Math.sqrt(u));
                } else {
                    pullGain = 0.96D;
                }

                if (distToBox <= 4.6D || isInMidOrPostUnequipSmash(client)) {
                    double closeFactor = Mth.clamp((4.6D - distToBox) / 1.8D, 0.0D, 1.0D);
                    double minClosePull = Mth.lerp(closeFactor, 0.32D, living.onGround() ? 0.86D : 0.68D);
                    pullGain = Math.max(pullGain, minClosePull);
                }

                double userSpeedRatio = Mth.clamp(speedVal / 50.0D, 0.25D, 1.60D);
                double smoothDamp = 1.0D - Mth.clamp(smoothVal / 10.0D, 0.0D, 1.0D) * 0.45D;
                double baseMaxDeg = distToBox <= 4.2D ? 72.0D : Mth.lerp(Mth.clamp(edgeRatio, 0.0D, 1.0D), 16.0D, 66.0D);
                double maxDegPerTick = baseMaxDeg * userSpeedRatio;

                // Runs once per tick (tickFraction = 1.0); smoothDamp at 10.0 smoothing = 0.55x
                double stepFactor = Mth.clamp(pullGain * smoothDamp * 1.15D, 0.06D, 1.0D);
                double stepYaw = yawError * stepFactor;
                double stepPitch = pitchError * stepFactor;

                double stepMag = Math.hypot(stepYaw, stepPitch);
                if (stepMag > maxDegPerTick && stepMag > 1.0E-5D) {
                    double scale = maxDegPerTick / stepMag;
                    stepYaw *= scale;
                    stepPitch *= scale;
                }

                if (Math.abs(stepYaw) > Math.abs(yawError)) stepYaw = yawError;
                if (Math.abs(stepPitch) > Math.abs(pitchError)) stepPitch = pitchError;

                return new Angle(
                        currentYaw + (float) stepYaw,
                        Mth.clamp(currentPitch + (float) stepPitch, -89.5F, 89.5F)
                ).adjustSensitivity();
            }

            // Fallback smooth return when no target entity is bound
            float yawDelta = Mth.wrapDegrees((targetAngle.getYaw() + microYaw) - currentYaw);
            float pitchDelta = (targetAngle.getPitch() + microPitch) - currentPitch;
            double angularDistance = Math.hypot(yawDelta, pitchDelta);
            if (angularDistance < 0.04D) {
                return currentAngle;
            }
            double speedScale = Mth.clamp(speedVal / 50.0D, 0.25D, 1.60D);
            double smoothDamp = 1.0D - Mth.clamp(smoothVal / 10.0D, 0.0D, 1.0D) * 0.45D;
            double maxTickSpeed = 40.0D * speedScale;
            double gain = Mth.clamp(0.75D * smoothDamp, 0.15D, 0.90D);
            float stepYaw = (float) Mth.clamp(yawDelta * gain, -maxTickSpeed, maxTickSpeed);
            float stepPitch = (float) Mth.clamp(pitchDelta * gain, -maxTickSpeed, maxTickSpeed);
            if (Math.abs(stepYaw) > Math.abs(yawDelta)) stepYaw = yawDelta;
            if (Math.abs(stepPitch) > Math.abs(pitchDelta)) stepPitch = pitchDelta;

            return new Angle(
                    currentYaw + stepYaw,
                    Mth.clamp(currentPitch + stepPitch, -89.5F, 89.5F)
            ).adjustSensitivity();
        }

        @Override
        public Vec3 randomValue() {
            ThreadLocalRandom rng = ThreadLocalRandom.current();
            return new Vec3(
                    rng.nextDouble(-0.03D, 0.03D),
                    rng.nextDouble(-0.03D, 0.03D),
                    rng.nextDouble(-0.03D, 0.03D)
            );
        }
    }

    /**
     * Returns true if the player is currently in water, lava, or touching a cobweb.
     */
    private boolean isPlayerBlockedByLiquidOrCobweb(Minecraft client) {
        if (client == null || client.player == null || client.level == null) {
            return true;
        }
        int curTick = client.player.tickCount;
        if (curTick == cachedLiquidCheckTick) {
            return cachedLiquidBlocked;
        }
        cachedLiquidCheckTick = curTick;

        if (client.player.isInWater() || client.player.isInLava() || client.player.isUnderWater() || isPlayerInCobweb(client)) {
            cachedLiquidBlocked = true;
            return true;
        }
        AABB box = client.player.getBoundingBox().inflate(0.05D);
        int minX = Mth.floor(box.minX);
        int maxX = Mth.floor(box.maxX);
        int minY = Mth.floor(box.minY);
        int maxY = Mth.floor(box.maxY);
        int minZ = Mth.floor(box.minZ);
        int maxZ = Mth.floor(box.maxZ);
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    cobwebScanCursor.set(x, y, z);
                    if (client.level.getBlockState(cobwebScanCursor).is(Blocks.COBWEB)) {
                        cachedLiquidBlocked = true;
                        return true;
                    }
                }
            }
        }
        cachedLiquidBlocked = false;
        return false;
    }

    /**
     * Returns true ONLY when the player is airborne and there are no solid blocks
     * within minClearanceBlocks (1.5 blocks) underneath their feet.
     */
    private boolean hasNoBlocksUnderFeet(Minecraft client, double minClearanceBlocks) {
        if (client == null || client.player == null || client.level == null) {
            return false;
        }
        if (client.player.onGround()) {
            return false;
        }
        int curTick = client.player.tickCount;
        if (curTick == cachedUnderFeetCheckTick) {
            return cachedUnderFeetClear;
        }
        cachedUnderFeetCheckTick = curTick;

        AABB box = client.player.getBoundingBox();
        AABB underBox = new AABB(
                box.minX,
                box.minY - minClearanceBlocks,
                box.minZ,
                box.maxX,
                box.minY - 0.05D,
                box.maxZ
        );
        cachedUnderFeetClear = client.level.noCollision(client.player, underBox);
        return cachedUnderFeetClear;
    }

    /**
     * Master AutoMace aim guard: never aim in cobweb/water/lava or with blocks within 1.5m under feet.
     */
    private boolean canSafelyAimForMace(Minecraft client) {
        if (isPlayerBlockedByLiquidOrCobweb(client)) {
            return false;
        }
        // Never cut off aim during the final 1.5m of an active dive/smash onto a standing target
        if (isInMidOrPostUnequipSmash(client) || isFallingForSmash(client)) {
            return true;
        }
        return hasNoBlocksUnderFeet(client, 1.5D);
    }

}
