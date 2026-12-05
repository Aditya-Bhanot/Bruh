package attrium.ru.screens;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import attrium.ru.api.module.impl.misc.NameProtectModule;
import attrium.ru.manager.AutoUpdater;
import attrium.ru.manager.CleanStateManager;
import attrium.ru.manager.ClientStatsManager;
import attrium.ru.manager.ClientThemeManager;
import attrium.ru.manager.HudManager;
import attrium.ru.utils.render.AnimationUtil;
import attrium.ru.utils.sound.SoundUtil;

import java.lang.reflect.Method;
import java.util.List;

/**
 * Redesigned Client Tab Renderer for Attrium ClickGUI (Fabric 1.21.11 / FCL Mobile-Safe).
 *
 * Layout:
 *  - Top Strip: Expandable "What's New" changelog accordion + live "Update" button
 *  - Left Scrollable Column: Welcome <Name>, Panic Mode, GUI Bind, Auto Update,
 *    Theme (GUI Colour swatches, GUI Size pills), and Discord vector logo + JOIN button
 *  - Right Pinned Showcase Card: Live 3D Player Model tracking cursor +
 *    animated pop-up Playtime & Kills stat pills
 */
public final class ClientTabRenderer {
    public static final String DISCORD_INVITE_URL = "https://discord.gg/zRmrRKffP4";

    private static boolean whatsNewExpanded = false;
    private static float whatsNewAnim = 0.0F;
    private static float openPopAnim = 0.0F;
    private static float leftScroll = 0.0F;
    private static float leftTargetScroll = 0.0F;
    private static float leftMaxScroll = 0.0F;
    private static float autoUpdateToggleAnim = 1.0F;
    private static float playtimeHoverAnim = 0.0F;
    private static float killsHoverAnim = 0.0F;
    private static float discordHoverAnim = 0.0F;
    private static float updateHoverAnim = 0.0F;

    // Cached interactive hitboxes (updated each render frame)
    private static int whatsNewX, whatsNewY, whatsNewW, whatsNewH;
    private static int wnRefreshBtnX, wnRefreshBtnY, wnRefreshBtnW, wnRefreshBtnH;
    private static boolean changelogAutoFetched = false;
    private static int updateBtnX, updateBtnY, updateBtnW, updateBtnH;
    private static int leftColX, leftColY, leftColW, leftColH;
    private static int panicBindX, panicBindY, panicBindW, panicBindH;
    private static int panicTrigX, panicTrigY, panicTrigW, panicTrigH;
    private static int guiBindX, guiBindY, guiBindW, guiBindH;
    private static int autoUpdX, autoUpdY, autoUpdW, autoUpdH;
    private static int swatchStartX, swatchY, swatchStepX, swatchSize;
    private static int sizePillStartX, sizePillY, sizePillW, sizePillH, sizePillGap;
    private static int hueBarX, hueBarY, hueBarW, hueBarH;
    private static int opacityBarX, opacityBarY, opacityBarW, opacityBarH;
    private static int editHudBtnX, editHudBtnY, editHudBtnW, editHudBtnH;
    private static int discordJoinX, discordJoinY, discordJoinW, discordJoinH;

    // 1.21.11-safe cached reflection for InventoryScreen.renderEntityInInventoryFollowsMouse
    private static boolean entityRenderLookupDone = false;
    private static Method cachedRenderEntity10 = null;
    private static Method cachedRenderEntity9 = null;

    // Reflection-safe AutoUpdater bridge (guaranteed to compile even if AutoUpdater signatures vary)
    private static boolean updaterLookupDone = false;
    private static Class<?> updaterClass = null;
    private static Method mGetStatusText = null;
    private static Method mGetChangelogLines = null;
    private static Method mIsUpdateReady = null;
    private static Method mIsAutoDownload = null;
    private static Method mSetAutoDownload = null;
    private static Method mCheckAsync = null;
    // [ATTRIUM-ONECLICK-UPDATER-V2]
    private static Method mRestartApply = null;
    private static Method mApplyStaged = null;
    private static final java.util.concurrent.atomic.AtomicBoolean oneClickUpdating = new java.util.concurrent.atomic.AtomicBoolean(false);
    private static boolean fallbackAutoUpdate = true;

    private ClientTabRenderer() {
    }

    public static void onTabOpened() {
        openPopAnim = 0.0F;
    }

    public static void onScroll(double verticalDelta) {
        if (verticalDelta == 0.0D) return;
        leftTargetScroll = Mth.clamp(leftTargetScroll + (float) (-verticalDelta * 28.0D), 0.0F, leftMaxScroll);
    }

    public static void applyTouchScrollDelta(float deltaY) {
        leftTargetScroll = Mth.clamp(leftTargetScroll - deltaY, 0.0F, leftMaxScroll);
        leftScroll = leftTargetScroll;
    }

    public static boolean isInsideLeftScrollArea(int mx, int my) {
        return mx >= leftColX && mx <= leftColX + leftColW && my >= leftColY && my <= leftColY + leftColH;
    }

    // [ATTRIUM-DIRECT-UPDATER-PROGUARD-SAFE]
    private static void ensureUpdaterBridge() {}

    private static String getUpdaterStatus() {
        String s = AutoUpdater.getStatusText();
        return (s != null && !s.isBlank()) ? s : "Update";
    }

    private static boolean isUpdaterReady() {
        return AutoUpdater.isUpdateReady();
    }

    private static boolean isAutoUpdateOn() {
        return AutoUpdater.isAutoDownloadEnabled();
    }

    private static void setAutoUpdateOn(boolean enabled) {
        fallbackAutoUpdate = enabled;
        AutoUpdater.setAutoDownloadEnabled(enabled);
    }

