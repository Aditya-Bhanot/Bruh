package attrium.ru.api.module.impl.visual;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;
import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.ModeSetting;
import attrium.ru.api.settings.impl.NumberSetting;
import attrium.ru.manager.ClientThemeManager;

/**
 * Minimalist, theme-synced Crosshair Combat Feedback Ring (Minecraft 1.21.11).
 *
 * Displays live 1.21.11 attack cooldown charge, airborne crit-ready highlight,
 * living-target lock tint, and sprint-ready indicator dot around the reticle
 * using precomputed trigonometric LUTs with zero per-frame heap allocations.
 */
public class CrosshairModule extends Module {
    private static volatile CrosshairModule instance;

    private static final int SEGMENTS = 32;
    private static final float[] COS_LUT = new float[SEGMENTS];
    private static final float[] SIN_LUT = new float[SEGMENTS];

    static {
        for (int i = 0; i < SEGMENTS; i++) {
            double angle = -Math.PI * 0.5D + (Math.PI * 2.0D * i) / SEGMENTS;
            COS_LUT[i] = (float) Math.cos(angle);
            SIN_LUT[i] = (float) Math.sin(angle);
        }
    }

    private final ModeSetting style = register(new ModeSetting(
            "Style",
            "Reticle indicator geometry around the crosshair.",
            "Ring",
            "Ring", "Arc", "Brackets"
    ));

    private final NumberSetting radius = register(new NumberSetting(
            "Radius",
            "Distance from crosshair center in scaled pixels.",
            10.0D, 6.0D, 20.0D, 0.5D
    ));

    private final NumberSetting thickness = register(new NumberSetting(
            "Thickness",
            "Stroke thickness of the reticle indicator.",
            1.5D, 1.0D, 3.0D, 0.5D
    ));

    private final BooleanSetting cooldownMeter = register(new BooleanSetting(
            "Cooldown Meter",
            "Shows live 1.21.11 attack cooldown progress around the crosshair.",
            true
    ));

    private final BooleanSetting critFlash = register(new BooleanSetting(
            "Crit Ready Flash",
            "Highlights the ring in gold when airborne and falling for a vanilla crit.",
            true
    ));

    private final BooleanSetting targetHighlight = register(new BooleanSetting(
            "Target Highlight",
            "Tints the reticle indicator when aiming directly at a living target.",
            true
    ));

    private final BooleanSetting sprintDot = register(new BooleanSetting(
            "Sprint Indicator",
            "Shows a subtle dot below the reticle while sprinting.",
            true
    ));

    private final BooleanSetting hideWhenIdle = register(new BooleanSetting(
            "Hide When Idle",
            "Fades the indicator out when cooldown is full and no target is hovered.",
            false
    ));

    private final NumberSetting opacity = register(new NumberSetting(
            "Opacity",
            "Overall reticle overlay opacity.",
            0.90D, 0.25D, 1.00D, 0.05D
    ));

    private float animatedCharge = 1.0F;
    private float visibilityAlpha = 1.0F;

    public CrosshairModule() {
        super("Crosshair+", "Theme-synced reticle ring for attack cooldown, crit state, and target lock.", ModuleCategory.VISUAL);
        instance = this;
        if (!this.isEnabled()) {
            this.setEnabled(true);
        }
    }

    public static CrosshairModule getInstance() {
        return instance;
    }

    public static void renderOverlay(Minecraft mc, GuiGraphics g, int screenW, int screenH, float dt) {
        CrosshairModule mod = instance;
        if (mod == null || !mod.isEnabled() || mc == null || mc.player == null || mc.options.hideGui) {
            return;
        }
        if (mc.screen != null) {
            return;
        }
        mod.renderInternal(mc, g, screenW, screenH, dt);
    }

