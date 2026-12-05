package attrium.ru.api.module.impl.combat;

import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.MultiModeSetting;
import attrium.ru.api.settings.impl.NumberSetting;
import attrium.ru.manager.FriendManager;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Reliable 1.21.11 Closet TriggerBot on START_CLIENT_TICK (PRIO_LOW synced below Crystal / Mace / Totem).
 * - Humanized Random Delay (ms), Hit Chance (%), Smart HurtTime, Smart Crits, and Shield Check.
 * - Delegates sprint resets cleanly to SprintReset and notifies AimAssist Click Sustain on every hit.
 */
public class TriggerBot extends Module {
    private static volatile TriggerBot instance;
    private static boolean tickHookRegistered = false;

    private final MultiModeSetting targets = register(new MultiModeSetting(
            "Targets",
            "Entity categories TriggerBot is allowed to attack.",
            new String[]{"Players", "Mobs", "Animals"},
            "Players"
    ));

    private final BooleanSetting weaponOnly = register(new BooleanSetting(
            "Weapon Only",
            "Only attack while holding a Sword, Axe, Trident, Spear, or Mace.",
            true
    ));

    private final BooleanSetting onlyOnClick = register(new BooleanSetting(
            "Only On Click",
            "Only trigger while holding the attack button (LMB).",
            false
    ));

    private final NumberSetting cooldownThreshold = register(new NumberSetting(
            "Cooldown %",
            "Minimum attack cooldown charge before swinging (85 - 100%).",
            94.0D, 85.0D, 100.0D, 1.0D
    ));

    private final NumberSetting randomDelayMs = register(new NumberSetting(
            "Random Delay (ms)",
            "Extra randomized reaction delay (0 - 80ms) after cooldown is ready.",
            25.0D, 0.0D, 80.0D, 5.0D
    ));

    private final NumberSetting hitChanceSetting = register(new NumberSetting(
            "Hit Chance (%)",
            "Probability to swing when a valid target is ready.",
            100.0D, 50.0D, 100.0D, 1.0D
    ));

    private final BooleanSetting smartCrits = register(new BooleanSetting(
            "Smart Crits",
            "Waits for falling crit frames when airborne unless the enemy is about to exit reach.",
            true
    ));

    private final BooleanSetting smartHurtTime = register(new BooleanSetting(
            "Smart HurtTime",
            "Skips swinging while the target is inside damage invulnerability frames.",
            true
    ));

    private final BooleanSetting shieldCheck = register(new BooleanSetting(
            "Shield Check",
            "Pauses attacks if the target is blocking toward you (bypassed when holding an Axe).",
            true
    ));

    private final BlockPos.MutableBlockPos cobwebProbePos = new BlockPos.MutableBlockPos();
    private int lastCobwebTick = -1;
    private boolean cachedInCobweb = false;
    private int lastAttackTick = -10;
    private long activationTimeMs = 0L;

    private int pendingTargetId = -1;
    private long pendingAttackReadyAtMs = 0L;
    private boolean pendingChancePassed = true;

    public TriggerBot() {
        super("TriggerBot", "Automatically attacks visible targets under your crosshair with humanized timing.", ModuleCategory.COMBAT);
        instance = this;
        registerTickHookOnce();
    }

