package attrium.ru.api.module.impl.visual;

import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.ModeSetting;
import attrium.ru.api.settings.impl.NumberSetting;
import attrium.ru.manager.ClientThemeManager;
import attrium.ru.utils.render.AnimationUtil;

/**
 * Trails V2 — Smooth Hardware-Rotated Vector Ribbons + Live Dynamic FOV Sync.
 *
 * Uses GuiGraphics.pose().rotate(angle) for silky, gap-free tapering ribbons
 * (only 2-3 draw calls per segment, zero pixel staircases, zero heap allocations).
 */
public class TrailsModule extends Module {
    private static volatile TrailsModule instance;

    private final ModeSetting style = register(new ModeSetting(
            "Style",
            "Visual style of the movement trail.",
            "Neon Ribbon",
            "Neon Ribbon", "Dual Helix", "Glowing Orbs", "Elytra Spark"
    ));

    private final ModeSetting colorMode = register(new ModeSetting(
            "Color Mode",
            "Color palette for the trail.",
            "Theme Accent",
            "Theme Accent", "Cyan-Blue Wave", "Sunset Gold", "Sakura Pink", "Rainbow"
    ));

    private final NumberSetting trailLength = register(new NumberSetting(
            "Trail Length",
            "Lifetime of trail nodes in seconds (0.3 - 2.0).",
            0.85D, 0.30D, 2.00D, 0.05D
    ));

    private final BooleanSetting firstPerson = register(new BooleanSetting(
            "First Person",
            "Also show trail while in first-person view.",
            false
    ));

    private final BooleanSetting elytraBoost = register(new BooleanSetting(
            "Elytra Boost",
            "Intensifies trail glow while gliding with Elytra.",
            true
    ));

    private static final int MAX_NODES = 128;
    private final double[] nodeX = new double[MAX_NODES];
    private final double[] nodeY = new double[MAX_NODES];
    private final double[] nodeZ = new double[MAX_NODES];
    private final long[] nodeBornMs = new long[MAX_NODES];
    private final float[] nodeSpeed = new float[MAX_NODES];
    private final float[] nodePhase = new float[MAX_NODES];
    private int head = 0;
    private int count = 0;

    private double lastSampleX, lastSampleY, lastSampleZ;
    private long lastFrameNanos = 0L;
    private float phaseClock = 0.0F;
    private Object lastWorldRef = null;

    private static final Matrix4f PROJ_MAT = new Matrix4f();
    private static final Matrix4f VIEW_MAT = new Matrix4f();
    private static final Matrix4f MVP_MAT = new Matrix4f();
    private static final Vector4f VEC4 = new Vector4f();
    private final float[] ptA = new float[3];
    private final float[] ptB = new float[3];

    public TrailsModule() {
        super("Trails", "Silky hardware-rotated neon ribbons, dual helix, and glowing motes behind your player", ModuleCategory.VISUAL);
        instance = this;
    }

    public static TrailsModule getInstance() {
        return instance;
    }

    public static boolean isActive() {
        TrailsModule mod = instance;
        return mod != null && mod.isEnabled();
    }

    public static void renderTrails(Minecraft mc, GuiGraphics g, float partialTick) {
        TrailsModule mod = instance;
        if (mod == null || !mod.isEnabled() || mc == null || mc.player == null || mc.level == null || g == null) {
            return;
        }
        mod.renderInternal(mc, g, partialTick);
    }

    @Override
    protected void onDisable() {
        count = 0;
        head = 0;
        super.onDisable();
    }

