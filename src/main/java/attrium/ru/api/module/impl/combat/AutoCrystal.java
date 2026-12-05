package attrium.ru.api.module.impl.combat;

import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.module.impl.combat.aura.Angle;
import attrium.ru.api.module.impl.combat.aura.AngleConfig;
import attrium.ru.api.module.impl.combat.aura.AngleConnection;
import attrium.ru.api.module.impl.combat.aura.MathAngle;
import attrium.ru.api.module.impl.combat.aura.impl.RotateConstructor;
import attrium.ru.api.module.impl.combat.aura.util.TaskPriority;
import attrium.ru.api.module.impl.misc.ElytraHelper;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.ModeSetting;
import attrium.ru.api.settings.impl.NumberSetting;
import attrium.ru.manager.FriendManager;
import attrium.ru.utils.repository.friend.FriendUtils;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Prestige & Voil inspired AutoCrystal (GrimAC RotationPlace-Safe, Millisecond Timing Engine).
 * - All delay sliders and cooldown gates compute in milliseconds (evaluated strictly on START_CLIENT_TICK).
 * - Crosshair placements keep exact camera raycast untouched; Hit-Crystal uses 2-tick Aim -> Verify -> Place.
 */
public class AutoCrystal extends Module { /* attrium-ac-step6-ms-engine */

    private static final Direction[] PLACE_FACES = {
            Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP
    };
    private static final Direction[] CRYSTAL_CLICK_FACES = {
            Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
    };
    private static final long PAUSE_ON_KILL_MS = 1500L;
    private static final long HIT_CRYSTAL_WINDOW_MS = 1400L;
    private static final long OPTIMIZER_SUPPRESS_MS = 200L;
    private static final double MAX_LEGAL_PLACE_RANGE = 4.4D;
    private static final double MAX_LEGAL_BREAK_RANGE = 3.0D;

    private static AutoCrystal instance;
    private static boolean hooksRegistered = false;

    // --- Core Trigger & Enemy Gate Settings ---
    private final ModeSetting activationSetting = register(new ModeSetting(
            "Activation", "When AutoCrystal is allowed to place/break.",
            "Hold Right", "Hold Right", "Hold Attack", "Auto"));
    private final BooleanSetting onlyNearEnemySetting = register(new BooleanSetting(
            "Only Near Enemy", "Only place or break crystals when an enemy is within Enemy Range.", true));
    private final NumberSetting enemyRangeSetting = register(new NumberSetting(
            "Enemy Range", "Maximum distance to an enemy required for AutoCrystal to activate.",
            8.0D, 3.0D, 16.0D, 0.5D));
    private final BooleanSetting targetMobsSetting = register(new BooleanSetting(
            "Target Mobs", "Count nearby mobs as valid enemies in addition to players.", false));
    private final NumberSetting placeDelayMsSetting = register(new NumberSetting(
            "Place Delay (ms)", "Base milliseconds between crystal placements.", 50.0D, 0.0D, 500.0D, 5.0D));
    private final NumberSetting breakDelayMsSetting = register(new NumberSetting(
            "Break Delay (ms)", "Base milliseconds between crystal detonations.", 50.0D, 0.0D, 500.0D, 5.0D));
    private final NumberSetting delayRandomMsSetting = register(new NumberSetting(
            "Delay Random (ms)", "Extra randomized jitter milliseconds (0-N).", 35.0D, 0.0D, 250.0D, 5.0D));
    private final NumberSetting rangeSetting = register(new NumberSetting(
            "Range", "Maximum crystal place/break reach.", 4.5D, 2.5D, 6.0D, 0.1D));

    // --- Prestige & Voil Feature Settings ---
    private final BooleanSetting damageTickSetting = register(new BooleanSetting(
            "Damage Tick", "Sync crystal breaks with opponent hurtTime / i-frames.", true));
    private final BooleanSetting pauseOnKillSetting = register(new BooleanSetting(
            "Pause On Kill", "Pause placement briefly when a nearby enemy dies.", true));
    private final BooleanSetting hitCrystalSetting = register(new BooleanSetting(
            "Hit Crystal", "Auto place obsidian & crystal after a melee knockback hit.", true));
    private final BooleanSetting doubleTapSetting = register(new BooleanSetting(
            "Double Tap", "Chain a rapid second crystal during Hit Crystal.", true));
    private final BooleanSetting crystalOptimizerSetting = register(new BooleanSetting(
            "Crystal Optimizer", "Remove broken crystals client-side for instant re-place.", true));
    private final BooleanSetting silentHeadBobSetting = register(new BooleanSetting(
            "Silent Head Bob", "Allow silent server-side look alignment for off-crosshair crystal breaks.", true));
    private final BooleanSetting antiWeaknessSetting = register(new BooleanSetting(
            "Anti Weakness", "Swap to a weapon when breaking crystals under Weakness effect.", true));

    // --- Utility & Anti-Suicide Settings ---
    private final BooleanSetting autoSwitchSetting = register(new BooleanSetting(
            "Auto Switch", "Automatically swap to End Crystal / Obsidian in hotbar.", true));
    private final BooleanSetting antiSuicideSetting = register(new BooleanSetting(
            "Anti Suicide", "Stop unsafe self-crystals only when holding fewer than Min Totems.", true));
    private final NumberSetting minTotemsSetting = register(new NumberSetting(
            "Min Totems", "Anti-Suicide engages only when your total totem count is below this value.",
            1.0D, 0.0D, 10.0D, 1.0D));
    private final BooleanSetting stopOnEatSetting = register(new BooleanSetting(
            "Stop On Eat", "Pause while eating food or drinking potions.", true));

    private final CrystalHeadBobConstructor headBobConstructor = new CrystalHeadBobConstructor();
    private final Map<Integer, Boolean> trackedEnemyAlive = new HashMap<>(16);

    protected enum State {
        IDLE,
        PLACE_OBSIDIAN,
        PLACE_CRYSTAL,
        BREAK_CRYSTAL
    }

    protected State state = State.IDLE;
    protected boolean activeCrystalIntent = false;
    protected long clientTickCounter = 0L;
    protected long nextPlaceAllowedMs = 0L;
    protected long nextBreakAllowedMs = 0L;
    protected int savedHotbarSlot = -1;
    protected long idleSlotSinceMs = 0L;

    // Pause On Kill state (ms)
    protected long pauseUntilMs = 0L;

    // Crystal Optimizer optimistic removal tracking (ms)
    protected int lastBrokenCrystalId = -1;
    protected long lastBrokenCrystalUntilMs = 0L;

    // Silent Rotation Hold & Aim-Confirm State (prevents GrimAC RotationPlace)
    protected boolean headBobActive = false;
    protected long headBobIdleSinceMs = 0L;
    protected float prevHeadBobYawStep = 0.0F;
    protected float prevHeadBobPitchStep = 0.0F;
    protected BlockPos pendingAimBlock = null;
    protected Direction pendingAimFace = null;
    protected long pendingAimStartedTick = -100L;
    protected int pendingBreakCrystalId = -1;
    protected long pendingBreakAimTick = -100L;

