package attrium.ru.api.module.impl.combat;

import attrium.ru.api.events.annotation.SubscribeEvent;
import attrium.ru.api.events.impl.DrawEvent;
import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.module.impl.combat.aura.util.MathUtils;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.ModeSetting;
import attrium.ru.api.settings.impl.MultiModeSetting;
import attrium.ru.api.settings.impl.NumberSetting;
import attrium.ru.utils.repository.friend.FriendUtils;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Clean Closet AimAssist (1.21.11 GrimAC-safe, PRIO_LOW synced below Crystal / Mace / Totem).
 * - Click Aim + Click Sustain window so camera stays completely free outside combat.
 * - Separate Horizontal & Vertical speeds (Vertical = 0.0 for yaw-only tracking).
 * - Strafe Boost, Crosshair priority, GCD remainder quantization, and inner-hitbox stop.
 */
public class AimAssist extends Module {
    private static AimAssist instance;
    private static boolean attackHookRegistered = false;

    private final MultiModeSetting targetType = register(new MultiModeSetting(
            "Targets",
            "Entity categories Aim Assist can track.",
            new String[]{"Players", "Mobs", "Animals", "Friends"},
            "Players"
    ));

    private final BooleanSetting clickAimSetting = register(new BooleanSetting(
            "Click Aim",
            "Only assist aiming while holding attack or briefly after landing a hit.",
            true
    ));

    private final NumberSetting clickSustainMsSetting = register(new NumberSetting(
            "Click Sustain (ms)",
            "How long after a hit Aim Assist keeps tracking when Click Aim is enabled.",
            350.0D, 0.0D, 1000.0D, 25.0D
    ));

    private final NumberSetting distanceSetting = register(new NumberSetting(
            "Distance",
            "Maximum target tracking distance.",
            4.2D, 2.5D, 5.5D, 0.1D
    ));

    private final NumberSetting fovSetting = register(new NumberSetting(
            "FOV",
            "Maximum angle from crosshair to acquire targets.",
            110.0D, 20.0D, 180.0D, 1.0D
    ));

    private final NumberSetting horizSpeedSetting = register(new NumberSetting(
            "Horizontal Speed",
            "Yaw tracking speed.",
            4.5D, 0.5D, 10.0D, 0.1D
    ));

    private final NumberSetting vertSpeedSetting = register(new NumberSetting(
            "Vertical Speed",
            "Pitch tracking speed (set to 0.0 for horizontal-only aiming).",
            2.0D, 0.0D, 10.0D, 0.1D
    ));

    private final NumberSetting smoothnessSetting = register(new NumberSetting(
            "Smoothness",
            "Damping and smoothing factor for human-like cursor motion.",
            5.5D, 1.0D, 10.0D, 0.1D
    ));

    private final NumberSetting aimHeightSetting = register(new NumberSetting(
            "Aim Height",
            "Preferred vertical target height ratio on hitbox.",
            0.80D, 0.10D, 0.95D, 0.01D
    ));

    private final ModeSetting prioritySetting = register(new ModeSetting(
            "Priority",
            "How targets inside FOV are ranked.",
            "Crosshair",
            "Crosshair", "Distance", "Health"
    ));

    private final BooleanSetting strafeBoostSetting = register(new BooleanSetting(
            "Strafe Boost",
            "Increases horizontal tracking response during A/D strafe duels.",
            true
    ));

    private final BooleanSetting multipointSetting = register(new BooleanSetting(
            "Multipoint",
            "Smoothly shifts aim point inside the target hitbox.",
            true
    ));

    private final BooleanSetting microMovementsSetting = register(new BooleanSetting(
            "Micro Movements",
            "Adds subtle human-like micro-variance while pulling.",
            true
    ));

    private final BooleanSetting onlyWithWeaponSetting = register(new BooleanSetting(
            "Weapon Only",
            "Only aim while holding a melee weapon.",
            true
    ));