    @SuppressWarnings("unchecked")
    private static List<String> getChangelogLinesSafe() {
        List<String> list = AutoUpdater.getChangelogLines();
        if (list != null && !list.isEmpty()) {
            return list;
        }
        return List.of(
                "• Revamped Client Tab with live 3D player model & stats",
                "• Vector-rotated BlockOverlay & Trails + Dynamic FOV sync",
                "• Custom UI sound pack & 2-column ClickGUI grid"
        );
    }

    private static void triggerUpdaterAction() {
        if (AutoUpdater.isUpdateReady()) {
            AutoUpdater.applyStagedUpdateNow();
            AutoUpdater.restartToApply();
            return;
        }
        if (AutoUpdater.isCheckInProgress() || !oneClickUpdating.compareAndSet(false, true)) {
            HudManager.pushNotification("Attrium Updater", "Update already in progress...", HudManager.TYPE_ENABLED);
            return;
        }
        HudManager.pushNotification("Attrium Updater", "Checking & downloading latest release...", HudManager.TYPE_ENABLED);
        Thread worker = new Thread(() -> {
            try {
                AutoUpdater.checkForUpdatesAsync(true);
                // Wait briefly for the async check flag to engage
                Thread.sleep(200L);
                long deadline = System.currentTimeMillis() + 90_000L;
                while (System.currentTimeMillis() < deadline) {
                    if (AutoUpdater.isUpdateReady()) {
                        boolean applied = AutoUpdater.applyStagedUpdateNow();
                        HudManager.pushNotification(
                                "Attrium Updater",
                                applied ? "Update applied! Restarting..." : "Update ready! Restarting...",
                                HudManager.TYPE_ENABLED
                        );
                        Thread.sleep(1200L);
                        Minecraft mc = Minecraft.getInstance();
                        if (mc != null) {
                            mc.execute(AutoUpdater::restartToApply);
                        }
                        return;
                    }
                    if (!AutoUpdater.isCheckInProgress()) {
                        String st = AutoUpdater.getStatusText();
                        String low = st != null ? st.toLowerCase(java.util.Locale.ROOT) : "";
                        if (!low.contains("up to date")) {
                            HudManager.pushNotification("Attrium Updater", "Status: " + (st != null ? st : "Done"), HudManager.TYPE_DISABLED);
                        }
                        return;
                    }
                    Thread.sleep(200L);
                }
            } catch (Throwable ignored) {
            } finally {
                oneClickUpdating.set(false);
            }
        }, "Attrium-OneClickUpdater");
        worker.setDaemon(true);
        worker.start();
    }

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    public static void render(
            GuiGraphics g,
            Font font,
            int areaX,
            int areaY,
            int areaW,
            int areaH,
            float dt,
            int mouseX,
            int mouseY,
            boolean listeningGuiKey,
            boolean listeningPanicKey,
            float guiScale,
            float centerX,
            float centerY
    ) {
        Minecraft mc = Minecraft.getInstance();
        float safeDt = AnimationUtil.clampDelta(dt);
        openPopAnim = Math.min(1.0F, openPopAnim + safeDt * 5.2F);
        float popEase = 1.0F - (1.0F - openPopAnim) * (1.0F - openPopAnim) * (1.0F - openPopAnim);

        whatsNewAnim = AnimationUtil.lerp(whatsNewAnim, whatsNewExpanded ? 1.0F : 0.0F, 14.0F, safeDt);
        leftScroll = AnimationUtil.lerp(leftScroll, leftTargetScroll, 16.0F, safeDt);
        boolean autoUpd = isAutoUpdateOn();
        autoUpdateToggleAnim = AnimationUtil.lerp(autoUpdateToggleAnim, autoUpd ? 1.0F : 0.0F, 16.0F, safeDt);

        int accent = ClientThemeManager.getAccentArgb();
        int cardBg = 0xCC12151E;
        int subtleBorder = 0x26FFFFFF;

        // =====================================================================
        // 1. TOP BAR: [ What's New v ]                  [ Update ]
        // =====================================================================
        int topBarH = 24;
        updateBtnW = 78;
        updateBtnH = topBarH;
        updateBtnX = areaX + areaW - updateBtnW;
        updateBtnY = areaY;

        whatsNewX = areaX;
        whatsNewY = areaY;
        whatsNewW = areaW - updateBtnW - 8;
        whatsNewH = topBarH;

        boolean hoverWhatsNew = hit(mouseX, mouseY, whatsNewX, whatsNewY, whatsNewW, whatsNewH);
        boolean hoverUpdate = hit(mouseX, mouseY, updateBtnX, updateBtnY, updateBtnW, updateBtnH);
        updateHoverAnim = AnimationUtil.lerp(updateHoverAnim, hoverUpdate ? 1.0F : 0.0F, 14.0F, safeDt);

        HudManager.drawRoundedRect(g, whatsNewX - 1, whatsNewY - 1, whatsNewW + 2, whatsNewH + 2, 8,
                hoverWhatsNew || whatsNewExpanded ? ClientThemeManager.getAccentWithAlpha(0.32F) : subtleBorder);
        HudManager.drawRoundedRect(g, whatsNewX, whatsNewY, whatsNewW, whatsNewH, 7, cardBg);

        Component wnTitle = Component.literal("What's New").withStyle(HudManager.getBoldStyle());
        g.drawString(font, wnTitle, whatsNewX + 10, whatsNewY + 8, 0xFFF8FAFC, false);

        // Live Version Diff Badge (e.g., "v1.6.4 -> v1.7.0" in emerald, or "v1.7.0")
        String diffLbl = AutoUpdater.getVersionDiffLabel();
        boolean hasUpd = AutoUpdater.hasUpdateAvailable();
        Component diffComp = Component.literal(diffLbl).withStyle(HudManager.getRegularStyle());
        int diffW = font.width(diffComp) + 10;
        int diffX = whatsNewX + whatsNewW - 22 - diffW;
        if (diffX > whatsNewX + 10 + font.width(wnTitle) + 6) {
            int badgeBg = hasUpd ? 0x3310B981 : 0x1EFFFFFF;
            int badgeTxt = hasUpd ? 0xFF34D399 : 0xFF94A3B8;
            HudManager.drawRoundedRect(g, diffX, whatsNewY + 5, diffW, 14, 5, badgeBg);
            g.drawString(font, diffComp, diffX + 5, whatsNewY + 8, badgeTxt, false);
        }

        Component wnChevron = Component.literal(whatsNewExpanded ? "v" : ">").withStyle(HudManager.getBoldStyle());
        g.drawString(font, wnChevron, whatsNewX + whatsNewW - 14, whatsNewY + 8, accent, false);

        // Update pill button
        boolean ready = isUpdaterReady();
        int updBaseCol = ready ? 0xFF10B981 : accent;
        HudManager.drawRoundedRect(g, updateBtnX - 1, updateBtnY - 1, updateBtnW + 2, updateBtnH + 2, 8,
                AnimationUtil.withAlpha(updBaseCol, 0.28F + 0.25F * updateHoverAnim));
        HudManager.drawRoundedRect(g, updateBtnX, updateBtnY, updateBtnW, updateBtnH, 7,
                AnimationUtil.withAlpha(updBaseCol, 0.22F + 0.16F * updateHoverAnim));
        String updLabel = ready ? "Restart" : getUpdaterStatus();
        if (updLabel.length() > 11) updLabel = updLabel.substring(0, 10) + ".";
        Component updComp = Component.literal(updLabel).withStyle(HudManager.getBoldStyle());
        int uw = font.width(updComp);
        g.drawString(font, updComp, updateBtnX + (updateBtnW - uw) / 2, updateBtnY + 8, 0xFFFFFFFF, false);

        // Expandable Live GitHub "What's New" Changelog & Diff Drawer
        int drawerH = Math.round(whatsNewAnim * 92.0F);
        wnRefreshBtnW = 0;
        wnRefreshBtnH = 0;
        if (drawerH > 4) {
            int dy = areaY + topBarH + 5;
            HudManager.drawRoundedRect(g, areaX, dy, areaW, drawerH, 7, 0xE20E1118);
            HudManager.drawRoundedRect(g, areaX, dy, 2, drawerH, 1, hasUpd ? 0xFF10B981 : accent);
            if (whatsNewAnim > 0.35F) {
                String relTitle = AutoUpdater.getReleaseTitle();
                String relDate = AutoUpdater.getReleasePublishedDate();
                String metaText = (relDate != null && !relDate.isEmpty()) ? (relTitle + "  -  " + relDate) : relTitle;
                if (metaText.length() > 42) metaText = metaText.substring(0, 40) + "..";
                Component metaComp = Component.literal(metaText).withStyle(HudManager.getBoldStyle());
                g.drawString(font, metaComp, areaX + 10, dy + 6, hasUpd ? 0xFF34D399 : accent, false);

                // Refresh pill to re-fetch live GitHub release notes on demand
                wnRefreshBtnW = 46;
                wnRefreshBtnH = 13;
                wnRefreshBtnX = areaX + areaW - wnRefreshBtnW - 6;
                wnRefreshBtnY = dy + 4;
                boolean hoverRef = hit(mouseX, mouseY, wnRefreshBtnX, wnRefreshBtnY, wnRefreshBtnW, wnRefreshBtnH);
                HudManager.drawRoundedRect(g, wnRefreshBtnX, wnRefreshBtnY, wnRefreshBtnW, wnRefreshBtnH, 4,
                        hoverRef ? ClientThemeManager.getAccentWithAlpha(0.36F) : 0x20FFFFFF);
                String refStr = AutoUpdater.isCheckInProgress() ? "..." : "Refresh";
                Component refComp = Component.literal(refStr).withStyle(HudManager.getRegularStyle());
                g.drawString(font, refComp, wnRefreshBtnX + (wnRefreshBtnW - font.width(refComp)) / 2, wnRefreshBtnY + 3, 0xFFE2E8F0, false);

                g.fill(areaX + 10, dy + 19, areaX + areaW - 8, dy + 20, 0x1AFFFFFF);

                List<String> notes = getChangelogLinesSafe();
                int cy = dy + 24;
                int maxLines = Math.min(5, notes.size());
                int maxChars = Math.max(36, (areaW - 22) / 5);
                for (int i = 0; i < maxLines; i++) {
                    String line = notes.get(i);
                    if (line.length() > maxChars) line = line.substring(0, maxChars - 2) + "..";
                    Component c = Component.literal(line).withStyle(HudManager.getRegularStyle());
                    g.drawString(font, c, areaX + 10, cy, 0xFFCBD5E1, false);
                    cy += 13;
                }
            }
        }

        int bodyTop = areaY + topBarH + 8 + (drawerH > 4 ? drawerH + 6 : 0);
        int bodyH = Math.max(80, (areaY + areaH) - bodyTop);

        // =====================================================================
        // 2. TWO-COLUMN SPLIT: Left Scrollable Controls | Right Live 3D Player
        // =====================================================================
        int rightW = Mth.clamp(Math.round(areaW * 0.40F), 124, 178);
        int colGap = 10;
        leftColX = areaX;
        leftColY = bodyTop;
        leftColW = Math.max(140, areaW - rightW - colGap);
        leftColH = bodyH;

        int rightX = leftColX + leftColW + colGap;
        int rightY = bodyTop;
        int rightH = bodyH;

        // Vertical hairline divider between columns
        g.fill(leftColX + leftColW + colGap / 2, bodyTop + 6, leftColX + leftColW + colGap / 2 + 1, bodyTop + bodyH - 6, 0x1EFFFFFF);

        // --- LEFT COLUMN (Scrollable) ---
        renderLeftScrollableColumn(g, font, mc, leftColX, leftColY, leftColW, leftColH, safeDt, mouseX, mouseY,
                accent, listeningGuiKey, listeningPanicKey, guiScale, centerX, centerY);

        // --- RIGHT COLUMN (Pinned 3D Player Model + Pop-Up Stats) ---
        renderRightPlayerShowcase(g, font, mc, rightX, rightY, rightW, rightH, safeDt, popEase, mouseX, mouseY, accent);
    }

