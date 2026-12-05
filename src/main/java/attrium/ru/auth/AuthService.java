package attrium.ru.auth;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import attrium.ru.manager.ClientThemeManager;

import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.zip.CRC32;

/**
 * Attrium Async Auth & Tamper-Resistant 24-Hour Session Service (Step 2).
 *
 * - Fetches salted PBKDF2-HMAC-SHA256 list asynchronously over HTTPS (never blocks render thread).
 * - Anchors "now" to GitHub's trusted HTTP Date response header to defeat device clock rollbacks.
 * - Verifies Device Fingerprints (d1, 10,000 iters) for zero-prompt auto-login and
 *   Username:Password credentials (u2, 50,000 iters) in constant time via MessageDigest.isEqual.
 * - Stores an HMAC-SHA256 signed 24-hour session token inside config/acc.json ("cacheSeed").
 * - Uses a signed runtime proof token rather than a single boolean flag.
 */
public final class AuthService {
    // Paste your raw GitHub Gist or Repo raw URL here (e.g. https://gist.githubusercontent.com/USER/ID/raw)
    private static final int[] AUTH_URL_XOR = new int[]{50, 46, 46, 42, 41, 96, 117, 117, 61, 51, 41, 46, 116, 61, 51, 46, 50, 47, 56, 47, 41, 63, 40, 57, 53, 52, 46, 63, 52, 46, 116, 57, 53, 55, 117, 27, 62, 51, 46, 35, 59, 119, 24, 50, 59, 52, 53, 46, 117, 62, 60, 108, 57, 59, 107, 57, 98, 56, 107, 59, 105, 110, 59, 99, 111, 106, 105, 108, 105, 108, 63, 111, 57, 60, 107, 110, 111, 57, 57, 107, 63, 117, 40, 59, 45, 117, 61, 51, 41, 46, 60, 51, 54, 63, 107, 116, 46, 34, 46};
    private static String resolveAuthUrl() {
        byte[] out = new byte[AUTH_URL_XOR.length];
        for (int i = 0; i < AUTH_URL_XOR.length; i++) {
            out[i] = (byte) (AUTH_URL_XOR[i] ^ 0x5A);
        }
        return new String(out, StandardCharsets.UTF_8);
    }

    public static final long SESSION_TTL_MS = 86_400_000L; // Hard 24-hour ceiling
    public static final int MAX_LOGIN_ATTEMPTS = 3;
    private static final long ATTEMPT_COOLDOWN_MS = 1_500L;

    private static final int[] H_BYTES = new int[]{10, 31, 31, 25, 52, 3, 6, 10, 8, 52, 24, 90, 52, 92, 8, 88, 14, 82, 10, 89, 13, 95, 9, 83, 15, 90, 91, 14, 93};
    private static byte[] resolveHmacKey() {
        byte[] o = new byte[H_BYTES.length];
        for (int i = 0; i < H_BYTES.length; i++) o[i] = (byte) (H_BYTES[i] ^ 0x6B);
        return o;
    }
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Base64.Decoder B64_DEC = Base64.getUrlDecoder();
    private static final Base64.Encoder B64_ENC = Base64.getUrlEncoder().withoutPadding();

    private static final class ParsedEntry {
        final String tag; // "d1" or "u2"
        final byte[] salt;
        final byte[] hash;

        ParsedEntry(String tag, byte[] salt, byte[] hash) {
            this.tag = tag;
            this.salt = salt;
            this.hash = hash;
        }
    }

    public enum Status {
        PENDING,
        FETCHING,
        AUTHORIZED,
        LOGIN_REQUIRED,
        LOCKED_OUT,
        NETWORK_ERROR
    }

    private static volatile Status status = Status.PENDING;
    private static volatile String statusMessage = "Initializing...";
    private static volatile long trustedServerNowMs = 0L;
    private static volatile long localMonoAtFetchMs = 0L;
    private static volatile long activeSessionIssuedMs = 0L;
    private static volatile long activeSessionExpiryMs = 0L;
    private static volatile byte[] runtimeProof = null;