    private final BooleanSetting wallCheckSetting = register(new BooleanSetting(
            "Wall Check",
            "Never pull aim through solid blocks.",
            true
    ));

    private final BooleanSetting hitInvisibleSetting = register(new BooleanSetting(
            "Invisible",
            "Allow tracking invisible targets.",
            false
    ));

    private final BooleanSetting pauseOnActionsSetting = register(new BooleanSetting(
            "Pause On Actions",
            "Pause while breaking blocks, using/eating items, or inside menus.",
            true
    ));

    private Entity target;
    private long targetAcquiredAtMs;
    private long lastAttackMs;
    private long lastFrameNs;
    private long lastRenderAimNs;
    private double previousYawStep;
    private double previousPitchStep;
    private double aimYawVelocity;
    private double aimPitchVelocity;
    private double yawWavePhase;
    private double pitchWavePhase;
    private double yawWaveSpeed;
    private double pitchWaveSpeed;
    private double speedMultiplier = 1.0D;
    private double heightNoise;
    private long heightNoiseUpdatedAtMs;
    private double currentPointX;
    private double currentPointY;
    private double currentPointZ;
    private double nextPointX;
    private double nextPointY;
    private double nextPointZ;
    private long nextPointChangeAtMs;
    private double pointLerpSpeed = 0.04D;
    private double gcdYawRemainder;
    private double gcdPitchRemainder;
    private double solvedYaw;
    private double solvedPitch;
    private boolean crosshairInsideHitbox;

    public AimAssist() {
        super("Aim Assist", "Smooth closet aiming assistant synced below Crystal, Mace, and Totem.", ModuleCategory.COMBAT);
        clickSustainMsSetting.visibleWhen(clickAimSetting::getValue);
        instance = this;
        registerAttackHookOnce();
    }

    public static AimAssist getInstance() {
        return instance;
    }

    public void notifyAttack() {
        lastAttackMs = System.currentTimeMillis();
    }

    public static void notifyAttackStatic() {
        AimAssist mod = instance;
        if (mod != null) {
            mod.notifyAttack();
        }
    }

