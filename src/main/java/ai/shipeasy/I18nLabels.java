package ai.shipeasy;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Fetches and caches a profile's published strings blob for the server-side
 * i18n helpers ({@code t}, {@code i18nInlineData}, {@code i18nLocale}).
 *
 * <p>Publishing is PROFILE-WIDE: the whole profile is snapshotted into one blob
 * served from {@code GET {cdn}/sdk/i18n/strings?profile=...}, authenticated by
 * the PUBLIC client key (the same key the browser loader uses). There is no
 * sub-profile unit, so the cache is keyed by (CDN base, client key, profile).
 *
 * <p>Failures never throw: they log at warn and return {@code null} (or the
 * last good blob, when there is one). A failure is remembered for a short
 * backoff so a down CDN costs one blocked request per window, not one per
 * {@code t()} call on every render.
 */
final class I18nLabels {
    /** Fetch seam: GET {@code url} with the client key; returns the body, throws on any failure. */
    interface Fetcher {
        byte[] get(String url, String clientKey) throws Exception;
    }

    static final Duration DEFAULT_TTL = Duration.ofSeconds(60);
    /** Retry window after a failed fetch — short, so a blip does not blank copy for a full TTL. */
    private static final long FAILURE_BACKOFF_MS = 10_000;
    /** Render path: a slow CDN must not hold a page for the HttpClient default. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(2);

    private static final class Entry {
        final Map<String, Object> blob; // null = remembered failure
        final long expiresAtMs;

        Entry(Map<String, Object> blob, long expiresAtMs) {
            this.blob = blob;
            this.expiresAtMs = expiresAtMs;
        }
    }

    private final ConcurrentHashMap<String, Entry> cache = new ConcurrentHashMap<>();
    private final ObjectMapper mapper;
    private volatile Fetcher fetcher;
    private volatile LongSupplier clock = System::currentTimeMillis;
    private volatile long ttlMs = DEFAULT_TTL.toMillis();

    I18nLabels(HttpClient http, ObjectMapper mapper) {
        this.mapper = mapper;
        this.fetcher = (url, clientKey) -> {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("X-SDK-Key", clientKey)
                .header("Accept", "application/json")
                .GET()
                .build();
            HttpResponse<byte[]> res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() != 200) throw new IOException("HTTP " + res.statusCode() + " fetching " + url);
            return res.body();
        };
    }

    void ttl(Duration ttl) {
        if (ttl != null && !ttl.isNegative()) this.ttlMs = ttl.toMillis();
    }

    long ttlMillis() {
        return ttlMs;
    }

    /** Test seams. */
    void fetcherForTest(Fetcher f) {
        this.fetcher = f;
    }

    void clockForTest(LongSupplier c) {
        this.clock = c;
    }

    /** Seed a blob that never expires (test seam behind {@code Engine.seedI18nForTest}). */
    void seed(String cdnBase, String clientKey, String profile, Map<String, Object> blob) {
        cache.put(cacheKey(cdnBase, clientKey, profile), new Entry(blob, Long.MAX_VALUE));
    }

    static String stringsUrl(String cdnBase, String profile) {
        return cdnBase + "/sdk/i18n/strings?profile=" + URLEncoder.encode(profile, StandardCharsets.UTF_8);
    }

    private static String cacheKey(String cdnBase, String clientKey, String profile) {
        return cdnBase + "\n" + clientKey + "\n" + profile;
    }

    /**
     * The {@code {"locale": ..., "strings": {...}}} blob for {@code profile}, or
     * {@code null}. With {@code networkAllowed == false} (an offline / test
     * engine) only an already-cached blob is returned — nothing is fetched.
     */
    @SuppressWarnings("unchecked")
    Map<String, Object> fetch(String cdnBase, String clientKey, String profile, boolean networkAllowed) {
        String key = cacheKey(cdnBase, clientKey, profile);
        long now = clock.getAsLong();
        Entry hit = cache.get(key);
        if (hit != null && now < hit.expiresAtMs) return hit.blob;
        if (!networkAllowed || clientKey == null || clientKey.isEmpty()) return hit == null ? null : hit.blob;

        try {
            Object parsed = mapper.readValue(fetcher.get(stringsUrl(cdnBase, profile), clientKey), Object.class);
            if (!(parsed instanceof Map)) throw new IOException("strings response is not a JSON object");
            Map<String, Object> blob = (Map<String, Object>) parsed;
            cache.put(key, new Entry(blob, now + ttlMs));
            return blob;
        } catch (Exception e) {
            Log.warn("i18n: failed to fetch strings for profile " + profile + ": " + e.getMessage());
            // Keep serving the last good blob (stale copy beats raw keys), and
            // remember the failure briefly so a down CDN is not hit per call.
            Map<String, Object> stale = hit == null ? null : hit.blob;
            cache.put(key, new Entry(stale, now + Math.min(ttlMs, FAILURE_BACKOFF_MS)));
            return stale;
        }
    }
}