    // Hit Crystal + Double Tap combo state
    protected int lastMeleeHitEntityId = -1;
    protected long lastMeleeHitMs = 0L;
    protected BlockPos hitCrystalBasePos = null;
    protected int hitCrystalTapsRemaining = 0;
    protected boolean hitCrystalBurstBreakPending = false;
    protected boolean hitCrystalObbyPlacedThisCombo = false;

    public AutoCrystal() {
        super("AutoCrystal", "Crosshair-first Crystal PvP engine.", ModuleCategory.COMBAT);
        enemyRangeSetting.visibleWhen(onlyNearEnemySetting::getValue);
        targetMobsSetting.visibleWhen(onlyNearEnemySetting::getValue);
        doubleTapSetting.visibleWhen(hitCrystalSetting::getValue);
        minTotemsSetting.visibleWhen(antiSuicideSetting::getValue);
        instance = this;
        registerHooksOnce();
    }

    public static AutoCrystal getInstance() {
        return instance;
    }

    public static boolean isCrystalBusy() {
        AutoCrystal mod = instance;
        if (mod == null || !mod.isEnabled()) {
            return false;
        }
        return mod.activeCrystalIntent
                || (mod.hitCrystalSetting.getValue()
                && mod.hitCrystalBasePos != null
                && mod.hitCrystalTapsRemaining > 0);
    }

    public static void notifyMeleeHitEntity(Entity target) {
        AutoCrystal mod = instance;
        if (mod == null || !mod.isEnabled() || !(target instanceof LivingEntity living) || !living.isAlive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || living == mc.player) {
            return;
        }
        if (!mod.isValidCombatEnemy(mc, living)) {
            return;
        }
        mod.onValidMeleeHit(mc, living);
    }