    private static void registerAttackHookOnce() {
        if (attackHookRegistered) {
            return;
        }
        attackHookRegistered = true;
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            AimAssist mod = instance;
            if (mod != null && world.isClientSide()) {
                mod.notifyAttack();
            }
            return InteractionResult.PASS;
        });
    }

    @Override
    protected void onEnable() {
        resetMotionState();
    }

    @Override
    protected void onDisable() {
        resetMotionState();
    }

    @Override
    public void onTick(Minecraft client) {
        long now = System.nanoTime();
        if (lastRenderAimNs == 0L || now - lastRenderAimNs > 75_000_000L) {
            updateSmoothAim(client);
        }
    }

    @SubscribeEvent
    private void onDraw(DrawEvent event) {
        if (event.getLayer() == DrawEvent.Layer.GAME) {
            lastRenderAimNs = System.nanoTime();
            updateSmoothAim(Minecraft.getInstance());
        }
    }

    private void updateSmoothAim(Minecraft client) {
        if (!isEnabled() || client == null || client.player == null || client.level == null) {
            resetMotionState();
            return;
        }

        // Priority strictly lower than AutoCrystal, AutoMace, AutoTotem, AutoPearlCatch, and ElytraHelper
        MaceTarget.ActionManager actionMgr = MaceTarget.ActionManager.getInstance();
        if (actionMgr.isHigherPriorityBusy(MaceTarget.ActionManager.PRIO_LOW)
                || !actionMgr.canClaimRotationThisTick(MaceTarget.ActionManager.PRIO_LOW)) {
            resetMotionState();
            return;
        }

        if (pauseOnActionsSetting.getValue()) {
            if (client.screen != null
                    || client.player.isUsingItem()
                    || (client.gameMode != null && client.gameMode.isDestroying())) {
                resetMotionState();
                return;
            }
        } else if (client.screen != null) {
            resetMotionState();
            return;
        }

        if (onlyWithWeaponSetting.getValue() && !isHoldingWeapon(client)) {
            resetMotionState();
            return;
        }

        if (clickAimSetting.getValue() && !isClickAimActive(client)) {
            resetMotionState();
            return;
        }

        long frameNs = System.nanoTime();
        double frameScale = lastFrameNs > 0L ? (frameNs - lastFrameNs) / 16_666_666.7D : 1.0D;
        frameScale = Mth.clamp(frameScale, 0.05D, 2.5D);
        lastFrameNs = frameNs;

        Entity selectedTarget = findTarget(client);
        if (selectedTarget == null) {
            if (target != null) {
                resetMotionState();
            }
            return;
        }

        if (selectedTarget != target) {
            target = selectedTarget;
            targetAcquiredAtMs = System.currentTimeMillis();
            randomizeProfile();
        }

        rotateSmoothToTarget(client, selectedTarget, frameScale);
    }

    private boolean isClickAimActive(Minecraft client) {
        if (client.options != null && client.options.keyAttack.isDown()) {
            lastAttackMs = System.currentTimeMillis();
            return true;
        }
        long sustain = Math.round(clickSustainMsSetting.getValue());
        return sustain > 0L && (System.currentTimeMillis() - lastAttackMs) <= sustain;
    }

    private void rotateSmoothToTarget(Minecraft client, Entity selectedTarget, double frameScale) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        boolean humanized = microMovementsSetting.getValue();
        long now = System.currentTimeMillis();

        if (humanized && now - heightNoiseUpdatedAtMs > random.nextLong(220L, 500L)) {
            heightNoise = Mth.clamp(heightNoise + random.nextDouble(-0.004D, 0.004D), -0.015D, 0.015D);
            heightNoiseUpdatedAtMs = now;
        }

        if (multipointSetting.getValue() && now >= nextPointChangeAtMs) {
            randomizePoint(random);
        }

        if (multipointSetting.getValue()) {
            double lerpSpeed = pointLerpSpeed + (humanized ? random.nextDouble(-0.001D, 0.001D) : 0.0D);
            currentPointX += (nextPointX - currentPointX) * lerpSpeed;
            currentPointY += (nextPointY - currentPointY) * lerpSpeed;
            currentPointZ += (nextPointZ - currentPointZ) * lerpSpeed;
        }

        calculateAccurateRotations(client, selectedTarget);
        if (crosshairInsideHitbox) {
            aimYawVelocity *= 0.25D;
            aimPitchVelocity *= 0.25D;
            previousYawStep *= 0.25D;
            previousPitchStep *= 0.25D;
            gcdYawRemainder *= 0.5D;
            gcdPitchRemainder *= 0.5D;
            return;
        }

        float currentYaw = client.player.getYRot();
        float currentPitch = client.player.getXRot();
        double vertSpeedBase = vertSpeedSetting.getValue();
        boolean yawOnly = vertSpeedBase <= 0.01D;

        double yawDelta = Mth.wrapDegrees(solvedYaw - currentYaw);
        double pitchDelta = solvedPitch - currentPitch;
        double effectivePitchDelta = yawOnly ? 0.0D : pitchDelta;

        double deltaLength = yawOnly
                ? Math.abs(yawDelta)
                : Math.hypot(yawDelta, effectivePitchDelta);
        if (deltaLength < 0.08D) {
            aimYawVelocity *= 0.30D;
            aimPitchVelocity *= 0.30D;
            return;
        }

        double strafeMult = 1.0D;
        if (strafeBoostSetting.getValue() && isStrafeDuelActive(client, selectedTarget)) {
            strafeMult = 1.28D;
        }

        double hSpeed = horizSpeedSetting.getValue() * (humanized ? speedMultiplier : 1.0D) * strafeMult;
        double vSpeed = vertSpeedBase * (humanized ? speedMultiplier : 1.0D);
        double smoothness = Mth.clamp((smoothnessSetting.getValue() - 1.0D) / 9.0D, 0.0D, 1.0D);
        double distanceResponse = Mth.clamp(deltaLength / 26.0D, 0.14D, 1.0D);
        double hermite = distanceResponse * distanceResponse * (3.0D - 2.0D * distanceResponse);
        double warmup = Mth.clamp((now - targetAcquiredAtMs) / 110.0D, 0.38D, 1.0D);

        double yawStiffness = (0.022D + hSpeed * 0.0054D) * warmup * (0.45D + 0.55D * hermite) * (1.0D - smoothness * 0.24D);
        double pitchStiffness = (0.020D + vSpeed * 0.0050D) * warmup * (0.45D + 0.55D * hermite) * (1.0D - smoothness * 0.24D);
        double damping = (humanized ? 0.72D : 0.76D) - smoothness * 0.04D;
        double maxYawSpeed = (0.85D + hSpeed * 0.72D) * (0.50D + 0.50D * hermite) * (1.0D - smoothness * 0.08D);
        double maxPitchSpeed = (0.55D + vSpeed * 0.52D) * (0.50D + 0.50D * hermite) * (1.0D - smoothness * 0.08D);

        aimYawVelocity = Mth.clamp((aimYawVelocity + yawDelta * yawStiffness * frameScale) * damping, -maxYawSpeed, maxYawSpeed);
        aimPitchVelocity = yawOnly
                ? 0.0D
                : Mth.clamp((aimPitchVelocity + effectivePitchDelta * pitchStiffness * frameScale) * damping, -maxPitchSpeed, maxPitchSpeed);

        if (Math.abs(yawDelta) < 0.9D) {
            aimYawVelocity *= 0.50D;
        }
        if (Math.abs(effectivePitchDelta) < 0.9D) {
            aimPitchVelocity *= 0.50D;
        }

        double yawStep = aimYawVelocity;
        double pitchStep = aimPitchVelocity;

        if (humanized && deltaLength > 1.5D) {
            yawWavePhase += yawWaveSpeed * 0.35D;
            pitchWavePhase += pitchWaveSpeed * 0.35D;
            double microScale = (1.0D - smoothness * 0.85D) * 0.65D;
            yawStep += Math.sin(yawWavePhase) * 0.008D * microScale;
            if (!yawOnly) {
                pitchStep += Math.cos(pitchWavePhase) * 0.005D * microScale;
            }
        }

        double stepResponse = Mth.clamp(0.70D - smoothness * 0.22D + distanceResponse * 0.20D, 0.25D, 0.90D);
        yawStep = clampToRemaining(smoothStep(previousYawStep, yawStep, stepResponse), yawDelta);
        pitchStep = yawOnly ? 0.0D : clampToRemaining(smoothStep(previousPitchStep, pitchStep, stepResponse), effectivePitchDelta);

        previousYawStep = yawStep;
        previousPitchStep = pitchStep;

        if (Math.abs(yawStep) < 0.002D && Math.abs(pitchStep) < 0.002D) {
            return;
        }

        double gcd = MathUtils.computeGcd();
        float appliedYawDelta;
        float appliedPitchDelta;
        if (gcd > 1.0E-5D) {
            double totalYaw = yawStep + gcdYawRemainder;
            double totalPitch = pitchStep + gcdPitchRemainder;
            long yawSteps = Math.round(totalYaw / gcd);
            long pitchSteps = yawOnly ? 0L : Math.round(totalPitch / gcd);
            appliedYawDelta = (float) (yawSteps * gcd);
            appliedPitchDelta = (float) (pitchSteps * gcd);
            gcdYawRemainder = Mth.clamp(totalYaw - appliedYawDelta, -gcd, gcd);
            gcdPitchRemainder = yawOnly ? 0.0D : Mth.clamp(totalPitch - appliedPitchDelta, -gcd, gcd);
        } else {
            appliedYawDelta = (float) yawStep;
            appliedPitchDelta = yawOnly ? 0.0F : (float) pitchStep;
        }

        if (appliedYawDelta == 0.0F && appliedPitchDelta == 0.0F) {
            return;
        }

        MaceTarget.ActionManager.getInstance().claimRotationThisTick(MaceTarget.ActionManager.PRIO_LOW);
        client.player.setYRot(currentYaw + appliedYawDelta);
        if (!yawOnly) {
            client.player.setXRot(Mth.clamp(currentPitch + appliedPitchDelta, -89.5F, 89.5F));
        }
    }

    private boolean isStrafeDuelActive(Minecraft client, Entity entity) {
        if (client.options != null && (client.options.keyLeft.isDown() || client.options.keyRight.isDown())) {
            return true;
        }
        double tvx = entity.getX() - entity.xo;
        double tvz = entity.getZ() - entity.zo;
        return (tvx * tvx + tvz * tvz) > 0.015D;
    }

    private Entity findTarget(Minecraft client) {
        Entity lockedTarget = (target instanceof LivingEntity l && isStillValidLockedTarget(client, target, l)) ? target : null;

        double maxDistance = distanceSetting.getValue();
        double halfFov = fovSetting.getValue() / 2.0D;
        String prio = prioritySetting.getValue();
        Entity bestTarget = null;
        double bestScore = Double.MAX_VALUE;
        Vec3 eyePos = client.player.getEyePosition(1.0F);
        Vec3 lookVec = client.player.getLookAngle();

        double coarseMaxDistSq = (maxDistance + 2.5D) * (maxDistance + 2.5D);
        for (Entity entity : client.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity livingEntity)
                    || entity == client.player
                    || client.player.distanceToSqr(entity) > coarseMaxDistSq
                    || !isValidTarget(client, entity, livingEntity)) {
                continue;
            }

            double distance = eyePos.distanceTo(clampToBox(eyePos, entity.getBoundingBox()));
            if (distance > maxDistance) {
                continue;
            }

            if (wallCheckSetting.getValue() && isBlockedByWall(client, eyePos, getAimPoint(entity))) {
                continue;
            }

            double angleTo = getAngleTo(eyePos, lookVec, entity);
            if (angleTo > halfFov) {
                continue;
            }

            double score;
            if ("Health".equalsIgnoreCase(prio)) {
                score = livingEntity.getHealth() + angleTo * 0.05D;
            } else if ("Distance".equalsIgnoreCase(prio)) {
                score = distance * 1.2D + angleTo * 0.03D;
            } else {
                // Crosshair priority: strongly prefers whoever is closest to your crosshair
                score = angleTo + distance * 1.5D;
            }

            if (entity == lockedTarget) {
                score *= 0.80D;
            }
            if (score < bestScore) {
                bestScore = score;
                bestTarget = entity;
            }
        }

        return bestTarget;
    }

    private boolean isStillValidLockedTarget(Minecraft client, Entity entity, LivingEntity livingEntity) {
        if (!entity.isAlive() || !isValidTarget(client, entity, livingEntity)) {
            return false;
        }
        Vec3 eyePos = client.player.getEyePosition(1.0F);
        double distance = eyePos.distanceTo(clampToBox(eyePos, entity.getBoundingBox()));
        if (distance > distanceSetting.getValue()) {
            return false;
        }
        Vec3 lookVec = client.player.getLookAngle();
        if (getAngleTo(eyePos, lookVec, entity) > fovSetting.getValue() / 2.0D) {
            return false;
        }
        return !wallCheckSetting.getValue() || !isBlockedByWall(client, eyePos, getAimPoint(entity));
    }

    private boolean isValidTarget(Minecraft client, Entity entity, LivingEntity livingEntity) {
        if (client.player == null || entity == client.player || !entity.isAlive() || livingEntity.getHealth() <= 0.0F) {
            return false;
        }
        if (entity instanceof ArmorStand) {
            return false;
        }
        if (!hitInvisibleSetting.getValue() && livingEntity.isInvisible()) {
            return false;
        }
        boolean singleplayer = client.isLocalServer();
        if (entity instanceof Player player) {
            if (player.isSpectator()) {
                return false;
            }
            if (!singleplayer && (player.isCreative() || AntiBot.shouldIgnore(player))) {
                return false;
            }
            if (FriendUtils.isFriend(player.getName().getString())) {
                return targetType.isSelected("Friends");
            }
            return targetType.isSelected("Players");
        }
        if (entity instanceof Avatar) {
            if (!singleplayer && entity.isInvulnerable()) {
                return false;
            }
            return targetType.isSelected("Players");
        }
        if (entity instanceof Animal) {
            return targetType.isSelected("Animals");
        }
        if (entity instanceof Mob) {
            return targetType.isSelected("Mobs");
        }
        return false;
    }

    private Vec3 getAimPoint(Entity entity) {
        return entity.position().add(0.0D, entity.getBbHeight() * aimHeightSetting.getValue(), 0.0D);
    }

    private double getAngleTo(Vec3 eyePos, Vec3 lookVec, Entity entity) {
        Vec3 targetVec = getAimPoint(entity).subtract(eyePos);
        double length = targetVec.length();
        if (length < 0.001D) {
            return 0.0D;
        }
        targetVec = targetVec.scale(1.0D / length);
        double dot = lookVec.x * targetVec.x + lookVec.y * targetVec.y + lookVec.z * targetVec.z;
        return Math.toDegrees(Math.acos(Mth.clamp(dot, -1.0D, 1.0D)));
    }

    private void calculateAccurateRotations(Minecraft client, Entity entity) {
        Vec3 eyePos = client.player.getEyePosition(1.0F);
        Vec3 lookVec = client.player.getLookAngle();
        double vx = entity.getX() - entity.xo;
        double vy = entity.getY() - entity.yo;
        double vz = entity.getZ() - entity.zo;
        AABB ledBox = entity.getBoundingBox().move(vx * 0.45D, vy * 0.20D, vz * 0.45D);

        // Inner hitbox deadzone: stop pulling once crosshair ray is cleanly inside
        AABB innerBox = ledBox.deflate(0.06D, 0.04D, 0.06D);
        Vec3 rayEnd = eyePos.add(lookVec.scale(distanceSetting.getValue() + 1.5D));
        crosshairInsideHitbox = innerBox.contains(eyePos) || innerBox.clip(eyePos, rayEnd).isPresent();

        boolean humanized = microMovementsSetting.getValue();
        double height = aimHeightSetting.getValue();
        double adjustedHeight = Mth.clamp(humanized ? height + heightNoise : height, 0.10D, 0.92D);

        double offsetX = 0.0D;
        double offsetY = 0.0D;
        double offsetZ = 0.0D;
        if (multipointSetting.getValue()) {
            double horizontalRadius = entity.getBbWidth() * 0.22D;
            offsetX = currentPointX * horizontalRadius;
            offsetY = currentPointY * 0.35D;
            offsetZ = currentPointZ * horizontalRadius;
        }

        Vec3 closestOnInner = clampToBox(eyePos, innerBox);
        double desiredY = Mth.lerp(Mth.clamp(adjustedHeight + offsetY, 0.08D, 0.94D), innerBox.minY, innerBox.maxY);
        Vec3 targetPoint = new Vec3(
                Mth.clamp(closestOnInner.x + offsetX, innerBox.minX, innerBox.maxX),
                Mth.lerp(0.35D, closestOnInner.y, desiredY),
                Mth.clamp(closestOnInner.z + offsetZ, innerBox.minZ, innerBox.maxZ)
        );

        double diffX = targetPoint.x - eyePos.x;
        double diffY = targetPoint.y - eyePos.y;
        double diffZ = targetPoint.z - eyePos.z;
        double horizontal = Math.hypot(diffX, diffZ);
        solvedYaw = horizontal < 0.001D ? client.player.getYRot() : Math.toDegrees(Math.atan2(-diffX, diffZ));
        double distance = Math.sqrt(diffX * diffX + diffY * diffY + diffZ * diffZ);
        solvedPitch = distance < 0.001D
                ? client.player.getXRot()
                : -Math.toDegrees(Math.asin(Mth.clamp(diffY / distance, -1.0D, 1.0D)));
    }

    private Vec3 clampToBox(Vec3 point, AABB box) {
        return new Vec3(
                Mth.clamp(point.x, box.minX, box.maxX),
                Mth.clamp(point.y, box.minY, box.maxY),
                Mth.clamp(point.z, box.minZ, box.maxZ)
        );
    }

    private void resetMotionState() {
        target = null;
        targetAcquiredAtMs = 0L;
        lastFrameNs = 0L;
        lastRenderAimNs = 0L;
        previousYawStep = 0.0D;
        previousPitchStep = 0.0D;
        aimYawVelocity = 0.0D;
        aimPitchVelocity = 0.0D;
        gcdYawRemainder = 0.0D;
        gcdPitchRemainder = 0.0D;
        crosshairInsideHitbox = false;
        currentPointX = 0.0D;
        currentPointY = 0.0D;
        currentPointZ = 0.0D;
        nextPointX = 0.0D;
        nextPointY = 0.0D;
        nextPointZ = 0.0D;
        nextPointChangeAtMs = 0L;
        randomizeProfile();
    }

    private void randomizeProfile() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        yawWavePhase = random.nextDouble(Math.PI * 2.0D);
        pitchWavePhase = random.nextDouble(Math.PI * 2.0D);
        yawWaveSpeed = random.nextDouble(0.08D, 0.22D);
        pitchWaveSpeed = random.nextDouble(0.06D, 0.18D);
        speedMultiplier = random.nextDouble(0.92D, 1.08D);
        heightNoise = random.nextDouble(-0.012D, 0.012D);
        heightNoiseUpdatedAtMs = System.currentTimeMillis();
        pointLerpSpeed = random.nextDouble(0.035D, 0.075D);
        randomizePoint(random);
    }

    private void randomizePoint(ThreadLocalRandom random) {
        nextPointX = random.nextDouble(-0.20D, 0.20D);
        nextPointY = random.nextDouble(-0.08D, 0.08D);
        nextPointZ = random.nextDouble(-0.20D, 0.20D);
        nextPointChangeAtMs = System.currentTimeMillis() + random.nextLong(650L, 1600L);
        pointLerpSpeed = random.nextDouble(0.015D, 0.035D);
    }

    private boolean isHoldingWeapon(Minecraft client) {
        if (client.player == null) {
            return false;
        }
        ItemStack stack = client.player.getMainHandItem();
        if (stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        if (item == Items.WOODEN_SWORD
                || item == Items.STONE_SWORD
                || item == Items.IRON_SWORD
                || item == Items.GOLDEN_SWORD
                || item == Items.DIAMOND_SWORD
                || item == Items.NETHERITE_SWORD
                || item instanceof AxeItem
                || item instanceof TridentItem
                || item instanceof MaceItem) {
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

    private boolean isBlockedByWall(Minecraft client, Vec3 from, Vec3 to) {
        if (client.level == null) {
            return false;
        }
        BlockHitResult hitResult = client.level.clip(new ClipContext(
                from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, client.player
        ));
        if (hitResult.getType() == HitResult.Type.MISS) {
            return false;
        }
        BlockState state = client.level.getBlockState(hitResult.getBlockPos());
        return state.isCollisionShapeFullBlock(client.level, hitResult.getBlockPos()) && state.isSolidRender();
    }

    private double smoothStep(double previousValue, double targetValue, double response) {
        double clampedResponse = Mth.clamp(response, 0.05D, 1.0D);
        return previousValue + (targetValue - previousValue) * clampedResponse;
    }

    private double clampToRemaining(double step, double remaining) {
        return Math.abs(step) > Math.abs(remaining) ? remaining : step;
    }
}