    private void renderInternal(Minecraft mc, GuiGraphics g, float partialTick) {
        if (mc.level != lastWorldRef) {
            lastWorldRef = mc.level;
            count = 0;
            head = 0;
        }

        long nowNs = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0.016F : AnimationUtil.clampDelta((nowNs - lastFrameNanos) * 1.0e-9F);
        lastFrameNanos = nowNs;
        phaseClock += dt * 5.2F;
        if (phaseClock > 6283.0F) phaseClock -= 6283.0F;

        long nowMs = System.currentTimeMillis();
        long lifeMs = Math.round(Mth.clamp(trailLength.getValue().doubleValue(), 0.30D, 2.00D) * 1000.0D);

        double px = Mth.lerp(partialTick, mc.player.xo, mc.player.getX());
        double py = Mth.lerp(partialTick, mc.player.yo, mc.player.getY()) + 0.14D;
        double pz = Mth.lerp(partialTick, mc.player.zo, mc.player.getZ());

        boolean gliding = mc.player.isFallFlying();
        if (gliding && Boolean.TRUE.equals(elytraBoost.getValue())) {
            py += 0.35D;
        }

        if (count == 0) {
            pushNode(px, py, pz, nowMs, 0.5F);
        } else {
            double dx = px - lastSampleX;
            double dy = py - lastSampleY;
            double dz = pz - lastSampleZ;
            double distSq = dx * dx + dy * dy + dz * dz;
            double minStepSq = gliding ? 0.055D : 0.045D;
            if (distSq >= minStepSq) {
                if (distSq > 64.0D) {
                    count = 0;
                    head = 0;
                }
                float spd = Mth.clamp((float) Math.sqrt(distSq) * 3.0F, 0.3F, 2.4F);
                pushNode(px, py, pz, nowMs, spd);
            }
        }

        if (count < 2) {
            return;
        }

        if (!Boolean.TRUE.equals(firstPerson.getValue())
                && mc.options != null
                && mc.options.getCameraType() == CameraType.FIRST_PERSON) {
            return;
        }

        Camera cam = mc.gameRenderer != null ? mc.gameRenderer.getMainCamera() : null;
        if (cam == null || mc.getWindow() == null) {
            return;
        }
        Vec3 camPos = cam.position();
        float pitch = cam.xRot();
        float yaw = cam.yRot();

        int fbW = Math.max(1, mc.getWindow().getWidth());
        int fbH = Math.max(1, mc.getWindow().getHeight());
        float guiW = (float) mc.getWindow().getGuiScaledWidth();
        float guiH = (float) mc.getWindow().getGuiScaledHeight();
        float aspect = (float) fbW / (float) fbH;
        double liveFov = BlockOverlayModule.resolveLiveDynamicFov(mc, cam, partialTick);

        PROJ_MAT.identity().setPerspective((float) Math.toRadians(liveFov), aspect, 0.05F, 512.0F);
        VIEW_MAT.identity()
                .rotateX((float) Math.toRadians(pitch))
                .rotateY((float) Math.toRadians(yaw + 180.0F));
        PROJ_MAT.mul(VIEW_MAT, MVP_MAT);

        String st = style.getValue();
        if ("Dual Helix".equalsIgnoreCase(st)) {
            renderHelix(g, camPos, guiW, guiH, nowMs, lifeMs, 0.0F);
            renderHelix(g, camPos, guiW, guiH, nowMs, lifeMs, (float) Math.PI);
        } else if ("Glowing Orbs".equalsIgnoreCase(st)) {
            renderOrbs(g, camPos, guiW, guiH, nowMs, lifeMs);
        } else if ("Elytra Spark".equalsIgnoreCase(st)) {
            renderSparks(g, camPos, guiW, guiH, nowMs, lifeMs);
        } else {
            renderNeonRibbon(g, camPos, guiW, guiH, nowMs, lifeMs);
        }
    }

    private void pushNode(double x, double y, double z, long nowMs, float spd) {
        nodeX[head] = x;
        nodeY[head] = y;
        nodeZ[head] = z;
        nodeBornMs[head] = nowMs;
        nodeSpeed[head] = spd;
        nodePhase[head] = phaseClock;
        head = (head + 1) % MAX_NODES;
        if (count < MAX_NODES) {
            count++;
        }
        lastSampleX = x;
        lastSampleY = y;
        lastSampleZ = z;
    }

    private boolean projectPoint(double wx, double wy, double wz, Vec3 camPos, float guiW, float guiH, float[] outXYW) {
        VEC4.set((float) (wx - camPos.x), (float) (wy - camPos.y), (float) (wz - camPos.z), 1.0F);
        MVP_MAT.transform(VEC4);
        if (VEC4.w <= 0.08F) {
            return false;
        }
        float ndcX = VEC4.x / VEC4.w;
        float ndcY = VEC4.y / VEC4.w;
        if (ndcX < -1.35F || ndcX > 1.35F || ndcY < -1.35F || ndcY > 1.35F) {
            return false;
        }
        outXYW[0] = (ndcX * 0.5F + 0.5F) * guiW;
        outXYW[1] = (0.5F - ndcY * 0.5F) * guiH;
        outXYW[2] = VEC4.w;
        return true;
    }

    private void renderNeonRibbon(GuiGraphics g, Vec3 camPos, float guiW, float guiH, long nowMs, long lifeMs) {
        int startIdx = (head - count + MAX_NODES) % MAX_NODES;
        boolean hasPrev = false;

        for (int i = 0; i < count; i++) {
            int idx = (startIdx + i) % MAX_NODES;
            long age = nowMs - nodeBornMs[idx];
            if (age > lifeMs) {
                hasPrev = false;
                continue;
            }
            float lifeFrac = 1.0F - (float) age / (float) lifeMs;
            float smoothAlpha = lifeFrac * lifeFrac;
            if (!projectPoint(nodeX[idx], nodeY[idx], nodeZ[idx], camPos, guiW, guiH, ptB)) {
                hasPrev = false;
                continue;
            }
            if (hasPrev) {
                int segCol = resolveTrailColor(lifeFrac, i);
                int auraCol = AnimationUtil.withAlpha(AnimationUtil.withAlphaByte(segCol, 0x34), smoothAlpha);
                int coreCol = AnimationUtil.withAlpha(segCol, smoothAlpha * 0.92F);
                int hotCol = AnimationUtil.withAlpha(0xCCFFFFFF, smoothAlpha * 0.72F);
                int halfThickness = Math.max(1, Math.round(lifeFrac * 2.0F));
                drawVectorRibbonSegment(g, ptA[0], ptA[1], ptB[0], ptB[1], halfThickness, auraCol, coreCol, hotCol);
            }
            ptA[0] = ptB[0];
            ptA[1] = ptB[1];
            ptA[2] = ptB[2];
            hasPrev = true;
        }
    }