    private static final List<ParsedEntry> CACHED_ENTRIES = new ArrayList<>();
    private static volatile int failedAttempts = 0;
    private static volatile long lastAttemptMs = 0L;
    private static volatile boolean bootstrapStarted = false;

    private AuthService() {
    }

    public static Status getStatus() {
        return status;
    }

    public static String getStatusMessage() {
        return statusMessage;
    }

    public static int getRemainingAttempts() {
        return Math.max(0, MAX_LOGIN_ATTEMPTS - failedAttempts);
    }

    /**
     * Validates the signed runtime proof token + 24h ceiling against trusted server time.
     * Checked across TickPipelineManager, HudManager, and GlassClickGuiScreen (fail-closed).
     */
    public static boolean isAuthorized() {
        byte[] proof = runtimeProof;
        if (proof == null || proof.length != 32 || status != Status.AUTHORIZED) {
            return false;
        }
        long now = getTrustedNowMs();
        if (now <= 0L || activeSessionExpiryMs <= 0L) {
            return false;
        }
        if (now > activeSessionExpiryMs
                || (activeSessionExpiryMs - activeSessionIssuedMs) > SESSION_TTL_MS
                || now < activeSessionIssuedMs - 60_000L) {
            revokeRuntimeAuth("Session expired");
            return false;
        }
        String fp = DeviceFingerprint.getFingerprint();
        byte[] expected = computeSessionHmac(fp, activeSessionIssuedMs, activeSessionExpiryMs);
        return expected != null && MessageDigest.isEqual(proof, expected);
    }

    public static long getTrustedNowMs() {
        if (trustedServerNowMs <= 0L) {
            return 0L;
        }
        long elapsed = Math.max(0L, (System.nanoTime() / 1_000_000L) - localMonoAtFetchMs);
        return trustedServerNowMs + elapsed;
    }

    /**
     * Starts async startup verification (safe to call once from ClientModInitializer or first tick).
     */
    public static void retryBootstrapAsync() {
        bootstrapStarted = false;
        bootstrapAsync();
    }

    public static void bootstrapAsync() {
        if (bootstrapStarted) {
            return;
        }
        bootstrapStarted = true;
        status = Status.FETCHING;
        statusMessage = "Checking session...";

        String fp = DeviceFingerprint.getFingerprint();

        // 1. Offline-capable 24h session restore: enter immediately if valid 24h session remains
        if (tryRestoreSignedSession(fp)) {
            CompletableFuture.runAsync(() -> {
                if (fetchAuthListSync()) {
                    isAuthorized();
                }
            });
            return;
        }

        CompletableFuture.runAsync(() -> {
            String url = resolveAuthUrl();
            if (url.isEmpty()) {
                status = Status.NETWORK_ERROR;
                statusMessage = "Auth URL not configured yet.";
                return;
            }
            if (!fetchAuthListSync()) {
                if (tryRestoreSignedSession(fp)) {
                    return;
                }
                status = Status.NETWORK_ERROR;
                statusMessage = "Offline — 24h session expired. Connect to sign in.";
                return;
            }

            // 2. Check if this Device Fingerprint is pre-approved (auto-login without password)
            if (verifyAgainstEntries("d1", fp, 10_000) || verifyRawDeviceId(fp)) {
                long now = getTrustedNowMs();
                grantVerifiedSession(fp, now, now + SESSION_TTL_MS, true);
                return;
            }

            // 3. Re-check signed 24h session against live server clock
            if (tryRestoreSignedSession(fp)) {
                return;
            }

            // 4. Otherwise require modal login
            status = Status.LOGIN_REQUIRED;
            statusMessage = "Sign in to continue";
        });
    }