    private static void renderLeftScrollableColumn(
            GuiGraphics g,
            Font font,
            Minecraft mc,
            int x,
            int y,
            int w,
            int h,
            float dt,
            int mouseX,
            int mouseY,
            int accent,
            boolean listeningGuiKey,
            boolean listeningPanicKey,
            float guiScale,
            float centerX,
            float centerY
    ) {
        HudManager.drawRoundedRect(g, x, y, w, h, 9, 0xB811141C);

        int contentH = 276;
        leftMaxScroll = Math.max(0.0F, contentH - (h - 14));
        leftTargetScroll = Mth.clamp(leftTargetScroll, 0.0F, leftMaxScroll);
        leftScroll = Mth.clamp(leftScroll, 0.0F, leftMaxScroll);

        int sx1 = Math.max(0, Math.round(centerX + ((x + 1) - centerX) * guiScale));
        int sy1 = Math.max(0, Math.round(centerY + ((y + 2) - centerY) * guiScale));
        int sx2 = Math.round(centerX + ((x + w - 1) - centerX) * guiScale);
        int sy2 = Math.round(centerY + ((y + h - 2) - centerY) * guiScale);
        g.enableScissor(sx1, sy1, sx2, sy2);
        int curY = y + 10 - Math.round(leftScroll);
        int pad = 10;
        int innerW = w - pad * 2;

        // Welcome <PlayerName>
        String rawName = (mc.player != null && mc.player.getName() != null) ? mc.player.getName().getString() : "Player";
        String dispName = NameProtectModule.isActive() ? NameProtectModule.protect(rawName) : rawName;
        if (dispName.length() > 14) dispName = dispName.substring(0, 13) + "..";
        HudManager.drawRoundedRect(g, x + pad, curY + 2, 6, 6, 3, 0xFF34D399);
        Component welcomeComp = Component.literal("Welcome, " + dispName).withStyle(HudManager.getBoldStyle());
        g.drawString(font, welcomeComp, x + pad + 11, curY, 0xFFF8FAFC, false);
        curY += 18;
        g.fill(x + pad, curY, x + w - pad, curY + 1, 0x1CFFFFFF);
        curY += 9;

        // Row 1: Panic Mode
        Component panicLbl = Component.literal("Panic Mode").withStyle(HudManager.getRegularStyle());
        g.drawString(font, panicLbl, x + pad, curY + 4, 0xFFE2E8F0, false);

        panicTrigW = 40;
        panicTrigH = 16;
        panicTrigX = x + w - pad - panicTrigW;
        panicTrigY = curY;
        boolean cleanOn = CleanStateManager.isCleanStateActive();
        HudManager.drawRoundedRect(g, panicTrigX, panicTrigY, panicTrigW, panicTrigH, 6,
                cleanOn ? 0xFFEF4444 : 0x33EF4444);
        Component trigComp = Component.literal(cleanOn ? "Active" : "Clean").withStyle(HudManager.getBoldStyle());
        g.drawString(font, trigComp, panicTrigX + (panicTrigW - font.width(trigComp)) / 2, panicTrigY + 4,
                cleanOn ? 0xFFFFFFFF : 0xFFF87171, false);

        int pKey = CleanStateManager.getPanicKey();
        String pKeyLbl = listeningPanicKey ? "..." : (pKey <= 0 && pKey > -10 ? "NONE" : HudManager.formatCompactKeyLabel(pKey));
        Component pKeyComp = Component.literal(pKeyLbl).withStyle(HudManager.getBoldStyle());
        panicBindW = Math.max(32, font.width(pKeyComp) + 12);
        panicBindH = 16;
        panicBindX = panicTrigX - panicBindW - 5;
        panicBindY = curY;
        HudManager.drawRoundedRect(g, panicBindX, panicBindY, panicBindW, panicBindH, 6,
                listeningPanicKey ? 0x66EF4444 : 0x22FFFFFF);
        g.drawString(font, pKeyComp, panicBindX + (panicBindW - font.width(pKeyComp)) / 2, panicBindY + 4,
                listeningPanicKey ? 0xFFFF8888 : 0xFFCBD5E1, false);
        curY += 24;

        // Row 2: GUI Bind
        Component guiBindLbl = Component.literal("GUI Bind").withStyle(HudManager.getRegularStyle());
        g.drawString(font, guiBindLbl, x + pad, curY + 4, 0xFFE2E8F0, false);
        int gKey = ClientThemeManager.getClickGuiKey();
        String gKeyLbl = listeningGuiKey ? "..." : HudManager.formatCompactKeyLabel(gKey);
        Component gKeyComp = Component.literal(gKeyLbl).withStyle(HudManager.getBoldStyle());
        guiBindW = Math.max(42, font.width(gKeyComp) + 14);
        guiBindH = 16;
        guiBindX = x + w - pad - guiBindW;
        guiBindY = curY;
        HudManager.drawRoundedRect(g, guiBindX, guiBindY, guiBindW, guiBindH, 6,
                listeningGuiKey ? ClientThemeManager.getAccentWithAlpha(0.45F) : 0x22FFFFFF);
        g.drawString(font, gKeyComp, guiBindX + (guiBindW - font.width(gKeyComp)) / 2, guiBindY + 4,
                listeningGuiKey ? 0xFFFFFFFF : accent, false);
        curY += 24;

        // Row 3: Auto Update Toggle
        Component autoLbl = Component.literal("Auto Update").withStyle(HudManager.getRegularStyle());
        g.drawString(font, autoLbl, x + pad, curY + 3, 0xFFE2E8F0, false);
        autoUpdW = 28;
        autoUpdH = 14;
        autoUpdX = x + w - pad - autoUpdW;
        autoUpdY = curY;
        int trackCol = AnimationUtil.lerpColor(0xFF2B3140, accent, autoUpdateToggleAnim);
        HudManager.drawRoundedRect(g, autoUpdX, autoUpdY, autoUpdW, autoUpdH, 7, trackCol);
        int knobX = Math.round(Mth.lerp(autoUpdateToggleAnim, autoUpdX + 2, autoUpdX + autoUpdW - 12));
        HudManager.drawRoundedRect(g, knobX, autoUpdY + 2, 10, 10, 5, 0xFFFFFFFF);
        curY += 22;

        // Divider + Theme Section Header
        g.fill(x + pad, curY, x + w - pad, curY + 1, 0x1CFFFFFF);
        curY += 8;
        Component themeHeader = Component.literal("Theme").withStyle(HudManager.getBoldStyle());
        g.drawString(font, themeHeader, x + pad, curY, accent, false);
        curY += 16;

        // GUI Colour Swatches
        Component colLbl = Component.literal("GUI Colour").withStyle(HudManager.getRegularStyle());
        g.drawString(font, colLbl, x + pad, curY + 2, 0xFFCBD5E1, false);
        int[] swatches = ClientThemeManager.ACCENT_SWATCHES;
        swatchSize = 12;
        swatchStepX = 16;
        int totalSwW = swatches.length * swatchStepX - 4;
        swatchStartX = Math.max(x + pad + 62, x + w - pad - totalSwW);
        swatchY = curY;
        int activeIdx = ClientThemeManager.getAccentIndex();
        for (int i = 0; i < swatches.length; i++) {
            int sx = swatchStartX + i * swatchStepX;
            if (sx + swatchSize > x + w - 4) break;
            if (i == activeIdx) {
                HudManager.drawRoundedRect(g, sx - 2, swatchY - 2, swatchSize + 4, swatchSize + 4, 8, 0xCCFFFFFF);
            }
            HudManager.drawRoundedRect(g, sx, swatchY, swatchSize, swatchSize, 6, 0xFF000000 | (swatches[i] & 0x00FFFFFF));
        }
        curY += 24;

        // Custom Accent Rainbow Hue Bar (click anywhere to pick live accent)
        Component hueLbl = Component.literal("Custom Hue").withStyle(HudManager.getRegularStyle());
        g.drawString(font, hueLbl, x + pad, curY + 1, 0xFFCBD5E1, false);
        hueBarW = Math.max(70, innerW - 72);
        hueBarH = 10;
        hueBarX = x + w - pad - hueBarW;
        hueBarY = curY + 1;
        int hueSegs = 24;
        for (int s = 0; s < hueSegs; s++) {
            int hueSegX0 = hueBarX + (s * hueBarW) / hueSegs;
            int hueSegX1 = hueBarX + ((s + 1) * hueBarW) / hueSegs;
            int segCol = ClientThemeManager.hsbToRgb((s + 0.5F) / (float) hueSegs, 0.90F, 1.0F);
            g.fill(hueSegX0, hueBarY, hueSegX1, hueBarY + hueBarH, segCol);
        }
        if (ClientThemeManager.isCustomAccentEnabled()) {
            int indX = hueBarX + Math.round(ClientThemeManager.getCustomAccentHue() * (hueBarW - 4));
            HudManager.drawRoundedRect(g, indX, hueBarY - 2, 4, hueBarH + 4, 2, 0xFFFFFFFF);
        }
        curY += 20;

        // Live Panel Opacity Slider (55% - 95%)
        int opPct = Math.round(ClientThemeManager.getPanelOpacity() * 100.0F);
        Component opLbl = Component.literal("Opacity " + opPct + "%").withStyle(HudManager.getRegularStyle());
        g.drawString(font, opLbl, x + pad, curY + 1, 0xFFCBD5E1, false);
        opacityBarW = Math.max(70, innerW - 72);
        opacityBarH = 8;
        opacityBarX = x + w - pad - opacityBarW;
        opacityBarY = curY + 2;
        HudManager.drawRoundedRect(g, opacityBarX, opacityBarY, opacityBarW, opacityBarH, 4, 0x26FFFFFF);
        float opNorm = Mth.clamp((ClientThemeManager.getPanelOpacity() - 0.55F) / 0.40F, 0.0F, 1.0F);
        int opFillW = Math.max(6, Math.round(opacityBarW * opNorm));
        HudManager.drawRoundedRect(g, opacityBarX, opacityBarY, opFillW, opacityBarH, 4, accent);
        curY += 19;

        // Quick Edit HUD Layout Button
        Component hudLbl = Component.literal("HUD Layout").withStyle(HudManager.getRegularStyle());
        g.drawString(font, hudLbl, x + pad, curY + 3, 0xFFCBD5E1, false);
        editHudBtnW = 66;
        editHudBtnH = 16;
        editHudBtnX = x + w - pad - editHudBtnW;
        editHudBtnY = curY;
        boolean hoverEditHud = hit(mouseX, mouseY, editHudBtnX, editHudBtnY, editHudBtnW, editHudBtnH);
        HudManager.drawRoundedRect(g, editHudBtnX, editHudBtnY, editHudBtnW, editHudBtnH, 5,
                hoverEditHud ? ClientThemeManager.getAccentWithAlpha(0.42F) : 0x22FFFFFF);
        Component editHudComp = Component.literal("Edit HUD").withStyle(HudManager.getBoldStyle());
        g.drawString(font, editHudComp, editHudBtnX + (editHudBtnW - font.width(editHudComp)) / 2, editHudBtnY + 4, 0xFFFFFFFF, false);
        curY += 22;

        // GUI Size Segmented Pills
        Component sizeLbl = Component.literal("GUI Size").withStyle(HudManager.getRegularStyle());
        g.drawString(font, sizeLbl, x + pad, curY + 3, 0xFFCBD5E1, false);
        String[] labels = ClientThemeManager.GUI_SCALE_LABELS;
        int curSizeIdx = ClientThemeManager.getGuiScaleIndex();
        sizePillGap = 4;
        sizePillW = Math.max(24, Math.min(34, (innerW - 58) / Math.max(1, labels.length) - sizePillGap));
        sizePillH = 16;
        int totalPillW = labels.length * (sizePillW + sizePillGap) - sizePillGap;
        sizePillStartX = x + w - pad - totalPillW;
        sizePillY = curY;
        for (int i = 0; i < labels.length; i++) {
            int px = sizePillStartX + i * (sizePillW + sizePillGap);
            boolean sel = (i == curSizeIdx);
            HudManager.drawRoundedRect(g, px, sizePillY, sizePillW, sizePillH, 5,
                    sel ? ClientThemeManager.getAccentWithAlpha(0.35F) : 0x1AFFFFFF);
            String shortLbl = labels[i].length() > 4 ? labels[i].substring(0, 4) : labels[i];
            Component lc = Component.literal(shortLbl).withStyle(sel ? HudManager.getBoldStyle() : HudManager.getRegularStyle());
            g.drawString(font, lc, px + (sizePillW - font.width(lc)) / 2, sizePillY + 4,
                    sel ? 0xFFFFFFFF : 0xFF94A3B8, false);
        }
        curY += 26;

        // Discord Row: Vector Discord Logo + "Discord" + [ JOIN ] Pill
        g.fill(x + pad, curY, x + w - pad, curY + 1, 0x18FFFFFF);
        curY += 9;
        drawVectorDiscordLogo(g, x + pad, curY + 1);
        Component discLbl = Component.literal("Discord").withStyle(HudManager.getBoldStyle());
        g.drawString(font, discLbl, x + pad + 20, curY + 4, 0xFFE2E8F0, false);

        discordJoinW = 46;
        discordJoinH = 17;
        discordJoinX = x + w - pad - discordJoinW;
        discordJoinY = curY;
        boolean hoverJoin = hit(mouseX, mouseY, discordJoinX, discordJoinY, discordJoinW, discordJoinH);
        discordHoverAnim = AnimationUtil.lerp(discordHoverAnim, hoverJoin ? 1.0F : 0.0F, 14.0F, dt);
        int blurple = AnimationUtil.lerpColor(0xFF5865F2, 0xFF7289DA, discordHoverAnim);
        HudManager.drawRoundedRect(g, discordJoinX - 1, discordJoinY - 1, discordJoinW + 2, discordJoinH + 2, 7,
                AnimationUtil.withAlpha(0xFF5865F2, 0.25F + 0.30F * discordHoverAnim));
        HudManager.drawRoundedRect(g, discordJoinX, discordJoinY, discordJoinW, discordJoinH, 6, blurple);
        Component joinComp = Component.literal("JOIN").withStyle(HudManager.getBoldStyle());
        g.drawString(font, joinComp, discordJoinX + (discordJoinW - font.width(joinComp)) / 2, discordJoinY + 4, 0xFFFFFFFF, false);

        // Smooth 1-call scroll edge fades
        if (leftMaxScroll > 1.0F) {
            int fadeRgb = 0x11141C;
            if (leftScroll > 2.0F) {
                g.fillGradient(x + 1, y + 2, x + w - 1, y + 14, (0xD8 << 24) | fadeRgb, fadeRgb);
            }
            if (leftScroll < leftMaxScroll - 2.0F) {
                g.fillGradient(x + 1, y + h - 14, x + w - 1, y + h - 2, fadeRgb, (0xD8 << 24) | fadeRgb);
            }
        }
        g.disableScissor();
    }

