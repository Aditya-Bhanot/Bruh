package attrium.ru.manager;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Persistent one-tap Module Favorites (★) backed by config/.attrium_favorites.json.
 * Lock-free reads on the ClickGUI render thread.
 */
public final class ModuleFavoritesManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Set<String> FAVORITES = ConcurrentHashMap.newKeySet();
    private static volatile boolean loaded = false;

    private ModuleFavoritesManager() {
    }

    private static Path getPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(".attrium_favorites.json");
    }

    public static void ensureLoaded() {
        if (loaded) return;
        synchronized (ModuleFavoritesManager.class) {
            if (loaded) return;
            try {
                Path p = getPath();
                if (Files.isRegularFile(p)) {
                    String raw = Files.readString(p, StandardCharsets.UTF_8);
                    JsonArray arr = JsonParser.parseString(raw).getAsJsonArray();
                    if (arr != null) {
                        for (JsonElement el : arr) {
                            if (el != null && el.isJsonPrimitive()) {
                                String k = el.getAsString().trim().toLowerCase(Locale.ROOT);
                                if (!k.isEmpty()) FAVORITES.add(k);
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            loaded = true;
        }
    }

    public static boolean isFavorite(String moduleName) {
        if (moduleName == null || moduleName.isEmpty()) return false;
        ensureLoaded();
        return FAVORITES.contains(moduleName.trim().toLowerCase(Locale.ROOT));
    }

    public static boolean toggleFavorite(String moduleName) {
        if (moduleName == null || moduleName.isEmpty()) return false;
        ensureLoaded();
        String key = moduleName.trim().toLowerCase(Locale.ROOT);
        boolean nowFav;
        if (FAVORITES.contains(key)) {
            FAVORITES.remove(key);
            nowFav = false;
        } else {
            FAVORITES.add(key);
            nowFav = true;
        }
        save();
        return nowFav;
    }

    private static void save() {
        try {
            Path p = getPath();
            Files.createDirectories(p.getParent());
            JsonArray arr = new JsonArray();
            for (String k : FAVORITES) {
                arr.add(k);
            }
            Files.writeString(p, GSON.toJson(arr), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
    }
}
