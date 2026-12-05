package attrium.ru.manager;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages per-module Hold vs. Toggle keybind modes and live duplicate keybind
 * conflict detection across all Attrium modules (Zero Per-Frame Allocations).
 */
public final class BindModeManager {
    private static final Set<String> HOLD_MODULES = ConcurrentHashMap.newKeySet();
    private static final Map<Integer, Integer> KEY_USAGE_COUNTS = new ConcurrentHashMap<>();

    private BindModeManager() {
    }

    private static String norm(String moduleName) {
        return moduleName == null ? "" : moduleName.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean isHoldMode(String moduleName) {
        if (moduleName == null || moduleName.isEmpty()) {
            return false;
        }
        return HOLD_MODULES.contains(norm(moduleName));
    }

    public static void setHoldMode(String moduleName, boolean hold) {
        String key = norm(moduleName);
        if (key.isEmpty()) {
            return;
        }
        if (hold) {
            HOLD_MODULES.add(key);
        } else {
            HOLD_MODULES.remove(key);
        }
    }

    public static boolean toggleHoldMode(String moduleName) {
        String key = norm(moduleName);
        if (key.isEmpty()) {
            return false;
        }
        if (HOLD_MODULES.contains(key)) {
            HOLD_MODULES.remove(key);
            return false;
        }
        HOLD_MODULES.add(key);
        return true;
    }

    public static void clearHoldModes() {
        HOLD_MODULES.clear();
    }

    public static JsonArray toHoldModesJsonArray() {
        JsonArray arr = new JsonArray();
        for (String name : HOLD_MODULES) {
            if (name != null && !name.isEmpty()) {
                arr.add(name);
            }
        }
        return arr;
    }

    public static void loadHoldModesJsonArray(JsonArray arr) {
        HOLD_MODULES.clear();
        if (arr == null) {
            return;
        }
        for (JsonElement el : arr) {
            if (el != null && el.isJsonPrimitive()) {
                String n = norm(el.getAsString());
                if (!n.isEmpty()) {
                    HOLD_MODULES.add(n);
                }
            }
        }
    }

    public static void beginConflictScan() {
        KEY_USAGE_COUNTS.clear();
    }

    public static void recordBoundKey(int keyCode) {
        if (keyCode == -1 || keyCode == 0) return;
        if (keyCode == -1 || keyCode == 0 || keyCode == GLFW.GLFW_KEY_UNKNOWN) {
            return;
        }
        KEY_USAGE_COUNTS.merge(keyCode, 1, Integer::sum);
    }

    public static boolean hasKeyConflict(int keyCode) {
        if (keyCode == -1 || keyCode == 0) return false;
        if (keyCode == -1 || keyCode == 0 || keyCode == GLFW.GLFW_KEY_UNKNOWN) {
            return false;
        }
        Integer c = KEY_USAGE_COUNTS.get(keyCode);
        return c != null && c > 1;
    }

    public static int getKeyUsageCount(int keyCode) {
        if (keyCode == -1 || keyCode == 0 || keyCode == GLFW.GLFW_KEY_UNKNOWN) {
            return 0;
        }
        Integer c = KEY_USAGE_COUNTS.get(keyCode);
        return c != null ? c : 0;
    }
}
