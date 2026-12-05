package attrium.ru.api.module.impl.visual;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.ModeSetting;
import attrium.ru.api.settings.impl.NumberSetting;
import attrium.ru.manager.ClientThemeManager;
import attrium.ru.utils.render.AnimationUtil;

import java.lang.reflect.Method;

/**
 * BlockOverlay V2 — Hardware-Rotated Vector Wireframe + Perspective Face Highlight.
 * Syncs live Dynamic FOV so the outline stays pixel-locked while sprinting,
 * and uses GPU-rotated GuiGraphics.pose() quads (~24 fills/frame, zero staircases).
 */
public class BlockOverlayModule extends Module {
    private static volatile BlockOverlayModule instance;

    private final ModeSetting style = register(new ModeSetting(
            "Style",
            "Visual outline style for the hovered block.",
            "Neon Pulse",
            "Neon Pulse", "Glow Wireframe", "Corners Only", "Filled Glass"
    ));

    private final ModeSetting colorMode = register(new ModeSetting(
            "Color Mode",
            "Color theme for the block overlay.",
            "Theme Accent",
            "Theme Accent", "Cyan-Blue Wave", "Pure White", "Rainbow"
    ));

    private final NumberSetting smoothSpeed = register(new NumberSetting(
            "Smooth Speed",
            "Glide interpolation speed when switching blocks (6 - 28).",
            18.0D, 6.0D, 28.0D, 1.0D
    ));

    private final NumberSetting fillOpacity = register(new NumberSetting(
            "Fill Opacity",
            "Translucent tint on the hovered 3D face (0.0 - 0.35).",
            0.14D, 0.00D, 0.35D, 0.02D
    ));

    private final BooleanSetting lineGlow = register(new BooleanSetting(
            "Line Glow",
            "Adds a subtle soft bloom behind every wireframe edge.",
            true
    ));

    private final BooleanSetting breathingPulse = register(new BooleanSetting(
            "Breathing Pulse",
            "Subtle sinusoidal pulse on the selected block.",
            true
    ));

    private double curMinX, curMinY, curMinZ, curMaxX, curMaxY, curMaxZ;
    private Direction hoveredFace = Direction.UP;
    private boolean hasBox = false;
    private float fadeAlpha = 0.0F;
    private long lastFrameNanos = 0L;
    private float animClock = 0.0F;

    private static final Matrix4f PROJ_MAT = new Matrix4f();
    private static final Matrix4f VIEW_MAT = new Matrix4f();
    private static final Matrix4f MVP_MAT = new Matrix4f();
    private static final Vector4f VEC4 = new Vector4f();
    private static final float[] CORNER_X = new float[8];
    private static final float[] CORNER_Y = new float[8];
    private static final boolean[] CORNER_OK = new boolean[8];

    // Cached GameRenderer.getFov reflection for exact Dynamic FOV sync
    private static boolean fovLookupDone = false;
    private static Method cachedGetFovMethod = null;

    private static final int[][] BOX_EDGES = new int[][]{
            {0, 1}, {1, 3}, {3, 2}, {2, 0},
            {4, 5}, {5, 7}, {7, 6}, {6, 4},
            {0, 4}, {1, 5}, {2, 6}, {3, 7}
    };

    // Corner indices for each Direction face (ordered around the quad perimeter)
    // Corner bitmask: bit0=maxX, bit1=maxZ, bit2=maxY
    private static final int[][] FACE_CORNERS = new int[][]{
            {0, 1, 3, 2}, // DOWN  (minY)
            {4, 5, 7, 6}, // UP    (maxY)
            {0, 1, 5, 4}, // NORTH (minZ)
            {2, 3, 7, 6}, // SOUTH (maxZ)
            {0, 2, 6, 4}, // WEST  (minX)
            {1, 3, 7, 5}  // EAST  (maxX)
    };

    public BlockOverlayModule() {
        super("BlockOverlay", "Smooth vector-rotated glowing outline & face highlight on hovered blocks", ModuleCategory.VISUAL);
        instance = this;
    }

    public static BlockOverlayModule getInstance() {
        return instance;
    }

    public static boolean isActive() {
        BlockOverlayModule mod = instance;
        return mod != null && mod.isEnabled();
    }