    private void renderInternal(Minecraft mc, GuiGraphics g, int screenW, int screenH, float dt) {
        float charge = Mth.clamp(mc.player.getAttackStrengthScale(0.0F), 0.0F, 1.0F);
        float decay = 1.0F - (float) Math.exp(-22.0D * Math.max(0.001F, Math.min(dt, 0.05F)));
        animatedCharge += (charge - animatedCharge) * decay;
        if (charge >= 0.995F && animatedCharge > 0.985F) {
            animatedCharge = 1.0F;
        }

        boolean targetLocked = false;
        if (targetHighlight.getValue() && mc.hitResult instanceof EntityHitResult ehr) {
            if (ehr.getEntity() instanceof LivingEntity living && living.isAlive() && living != mc.player) {
                targetLocked = true;
            }
        }

        boolean critReady = critFlash.getValue()
                && !mc.player.onGround()
                && mc.player.fallDistance > 0.0F
                && mc.player.getDeltaMovement().y < -0.02D
                && !mc.player.isInWater()
                && !mc.player.onClimbable()
                && !mc.player.isPassenger();

        boolean idle = animatedCharge >= 0.995F && !targetLocked && !critReady;
        float targetVis = (hideWhenIdle.getValue() && idle) ? 0.0F : 1.0F;
        visibilityAlpha += (targetVis - visibilityAlpha) * decay;
        if (visibilityAlpha < 0.02F) {
            return;
        }

        float alphaScale = Mth.clamp(opacity.getValue().floatValue(), 0.25F, 1.0F) * visibilityAlpha;
        int accentRgb = ClientThemeManager.getAccentRgb();
        if (critReady) {
            accentRgb = 0xFFD54F; // Crisp gold for crit-ready
        } else if (targetLocked) {
            accentRgb = 0x4ADE80; // Vibrant emerald for living target lock
        }

        int activeAlpha = Mth.clamp(Math.round(alphaScale * 235.0F), 0, 255);
        int trackAlpha = Mth.clamp(Math.round(alphaScale * 72.0F), 0, 255);
        int activeCol = (activeAlpha << 24) | (accentRgb & 0x00FFFFFF);
        int trackCol = (trackAlpha << 24) | 0x000F141F;

        int cx = screenW / 2;
        int cy = screenH / 2;
        float r = Mth.clamp(radius.getValue().floatValue(), 6.0F, 20.0F);
        int thick = Math.max(1, Math.round(thickness.getValue().floatValue()));
        float fillFrac = cooldownMeter.getValue() ? animatedCharge : 1.0F;
        String mode = style.getValue();

        if ("Brackets".equalsIgnoreCase(mode)) {
            renderBrackets(g, cx, cy, Math.round(r), thick, fillFrac, activeCol, trackCol);
        } else if ("Arc".equalsIgnoreCase(mode)) {
            renderBottomArc(g, cx, cy, r, thick, fillFrac, activeCol, trackCol);
        } else {
            renderFullRing(g, cx, cy, r, thick, fillFrac, activeCol, trackCol);
        }

        if (sprintDot.getValue() && mc.player.isSprinting()) {
            int dotY = cy + Math.round(r) + 4;
            int dotCol = (Mth.clamp(Math.round(alphaScale * 220.0F), 0, 255) << 24) | (accentRgb & 0x00FFFFFF);
            g.fill(cx - 1, dotY, cx + 1, dotY + 2, dotCol);
        }
    }

    private static void renderFullRing(GuiGraphics g, int cx, int cy, float r, int thick, float fillFrac, int activeCol, int trackCol) {
        int activeSegs = Math.round(fillFrac * SEGMENTS);
        int halfT = thick / 2;
        for (int i = 0; i < SEGMENTS; i++) {
            int px = cx + Math.round(COS_LUT[i] * r) - halfT;
            int py = cy + Math.round(SIN_LUT[i] * r) - halfT;
            g.fill(px, py, px + thick, py + thick, (i < activeSegs) ? activeCol : trackCol);
        }
    }

    private static void renderBottomArc(GuiGraphics g, int cx, int cy, float r, int thick, float fillFrac, int activeCol, int trackCol) {
        // Bottom semicircle: indices 8..24 (right -> bottom -> left)
        int totalArcSegs = 17;
        int activeSegs = Math.round(fillFrac * totalArcSegs);
        int halfT = thick / 2;
        for (int k = 0; k < totalArcSegs; k++) {
            int idx = (8 + k) % SEGMENTS;
            int px = cx + Math.round(COS_LUT[idx] * r) - halfT;
            int py = cy + Math.round(SIN_LUT[idx] * r) - halfT;
            g.fill(px, py, px + thick, py + thick, (k < activeSegs) ? activeCol : trackCol);
        }
    }

    private static void renderBrackets(GuiGraphics g, int cx, int cy, int r, int thick, float fillFrac, int activeCol, int trackCol) {
        int arm = Math.max(3, r / 2);
        // Left & right brackets
        g.fill(cx - r, cy - arm, cx - r + thick, cy + arm, activeCol);
        g.fill(cx - r, cy - arm, cx - r + 3, cy - arm + thick, activeCol);
        g.fill(cx - r, cy + arm - thick, cx - r + 3, cy + arm, activeCol);

        g.fill(cx + r - thick, cy - arm, cx + r, cy + arm, activeCol);
        g.fill(cx + r - 3, cy - arm, cx + r, cy - arm + thick, activeCol);
        g.fill(cx + r - 3, cy + arm - thick, cx + r, cy + arm, activeCol);

        // Sleek cooldown bar tucked right beneath the brackets
        int barW = Math.max(12, r * 2 - 2);
        int barX = cx - barW / 2;
        int barY = cy + arm + 3;
        g.fill(barX, barY, barX + barW, barY + Math.max(1, thick), trackCol);
        int fillW = Math.round(barW * Mth.clamp(fillFrac, 0.0F, 1.0F));
        if (fillW > 0) {
            g.fill(barX, barY, barX + fillW, barY + Math.max(1, thick), activeCol);
        }
    }
}
