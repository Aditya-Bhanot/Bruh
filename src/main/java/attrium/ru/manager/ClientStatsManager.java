package attrium.ru.manager;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tracks persistent lifetime Playtime & Kills with Attrium installed.
 * Saved to config/.attrium_stats.json (throttled every 60s + immediately on kill).
 * Zero per-frame allocations.
 */
public final class ClientStatsManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Set<Integer> COUNTED_DEAD_IDS = new HashSet<>(32);

    private static volatile boolean loaded = false;
    private static long totalPlaytimeSeconds = 0L;
    private static long totalKills = 0L;

    private static long lastTickWallMs = 0L;
    private static long accumMillis = 0L;
    private static long lastSaveWallMs = 0L;
    private static Object lastWorldRef = null;

    private static long cachedPlaytimeMin = -1L;
    private static String cachedPlaytimeStr = "0m";
    private static long cachedKillsVal = -1L;
    private static String cachedKillsStr = "0";

    private ClientStatsManager() {
    }

    private static Path getStatsPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(".attrium_stats.json");
    }

    public static void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (ClientStatsManager.class) {
            if (loaded) {
                return;
            }
            try {
                Path p = getStatsPath();
                if (Files.isRegularFile(p)) {
                    String raw = Files.readString(p, StandardCharsets.UTF_8);
                    JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
                    if (obj != null) {
                        if (obj.has("playtimeSec")) {
                            totalPlaytimeSeconds = Math.max(0L, obj.get("playtimeSec").getAsLong());
                        }
                        if (obj.has("kills")) {
                            totalKills = Math.max(0L, obj.get("kills").getAsLong());
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            loaded = true;
        }
    }

    public static void saveAsyncSafe() {
        try {
            Path p = getStatsPath();
            Files.createDirectories(p.getParent());
            JsonObject obj = new JsonObject();
            obj.addProperty("playtimeSec", totalPlaytimeSeconds);
            obj.addProperty("kills", totalKills);
            Files.writeString(p, GSON.toJson(obj), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
    }

    public static void onClientTick(Minecraft mc) {
        ensureLoaded();
        if (mc == null || mc.player == null || mc.level == null) {
            lastTickWallMs = 0L;
            return;
        }
        if (mc.level != lastWorldRef) {
            lastWorldRef = mc.level;
            COUNTED_DEAD_IDS.clear();
        }

        long now = System.currentTimeMillis();
        if (lastTickWallMs > 0L) {
            long delta = now - lastTickWallMs;
            if (delta > 0L && delta < 5_000L) {
                accumMillis += delta;
                if (accumMillis >= 1_000L) {
                    long secs = accumMillis / 1_000L;
                    totalPlaytimeSeconds += secs;
                    accumMillis -= secs * 1_000L;
                }
            }
        }
        lastTickWallMs = now;

        // Track player kills (last hurt player dying or nearby non-friend player dying)
        boolean killAdded = false;
        LivingEntity lastHurt = mc.player.getLastHurtMob();
        if (lastHurt instanceof Player targetPlayer && targetPlayer != mc.player) {
            if ((targetPlayer.getHealth() <= 0.0F || targetPlayer.isDeadOrDying())
                    && COUNTED_DEAD_IDS.add(targetPlayer.getId())) {
                totalKills++;
                killAdded = true;
            }
        }
        List<? extends Player> players = mc.level.players();
        for (int i = 0, sz = players.size(); i < sz; i++) {
            Player p = players.get(i);
            if (p == null || p == mc.player) continue;
            if ((p.getHealth() <= 0.0F || p.isDeadOrDying())
                    && mc.player.distanceToSqr(p) <= 100.0D
                    && COUNTED_DEAD_IDS.add(p.getId())) {
                totalKills++;
                killAdded = true;
            }
        }
        if (COUNTED_DEAD_IDS.size() > 64) {
            COUNTED_DEAD_IDS.clear();
        }

        if (killAdded || (now - lastSaveWallMs) >= 60_000L) {
            lastSaveWallMs = now;
            saveAsyncSafe();
        }
    }

    public static String getFormattedPlaytime() {
        ensureLoaded();
        long mins = totalPlaytimeSeconds / 60L;
        if (mins != cachedPlaytimeMin) {
            cachedPlaytimeMin = mins;
            long hrs = mins / 60L;
            long rem = mins % 60L;
            if (hrs > 0L) {
                cachedPlaytimeStr = hrs + "h " + (rem < 10 ? "0" : "") + rem + "m";
            } else {
                cachedPlaytimeStr = rem + "m";
            }
        }
        return cachedPlaytimeStr;
    }

    public static String getFormattedKills() {
        ensureLoaded();
        if (totalKills != cachedKillsVal) {
            cachedKillsVal = totalKills;
            if (totalKills >= 1000L) {
                cachedKillsStr = String.format(java.util.Locale.ROOT, "%.1fk", totalKills / 1000.0D);
            } else {
                cachedKillsStr = Long.toString(totalKills);
            }
        }
        return cachedKillsStr;
    }
}