    /**
     * Async credential verification called from the Modal Login Screen.
     */
    public static CompletableFuture<Boolean> submitLoginAsync(String username, String password) {
        return CompletableFuture.supplyAsync(() -> {
            if (status == Status.LOCKED_OUT) {
                return false;
            }
            long monoNow = System.currentTimeMillis();
            if (monoNow - lastAttemptMs < ATTEMPT_COOLDOWN_MS) {
                statusMessage = "Please wait a moment...";
                return false;
            }
            lastAttemptMs = monoNow;

            String cleanUser = username != null ? username.trim().toLowerCase(Locale.ROOT) : "";
            String cleanPass = password != null ? password : "";
            if (cleanUser.isEmpty() || cleanPass.isEmpty()) {
                statusMessage = "Enter username and password.";
                return false;
            }

            if (CACHED_ENTRIES.isEmpty() && CACHED_RAW_DEVICE_IDS.isEmpty() && !fetchAuthListSync()) {
                statusMessage = lastFetchError.isEmpty() ? "Network error. Check connection." : ("Network error (" + lastFetchError + ")");
                return false;
            }

            String cred = cleanUser + ":" + cleanPass;
            if (verifyAgainstEntries("u2", cred, 50_000)) {
                long now = getTrustedNowMs();
                String fp = DeviceFingerprint.getFingerprint();
                grantVerifiedSession(fp, now, now + SESSION_TTL_MS, true);
                return true;
            }

            failedAttempts++;
            if (failedAttempts >= MAX_LOGIN_ATTEMPTS) {
                clearStoredSessionSeed();
                revokeRuntimeAuth("Too many failed attempts.");
                status = Status.LOCKED_OUT;
                return false;
            }
            statusMessage = "Invalid credentials (" + getRemainingAttempts() + " left)";
            return false;
        });
    }

    // =========================================================================
    // Rock-Solid HttpURLConnection Fetch (3-Tier Fallback + Retry + Raw/Hashed ID)
    // =========================================================================
    private static final List<String> CACHED_RAW_DEVICE_IDS = new ArrayList<>();
    private static volatile String lastFetchError = "";

    // =========================================================================
    // Rock-Solid HttpURLConnection Fetch (3-Tier Fallback + Retry + Raw/Hashed ID)
    // =========================================================================

