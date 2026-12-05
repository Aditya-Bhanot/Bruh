package attrium.ru.utils.render;

import attrium.ru.api.module.Module;
import attrium.ru.api.module.impl.visual.NotificationsModule;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Zero-Overhead Self-Healing RenderSafeGuard (Minecraft 1.21.11).
 *
 * Isolates runtime exceptions across:
 *  1. Individual HUD widgets & 3D visual modules (auto-pauses after 2 consecutive errors).
 *  2. ClickGUI tabs/panels (`Modules`, `Configs`, `HUD`, `Friends`, `Client`) with one-click retry.
 *  3. Individual corrupted config settings during JSON profile loading (skips & heals cleanly).
 */
public final class RenderSafeGuard {
    private static final class ErrorTracker {
        int consecutiveErrors = 0;
        boolean isolated = false;
        long lastToastMs = 0L;
        String lastErrorSummary = "";
    }

    private static final Map<Module, ErrorTracker> TRACKERS = new ConcurrentHashMap<>();
    private static final Map<String, ErrorTracker> PANEL_TRACKERS = new ConcurrentHashMap<>();
    private static volatile boolean anyModuleHasErrors = false;
    private static volatile boolean anyPanelHasErrors = false;
    private static volatile long lastConfigToastMs = 0L;

    private RenderSafeGuard() {
    }

    // -------------------------------------------------------------------------
    // Module / HUD Widget Guard
    // -------------------------------------------------------------------------
    public static void onRenderSuccess(Module module) {
        if (!anyModuleHasErrors || module == null) {
            return;
        }
        ErrorTracker tracker = TRACKERS.get(module);
        if (tracker != null && tracker.consecutiveErrors != 0) {
            tracker.consecutiveErrors = 0;
        }
    }

    public static void onRenderFailure(Module module, Throwable t) {
        if (module == null) {
            return;
        }
        anyModuleHasErrors = true;
        ErrorTracker tracker = TRACKERS.computeIfAbsent(module, m -> new ErrorTracker());
        tracker.consecutiveErrors++;
        tracker.lastErrorSummary = formatShortError(t);
        if (tracker.consecutiveErrors >= 2) {
            tracker.consecutiveErrors = 0;
            try {
                if (module.isEnabled()) {
                    module.setEnabled(false);
                }
            } catch (Throwable ignored) {
            }
            long now = System.currentTimeMillis();
            if (now - tracker.lastToastMs > 5000L) {
                tracker.lastToastMs = now;
                String name = (module.getName() != null && !module.getName().isEmpty())
                        ? module.getName()
                        : module.getClass().getSimpleName();
                pushToastSafe("Widget Paused", name + " disabled (" + tracker.lastErrorSummary + ")", NotificationsModule.TYPE_DISABLED);
            }
        }
    }

    // -------------------------------------------------------------------------
    // ClickGUI Tab / Panel Isolation Guard
    // -------------------------------------------------------------------------
    public static boolean isPanelIsolated(String panelId) {
        if (!anyPanelHasErrors || panelId == null) {
            return false;
        }
        ErrorTracker tracker = PANEL_TRACKERS.get(panelId);
        return tracker != null && tracker.isolated;
    }

    public static void onPanelSuccess(String panelId) {
        if (!anyPanelHasErrors || panelId == null) {
            return;
        }
        ErrorTracker tracker = PANEL_TRACKERS.get(panelId);
        if (tracker != null && tracker.consecutiveErrors != 0) {
            tracker.consecutiveErrors = 0;
        }
    }

    public static void onPanelFailure(String panelId, Throwable t) {
        if (panelId == null || panelId.isEmpty()) {
            return;
        }
        anyPanelHasErrors = true;
        ErrorTracker tracker = PANEL_TRACKERS.computeIfAbsent(panelId, k -> new ErrorTracker());
        tracker.consecutiveErrors++;
        tracker.lastErrorSummary = formatShortError(t);
        if (tracker.consecutiveErrors >= 2) {
            tracker.isolated = true;
            tracker.consecutiveErrors = 0;
            long now = System.currentTimeMillis();
            if (now - tracker.lastToastMs > 5000L) {
                tracker.lastToastMs = now;
                pushToastSafe("GUI Guard", panelId + " tab paused (" + tracker.lastErrorSummary + ")", NotificationsModule.TYPE_DISABLED);
            }
        }
    }

    public static void resetPanel(String panelId) {
        if (panelId == null) {
            return;
        }
        ErrorTracker tracker = PANEL_TRACKERS.get(panelId);
        if (tracker != null) {
            tracker.isolated = false;
            tracker.consecutiveErrors = 0;
        }
    }

    public static String getPanelErrorSummary(String panelId) {
        if (panelId == null) {
            return "Render error";
        }
        ErrorTracker tracker = PANEL_TRACKERS.get(panelId);
        if (tracker == null || tracker.lastErrorSummary == null || tracker.lastErrorSummary.isEmpty()) {
            return "Render error";
        }
        return tracker.lastErrorSummary;
    }

    // -------------------------------------------------------------------------
    // Config Self-Healing Guard
    // -------------------------------------------------------------------------
    public static void onConfigSettingError(String moduleName, String settingName, Throwable t) {
        long now = System.currentTimeMillis();
        if (now - lastConfigToastMs > 4000L) {
            lastConfigToastMs = now;
            String mod = (moduleName != null && !moduleName.isEmpty()) ? moduleName : "Module";
            String set = (settingName != null && !settingName.isEmpty()) ? settingName : "setting";
            pushToastSafe("Config Healed", "Skipped corrupt " + mod + "." + set, NotificationsModule.TYPE_DISABLED);
        }
    }

    public static void onConfigLoadError(String profileName, Throwable t) {
        long now = System.currentTimeMillis();
        if (now - lastConfigToastMs > 4000L) {
            lastConfigToastMs = now;
            String prof = (profileName != null && !profileName.isEmpty()) ? profileName : "default";
            pushToastSafe("Config Guard", "Recovered '" + prof + "' (" + formatShortError(t) + ")", NotificationsModule.TYPE_DISABLED);
        }
    }

    private static String formatShortError(Throwable t) {
        if (t == null) {
            return "Error";
        }
        String simple = t.getClass().getSimpleName();
        return (simple != null && !simple.isEmpty()) ? simple : "Exception";
    }

    private static void pushToastSafe(String title, String message, int type) {
        try {
            NotificationsModule.pushCustom(title, message, type);
        } catch (Throwable ignored) {
        }
    }
}