    private static void drawVectorDiscordLogo(GuiGraphics g, int x, int y) {
        // Crisp 15x13 geometric Discord Clyde emblem in Blurple (#5865F2)
        HudManager.drawRoundedRect(g, x, y + 1, 15, 11, 4, 0xFF5865F2);
        g.fill(x + 2, y, x + 5, y + 2, 0xFF5865F2);
        g.fill(x + 10, y, x + 13, y + 2, 0xFF5865F2);
        // Eyes
        g.fill(x + 4, y + 5, x + 6, y + 8, 0xFFFFFFFF);
        g.fill(x + 9, y + 5, x + 11, y + 8, 0xFFFFFFFF);
        // Bottom notch
        g.fill(x + 6, y + 11, x + 9, y + 12, 0xFF11141C);
    }

    private static void renderRightPlayerShowcase(
            GuiGraphics g,
            Font font,
            Minecraft mc,
            int x,
            int y,
            int w,
            int h,
            float dt,
            float popEase,
            int mouseX,
            int mouseY,
            int accent
    ) {
        // Frosted glass showcase card with subtle accent rim
        HudManager.drawRoundedRect(g, x - 1, y - 1, w + 2, h + 2, 10, ClientThemeManager.getAccentWithAlpha(0.24F));
        HudManager.drawRoundedRect(g, x, y, w, h, 9, 0xCC10131C);
        g.fillGradient(x + 1, y + 1, x + w - 1, y + h / 2, ClientThemeManager.getAccentWithAlpha(0.09F), 0x00000000);

        // Two Floating Pop-Up Stat Pills (Playtime & Kills) at Top-Left & Top-Right
        int pillGap = 6;
        int pillW = (w - 14 - pillGap) / 2;
        int pillH = 28;
        int basePillY = y + 8 + Math.round((1.0F - popEase) * 8.0F);

        int ptX = x + 7;
        int klX = ptX + pillW + pillGap;

        boolean hoverPt = hit(mouseX, mouseY, ptX, basePillY, pillW, pillH);
        boolean hoverKl = hit(mouseX, mouseY, klX, basePillY, pillW, pillH);
        playtimeHoverAnim = AnimationUtil.lerp(playtimeHoverAnim, hoverPt ? 1.0F : 0.0F, 14.0F, dt);
        killsHoverAnim = AnimationUtil.lerp(killsHoverAnim, hoverKl ? 1.0F : 0.0F, 14.0F, dt);

        int ptY = basePillY - Math.round(playtimeHoverAnim * 2.0F);
        int klY = basePillY - Math.round(killsHoverAnim * 2.0F);

        // Playtime Pill
        HudManager.drawRoundedRect(g, ptX - 1, ptY - 1, pillW + 2, pillH + 2, 7,
                ClientThemeManager.getAccentWithAlpha(0.18F + 0.25F * playtimeHoverAnim));
        HudManager.drawRoundedRect(g, ptX, ptY, pillW, pillH, 6, 0xD8151924);
        Component ptLbl = Component.literal("Playtime").withStyle(HudManager.getRegularStyle());
        Component ptVal = Component.literal(ClientStatsManager.getFormattedPlaytime()).withStyle(HudManager.getBoldStyle());
        g.drawString(font, ptLbl, ptX + (pillW - font.width(ptLbl)) / 2, ptY + 4, 0xFF94A3B8, false);
        g.drawString(font, ptVal, ptX + (pillW - font.width(ptVal)) / 2, ptY + 15, accent, false);

        // Kills Pill
        HudManager.drawRoundedRect(g, klX - 1, klY - 1, pillW + 2, pillH + 2, 7,
                AnimationUtil.withAlpha(0xFF34D399, 0.18F + 0.25F * killsHoverAnim));
        HudManager.drawRoundedRect(g, klX, klY, pillW, pillH, 6, 0xD8151924);
        Component klLbl = Component.literal("Kills").withStyle(HudManager.getRegularStyle());
        Component klVal = Component.literal(ClientStatsManager.getFormattedKills()).withStyle(HudManager.getBoldStyle());
        g.drawString(font, klLbl, klX + (pillW - font.width(klLbl)) / 2, klY + 4, 0xFF94A3B8, false);
        g.drawString(font, klVal, klX + (pillW - font.width(klVal)) / 2, klY + 15, 0xFF34D399, false);

        // Subtle stage pedestal shadow beneath 3D player model
        int stageTop = basePillY + pillH + 6;
        int stageBot = y + h - 8;
        int stageH = Math.max(40, stageBot - stageTop);
        HudManager.drawRoundedRect(g, x + w / 2 - 28, stageBot - 8, 56, 7, 3, 0x55000000);

        // Render Live 3D Player Model tracking cursor
        if (mc.player != null) {
            int scale = Mth.clamp(stageH / 3, 22, 46);
            renderPlayerModelSafe(g, x + 8, stageTop, x + w - 8, stageBot - 4, scale, mouseX, mouseY, mc.player);
        }
    }