    private static void registerHooksOnce() {
        if (hooksRegistered) {
            return;
        }
        hooksRegistered = true;

        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            AutoCrystal mod = instance;
            if (mod != null) {
                mod.onPreMotionTick(client);
            }
        });

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            AutoCrystal mod = instance;
            if (mod != null && world.isClientSide() && entity instanceof LivingEntity) {
                notifyMeleeHitEntity(entity);
            }
            return InteractionResult.PASS;
        });
    }

    @Override
    protected void onEnable() {
        resetState();
    }

    @Override
    protected void onDisable() {
        releaseSilentRotation();
        resetState();
    }

    protected void resetState() {
        state = State.IDLE;
        activeCrystalIntent = false;
        nextPlaceAllowedMs = 0L;
        nextBreakAllowedMs = 0L;
        savedHotbarSlot = -1;
        idleSlotSinceMs = 0L;
        pauseUntilMs = 0L;
        lastBrokenCrystalId = -1;
        lastBrokenCrystalUntilMs = 0L;
        headBobIdleSinceMs = 0L;
        clearPendingAim();
        clearHitCrystalCombo();
        trackedEnemyAlive.clear();
    }

    protected void clearPendingAim() {
        pendingAimBlock = null;
        pendingAimFace = null;
        pendingAimStartedTick = -100L;
        pendingBreakCrystalId = -1;
        pendingBreakAimTick = -100L;
    }

    protected void clearHitCrystalCombo() {
        lastMeleeHitEntityId = -1;
        lastMeleeHitMs = 0L;
        hitCrystalBasePos = null;
        hitCrystalTapsRemaining = 0;
        hitCrystalBurstBreakPending = false;
        hitCrystalObbyPlacedThisCombo = false;
        clearPendingAim();
    }

    protected void onValidMeleeHit(Minecraft mc, LivingEntity target) {
        long nowMs = System.currentTimeMillis();
        if (!hitCrystalSetting.getValue() || !isHoldingMeleeWeapon(mc)) {
            return;
        }
        if (nowMs < pauseUntilMs) {
            return;
        }
        if (onlyNearEnemySetting.getValue()) {
            double maxEnemySq = enemyRangeSetting.getValue() * enemyRangeSetting.getValue();
            if (mc.player.distanceToSqr(target) > maxEnemySq) {
                return;
            }
        }
        lastMeleeHitEntityId = target.getId();
        lastMeleeHitMs = nowMs;

        BlockPos candidate = findHitCrystalBasePos(mc, target);
        if (candidate != null) {
            hitCrystalBasePos = candidate;
            hitCrystalTapsRemaining = doubleTapSetting.getValue() ? 2 : 1;
            hitCrystalBurstBreakPending = true;
            hitCrystalObbyPlacedThisCombo = false;
            clearPendingAim();
            activeCrystalIntent = true;
            state = isValidCrystalBaseBlock(mc, candidate) ? State.PLACE_CRYSTAL : State.PLACE_OBSIDIAN;
        }
    }

    protected void onPreMotionTick(Minecraft mc) {
        if (!isEnabled() || mc == null || mc.player == null || mc.level == null || mc.gameMode == null) {
            if (state != State.IDLE || headBobActive || activeCrystalIntent) {
                releaseSilentRotation();
                resetState();
            }
            return;
        }

        MaceTarget.ActionManager actionMgr = MaceTarget.ActionManager.getInstance();
        actionMgr.onPreTickRender(mc);
        clientTickCounter++;
        long nowMs = System.currentTimeMillis();

        if (lastBrokenCrystalId != -1 && nowMs > lastBrokenCrystalUntilMs) {
            lastBrokenCrystalId = -1;
        }

        if (pauseOnKillSetting.getValue()) {
            updatePauseOnKillTracker(mc, nowMs);
        }

        if (nowMs < pauseUntilMs) {
            clearHitCrystalCombo();
            handleIdleTick(mc, nowMs);
            return;
        }

        if (!isEnvironmentSafe(mc)
                || !actionMgr.isSafePreMotionTick()
                || ElytraHelper.isSwapBusy()
                || MaceTarget.isMaceBusy()
                || actionMgr.isHigherPriorityBusy(MaceTarget.ActionManager.PRIO_COMBAT_MID)) {
            handleIdleTick(mc, nowMs);
            return;
        }

        LivingEntity nearbyEnemy = findNearestCombatEnemy(mc, mc.player.position(), enemyRangeSetting.getValue());
        if (onlyNearEnemySetting.getValue() && nearbyEnemy == null) {
            clearHitCrystalCombo();
            handleIdleTick(mc, nowMs);
            return;
        }

        activeCrystalIntent = false;

        // Priority 1: Active Hit Crystal + Double Tap combo
        if (hitCrystalSetting.getValue() && hasActiveHitCrystalCombo(mc, nowMs)) {
            activeCrystalIntent = true;
            if (tickHitCrystalCombo(mc, nowMs)) {
                idleSlotSinceMs = 0L;
                headBobIdleSinceMs = 0L;
                return;
            }
            activeCrystalIntent = false;
        } else if (hitCrystalBasePos != null) {
            clearHitCrystalCombo();
        }

        // Priority 2: Standard crosshair-first Voil/Prestige loop
        if (!isActivationMet(mc)) {
            handleIdleTick(mc, nowMs);
            return;
        }

        // 2a: Direct crystal under crosshair
        if (mc.hitResult instanceof EntityHitResult ehr && ehr.getEntity() instanceof EndCrystal crystal) {
            if (wantsToBreakCrystal(mc, crystal, nowMs)) {
                activeCrystalIntent = true;
                if (tryBreakCrystal(mc, crystal, false, false, nowMs)) {
                    state = State.BREAK_CRYSTAL;
                }
                idleSlotSinceMs = 0L;
                headBobIdleSinceMs = 0L;
                return;
            }
        }

        // 2b: Crosshair on Obsidian / Bedrock
        if (mc.hitResult instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK) {
            BlockPos basePos = bhr.getBlockPos();
            if (isValidCrystalBaseBlock(mc, basePos)) {
                EndCrystal existing = findCrystalAbove(mc, basePos);
                if (existing != null) {
                    if (wantsToBreakCrystal(mc, existing, nowMs)) {
                        activeCrystalIntent = true;
                        if (tryBreakCrystal(mc, existing, false, silentHeadBobSetting.getValue(), nowMs)) {
                            state = State.BREAK_CRYSTAL;
                        }
                        idleSlotSinceMs = 0L;
                        headBobIdleSinceMs = 0L;
                        return;
                    }
                } else if (canPlaceCrystalOn(mc, basePos) && wantsToPlaceCrystal(mc, basePos)) {
                    activeCrystalIntent = true;
                    if (headBobActive) {
                        releaseSilentRotation();
                        idleSlotSinceMs = 0L;
                        return;
                    }
                    if (tryPlaceCrystalOnCrosshair(mc, bhr, nowMs)) {
                        state = State.PLACE_CRYSTAL;
                    }
                    idleSlotSinceMs = 0L;
                    headBobIdleSinceMs = 0L;
                    return;
                }
            }
        }

        handleIdleTick(mc, nowMs);
    }

    protected void handleIdleTick(Minecraft mc, long nowMs) {
        state = State.IDLE;
        activeCrystalIntent = false;
        clearPendingAim();
        if (savedHotbarSlot != -1) {
            if (idleSlotSinceMs == 0L) {
                idleSlotSinceMs = nowMs;
            } else if ((nowMs - idleSlotSinceMs) >= 200L) {
                restoreSavedSlot(mc);
                idleSlotSinceMs = 0L;
            }
        }
        if (headBobActive) {
            if (headBobIdleSinceMs == 0L) {
                headBobIdleSinceMs = nowMs;
            } else if ((nowMs - headBobIdleSinceMs) >= 100L) {
                releaseSilentRotation();
                headBobIdleSinceMs = 0L;
            }
        }
    }

    protected boolean hasActiveHitCrystalCombo(Minecraft mc, long nowMs) {
        if (hitCrystalBasePos == null || hitCrystalTapsRemaining <= 0) {
            return false;
        }
        if ((nowMs - lastMeleeHitMs) > HIT_CRYSTAL_WINDOW_MS) {
            clearHitCrystalCombo();
            return false;
        }
        double maxRange = getEffectivePlaceRange();
        if (distanceToBoxSq(mc.player.getEyePosition(1.0F), new AABB(hitCrystalBasePos)) > (maxRange * maxRange)) {
            clearHitCrystalCombo();
            return false;
        }
        return true;
    }

    protected boolean tickHitCrystalCombo(Minecraft mc, long nowMs) {
        Entity rawTarget = mc.level.getEntity(lastMeleeHitEntityId);
        LivingEntity comboTarget = rawTarget instanceof LivingEntity l && isValidCombatEnemy(mc, l) ? l : null;
        if (comboTarget == null) {
            clearHitCrystalCombo();
            return false;
        }

        MaceTarget.ActionManager actionMgr = MaceTarget.ActionManager.getInstance();

        if (!isValidCrystalBaseBlock(mc, hitCrystalBasePos)) {
            if (hitCrystalObbyPlacedThisCombo
                    || !mc.level.getBlockState(hitCrystalBasePos).canBeReplaced()
                    || isBlockOccupiedForObsidian(mc, hitCrystalBasePos, comboTarget)) {
                clearHitCrystalCombo();
                return false;
            }
            Vec3 plannedCrystalBlast = new Vec3(
                    hitCrystalBasePos.getX() + 0.5D,
                    hitCrystalBasePos.getY() + 1.0D,
                    hitCrystalBasePos.getZ() + 0.5D
            );
            if (isBlockedByAntiSuicide(mc, plannedCrystalBlast)) {
                clearHitCrystalCombo();
                return false;
            }
            BlockHitResult supportHit = findObsidianPlaceHit(mc, hitCrystalBasePos);
            if (supportHit == null) {
                clearHitCrystalCombo();
                return false;
            }

            BlockHitResult verifiedHit = aimAndVerifyBlockFace(
                    mc, supportHit.getBlockPos(), supportHit.getDirection(), supportHit.getLocation(), comboTarget
            );
            if (verifiedHit == null) {
                if (pendingAimStartedTick > 0L && (clientTickCounter - pendingAimStartedTick) > 5L) {
                    clearHitCrystalCombo();
                    return false;
                }
                state = State.PLACE_OBSIDIAN;
                return true;
            }

            if (!actionMgr.canInteractThisTick()) {
                return true;
            }
            InteractionHand obbyHand = resolveItemHand(mc, Items.OBSIDIAN);
            if (obbyHand == null) {
                clearHitCrystalCombo();
                return false;
            }

            aimSilentlyAt(mc, verifiedHit.getLocation(), comboTarget);
            InteractionResult res = mc.gameMode.useItemOn(mc.player, obbyHand, verifiedHit);
            actionMgr.markInteractedThisTick();
            hitCrystalObbyPlacedThisCombo = true;
            clearPendingAim();
            if (res != InteractionResult.PASS && res != InteractionResult.FAIL) {
                mc.player.swing(obbyHand);
                state = State.PLACE_CRYSTAL;
                return true;
            }
            clearHitCrystalCombo();
            return false;
        }

        EndCrystal standing = findCrystalAbove(mc, hitCrystalBasePos);
        if (standing != null) {
            boolean allowBurst = hitCrystalBurstBreakPending;
            if (tryBreakCrystal(mc, standing, allowBurst, true, nowMs)) {
                hitCrystalBurstBreakPending = false;
                hitCrystalTapsRemaining--;
                clearPendingAim();
                if (hitCrystalTapsRemaining <= 0) {
                    clearHitCrystalCombo();
                    restoreSavedSlot(mc);
                } else {
                    lastMeleeHitMs = nowMs;
                    state = State.PLACE_CRYSTAL;
                }
                return true;
            }
            return true;
        }

        if (canPlaceCrystalOn(mc, hitCrystalBasePos)) {
            Vec3 plannedBlast = new Vec3(
                    hitCrystalBasePos.getX() + 0.5D,
                    hitCrystalBasePos.getY() + 1.0D,
                    hitCrystalBasePos.getZ() + 0.5D
            );
            if (isBlockedByAntiSuicide(mc, plannedBlast)) {
                clearHitCrystalCombo();
                return false;
            }

            BlockHitResult crystalFace = findVisibleHitOnBlock(mc, hitCrystalBasePos);
            if (crystalFace == null) {
                clearHitCrystalCombo();
                return false;
            }

            BlockHitResult verifiedHit = aimAndVerifyBlockFace(
                    mc, crystalFace.getBlockPos(), crystalFace.getDirection(), crystalFace.getLocation(), comboTarget
            );
            if (verifiedHit == null) {
                if (pendingAimStartedTick > 0L && (clientTickCounter - pendingAimStartedTick) > 5L) {
                    clearHitCrystalCombo();
                    return false;
                }
                state = State.PLACE_CRYSTAL;
                return true;
            }

            if (nowMs < nextPlaceAllowedMs || !actionMgr.canInteractThisTick()) {
                aimSilentlyAt(mc, verifiedHit.getLocation(), comboTarget);
                return true;
            }

            InteractionHand crystalHand = resolveItemHand(mc, Items.END_CRYSTAL);
            if (crystalHand == null) {
                clearHitCrystalCombo();
                return false;
            }

            aimSilentlyAt(mc, verifiedHit.getLocation(), comboTarget);
            InteractionResult res = mc.gameMode.useItemOn(mc.player, crystalHand, verifiedHit);
            actionMgr.markInteractedThisTick();
            clearPendingAim();
            if (res != InteractionResult.PASS && res != InteractionResult.FAIL) {
                mc.player.swing(crystalHand);
                nextPlaceAllowedMs = nowMs + computeJitteredDelayMs(placeDelayMsSetting.getValue());
                state = State.BREAK_CRYSTAL;
                return true;
            }
            return true;
        }

        return false;
    }

    protected BlockHitResult aimAndVerifyBlockFace(
            Minecraft mc,
            BlockPos targetBlock,
            Direction expectedFace,
            Vec3 aimPoint,
            LivingEntity rotTarget
    ) {
        double placeRange = getEffectivePlaceRange();
        Vec3 eye = mc.player.getEyePosition(1.0F);
        boolean sameTarget = targetBlock.equals(pendingAimBlock) && expectedFace == pendingAimFace;

        Vec3 serverLook = getActiveServerLookVec(mc);
        BlockHitResult clip = mc.level.clip(new ClipContext(
                eye,
                eye.add(serverLook.scale(placeRange)),
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                mc.player
        ));
        boolean rayHitsTarget = clip.getType() == HitResult.Type.BLOCK
                && clip.getBlockPos().equals(targetBlock)
                && clip.getDirection() == expectedFace;

        if (rayHitsTarget && (!headBobActive || (sameTarget && clientTickCounter > pendingAimStartedTick))) {
            return clip;
        }

        if (!sameTarget) {
            pendingAimBlock = targetBlock;
            pendingAimFace = expectedFace;
            pendingAimStartedTick = clientTickCounter;
        }
        aimSilentlyAt(mc, aimPoint, rotTarget);
        return null;
    }

    protected BlockPos findHitCrystalBasePos(Minecraft mc, LivingEntity target) {
        double maxPlaceRange = getEffectivePlaceRange();
        double maxRangeSq = maxPlaceRange * maxPlaceRange;
        Vec3 eye = mc.player.getEyePosition(1.0F);
        BlockPos feet = target.blockPosition();

        double dx = target.getX() - mc.player.getX();
        double dz = target.getZ() - mc.player.getZ();
        double horiz = Math.hypot(dx, dz);
        double fx;
        double fz;
        if (horiz < 0.05D) {
            Vec3 look = mc.player.getLookAngle();
            double lh = Math.hypot(look.x, look.z);
            fx = lh > 1.0E-4D ? look.x / lh : 0.0D;
            fz = lh > 1.0E-4D ? look.z / lh : 1.0D;
        } else {
            fx = dx / horiz;
            fz = dz / horiz;
        }
        double rx = -fz;
        double rz = fx;
        Direction rightDir = Math.abs(rx) >= Math.abs(rz)
                ? (rx >= 0.0D ? Direction.EAST : Direction.WEST)
                : (rz >= 0.0D ? Direction.SOUTH : Direction.NORTH);
        Direction leftDir = rightDir.getOpposite();

        BlockPos[] lateralCandidates = {
                feet.relative(rightDir),
                feet.relative(leftDir),
                feet.relative(rightDir).below(),
                feet.relative(leftDir).below(),
                feet.relative(rightDir, 2),
                feet.relative(leftDir, 2)
        };

        BlockPos bestPos = null;
        double bestScore = Double.MAX_VALUE;
        boolean hasObby = mc.player.getMainHandItem().is(Items.OBSIDIAN)
                || mc.player.getOffhandItem().is(Items.OBSIDIAN)
                || (autoSwitchSetting.getValue() && findHotbarItem(mc, Items.OBSIDIAN) != -1);

        for (int i = 0; i < lateralCandidates.length; i++) {
            BlockPos pos = lateralCandidates[i];
            if (distanceToBoxSq(eye, new AABB(pos)) > maxRangeSq) {
                continue;
            }
            boolean alreadyBase = isValidCrystalBaseBlock(mc, pos);
            if (!alreadyBase) {
                if (!hasObby
                        || !mc.level.getBlockState(pos).canBeReplaced()
                        || isBlockOccupiedForObsidian(mc, pos, target)) {
                    continue;
                }
                if (findObsidianPlaceHit(mc, pos) == null) {
                    continue;
                }
            } else if (findVisibleHitOnBlock(mc, pos) == null) {
                continue;
            }
            BlockPos above = pos.above();
            if (!mc.level.getBlockState(above).isAir()) {
                continue;
            }
            AABB futureCrystalBox = new AABB(
                    above.getX() - 0.5D, above.getY(), above.getZ() - 0.5D,
                    above.getX() + 1.5D, above.getY() + 2.0D, above.getZ() + 1.5D
            );
            double breakRange = getEffectiveBreakRange();
            if (distanceToBoxSq(eye, futureCrystalBox) > (breakRange * breakRange)) {
                continue;
            }
            Vec3 blastOrigin = new Vec3(pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D);
            if (isBlockedByAntiSuicide(mc, blastOrigin)) {
                continue;
            }
            double distToTargetSq = Vec3.atCenterOf(pos).distanceToSqr(target.position());
            if (distToTargetSq > 12.25D) {
                continue;
            }
            double lateralTierPenalty = (i >= 4 ? 1.2D : (i >= 2 ? 0.45D : 0.0D));
            double score = distToTargetSq + lateralTierPenalty - (alreadyBase ? 1.5D : 0.0D);
            if (score < bestScore) {
                bestScore = score;
                bestPos = pos;
            }
        }
        return bestPos;
    }

    protected boolean isBlockOccupiedForObsidian(Minecraft mc, BlockPos pos, LivingEntity comboTarget) {
        AABB blockBox = new AABB(pos);
        AABB expanded = blockBox.inflate(0.08D, 0.02D, 0.08D);

        if (mc.player.getBoundingBox().inflate(0.12D, 0.05D, 0.12D).intersects(blockBox)) {
            return true;
        }

        if (comboTarget != null && comboTarget.isAlive()) {
            double dx = comboTarget.getX() - mc.player.getX();
            double dz = comboTarget.getZ() - mc.player.getZ();
            double horiz = Math.hypot(dx, dz);
            double kbX = horiz > 0.05D ? (dx / horiz) * 0.55D : 0.0D;
            double kbZ = horiz > 0.05D ? (dz / horiz) * 0.55D : 0.0D;
            AABB predictedEnemyBox = comboTarget.getBoundingBox()
                    .move(kbX, 0.0D, kbZ)
                    .inflate(0.12D, 0.05D, 0.12D);
            if (predictedEnemyBox.intersects(blockBox)
                    || comboTarget.getBoundingBox().inflate(0.10D, 0.04D, 0.10D).intersects(blockBox)) {
                return true;
            }
        }

        List<Entity> inside = mc.level.getEntities((Entity) null, expanded);
        for (Entity e : inside) {
            if (e != null && e.isAlive() && e.getId() != lastBrokenCrystalId
                    && (e.blocksBuilding || e instanceof LivingEntity)) {
                return true;
            }
        }
        return false;
    }

    protected BlockHitResult findObsidianPlaceHit(Minecraft mc, BlockPos targetPos) {
        Vec3 eye = mc.player.getEyePosition(1.0F);
        double maxPlaceRange = getEffectivePlaceRange();
        double maxPlaceRangeSq = maxPlaceRange * maxPlaceRange;

        for (Direction face : PLACE_FACES) {
            BlockPos neighbor = targetPos.relative(face);
            BlockState neighborState = mc.level.getBlockState(neighbor);
            if (neighborState.isAir()
                    || neighborState.canBeReplaced()
                    || !neighborState.getFluidState().isEmpty()) {
                continue;
            }
            Direction hitSide = face.getOpposite();
            Vec3 hitPos = Vec3.atCenterOf(neighbor).add(
                    hitSide.getStepX() * 0.5D,
                    hitSide.getStepY() * 0.5D,
                    hitSide.getStepZ() * 0.5D
            );
            double faceDot = (eye.x - hitPos.x) * hitSide.getStepX()
                    + (eye.y - hitPos.y) * hitSide.getStepY()
                    + (eye.z - hitPos.z) * hitSide.getStepZ();
            if (faceDot <= 0.02D || eye.distanceToSqr(hitPos) > maxPlaceRangeSq) {
                continue;
            }
            Vec3 rayDir = hitPos.subtract(eye).normalize();
            BlockHitResult sight = mc.level.clip(new ClipContext(
                    eye,
                    eye.add(rayDir.scale(maxPlaceRange)),
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    mc.player
            ));
            if (sight.getType() == HitResult.Type.BLOCK
                    && sight.getBlockPos().equals(neighbor)
                    && sight.getDirection() == hitSide) {
                return sight;
            }
        }
        return null;
    }

    protected BlockHitResult findVisibleHitOnBlock(Minecraft mc, BlockPos blockPos) {
        Vec3 eye = mc.player.getEyePosition(1.0F);
        double maxPlaceRange = getEffectivePlaceRange();
        double maxPlaceRangeSq = maxPlaceRange * maxPlaceRange;

        for (Direction side : CRYSTAL_CLICK_FACES) {
            Vec3 hitPos = Vec3.atCenterOf(blockPos).add(
                    side.getStepX() * 0.5D,
                    side.getStepY() * 0.5D,
                    side.getStepZ() * 0.5D
            );
            double faceDot = (eye.x - hitPos.x) * side.getStepX()
                    + (eye.y - hitPos.y) * side.getStepY()
                    + (eye.z - hitPos.z) * side.getStepZ();
            if (faceDot <= 0.02D || eye.distanceToSqr(hitPos) > maxPlaceRangeSq) {
                continue;
            }
            Vec3 rayDir = hitPos.subtract(eye).normalize();
            BlockHitResult sight = mc.level.clip(new ClipContext(
                    eye,
                    eye.add(rayDir.scale(maxPlaceRange)),
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    mc.player
            ));
            if (sight.getType() == HitResult.Type.BLOCK
                    && sight.getBlockPos().equals(blockPos)
                    && sight.getDirection() == side) {
                return sight;
            }
        }
        return null;
    }

    protected void updatePauseOnKillTracker(Minecraft mc, long nowMs) {
        for (Player player : mc.level.players()) {
            if (player == null || player == mc.player || isFriendlyPlayer(player) || AntiBot.shouldIgnore(player)) {
                continue;
            }
            if (mc.player.distanceToSqr(player) > 144.0D) {
                trackedEnemyAlive.remove(player.getId());
                continue;
            }
            boolean aliveNow = player.isAlive() && !player.isDeadOrDying() && player.getHealth() > 0.0F;
            Boolean wasAlive = trackedEnemyAlive.put(player.getId(), aliveNow);
            if (Boolean.TRUE.equals(wasAlive) && !aliveNow) {
                pauseUntilMs = nowMs + PAUSE_ON_KILL_MS;
            }
        }
    }

    protected boolean isDamageTickReady(Minecraft mc, EndCrystal crystal, boolean isHitCrystalFirstBurst) {
        if (!damageTickSetting.getValue() || isHitCrystalFirstBurst) {
            return true;
        }
        LivingEntity nearestEnemy = findNearestCombatEnemy(mc, crystal.position(), Math.max(6.0D, enemyRangeSetting.getValue()));
        if (nearestEnemy == null) {
            return !onlyNearEnemySetting.getValue();
        }
        return nearestEnemy.hurtTime <= 2;
    }

    protected LivingEntity findNearestCombatEnemy(Minecraft mc, Vec3 origin, double radius) {
        double maxSq = radius * radius;
        LivingEntity closest = null;
        double closestSq = maxSq;
        boolean includeMobs = targetMobsSetting.getValue();

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living)) {
                continue;
            }
            if (!includeMobs && !(living instanceof Avatar)) {
                continue;
            }
            if (!isValidCombatEnemy(mc, living)) {
                continue;
            }
            double dSq = living.position().distanceToSqr(origin);
            if (dSq <= closestSq) {
                closestSq = dSq;
                closest = living;
            }
        }
        return closest;
    }

    protected boolean isValidCombatEnemy(Minecraft mc, LivingEntity entity) {
        if (entity == null || mc == null || mc.player == null || entity == mc.player) {
            return false;
        }
        if (!entity.isAlive() || entity.isDeadOrDying() || entity.getHealth() <= 0.0F) {
            return false;
        }
        boolean singleplayer = mc.isLocalServer();
        if (entity instanceof ArmorStand || (!singleplayer && entity.isInvulnerable())) {
            return false;
        }
        if (entity instanceof Player player) {
            if (player.isSpectator()) {
                return false;
            }
            if (!singleplayer && (player.isCreative() || AntiBot.shouldIgnore(player))) {
                return false;
            }
            return !isFriendlyPlayer(player);
        }
        if (entity instanceof Avatar) {
            return true;
        }
        if (!targetMobsSetting.getValue()) {
            return false;
        }
        return entity instanceof Enemy
                || entity instanceof Mob
                || entity instanceof NeutralMob
                || entity instanceof Animal;
    }

    protected int countTotems(Minecraft mc) {
        if (mc == null || mc.player == null) {
            return 0;
        }
        int total = 0;
        ItemStack offhand = mc.player.getOffhandItem();
        if (!offhand.isEmpty() && offhand.is(Items.TOTEM_OF_UNDYING)) {
            total += offhand.getCount();
        }
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.is(Items.TOTEM_OF_UNDYING)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    protected boolean isBlockedByAntiSuicide(Minecraft mc, Vec3 blastOrigin) {
        if (!antiSuicideSetting.getValue() || mc == null || mc.player == null || mc.level == null) {
            return false;
        }
        int requiredTotems = Math.max(0, (int) Math.round(minTotemsSetting.getValue()));
        if (requiredTotems == 0 || countTotems(mc) >= requiredTotems) {
            return false;
        }

        double distSq = mc.player.position().distanceToSqr(blastOrigin);
        if (distSq > 36.0D) {
            return false;
        }

        float totalHp = mc.player.getHealth() + mc.player.getAbsorptionAmount();
        if (totalHp <= 10.0F) {
            return true;
        }

        if (blastOrigin.y >= mc.player.getY() - 0.35D && distSq <= 25.0D) {
            Vec3 feetPos = mc.player.position().add(0.0D, 0.2D, 0.0D);
            BlockHitResult clip = mc.level.clip(new ClipContext(
                    blastOrigin, feetPos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player
            ));
            if (clip.getType() == HitResult.Type.MISS) {
                return true;
            }
        }
        return false;
    }

    protected double getEffectivePlaceRange() {
        return Math.min(rangeSetting.getValue(), MAX_LEGAL_PLACE_RANGE);
    }

    protected double getEffectiveBreakRange() {
        return Math.min(rangeSetting.getValue(), MAX_LEGAL_BREAK_RANGE);
    }

    protected boolean isEnvironmentSafe(Minecraft mc) {
        if (mc.screen != null) {
            return false;
        }
        if (stopOnEatSetting.getValue() && isEatingOrDrinking(mc)) {
            return false;
        }
        return !mc.gameMode.isDestroying();
    }

    protected boolean isEatingOrDrinking(Minecraft mc) {
        if (!mc.player.isUsingItem()) {
            return false;
        }
        ItemStack useStack = mc.player.getUseItem();
        if (useStack.isEmpty()) {
            return false;
        }
        return useStack.has(DataComponents.FOOD)
                || useStack.is(Items.POTION)
                || useStack.is(Items.MILK_BUCKET)
                || useStack.is(Items.HONEY_BOTTLE);
    }

    protected boolean isActivationMet(Minecraft mc) {
        String mode = activationSetting.getValue();
        if ("Auto".equalsIgnoreCase(mode)) {
            return true;
        }
        if (mc.options == null) {
            return false;
        }
        if ("Hold Attack".equalsIgnoreCase(mode)) {
            return mc.options.keyAttack.isDown();
        }
        return mc.options.keyUse.isDown();
    }

    protected boolean wantsToBreakCrystal(Minecraft mc, EndCrystal crystal, long nowMs) {
        if (crystal == null || !crystal.isAlive()) {
            return false;
        }
        if (crystal.getId() == lastBrokenCrystalId && nowMs <= lastBrokenCrystalUntilMs) {
            return false;
        }
        double breakRange = getEffectiveBreakRange();
        if (distanceToBoxSq(mc.player.getEyePosition(1.0F), crystal.getBoundingBox()) > (breakRange * breakRange)) {
            return false;
        }
        return !isBlockedByAntiSuicide(mc, crystal.position());
    }

    protected boolean wantsToPlaceCrystal(Minecraft mc, BlockPos basePos) {
        double placeRange = getEffectivePlaceRange();
        if (distanceToBoxSq(mc.player.getEyePosition(1.0F), new AABB(basePos)) > (placeRange * placeRange)) {
            return false;
        }
        boolean hasCrystal = mc.player.getMainHandItem().is(Items.END_CRYSTAL)
                || mc.player.getOffhandItem().is(Items.END_CRYSTAL)
                || (autoSwitchSetting.getValue() && findHotbarItem(mc, Items.END_CRYSTAL) != -1);
        if (!hasCrystal) {
            return false;
        }
        Vec3 plannedBlast = new Vec3(basePos.getX() + 0.5D, basePos.getY() + 1.0D, basePos.getZ() + 0.5D);
        return !isBlockedByAntiSuicide(mc, plannedBlast);
    }

    protected boolean tryPlaceCrystalOnCrosshair(Minecraft mc, BlockHitResult bhr, long nowMs) {
        if (nowMs < nextPlaceAllowedMs) {
            return false;
        }
        MaceTarget.ActionManager actionMgr = MaceTarget.ActionManager.getInstance();
        if (!actionMgr.canInteractThisTick()) {
            return false;
        }

        double placeRange = getEffectivePlaceRange();
        Vec3 eye = mc.player.getEyePosition(1.0F);
        if (eye.distanceToSqr(bhr.getLocation()) > (placeRange * placeRange)) {
            return false;
        }

        Vec3 camLook = mc.player.getViewVector(1.0F);
        BlockHitResult verified = mc.level.clip(new ClipContext(
                eye,
                eye.add(camLook.scale(placeRange)),
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                mc.player
        ));
        if (verified.getType() != HitResult.Type.BLOCK
                || !verified.getBlockPos().equals(bhr.getBlockPos())
                || verified.getDirection() != bhr.getDirection()) {
            return false;
        }

        Vec3 plannedBlast = new Vec3(
                bhr.getBlockPos().getX() + 0.5D,
                bhr.getBlockPos().getY() + 1.0D,
                bhr.getBlockPos().getZ() + 0.5D
        );
        if (isBlockedByAntiSuicide(mc, plannedBlast)) {
            return false;
        }

        InteractionHand hand = resolveItemHand(mc, Items.END_CRYSTAL);
        if (hand == null) {
            return false;
        }

        InteractionResult result = mc.gameMode.useItemOn(mc.player, hand, verified);
        actionMgr.markInteractedThisTick();
        if (result != InteractionResult.PASS && result != InteractionResult.FAIL) {
            mc.player.swing(hand);
            nextPlaceAllowedMs = nowMs + computeJitteredDelayMs(placeDelayMsSetting.getValue());
            return true;
        }
        return false;
    }

    protected boolean tryBreakCrystal(
            Minecraft mc,
            EndCrystal crystal,
            boolean isHitCrystalFirstBurst,
            boolean allowSilentAlign,
            long nowMs
    ) {
        if (nowMs < nextBreakAllowedMs || crystal == null || !crystal.isAlive()) {
            return false;
        }
        if (crystal.getId() == lastBrokenCrystalId && nowMs <= lastBrokenCrystalUntilMs) {
            return false;
        }
        MaceTarget.ActionManager actionMgr = MaceTarget.ActionManager.getInstance();
        if (!actionMgr.canInteractThisTick()) {
            return false;
        }

        double breakRange = getEffectiveBreakRange();
        Vec3 eye = mc.player.getEyePosition(1.0F);
        if (distanceToBoxSq(eye, crystal.getBoundingBox()) > (breakRange * breakRange)) {
            return false;
        }
        if (isBlockedByAntiSuicide(mc, crystal.position())) {
            return false;
        }
        if (!isDamageTickReady(mc, crystal, isHitCrystalFirstBurst)) {
            return false;
        }

        Vec3 serverLook = getActiveServerLookVec(mc);
        boolean rayHitsCrystal = doesLookRayHitCrystal(eye, serverLook, crystal, breakRange + 0.2D);
        if (!rayHitsCrystal) {
            if (!allowSilentAlign) {
                return false;
            }
            Vec3 crystalCenter = crystal.getBoundingBox().getCenter();
            LivingEntity nearestEnemy = findNearestCombatEnemy(mc, crystalCenter, Math.max(6.0D, enemyRangeSetting.getValue()));
            if (pendingBreakCrystalId != crystal.getId()) {
                pendingBreakCrystalId = crystal.getId();
                pendingBreakAimTick = clientTickCounter;
            }
            aimSilentlyAt(mc, crystalCenter, nearestEnemy);
            return false;
        }

        if (pendingBreakCrystalId == crystal.getId() && clientTickCounter <= pendingBreakAimTick) {
            Vec3 crystalCenter = crystal.getBoundingBox().getCenter();
            LivingEntity nearestEnemy = findNearestCombatEnemy(mc, crystalCenter, Math.max(6.0D, enemyRangeSetting.getValue()));
            aimSilentlyAt(mc, crystalCenter, nearestEnemy);
            return false;
        }

        if (antiWeaknessSetting.getValue()
                && mc.player.hasEffect(MobEffects.WEAKNESS)
                && !isHoldingMeleeWeapon(mc)) {
            int weaponSlot = findHotbarMeleeWeapon(mc);
            if (weaponSlot != -1) {
                if (!actionMgr.canMutateHotbarSlotThisTick()) {
                    return false;
                }
                if (savedHotbarSlot == -1) {
                    savedHotbarSlot = mc.player.getInventory().getSelectedSlot();
                }
                mc.player.getInventory().setSelectedSlot(weaponSlot);
                actionMgr.markHotbarSlotMutated();
            }
        }

        if (headBobActive) {
            Vec3 crystalCenter = crystal.getBoundingBox().getCenter();
            LivingEntity nearestEnemy = findNearestCombatEnemy(mc, crystalCenter, Math.max(6.0D, enemyRangeSetting.getValue()));
            aimSilentlyAt(mc, crystalCenter, nearestEnemy);
        }

        mc.gameMode.attack(mc.player, crystal);
        actionMgr.markInteractedThisTick();
        mc.player.swing(InteractionHand.MAIN_HAND);
        nextBreakAllowedMs = nowMs + computeJitteredDelayMs(breakDelayMsSetting.getValue());
        pendingBreakCrystalId = -1;
        pendingBreakAimTick = -100L;

        if (crystalOptimizerSetting.getValue()) {
            lastBrokenCrystalId = crystal.getId();
            lastBrokenCrystalUntilMs = nowMs + OPTIMIZER_SUPPRESS_MS;
            mc.level.removeEntity(crystal.getId(), Entity.RemovalReason.KILLED);
        }

        return true;
    }

    protected Vec3 getActiveServerLookVec(Minecraft mc) {
        if (headBobActive && AngleConnection.INSTANCE.getCurrentAngle() != null) {
            return AngleConnection.INSTANCE.getCurrentAngle().toVector();
        }
        return mc.player.getViewVector(1.0F);
    }

    protected boolean doesLookRayHitCrystal(Vec3 eye, Vec3 lookVec, EndCrystal crystal, double range) {
        AABB box = crystal.getBoundingBox().inflate(0.1D);
        if (box.contains(eye)) {
            return true;
        }
        return box.clip(eye, eye.add(lookVec.scale(range))).isPresent();
    }

    protected void aimSilentlyAt(Minecraft mc, Vec3 aimPos, LivingEntity targetEntity) {
        if (mc.player == null || aimPos == null) {
            return;
        }
        if (!MaceTarget.ActionManager.getInstance().claimRotationThisTick(MaceTarget.ActionManager.PRIO_COMBAT_MID)) {
            return;
        }
        Vec3 eye = mc.player.getEyePosition(1.0F);
        double dx = aimPos.x - eye.x;
        double dy = aimPos.y - eye.y;
        double dz = aimPos.z - eye.z;
        double horiz = Math.hypot(dx, dz);
        float yaw = horiz < 0.001D ? mc.player.getYRot() : (float) Math.toDegrees(Math.atan2(-dx, dz));
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        float pitch = dist < 0.001D
                ? mc.player.getXRot()
                : (float) -Math.toDegrees(Math.asin(Mth.clamp(dy / dist, -1.0D, 1.0D)));

        Angle desired = new Angle(yaw, Mth.clamp(pitch, -89.5F, 89.5F)).adjustSensitivity();
        headBobActive = true;
        headBobIdleSinceMs = 0L;
        LivingEntity rotTarget = targetEntity != null ? targetEntity : mc.player;
        AngleConnection.INSTANCE.rotateTo(
                new Angle.VecRotation(desired, desired.toVector()),
                rotTarget,
                2,
                new AngleConfig(headBobConstructor, true, true),
                TaskPriority.HIGH_IMPORTANCE_2,
                this
        );
    }

    protected void releaseSilentRotation() {
        if (headBobActive) {
            AngleConnection.INSTANCE.startReturning();
            headBobActive = false;
        }
        prevHeadBobYawStep = 0.0F;
        prevHeadBobPitchStep = 0.0F;
    }

    protected InteractionHand resolveItemHand(Minecraft mc, Item item) {
        if (mc.player.getMainHandItem().is(item)) {
            return InteractionHand.MAIN_HAND;
        }
        if (mc.player.getOffhandItem().is(item)) {
            return InteractionHand.OFF_HAND;
        }
        if (!autoSwitchSetting.getValue()) {
            return null;
        }
        int slot = findHotbarItem(mc, item);
        if (slot == -1) {
            return null;
        }
        MaceTarget.ActionManager actionMgr = MaceTarget.ActionManager.getInstance();
        if (!actionMgr.canMutateHotbarSlotThisTick()) {
            return null;
        }
        if (savedHotbarSlot == -1) {
            savedHotbarSlot = mc.player.getInventory().getSelectedSlot();
        }
        mc.player.getInventory().setSelectedSlot(slot);
        actionMgr.markHotbarSlotMutated();
        return InteractionHand.MAIN_HAND;
    }

    protected boolean isValidCrystalBaseBlock(Minecraft mc, BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        return state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);
    }

    protected boolean canPlaceCrystalOn(Minecraft mc, BlockPos basePos) {
        BlockPos above = basePos.above();
        if (!mc.level.getBlockState(above).isAir()) {
            return false;
        }
        AABB clearance = new AABB(
                above.getX(), above.getY(), above.getZ(),
                above.getX() + 1.0D, above.getY() + 2.0D, above.getZ() + 1.0D
        );
        List<Entity> blocking = mc.level.getEntities((Entity) null, clearance);
        for (Entity e : blocking) {
            if (e != null && e.isAlive() && e.getId() != lastBrokenCrystalId) {
                return false;
            }
        }
        return true;
    }

    protected EndCrystal findCrystalAbove(Minecraft mc, BlockPos basePos) {
        BlockPos above = basePos.above();
        AABB box = new AABB(
                above.getX(), above.getY(), above.getZ(),
                above.getX() + 1.0D, above.getY() + 2.0D, above.getZ() + 1.0D
        );
        List<EndCrystal> crystals = mc.level.getEntitiesOfClass(EndCrystal.class, box);
        for (EndCrystal crystal : crystals) {
            if (crystal != null && crystal.isAlive() && crystal.getId() != lastBrokenCrystalId) {
                return crystal;
            }
        }
        return null;
    }

    protected double distanceToBoxSq(Vec3 eye, AABB box) {
        double cx = Mth.clamp(eye.x, box.minX, box.maxX);
        double cy = Mth.clamp(eye.y, box.minY, box.maxY);
        double cz = Mth.clamp(eye.z, box.minZ, box.maxZ);
        double dx = eye.x - cx;
        double dy = eye.y - cy;
        double dz = eye.z - cz;
        return dx * dx + dy * dy + dz * dz;
    }

    protected boolean isHoldingMeleeWeapon(Minecraft mc) {
        return isMeleeWeaponStack(mc.player.getMainHandItem());
    }

    protected boolean isMeleeWeaponStack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES)) {
            return true;
        }
        Item item = stack.getItem();
        if (item instanceof AxeItem || item instanceof TridentItem || item instanceof MaceItem) {
            return true;
        }
        try {
            if (stack.get(DataComponents.PIERCING_WEAPON) != null) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        Object key = BuiltInRegistries.ITEM.getKey(item);
        return key != null && key.toString().toLowerCase(Locale.ROOT).contains("spear");
    }

    protected int findHotbarMeleeWeapon(Minecraft mc) {
        int fallback = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!isMeleeWeaponStack(stack)) {
                continue;
            }
            if (stack.is(ItemTags.SWORDS)) {
                return i;
            }
            if (fallback == -1) {
                fallback = i;
            }
        }
        return fallback;
    }

    protected boolean isFriendlyPlayer(Player player) {
        return FriendManager.isFriend(player) || FriendUtils.isFriend(player.getName().getString());
    }

    protected int findHotbarItem(Minecraft mc, Item item) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.is(item)) {
                return i;
            }
        }
        return -1;
    }

    protected void restoreSavedSlot(Minecraft mc) {
        if (savedHotbarSlot >= 0 && savedHotbarSlot < 9 && mc != null && mc.player != null) {
            MaceTarget.ActionManager actionMgr = MaceTarget.ActionManager.getInstance();
            if (!actionMgr.canMutateHotbarSlotThisTick()) {
                return;
            }
            mc.player.getInventory().setSelectedSlot(savedHotbarSlot);
            actionMgr.markHotbarSlotMutated();
        }
        savedHotbarSlot = -1;
    }

    protected long computeJitteredDelayMs(double baseMs) {
        long base = Math.max(0L, Math.round(baseMs));
        long jitterMax = Math.max(0L, Math.round(delayRandomMsSetting.getValue()));
        if (jitterMax == 0L) {
            return base;
        }
        return base + ThreadLocalRandom.current().nextLong(jitterMax + 1L);
    }

    private final class CrystalHeadBobConstructor extends RotateConstructor {
        private CrystalHeadBobConstructor() {
            super("AutoCrystalHeadBob");
        }

        @Override
        public Angle limitAngleChange(Angle currentAngle, Angle targetAngle, Vec3 vec3d, Entity entity) {
            Angle delta = MathAngle.calculateDelta(currentAngle, targetAngle);
            double dist = Math.hypot(delta.getYaw(), delta.getPitch());
            if (dist <= 0.30D) {
                prevHeadBobYawStep *= 0.25F;
                prevHeadBobPitchStep *= 0.25F;
                return targetAngle.adjustSensitivity();
            }
            float rawYaw = Mth.clamp(delta.getYaw(), -55.0F, 55.0F);
            float rawPitch = Mth.clamp(delta.getPitch(), -45.0F, 45.0F);
            float blendedYaw = Mth.lerp(0.88F, prevHeadBobYawStep, rawYaw);
            float blendedPitch = Mth.lerp(0.88F, prevHeadBobPitchStep, rawPitch);
            if (Math.abs(blendedYaw) > Math.abs(delta.getYaw())) blendedYaw = delta.getYaw();
            if (Math.abs(blendedPitch) > Math.abs(delta.getPitch())) blendedPitch = delta.getPitch();
            prevHeadBobYawStep = blendedYaw;
            prevHeadBobPitchStep = blendedPitch;
            return new Angle(
                    currentAngle.getYaw() + blendedYaw,
                    Mth.clamp(currentAngle.getPitch() + blendedPitch, -89.5F, 89.5F)
            ).adjustSensitivity();
        }

        @Override
        public Vec3 randomValue() {
            return Vec3.ZERO;
        }
    }
}