    private void renderHelix(GuiGraphics g, Vec3 camPos, float guiW, float guiH, long nowMs, long lifeMs, float phaseOffset) {
        int startIdx = (head - count + MAX_NODES) % MAX_NODES;
        boolean hasPrev = false;

        for (int i = 0; i < count; i++) {
            int idx = (startIdx + i) % MAX_NODES;
            long age = nowMs - nodeBornMs[idx];
            if (age > lifeMs) {
                hasPrev = false;
                continue;
            }
            float lifeFrac = 1.0F - (float) age / (float) lifeMs;
            float smoothAlpha = lifeFrac * lifeFrac;
            float ang = nodePhase[idx] + phaseOffset;
            double r = 0.30D * lifeFrac;
            double ox = Math.cos(ang) * r;
            double oz = Math.sin(ang) * r;
            double oy = 0.22D + Math.sin(ang * 0.5F) * 0.12D;

            if (!projectPoint(nodeX[idx] + ox, nodeY[idx] + oy, nodeZ[idx] + oz, camPos, guiW, guiH, ptB)) {
                hasPrev = false;
                continue;
            }
            if (hasPrev) {
                int segCol = resolveTrailColor(lifeFrac, i + (phaseOffset > 1.0F ? 16 : 0));
                int auraCol = AnimationUtil.withAlpha(AnimationUtil.withAlphaByte(segCol, 0x34), smoothAlpha);
                int coreCol = AnimationUtil.withAlpha(segCol, smoothAlpha * 0.90F);
                int hotCol = AnimationUtil.withAlpha(0xBBFFFFFF, smoothAlpha * 0.65F);
                drawVectorRibbonSegment(g, ptA[0], ptA[1], ptB[0], ptB[1], 1, auraCol, coreCol, hotCol);
            }
            ptA[0] = ptB[0];
            ptA[1] = ptB[1];
            hasPrev = true;
        }
    }

    private void renderOrbs(GuiGraphics g, Vec3 camPos, float guiW, float guiH, long nowMs, long lifeMs) {
        int startIdx = (head - count + MAX_NODES) % MAX_NODES;
        final float diagRot = 0.7853982F; // 45 degrees -> sleek diamond mote
        for (int i = 0; i < count; i += 2) {
            int idx = (startIdx + i) % MAX_NODES;
            long age = nowMs - nodeBornMs[idx];
            if (age > lifeMs) continue;

            float lifeFrac = 1.0F - (float) age / (float) lifeMs;
            float alpha = lifeFrac * lifeFrac;
            double floatY = (1.0F - lifeFrac) * 0.40D;

            if (!projectPoint(nodeX[idx], nodeY[idx] + floatY, nodeZ[idx], camPos, guiW, guiH, ptB)) {
                continue;
            }
            float distScale = Mth.clamp(5.0F / Math.max(1.5F, ptB[2]), 0.55F, 1.8F);
            int rad = Math.max(1, Math.round(lifeFrac * 2.2F * distScale));

            int col = resolveTrailColor(lifeFrac, i);
            int outerCol = AnimationUtil.withAlpha(AnimationUtil.withAlphaByte(col, 0x38), alpha);
            int midCol = AnimationUtil.withAlpha(col, alpha * 0.90F);
            int coreCol = AnimationUtil.withAlpha(0xEEFFFFFF, alpha);

            g.pose().pushMatrix();
            g.pose().translate(ptB[0], ptB[1]);
            g.pose().rotate(diagRot);
            g.fill(-rad - 1, -rad - 1, rad + 2, rad + 2, outerCol);
            g.fill(-rad, -rad, rad + 1, rad + 1, midCol);
            g.fill(0, 0, 1, 1, coreCol);
            g.pose().popMatrix();
        }
    }