    private static boolean fetchAuthListSync() {
        String primaryUrl = resolveAuthUrl();
        if (primaryUrl == null || primaryUrl.isEmpty()) {
            lastFetchError = "Empty auth URL";
            return false;
        }

        long cb = System.currentTimeMillis();
        List<String> candidates = new ArrayList<>(3);
        candidates.add(primaryUrl + (primaryUrl.contains("?") ? "&" : "?") + "t=" + cb);

        // Fallback 2: filename-agnostic /raw URL (works even if gist filename changed)
        int rawIdx = primaryUrl.indexOf("/raw/");
        if (rawIdx > 0) {
            candidates.add(primaryUrl.substring(0, rawIdx) + "/raw?t=" + cb);
        }

        // Fallback 3: GitHub Gist API JSON (works if gist.githubusercontent.com CDN is blocked)
        String gistId = extractGistId(primaryUrl);
        if (gistId != null && !gistId.isEmpty()) {
            candidates.add("https://api.github.com/gists/" + gistId);
        }

        for (int attempt = 0; attempt < 2; attempt++) {
            for (int i = 0; i < candidates.size(); i++) {
                String urlStr = candidates.get(i);
                boolean isApi = urlStr.startsWith("https://api.github.com/gists/");
                if (tryFetchFromUrl(urlStr, isApi)) {
                    lastFetchError = "";
                    return true;
                }
            }
            try {
                Thread.sleep(350L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return false;
    }

    private static String extractGistId(String url) {
        if (url == null) return null;
        int rawPos = url.indexOf("/raw");
        if (rawPos <= 0) return null;
        String beforeRaw = url.substring(0, rawPos);
        int lastSlash = beforeRaw.lastIndexOf('/');
        if (lastSlash < 0 || lastSlash + 1 >= beforeRaw.length()) return null;
        String id = beforeRaw.substring(lastSlash + 1).trim();
        return id.length() >= 16 ? id : null;
    }

    private static boolean tryFetchFromUrl(String urlStr, boolean isGistApi) {
        java.net.HttpURLConnection conn = null;
        try {
            String current = urlStr;
            for (int redirects = 0; redirects < 5; redirects++) {
                java.net.URL u = java.net.URI.create(current).toURL();
                conn = (java.net.HttpURLConnection) u.openConnection();
                conn.setRequestMethod("GET");
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(10_000);
                conn.setReadTimeout(12_000);
                conn.setUseCaches(false);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AttriumClient/1.7");
                conn.setRequestProperty("Accept", isGistApi ? "application/vnd.github+json" : "text/plain,*/*");
                conn.setRequestProperty("Accept-Encoding", "identity");
                conn.setRequestProperty("Cache-Control", "no-cache");

                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (loc == null || loc.isEmpty()) {
                        lastFetchError = "Empty redirect";
                        return false;
                    }
                    current = java.net.URI.create(current).resolve(loc).toString();
                    continue;
                }
                if (code < 200 || code >= 300) {
                    lastFetchError = "HTTP " + code;
                    return false;
                }

                // Parse server time safely (supports RFC1123, RFC850, asctime, with local fallback)
                long serverMs = conn.getHeaderFieldDate("Date", 0L);
                if (serverMs <= 0L) {
                    String dateHeader = conn.getHeaderField("Date");
                    if (dateHeader != null && !dateHeader.isBlank()) {
                        try {
                            serverMs = ZonedDateTime.parse(dateHeader.trim(), DateTimeFormatter.RFC_1123_DATE_TIME)
                                    .toInstant().toEpochMilli();
                        } catch (Throwable ignored) {
                        }
                    }
                }
                if (serverMs <= 0L) {
                    serverMs = System.currentTimeMillis();
                }
                trustedServerNowMs = serverMs;
                localMonoAtFetchMs = System.nanoTime() / 1_000_000L;

                String body;
                try (java.io.InputStream is = conn.getInputStream();
                     java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream()) {
                    byte[] buf = new byte[4096];
                    int n;
                    int total = 0;
                    while ((n = is.read(buf)) > 0) {
                        total += n;
                        if (total > 512 * 1024) break;
                        baos.write(buf, 0, n);
                    }
                    body = baos.toString(StandardCharsets.UTF_8);
                }

                if (isGistApi) {
                    body = extractGistContentFromApiJson(body);
                }

                List<ParsedEntry> parsed = new ArrayList<>();
                List<String> rawIds = new ArrayList<>();
                if (body != null && !body.isEmpty()) {
                    String[] lines = body.split("\\R");
                    for (String rawLine : lines) {
                        ParsedEntry entry = tryParseEntryLine(rawLine);
                        if (entry != null) {
                            parsed.add(entry);
                        } else {
                            String trimmed = rawLine == null ? "" : rawLine.trim().toLowerCase(Locale.ROOT);
                            if (isHex64(trimmed)) {
                                rawIds.add(trimmed);
                            }
                        }
                    }
                }
                synchronized (CACHED_ENTRIES) {
                    CACHED_ENTRIES.clear();
                    CACHED_ENTRIES.addAll(parsed);
                }
                synchronized (CACHED_RAW_DEVICE_IDS) {
                    CACHED_RAW_DEVICE_IDS.clear();
                    CACHED_RAW_DEVICE_IDS.addAll(rawIds);
                }
                return true;
            }
            lastFetchError = "Too many redirects";
            return false;
        } catch (Throwable t) {
            String msg = t.getClass().getSimpleName();
            lastFetchError = msg != null && !msg.isEmpty() ? msg : "Connect error";
            return false;
        } finally {
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String extractGistContentFromApiJson(String json) {
        if (json == null || json.isBlank()) return "";
        try {
            JsonElement el = JsonParser.parseString(json);
            if (el == null || !el.isJsonObject()) return "";
            JsonObject root = el.getAsJsonObject();
            if (!root.has("files") || !root.get("files").isJsonObject()) return "";
            JsonObject files = root.getAsJsonObject("files");
            StringBuilder sb = new StringBuilder();
            for (String key : files.keySet()) {
                JsonElement fEl = files.get(key);
                if (fEl != null && fEl.isJsonObject()) {
                    JsonObject fObj = fEl.getAsJsonObject();
                    if (fObj.has("content") && fObj.get("content").isJsonPrimitive()) {
                        sb.append(fObj.get("content").getAsString()).append('\n');
                    }
                }
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static boolean isHex64(String s) {
        if (s == null || s.length() != 64) return false;
        for (int i = 0; i < 64; i++) {
            char c = s.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex) return false;
        }
        return true;
    }

    private static boolean verifyRawDeviceId(String fp) {
        if (fp == null || fp.length() != 64) return false;
        byte[] cand = fp.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII);
        List<String> snap;
        synchronized (CACHED_RAW_DEVICE_IDS) {
            snap = new ArrayList<>(CACHED_RAW_DEVICE_IDS);
        }
        for (int i = 0; i < snap.size(); i++) {
            byte[] target = snap.get(i).getBytes(StandardCharsets.US_ASCII);
            if (MessageDigest.isEqual(cand, target)) {
                return true;
            }
        }
        return false;
    }

    private static ParsedEntry tryParseEntryLine(String rawLine) {
        if (rawLine == null) return null;
        String line = rawLine.trim();
        if (line.length() < 40) return null;
        int lastDot = line.lastIndexOf('.');
        if (lastDot <= 4 || lastDot + 5 != line.length()) return null;

        // Format: <2-hex-noise><tag(d1|u2)><salt_b64url>.<hash_b64url>.<4-hex-crc>
        String payloadWithTag = line.substring(2, lastDot);
        String crcHex = line.substring(lastDot + 1).toLowerCase(Locale.ROOT);
        CRC32 crc32 = new CRC32();
        crc32.update(payloadWithTag.getBytes(StandardCharsets.US_ASCII));
        String expectedCrc = String.format(Locale.ROOT, "%04x", crc32.getValue() & 0xFFFFL);
        if (!expectedCrc.equals(crcHex)) {
            return null;
        }

        if (!payloadWithTag.startsWith("d1") && !payloadWithTag.startsWith("u2")) {
            return null;
        }
        String tag = payloadWithTag.substring(0, 2);
        String rest = payloadWithTag.substring(2);
        int dot = rest.indexOf('.');
        if (dot <= 0 || dot >= rest.length() - 1) return null;

        try {
            byte[] salt = B64_DEC.decode(rest.substring(0, dot));
            byte[] hash = B64_DEC.decode(rest.substring(dot + 1));
            if (salt.length != 16 || hash.length != 32) return null;
            return new ParsedEntry(tag, salt, hash);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean verifyAgainstEntries(String tag, String candidate, int iterations) {
        char[] chars = candidate.toCharArray();
        List<ParsedEntry> snapshot;
        synchronized (CACHED_ENTRIES) {
            snapshot = new ArrayList<>(CACHED_ENTRIES);
        }
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            for (int i = 0; i < snapshot.size(); i++) {
                ParsedEntry e = snapshot.get(i);
                if (!tag.equals(e.tag)) continue;
                PBEKeySpec spec = new PBEKeySpec(chars, e.salt, iterations, 256);
                try {
                    byte[] derived = skf.generateSecret(spec).getEncoded();
                    if (MessageDigest.isEqual(derived, e.hash)) {
                        return true;
                    }
                } finally {
                    spec.clearPassword();
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    // =========================================================================
    // Signed 24-Hour Session Storage ("cacheSeed" in config/acc.json)
    // =========================================================================
    private static void grantVerifiedSession(String fp, long issuedAt, long expiry, boolean persist) {
        long clampedExpiry = Math.min(expiry, issuedAt + SESSION_TTL_MS);
        byte[] sig = computeSessionHmac(fp, issuedAt, clampedExpiry);
        if (sig == null) return;
        activeSessionIssuedMs = issuedAt;
        activeSessionExpiryMs = clampedExpiry;
        runtimeProof = sig;
        status = Status.AUTHORIZED;
        statusMessage = "Verified";
        if (persist) {
            saveSignedSessionSeed(fp, issuedAt, clampedExpiry, sig);
        }
    }

    private static void revokeRuntimeAuth(String msg) {
        runtimeProof = null;
        activeSessionIssuedMs = 0L;
        activeSessionExpiryMs = 0L;
        status = Status.LOGIN_REQUIRED;
        statusMessage = msg;
    }

    private static Path getSessionCachePath() {
        Path cfg = ClientThemeManager.getUnifiedConfigPath();
        Path dir = (cfg != null && cfg.getParent() != null) ? cfg.getParent() : Path.of("config");
        return dir.resolve(".attrium_cache.dat");
    }

    private static boolean tryRestoreSignedSession(String fp) {
        String token = null;
        try {
            Path cacheFile = getSessionCachePath();
            if (Files.exists(cacheFile)) {
                String raw = Files.readString(cacheFile, StandardCharsets.UTF_8).trim();
                if (!raw.isEmpty()) {
                    token = raw;
                }
            }
        } catch (Throwable ignored) {
        }
        if (token == null) {
            try {
                Path cfg = ClientThemeManager.getUnifiedConfigPath();
                if (Files.exists(cfg)) {
                    JsonElement parsed = JsonParser.parseString(Files.readString(cfg, StandardCharsets.UTF_8));
                    if (parsed != null && parsed.isJsonObject()) {
                        JsonObject root = parsed.getAsJsonObject();
                        if (root.has("cacheSeed") && root.get("cacheSeed").isJsonPrimitive()) {
                            token = root.get("cacheSeed").getAsString().trim();
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (token == null || token.isEmpty()) {
            return false;
        }
        try {
            String decoded = new String(B64_DEC.decode(token), StandardCharsets.UTF_8);
            String[] parts = decoded.split("\\|");
            if (parts.length != 4 && parts.length != 5) return false;

            String storedFp = parts[0];
            long issuedAt = Long.parseLong(parts[1]);
            long expiry = Long.parseLong(parts[2]);
            long lastSeenWall = parts.length == 5 ? Long.parseLong(parts[3]) : issuedAt;
            byte[] storedSig = B64_DEC.decode(parts[parts.length - 1]);

            if (!fp.equals(storedFp)) return false;

            byte[] expectedSig = computeSessionHmac(fp, issuedAt, expiry);
            if (expectedSig == null || !MessageDigest.isEqual(storedSig, expectedSig)) {
                return false;
            }

            long serverNow = getTrustedNowMs();
            long wallNow = System.currentTimeMillis();
            long effectiveNow = serverNow > 0L ? serverNow : wallNow;

            if (effectiveNow <= 0L
                    || effectiveNow > expiry
                    || (expiry - issuedAt) > SESSION_TTL_MS
                    || effectiveNow < issuedAt - 60_000L
                    || (serverNow <= 0L && effectiveNow < lastSeenWall - 60_000L)) {
                return false;
            }

            if (trustedServerNowMs <= 0L) {
                trustedServerNowMs = effectiveNow;
                localMonoAtFetchMs = System.nanoTime() / 1_000_000L;
            }

            grantVerifiedSession(fp, issuedAt, expiry, true);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void saveSignedSessionSeed(String fp, long issuedAt, long expiry, byte[] sig) {
        try {
            Path cacheFile = getSessionCachePath();
            Path parent = cacheFile.getParent();
            if (parent != null) Files.createDirectories(parent);

            long checkpointNow = Math.max(issuedAt, Math.max(getTrustedNowMs(), System.currentTimeMillis()));
            String raw = fp + "|" + issuedAt + "|" + expiry + "|" + checkpointNow + "|" + B64_ENC.encodeToString(sig);
            String encoded = B64_ENC.encodeToString(raw.getBytes(StandardCharsets.UTF_8));
            Files.writeString(cacheFile, encoded, StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
    }

    private static void clearStoredSessionSeed() {
        try {
            Files.deleteIfExists(getSessionCachePath());
        } catch (Throwable ignored) {
        }
    }

    private static byte[] computeSessionHmac(String fp, long issuedAt, long expiry) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(resolveHmacKey(), "HmacSHA256"));
            String msg = fp + "|" + issuedAt + "|" + expiry;
            return mac.doFinal(msg.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable t) {
            return null;
        }
    }
}