    private static void registerTickHookOnce() {
        if (tickHookRegistered) {
            return;
        }
        tickHookRegistered = true;
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            TriggerBot mod = instance;
            if (mod != null) {
                mod.onPreMotionTick(client);
            }
        });
    }

    public static TriggerBot getInstance() {
        return instance;
    }

    public static boolean isResettingSprint() {
        return false;
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        activationTimeMs = System.currentTimeMillis();
        clearPendingAttack();
    }

    @Override
    protected void onDisable() {
        clearPendingAttack();
        super.onDisable();
    }

    // =========================================================================
    // StrikeManager Compatibility API
    // =========================================================================
    public long getAttackDelayMs() {
        return Math.round(randomDelayMs.getValue());
    }

    public boolean shouldPassHitChance() {
        double chance = hitChanceSetting.getValue();
        return chance >= 100.0D || ThreadLocalRandom.current().nextDouble(100.0D) < chance;
    }

    public boolean isResetSprintLegit() {
        return SprintReset.isStandaloneEnabled();
    }

    public boolean isOnlyCrits() {
        return Boolean.TRUE.equals(smartCrits.getValue());
    }

    public boolean isSmartCritsEnabled() {
        return Boolean.TRUE.equals(smartCrits.getValue());
    }

    public long getActivationTimeMs() {
        return activationTimeMs;
    }

    // =========================================================================
    // Main Pre-Motion Loop (START_CLIENT_TICK)
    // =========================================================================
    private void onPreMotionTick(Minecraft mc) {
        if (!isEnabled() || mc == null || mc.player == null || mc.level == null || mc.gameMode == null) {
            clearPendingAttack();
            return;
        }

        MaceTarget.ActionManager actionMgr = MaceTarget.ActionManager.getInstance();
        actionMgr.onPreTickRender(mc);

        // Priority strictly lower than AutoCrystal, AutoMace, AutoTotem, AutoPearlCatch, and ElytraHelper
        if (actionMgr.isHigherPriorityBusy(MaceTarget.ActionManager.PRIO_LOW)) {
            clearPendingAttack();
            return;
        }
        if (!actionMgr.isSafePreMotionTick() || !actionMgr.canInteractThisTick()) {
            return;
        }

        LocalPlayer player = mc.player;

        // 1. Environment & safety gates
        if (mc.screen != null
                || !player.isAlive()
                || player.isSpectator()
                || player.isUsingItem()
                || mc.gameMode.isDestroying()
                || isPlayerInCobweb(mc, player)) {
            clearPendingAttack();
            return;
        }

        if (Boolean.TRUE.equals(onlyOnClick.getValue()) && (mc.options == null || !mc.options.keyAttack.isDown())) {
            clearPendingAttack();
            return;
        }

        if (player.tickCount <= lastAttackTick) {
            return;
        }

        // 2. Held weapon filter
        ItemStack held = player.getMainHandItem();
        boolean holdingAxe = held.getItem() instanceof AxeItem;
        if (Boolean.TRUE.equals(weaponOnly.getValue()) && !isCombatWeapon(held)) {
            clearPendingAttack();
            return;
        }

        // 3. Vanilla crosshair EntityHitResult check
        HitResult hr = mc.hitResult;
        if (!(hr instanceof EntityHitResult entityHit)) {
            clearPendingAttack();
            return;
        }

        Entity rawTarget = entityHit.getEntity();
        if (!(rawTarget instanceof LivingEntity target) || !isValidTarget(player, target)) {
            clearPendingAttack();
            return;
        }

        // 4. Strict 3.0m reach + unobstructed block-clip check to the exact hit location
        Vec3 eyePos = player.getEyePosition(1.0F);
        Vec3 hitLoc = entityHit.getLocation();
        double hitDistSq = eyePos.distanceToSqr(hitLoc);
        if (hitDistSq > 9.0D || !hasClearSightToPoint(mc, player, eyePos, hitLoc)) {
            clearPendingAttack();
            return;
        }

        // 5. Smart HurtTime: avoid wasting cooldown on immune frames
        if (Boolean.TRUE.equals(smartHurtTime.getValue()) && target.hurtTime > 2) {
            return;
        }

        // 6. Shield Check (bypassed when holding an Axe)
        if (Boolean.TRUE.equals(shieldCheck.getValue()) && !holdingAxe && isTargetBlockingUs(player, target)) {
            return;
        }

        // 7. Cooldown readiness
        float minCharge = Mth.clamp(cooldownThreshold.getValue().floatValue() / 100.0F, 0.85F, 1.0F);
        if (player.getAttackStrengthScale(0.5F) < minCharge) {
            clearPendingAttack();
            return;
        }

        // 8. Smart Crits: wait for falling crit if airborne, unless enemy is near reach edge (> 2.65m)
        if (Boolean.TRUE.equals(smartCrits.getValue()) && hitDistSq < (2.65D * 2.65D) && shouldHoldForAirCrit(player)) {
            return;
        }

        // 9. Humanized reaction delay + Hit Chance roll (evaluated once per ready window)
        long nowMs = System.currentTimeMillis();
        if (pendingTargetId != target.getId()) {
            pendingTargetId = target.getId();
            long maxJitter = Math.max(0L, Math.round(randomDelayMs.getValue()));
            long jitter = maxJitter > 0L ? ThreadLocalRandom.current().nextLong(maxJitter + 1L) : 0L;
            pendingAttackReadyAtMs = nowMs + jitter;
            pendingChancePassed = shouldPassHitChance();
        }
        if (nowMs < pendingAttackReadyAtMs) {
            return;
        }
        if (!pendingChancePassed) {
            // Skip this swing cleanly and re-arm on next cooldown cycle
            lastAttackTick = player.tickCount + 3;
            clearPendingAttack();
            return;
        }

        // 10. Dispatch clean vanilla attack + swing + sync AimAssist & SprintReset
        mc.gameMode.attack(player, target);
        actionMgr.markInteractedThisTick();
        player.swing(InteractionHand.MAIN_HAND);
        lastAttackTick = player.tickCount;
        clearPendingAttack();

        AimAssist.notifyAttackStatic();
        if (SprintReset.isStandaloneEnabled()) {
            SprintReset.notifyHitTarget(target);
        }
    }

    private void clearPendingAttack() {
        pendingTargetId = -1;
        pendingAttackReadyAtMs = 0L;
        pendingChancePassed = true;
    }

    private boolean isCombatWeapon(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (stack.is(ItemTags.SWORDS)
                || stack.getItem() instanceof AxeItem
                || stack.getItem() instanceof MaceItem
                || stack.is(Items.MACE)
                || stack.getItem() instanceof TridentItem) {
            return true;
        }
        try {
            if (stack.get(DataComponents.PIERCING_WEAPON) != null) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        Object key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key != null && key.toString().toLowerCase(Locale.ROOT).contains("spear");
    }

    private boolean isValidTarget(LocalPlayer self, LivingEntity entity) {
        if (entity == null || entity == self || !entity.isAlive() || entity.getHealth() <= 0.0F) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean singleplayer = mc != null && mc.isLocalServer();
        if (entity instanceof ArmorStand || (!singleplayer && entity.isInvulnerable())) {
            return false;
        }
        if (FriendManager.isFriend(entity)) {
            return false;
        }
        if (entity instanceof Player p) {
            if (p.isSpectator()) {
                return false;
            }
            if (!singleplayer && (p.isCreative() || AntiBot.shouldIgnore(p))) {
                return false;
            }
            return targets.isSelected("Players");
        }
        if (entity instanceof Avatar) {
            return targets.isSelected("Players");
        }
        if (entity instanceof Animal) {
            return targets.isSelected("Animals");
        }
        if (entity instanceof Enemy || entity instanceof Mob || entity instanceof NeutralMob) {
            return targets.isSelected("Mobs");
        }
        return false;
    }

    private boolean hasClearSightToPoint(Minecraft mc, LocalPlayer player, Vec3 eyePos, Vec3 targetPoint) {
        BlockHitResult blockClip = mc.level.clip(new ClipContext(
                eyePos,
                targetPoint,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                player
        ));
        if (blockClip != null && blockClip.getType() == HitResult.Type.BLOCK) {
            double blockDistSq = blockClip.getLocation().distanceToSqr(eyePos);
            double targetDistSq = targetPoint.distanceToSqr(eyePos);
            return blockDistSq >= targetDistSq - 0.01D;
        }
        return true;
    }

    private static boolean shouldHoldForAirCrit(LocalPlayer player) {
        if (player.onGround()
                || player.isInWater()
                || player.isInLava()
                || player.onClimbable()
                || player.isPassenger()
                || player.isFallFlying()
                || player.hasEffect(MobEffects.BLINDNESS)) {
            return false;
        }
        return !(player.fallDistance > 0.0F && player.getDeltaMovement().y < -0.04D);
    }

    private static boolean isTargetBlockingUs(LocalPlayer self, LivingEntity target) {
        if (!(target instanceof Player tp) || !tp.isBlocking()) {
            return false;
        }
        Vec3 toSelf = self.position().subtract(tp.position());
        double horizSq = toSelf.x * toSelf.x + toSelf.z * toSelf.z;
        if (horizSq < 1.0e-5D) {
            return true;
        }
        Vec3 targetLook = tp.getViewVector(1.0F);
        double dot = (targetLook.x * toSelf.x + targetLook.z * toSelf.z) / Math.sqrt(horizSq);
        return dot > 0.0D;
    }

    private boolean isPlayerInCobweb(Minecraft mc, LocalPlayer player) {
        int tick = player.tickCount;
        if (tick == lastCobwebTick) {
            return cachedInCobweb;
        }
        lastCobwebTick = tick;
        AABB box = player.getBoundingBox();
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
                    if (mc.level.getBlockState(cobwebProbePos).is(Blocks.COBWEB)) {
                        cachedInCobweb = true;
                        return true;
                    }
                }
            }
        }
        cachedInCobweb = false;
        return false;
    }
}