    public static void renderOverlay(Minecraft mc, GuiGraphics g, float partialTick) {
        BlockOverlayModule mod = instance;
        if (mod == null || !mod.isEnabled() || mc == null || mc.player == null || mc.level == null || g == null) {
            return;
        }
        mod.renderInternal(mc, g, partialTick);
    }

    public static double resolveLiveDynamicFov(Minecraft mc, Camera cam, float partialTick) {
        if (!fovLookupDone) {
            fovLookupDone = true;
            try {
                for (Method m : GameRenderer.class.getDeclaredMethods()) {
                    Class<?>[] pt = m.getParameterTypes();
                    if (pt.length == 3
                            && pt[0] == Camera.class
                            && pt[1] == float.class
                            && pt[2] == boolean.class
                            && (m.getReturnType() == float.class || m.getReturnType() == double.class)) {
                        m.setAccessible(true);
                        cachedGetFovMethod = m;
                        break;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (cachedGetFovMethod != null && mc.gameRenderer != null && cam != null) {
            try {
                Object val = cachedGetFovMethod.invoke(mc.gameRenderer, cam, partialTick, true);
                if (val instanceof Number n) {
                    double d = n.doubleValue();
                    if (d >= 20.0D && d <= 175.0D) {
                        return d;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        double baseFov = mc.options != null ? Mth.clamp(mc.options.fov().get(), 30.0D, 170.0D) : 70.0D;
        if (mc.player != null && mc.player.isSprinting()) {
            double scale = mc.options != null ? mc.options.fovEffectScale().get() : 1.0D;
            baseFov *= (1.0D + 0.10D * scale);
        }
        return Mth.clamp(baseFov, 25.0D, 175.0D);
    }

    private void renderInternal(Minecraft mc, GuiGraphics g, float partialTick) {
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0.016F : AnimationUtil.clampDelta((now - lastFrameNanos) * 1.0e-9F);
        lastFrameNanos = now;
        animClock += dt;
        if (animClock > 86400.0F) animClock -= 86400.0F;

        HitResult hr = mc.hitResult;
        boolean validHit = (hr != null && hr.getType() == HitResult.Type.BLOCK && hr instanceof BlockHitResult);
        float speed = Mth.clamp(smoothSpeed.getValue().floatValue(), 6.0F, 28.0F);

        if (validHit) {
            BlockHitResult bhr = (BlockHitResult) hr;
            BlockPos pos = bhr.getBlockPos();
            BlockState state = mc.level.getBlockState(pos);
            if (!state.isAir()) {
                hoveredFace = bhr.getDirection();
                VoxelShape shape = state.getShape(mc.level, pos);
                AABB local = (shape != null && !shape.isEmpty()) ? shape.bounds() : new AABB(0, 0, 0, 1, 1, 1);
                double pad = 0.003D;
                double tMinX = pos.getX() + local.minX - pad;
                double tMinY = pos.getY() + local.minY - pad;
                double tMinZ = pos.getZ() + local.minZ - pad;
                double tMaxX = pos.getX() + local.maxX + pad;
                double tMaxY = pos.getY() + local.maxY + pad;
                double tMaxZ = pos.getZ() + local.maxZ + pad;

                if (!hasBox || fadeAlpha < 0.03F) {
                    curMinX = tMinX; curMinY = tMinY; curMinZ = tMinZ;
                    curMaxX = tMaxX; curMaxY = tMaxY; curMaxZ = tMaxZ;
                    hasBox = true;
                } else {
                    double k = 1.0D - Math.exp(-speed * dt);
                    curMinX += (tMinX - curMinX) * k;
                    curMinY += (tMinY - curMinY) * k;
                    curMinZ += (tMinZ - curMinZ) * k;
                    curMaxX += (tMaxX - curMaxX) * k;
                    curMaxY += (tMaxY - curMaxY) * k;
                    curMaxZ += (tMaxZ - curMaxZ) * k;
                }
                fadeAlpha = AnimationUtil.lerp(fadeAlpha, 1.0F, 18.0F, dt);
            } else {
                fadeAlpha = AnimationUtil.lerp(fadeAlpha, 0.0F, 16.0F, dt);
            }
        } else {
            fadeAlpha = AnimationUtil.lerp(fadeAlpha, 0.0F, 16.0F, dt);
        }

        if (!hasBox || fadeAlpha <= 0.02F) {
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
        double liveFov = resolveLiveDynamicFov(mc, cam, partialTick);

        PROJ_MAT.identity().setPerspective((float) Math.toRadians(liveFov), aspect, 0.05F, 512.0F);
        VIEW_MAT.identity()
                .rotateX((float) Math.toRadians(pitch))
                .rotateY((float) Math.toRadians(yaw + 180.0F));
        PROJ_MAT.mul(VIEW_MAT, MVP_MAT);

        int validCorners = 0;
        for (int i = 0; i < 8; i++) {
            double wx = (i & 1) == 0 ? curMinX : curMaxX;
            double wz = (i & 2) == 0 ? curMinZ : curMaxZ;
            double wy = (i & 4) == 0 ? curMinY : curMaxY;

            VEC4.set((float) (wx - camPos.x), (float) (wy - camPos.y), (float) (wz - camPos.z), 1.0F);
            MVP_MAT.transform(VEC4);
            if (VEC4.w <= 0.05F) {
                CORNER_OK[i] = false;
                continue;
            }
            float ndcX = VEC4.x / VEC4.w;
            float ndcY = VEC4.y / VEC4.w;
            CORNER_X[i] = (ndcX * 0.5F + 0.5F) * guiW;
            CORNER_Y[i] = (0.5F - ndcY * 0.5F) * guiH;
            CORNER_OK[i] = true;
            validCorners++;
        }

        if (validCorners < 4) {
            return;
        }

        float pulse = Boolean.TRUE.equals(breathingPulse.getValue())
                ? (0.86F + 0.14F * (float) Math.sin(animClock * 3.8F))
                : 1.0F;
        float alpha = fadeAlpha * pulse;
        int baseCol = resolveColor(animClock);
        String st = style.getValue();
        boolean doGlow = Boolean.TRUE.equals(lineGlow.getValue());
        float fillOp = Mth.clamp(fillOpacity.getValue().floatValue(), 0.0F, 0.35F);

        // Perspective-accurate highlight strictly on the hovered 3D face (never a giant 2D square!)
        if (fillOp > 0.01F && hoveredFace != null
                && ("Filled Glass".equalsIgnoreCase(st) || "Neon Pulse".equalsIgnoreCase(st))) {
            int[] fc = FACE_CORNERS[hoveredFace.ordinal()];
            if (CORNER_OK[fc[0]] && CORNER_OK[fc[1]] && CORNER_OK[fc[2]] && CORNER_OK[fc[3]]) {
                int fillCol = AnimationUtil.withAlpha(AnimationUtil.withAlphaByte(baseCol, Math.round(fillOp * 255.0F)), alpha);
                drawProjectedFaceTint(g,
                        CORNER_X[fc[0]], CORNER_Y[fc[0]],
                        CORNER_X[fc[1]], CORNER_Y[fc[1]],
                        CORNER_X[fc[2]], CORNER_Y[fc[2]],
                        CORNER_X[fc[3]], CORNER_Y[fc[3]],
                        fillCol, guiW, guiH);
            }
        }

        int coreCol = AnimationUtil.withAlpha(baseCol, alpha);
        int glowCol = AnimationUtil.withAlpha(AnimationUtil.withAlphaByte(baseCol, 0x36), alpha);
        int whiteHotCol = AnimationUtil.withAlpha(0xBBFFFFFF, alpha);
        boolean cornersOnly = "Corners Only".equalsIgnoreCase(st);

        for (int e = 0; e < 12; e++) {
            int a = BOX_EDGES[e][0];
            int b = BOX_EDGES[e][1];
            if (!CORNER_OK[a] || !CORNER_OK[b]) continue;

            float x1 = CORNER_X[a];
            float y1 = CORNER_Y[a];
            float x2 = CORNER_X[b];
            float y2 = CORNER_Y[b];

            if (cornersOnly) {
                float mx1 = Mth.lerp(0.24F, x1, x2);
                float my1 = Mth.lerp(0.24F, y1, y2);
                float mx2 = Mth.lerp(0.76F, x1, x2);
                float my2 = Mth.lerp(0.76F, y1, y2);
                drawVectorLine(g, x1, y1, mx1, my1, coreCol, glowCol, doGlow);
                drawVectorLine(g, mx2, my2, x2, y2, coreCol, glowCol, doGlow);
            } else {
                drawVectorLine(g, x1, y1, x2, y2, coreCol, glowCol, doGlow);
                if ("Neon Pulse".equalsIgnoreCase(st) && e >= 4 && e <= 7) {
                    drawVectorLine(g, x1, y1, x2, y2, whiteHotCol, 0, false);
                }
            }
        }
    }

    /**
     * Draws a crisp, hardware-rotated vector line using GuiGraphics.pose().rotate().
     * Only 1-2 draw calls per edge regardless of length or angle — zero staircases!
     */
    private static void drawVectorLine(GuiGraphics g, float x1, float y1, float x2, float y2, int coreCol, int glowCol, boolean glow) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float lenSq = dx * dx + dy * dy;
        if (lenSq < 0.25F || lenSq > 900000.0F) return;

        float len = Mth.sqrt(lenSq);
        int iLen = Math.max(1, Math.round(len));
        float angle = (float) Math.atan2(dy, dx);

        g.pose().pushMatrix();
        g.pose().translate(x1, y1);
        g.pose().rotate(angle);
        if (glow && (glowCol >>> 24) > 2) {
            g.fill(-1, -1, iLen + 1, 2, glowCol);
        }
        if ((coreCol >>> 24) > 2) {
            g.fill(0, 0, iLen, 1, coreCol);
        }
        g.pose().popMatrix();
    }

    /**
     * Lightweight 10-band perspective-clipped scanline tint strictly inside a 4-vertex quad.
     * Never spills outside the hovered 3D block face and uses at most 10 g.fill() calls.
     */
    private static void drawProjectedFaceTint(
            GuiGraphics g,
            float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3,
            int col, float guiW, float guiH
    ) {
        float minY = Math.max(0.0F, Math.min(Math.min(y0, y1), Math.min(y2, y3)));
        float maxY = Math.min(guiH, Math.max(Math.max(y0, y1), Math.max(y2, y3)));
        float totalH = maxY - minY;
        if (totalH < 3.0F || totalH > guiH * 0.75F) return;

        int slices = Math.min(14, Math.max(4, Math.round(totalH / 6.0F)));
        float sliceH = totalH / slices;
        float[] px = {x0, x1, x2, x3};
        float[] py = {y0, y1, y2, y3};

        for (int s = 0; s < slices; s++) {
            float syTop = minY + s * sliceH;
            float syMid = syTop + sliceH * 0.5F;
            float syBot = syTop + sliceH;
            float leftX = Float.MAX_VALUE;
            float rightX = -Float.MAX_VALUE;
            int hits = 0;

            for (int i = 0; i < 4; i++) {
                int j = (i + 1) & 3;
                float ay = py[i];
                float by = py[j];
                if ((ay <= syMid && by > syMid) || (by <= syMid && ay > syMid)) {
                    float t = (syMid - ay) / (by - ay);
                    float ix = px[i] + t * (px[j] - px[i]);
                    if (ix < leftX) leftX = ix;
                    if (ix > rightX) rightX = ix;
                    hits++;
                }
            }
            if (hits >= 2 && rightX > leftX + 1.0F) {
                int lx = Mth.clamp(Math.round(leftX), 0, (int) guiW);
                int rx = Mth.clamp(Math.round(rightX), 0, (int) guiW);
                int ty = Math.round(syTop);
                int by = Math.max(ty + 1, Math.round(syBot));
                if (rx > lx) {
                    g.fill(lx, ty, rx, by, col);
                }
            }
        }
    }

    private int resolveColor(float clockSec) {
        String cm = colorMode.getValue();
        if ("Pure White".equalsIgnoreCase(cm)) {
            return 0xFFFFFFFF;
        }
        if ("Cyan-Blue Wave".equalsIgnoreCase(cm)) {
            float w = 0.5F + 0.5F * (float) Math.sin(clockSec * 2.2F);
            return AnimationUtil.lerpColor(ClientThemeManager.getAccentArgb(), 0xFF3B82F6, w);
        }
        if ("Rainbow".equalsIgnoreCase(cm)) {
            return hsbToArgb((clockSec * 0.14F) % 1.0F, 0.65F, 1.0F);
        }
        return ClientThemeManager.getAccentArgb();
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