    private void renderSparks(GuiGraphics g, Vec3 camPos, float guiW, float guiH, long nowMs, long lifeMs) {
        int startIdx = (head - count + MAX_NODES) % MAX_NODES;
        boolean hasPrev = false;
        for (int i = 0; i < count; i++) {
            int idx = (startIdx + i) % MAX_NODES;
            long age = nowMs - nodeBornMs[idx];
            if (age > lifeMs) {
                hasPrev = false;
                continue;
            }
            float lifeFrac = 1.0F - (float) age / (float) lifeMs;
            float alpha = lifeFrac * lifeFrac;
            float jitter = (1.0F - lifeFrac) * 0.28F;
            double jx = Math.sin(nodePhase[idx] * 2.3F) * jitter;
            double jy = Math.cos(nodePhase[idx] * 1.9F) * jitter * 0.55D;
            double jz = Math.cos(nodePhase[idx] * 2.7F) * jitter;

            if (!projectPoint(nodeX[idx] + jx, nodeY[idx] + jy, nodeZ[idx] + jz, camPos, guiW, guiH, ptB)) {
                hasPrev = false;
                continue;
            }
            if (hasPrev) {
                int col = resolveTrailColor(lifeFrac, i);
                int auraCol = AnimationUtil.withAlpha(AnimationUtil.withAlphaByte(col, 0x3E), alpha);
                int coreCol = AnimationUtil.withAlpha(col, alpha * 0.95F);
                int hotCol = AnimationUtil.withAlpha(0xEEFFFFFF, alpha * 0.85F);
                drawVectorRibbonSegment(g, ptA[0], ptA[1], ptB[0], ptB[1], 1, auraCol, coreCol, hotCol);
            }
            ptA[0] = ptB[0];
            ptA[1] = ptB[1];
            hasPrev = true;
        }
    }

    /**
     * Silky hardware-rotated vector ribbon segment (2-3 g.fill calls total, zero staircases).
     */
    private static void drawVectorRibbonSegment(GuiGraphics g, float x1, float y1, float x2, float y2, int halfT, int auraCol, int coreCol, int hotCol) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float distSq = dx * dx + dy * dy;
        if (distSq < 1.5F || distSq > 202500.0F) return;

        int len = Math.max(1, Math.round(Mth.sqrt(distSq)) + 1);
        float angle = (float) Math.atan2(dy, dx);

        g.pose().pushMatrix();
        g.pose().translate(x1, y1);
        g.pose().rotate(angle);
        if ((auraCol >>> 24) > 3) {
            g.fill(0, -halfT - 1, len, halfT + 2, auraCol);
        }
        if ((coreCol >>> 24) > 3) {
            g.fill(0, -halfT, len, halfT + 1, coreCol);
        }
        if ((hotCol >>> 24) > 3) {
            g.fill(0, 0, len, 1, hotCol);
        }
        g.pose().popMatrix();
    }

    private int resolveTrailColor(float lifeFrac, int index) {
        String cm = colorMode.getValue();
        if ("Cyan-Blue Wave".equalsIgnoreCase(cm)) {
            float w = 0.5F + 0.5F * (float) Math.sin(phaseClock * 0.35F - index * 0.14F);
            return AnimationUtil.lerpColor(0xFF00E5FF, 0xFF6366F1, w);
        }
        if ("Sunset Gold".equalsIgnoreCase(cm)) {
            return AnimationUtil.lerpColor(0xFFFF4D6D, 0xFFFFC857, lifeFrac);
        }
        if ("Sakura Pink".equalsIgnoreCase(cm)) {
            return AnimationUtil.lerpColor(0xFFA855F7, 0xFFF9A8D4, lifeFrac);
        }
        if ("Rainbow".equalsIgnoreCase(cm)) {
            float hue = ((phaseClock * 0.025F) + index * 0.015F) % 1.0F;
            return hsbToArgb(hue, 0.72F, 1.0F);
        }
        return AnimationUtil.lerpColor(ClientThemeManager.getAccentArgb(), 0xFFFFFFFF, lifeFrac * 0.25F);
    }

    private static int hsbToArgb(float hue, float sat, float bri) {
        float h = (hue - (float) Math.floor(hue)) * 6.0F;
        int sector = (int) h;
        float f = h - sector;
        float p = bri * (1.0F - sat);
        float q = bri * (1.0F - sat * f);
        float t = bri * (1.0F - sat * (1.0F - f));
        float r, g, b;
        switch (sector % 6) {
            case 0 -> { r = bri; g = t; b = p; }
            case 1 -> { r = q; g = bri; b = p; }
            case 2 -> { r = p; g = bri; b = t; }
            case 3 -> { r = p; g = q; b = bri; }
            case 4 -> { r = t; g = p; b = bri; }
            default -> { r = bri; g = p; b = q; }
        }
        return 0xFF000000
                | (Mth.clamp(Math.round(r * 255.0F), 0, 255) << 16)
                | (Mth.clamp(Math.round(g * 255.0F), 0, 255) << 8)
                | Mth.clamp(Math.round(b * 255.0F), 0, 255);
    }
}