    private static void renderPlayerModelSafe(
            GuiGraphics g,
            int x1, int y1, int x2, int y2,
            int scale,
            float mouseX, float mouseY,
            LivingEntity entity
    ) {
        if (!entityRenderLookupDone) {
            entityRenderLookupDone = true;
            try {
                for (Method m : InventoryScreen.class.getDeclaredMethods()) {
                    Class<?>[] pt = m.getParameterTypes();
                    if (pt.length == 10
                            && pt[0] == GuiGraphics.class
                            && pt[1] == int.class && pt[2] == int.class
                            && pt[3] == int.class && pt[4] == int.class
                            && pt[5] == int.class
                            && pt[6] == float.class && pt[7] == float.class && pt[8] == float.class
                            && LivingEntity.class.isAssignableFrom(pt[9])) {
                        m.setAccessible(true);
                        cachedRenderEntity10 = m;
                        break;
                    }
                    if (pt.length == 9
                            && pt[0] == GuiGraphics.class
                            && pt[1] == int.class && pt[2] == int.class
                            && pt[3] == int.class && pt[4] == int.class
                            && pt[5] == int.class
                            && pt[6] == float.class && pt[7] == float.class
                            && LivingEntity.class.isAssignableFrom(pt[8])) {
                        m.setAccessible(true);
                        cachedRenderEntity9 = m;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            if (cachedRenderEntity10 != null) {
                cachedRenderEntity10.invoke(null, g, x1, y1, x2, y2, scale, 0.0625F, mouseX, mouseY, entity);
                return;
            }
            if (cachedRenderEntity9 != null) {
                cachedRenderEntity9.invoke(null, g, x1, y1, x2, y2, scale, mouseX, mouseY, entity);
                return;
            }
        } catch (Throwable ignored) {
        }
        // Fallback: crisp avatar badge if entity renderer signature differs
        if (entity instanceof net.minecraft.world.entity.player.Player p) {
            int sz = Math.min(48, Math.min(x2 - x1, y2 - y1) - 10);
            HudManager.drawPlayerAvatar(g, Minecraft.getInstance(), p,
                    x1 + (x2 - x1 - sz) / 2, y1 + (y2 - y1 - sz) / 2, sz);
        }
    }

    /**
     * Handles clicks inside the revamped Client Tab.
     * Returns: 0 = none, 1 = start listening GUI bind, 2 = start listening Panic bind, 3 = handled (save config).
     */
    public static int handleClick(int mouseX, int mouseY, boolean leftClicked, boolean rightClicked) {
        if (!leftClicked && !rightClicked) return 0;

        if (hit(mouseX, mouseY, whatsNewX, whatsNewY, whatsNewW, whatsNewH)) {
            whatsNewExpanded = !whatsNewExpanded;
            if (whatsNewExpanded && !changelogAutoFetched && !AutoUpdater.isCheckInProgress()) {
                changelogAutoFetched = true;
                AutoUpdater.checkForUpdatesAsync(false);
            }
            SoundUtil.playCollapse(whatsNewExpanded);
            return 3;
        }
        if (whatsNewExpanded && wnRefreshBtnW > 0 && hit(mouseX, mouseY, wnRefreshBtnX, wnRefreshBtnY, wnRefreshBtnW, wnRefreshBtnH)) {
            if (!AutoUpdater.isCheckInProgress()) {
                AutoUpdater.checkForUpdatesAsync(true);
            }
            SoundUtil.playClick();
            return 3;
        }
        if (hit(mouseX, mouseY, updateBtnX, updateBtnY, updateBtnW, updateBtnH)) {
            SoundUtil.playClick();
            triggerUpdaterAction();
            return 3;
        }

        // Only process left-column items when inside the visible left viewport
        if (!isInsideLeftScrollArea(mouseX, mouseY)) {
            return 0;
        }

        if (hit(mouseX, mouseY, panicBindX, panicBindY, panicBindW, panicBindH)) {
            SoundUtil.playClick();
            return 2;
        }
        if (hit(mouseX, mouseY, panicTrigX, panicTrigY, panicTrigW, panicTrigH)) {
            CleanStateManager.toggleCleanState();
            SoundUtil.playTogglePop(CleanStateManager.isCleanStateActive());
            return 3;
        }
        if (hit(mouseX, mouseY, guiBindX, guiBindY, guiBindW, guiBindH)) {
            SoundUtil.playClick();
            return 1;
        }
        if (hit(mouseX, mouseY, autoUpdX, autoUpdY, autoUpdW, autoUpdH)) {
            boolean next = !isAutoUpdateOn();
            setAutoUpdateOn(next);
            SoundUtil.playTogglePop(next);
            return 3;
        }

        int[] swatches = ClientThemeManager.ACCENT_SWATCHES;
        for (int i = 0; i < swatches.length; i++) {
            int sx = swatchStartX + i * swatchStepX;
            if (hit(mouseX, mouseY, sx - 2, swatchY - 2, swatchSize + 4, swatchSize + 4)) {
                ClientThemeManager.setAccentIndex(i);
                SoundUtil.playClick();
                return 3;
            }
        }

        if (hit(mouseX, mouseY, hueBarX - 2, hueBarY - 3, hueBarW + 4, hueBarH + 6)) {
            float hue = Mth.clamp((float) (mouseX - hueBarX) / (float) Math.max(1, hueBarW), 0.0F, 1.0F);
            ClientThemeManager.setCustomAccentHsb(hue, 0.90F);
            SoundUtil.playClick();
            return 3;
        }
        if (hit(mouseX, mouseY, opacityBarX - 2, opacityBarY - 4, opacityBarW + 4, opacityBarH + 8)) {
            float norm = Mth.clamp((float) (mouseX - opacityBarX) / (float) Math.max(1, opacityBarW), 0.0F, 1.0F);
            ClientThemeManager.setPanelOpacity(0.55F + norm * 0.40F);
            SoundUtil.playClick();
            return 3;
        }
        if (hit(mouseX, mouseY, editHudBtnX, editHudBtnY, editHudBtnW, editHudBtnH)) {
            HudManager.setLayoutEditorActive(true, null);
            SoundUtil.playClick();
            return 3;
        }

        String[] labels = ClientThemeManager.GUI_SCALE_LABELS;
        for (int i = 0; i < labels.length; i++) {
            int px = sizePillStartX + i * (sizePillW + sizePillGap);
            if (hit(mouseX, mouseY, px, sizePillY, sizePillW, sizePillH)) {
                ClientThemeManager.setGuiScaleIndex(i);
                SoundUtil.playClick();
                return 3;
            }
        }

        if (hit(mouseX, mouseY, discordJoinX, discordJoinY, discordJoinW, discordJoinH)) {
            SoundUtil.playClick();
            try {
                Minecraft mc = Minecraft.getInstance();
                if (mc != null && mc.keyboardHandler != null) {
                    mc.keyboardHandler.setClipboard(DISCORD_INVITE_URL);
                }
                try {
                    Class<?> utilCls;
                    try { utilCls = Class.forName("net.minecraft.util.Util"); }
                    catch (Throwable t1) { utilCls = Class.forName("net.minecraft.Util"); }
                    Object platform = utilCls.getMethod("getPlatform").invoke(null);
                    try {
                        platform.getClass().getMethod("openUri", String.class).invoke(platform, DISCORD_INVITE_URL);
                    } catch (Throwable t2) {
                        platform.getClass().getMethod("openUri", java.net.URI.class).invoke(platform, java.net.URI.create(DISCORD_INVITE_URL));
                    }
                } catch (Throwable ignoredUri) {
                }
            } catch (Throwable ignored) {
            }
            HudManager.pushNotification("Discord", "Invite opened & copied!", HudManager.TYPE_ENABLED);
            return 3;
        }

        return 0;
    }
}
