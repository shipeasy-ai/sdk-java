package ai.shipeasy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Server-side i18n: t() / locale / formatters / inline data / head tags
 * (shipeasy ops #743 / #744 / #740 parity with sdk-ruby 4.9.1 + sdk-ts 9.7.0).
 */
class I18nServerTest {

    @AfterEach
    void reset() {
        Shipeasy.resetForTest();
    }

    private static final Map<String, Object> RU = Map.of(
        "q.count.one", "{{count}} вопрос",
        "q.count.few", "{{count}} вопроса",
        "q.count.many", "{{count}} вопросов",
        "q.count.other", "{{count}} вопроса",
        "q", "У вас {count, plural, =0 {нет вопросов} one {# вопрос} few {# вопроса} many {# вопросов} other {# вопроса}}",
        "hello", "Привет, {{name}}");

    /** An offline (no-network) engine carrying tag defaults, with the ru:prod blob seeded. */
    private static Engine engine() {
        Engine e = Engine.fromSnapshot(Map.of(), Map.of())
            .tagDefaults("sdk_client_abc", "en:prod", null, "https://cdn.example.test");
        e.seedI18nForTest("ru:prod", Map.of("locale", "ru", "strings", RU));
        e.seedI18nForTest("en:prod", Map.of("locale", "en", "strings", Map.of(
            "a.other", "{{count}} things", "b", "{{count}} b", "greeting", "Hello")));
        return e;
    }

    @Test
    void picksTheRussianOneFewManyFormByCount() {
        Engine e = engine();
        assertEquals("1 вопрос", e.t("q.count", Map.of("count", 1), "ru:prod"));
        assertEquals("3 вопроса", e.t("q.count", Map.of("count", 3), "ru:prod"));
        assertEquals("5 вопросов", e.t("q.count", Map.of("count", 5), "ru:prod"));
        assertEquals("11 вопросов", e.t("q.count", Map.of("count", 11), "ru:prod"));
        assertEquals("21 вопрос", e.t("q.count", Map.of("count", 21), "ru:prod"));
        assertEquals("1.5 вопроса", e.t("q.count", Map.of("count", 1.5), "ru:prod"));
    }

    @Test
    void fallsBackToOtherThenTheBareKeyAndIgnoresNonNumericCount() {
        Engine e = engine();
        assertEquals("1 things", e.t("a", Map.of("count", 1)));
        assertEquals("2 b", e.t("b", Map.of("count", 2)));
        assertEquals("2 b", e.t("b", Map.of("count", "2")));
    }

    @Test
    void expandsIcuPluralBlocksWithTheLocaleRule() {
        Engine e = engine();
        assertEquals("У вас нет вопросов", e.t("q", Map.of("count", 0), "ru:prod"));
        assertEquals("У вас 2 вопроса", e.t("q", Map.of("count", 2), "ru:prod"));
        assertEquals("У вас 25 вопросов", e.t("q", Map.of("count", 25), "ru:prod"));
    }

    @Test
    void interpolatesAndReturnsTheKeyWhenMissing() {
        Engine e = engine();
        assertEquals("Привет, Ада", e.t("hello", Map.of("name", "Ада"), "ru:prod"));
        assertEquals("Hello", e.t("greeting"));
        assertEquals("missing.key", e.t("missing.key"));
        // no blob for the profile at all → the key
        assertEquals("greeting", e.t("greeting", null, "de:prod"));
    }

    @Test
    void aMissingKeyRendersTheFallbackWithTheSameRules() {
        Engine e = engine();
        // found key wins over the fallback
        assertEquals("Привет, Ада", e.t("hello", "Hi, {{name}}", Map.of("name", "Ада"), "ru:prod"));
        // missing key → fallback, interpolated and pluralised
        assertEquals("Welcome, Ada", e.t("email.subject", "Welcome, {{name}}", Map.of("name", "Ada")));
        assertEquals("У вас 5 вопросов", e.t("nope",
            "У вас {count, plural, one {# вопрос} few {# вопроса} many {# вопросов} other {# вопроса}}",
            Map.of("count", 5), "ru:prod"));
        assertEquals("Plain", e.t("nope", "Plain"));
        // an unfetchable profile (no blob) → the fallback too, in that profile's language
        assertEquals("2 Tage", e.t("days", "{count, plural, one {# Tag} other {# Tage}}", Map.of("count", 2), "de:prod"));
        // no fallback → the key, still interpolated like sdk-ruby
        assertEquals("nope", e.t("nope", (String) null));
        assertEquals("nope", e.t("nope", (String) null, null, "de:prod"));
        assertEquals("nope", e.t("nope", (Map<String, ?>) null));
    }

    @Test
    void testModeIgnoresTheFallbackAndReturnsTheKey() {
        Engine e = Engine.forTesting();
        assertEquals("k", e.t("k", "Fallback {{x}}", Map.of("x", 1)));
    }

    @Test
    void anUnreachableProfileReturnsTheFallback() {
        Recorder rec = new Recorder();
        rec.fail = true;
        try (Engine e = online(rec, new AtomicLong(0))) {
            assertEquals("Hi Ada", e.t("k", "Hi {{name}}", Map.of("name", "Ada")));
            assertEquals("k", e.t("k"));
        }
    }

    @Test
    void testModeReturnsTheKeyVerbatim() {
        Engine e = Engine.forTesting().tagDefaults("sdk_client_abc", "ru:prod", null, null);
        e.seedI18nForTest("ru:prod", Map.of("strings", RU));
        assertEquals("hello", e.t("hello", Map.of("name", "x")));
    }

    @Test
    void localeIsTheBlobsElseTheProfileLanguageElseEn() {
        Engine e = engine();
        assertEquals("ru", e.i18nLocale("ru:prod"));
        e.seedI18nForTest("pt-BR:prod", Map.of("strings", Map.of()));
        assertEquals("pt-BR", e.i18nLocale("pt-BR:prod"));
        assertEquals("fr", e.i18nLocale("fr:prod")); // no blob
        assertEquals("en", e.i18nLocale("marketing"));
        e.seedI18nForTest("uk:prod", Map.of("locale", "uk-UA", "strings", Map.of()));
        assertEquals("uk-UA", e.i18nLocale("uk:prod"));
    }

    @Test
    void formatIsBoundToTheProfileLocale() {
        Engine e = engine();
        assertEquals("ru", e.i18nFormat("ru:prod").locale());
        assertEquals("a и b", e.i18nFormat("ru:prod").list(List.of("a", "b")));
        assertEquals("a and b", e.i18nFormat().list(List.of("a", "b")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void inlineDataIsEscapedJsonThatCannotBreakOut() throws Exception {
        Engine e = Engine.fromSnapshot(Map.of(), Map.of()).tagDefaults("k", "en:prod", null, null);
        Map<String, Object> strings = Map.of("x", "</script><!-- &  ");
        e.seedI18nForTest("en:prod", Map.of("locale", "en", "strings", strings));
        String tag = e.i18nInlineData();
        assertTrue(tag.startsWith("<script id=\"i18n-data\" type=\"application/json\">"), tag);
        assertTrue(tag.endsWith("</script>"));
        String body = tag.substring(tag.indexOf('>') + 1, tag.length() - "</script>".length());
        assertFalse(body.contains("<") || body.contains(">") || body.contains("&") || body.contains(" "), body);
        Map<String, Object> parsed = new ObjectMapper().readValue(body, Map.class);
        assertEquals(strings, parsed.get("strings"));
        assertEquals("", e.i18nInlineData("de:prod"), "no blob → nothing inlined");
    }

    @Test
    void headTagsCarryTheSameProfileOnBothHalves() {
        Engine e = engine();
        String head = e.i18nHeadTags("ru:prod");
        assertTrue(head.contains("i18n-data"));
        assertTrue(head.contains("\"locale\":\"ru\""));
        assertTrue(head.contains("data-profile=\"ru:prod\""));
        assertFalse(head.contains("data-profile=\"en:prod\""));
        assertEquals(head.split("<script", -1).length, head.split("</script>", -1).length);
        assertFalse(head.contains("/>"));

        String def = e.i18nHeadTags();
        assertTrue(def.contains("data-profile=\"en:prod\""));
        assertTrue(def.contains("Hello"));
        // nothing to inline → just the loader
        assertTrue(e.i18nHeadTags("de:prod").startsWith("<script src="));
    }

    @Test
    void scriptTagHonoursPerCallProfileAndHideUntilReady() {
        Engine e = engine();
        assertTrue(e.i18nScriptTag(null, "ru:prod", null).contains("data-profile=\"ru:prod\""));
        assertFalse(e.i18nScriptTag().contains("data-hide-until-ready"));
        String hidden = e.i18nScriptTag(null, null, null, true);
        assertTrue(hidden.contains("data-hide-until-ready=\"true\""));
        assertTrue(hidden.endsWith("></script>"));
    }

    @Test
    void facadeStaticsResolveTheConfiguredEngine() {
        Engine e = engine();
        Shipeasy.useEngineForTest(e, null);
        assertEquals("3 вопроса", Shipeasy.t("q.count", Map.of("count", 3), "ru:prod"));
        assertEquals("Hello", Shipeasy.t("greeting"));
        assertEquals("Fallback", Shipeasy.t("missing", "Fallback"));
        assertEquals("3 items", Shipeasy.t("missing", "{{count}} items", Map.of("count", 3)));
        assertEquals("3 вопроса", Shipeasy.t("q.count", "x", Map.of("count", 3), "ru:prod"));
        assertEquals("ru", Shipeasy.i18nLocale("ru:prod"));
        assertEquals("en", Shipeasy.i18nLocale());
        assertEquals("вчера", Shipeasy.i18nFormat("ru:prod").relative(-1, I18nFormat.Unit.DAY));
        assertTrue(Shipeasy.i18nInlineData("ru:prod").contains("i18n-data"));
        assertTrue(Shipeasy.i18nHeadTags("ru:prod").contains("data-profile=\"ru:prod\""));

        Shipeasy.configureForTesting(Shipeasy.testOptions().clientKey("k").profile("ru:prod"));
        assertEquals("q.count", Shipeasy.t("q.count", Map.of("count", 3)));
        assertEquals("q.count", Shipeasy.t("q.count", "fallback"));
        assertEquals("ru", Shipeasy.i18nLocale());
    }

    // ---- the label fetcher: wire contract, cache TTL, failure handling ----

    private static final class Recorder implements I18nLabels.Fetcher {
        final List<String> urls = new ArrayList<>();
        final List<String> keys = new ArrayList<>();
        volatile boolean fail;

        @Override
        public byte[] get(String url, String clientKey) throws Exception {
            urls.add(url);
            keys.add(clientKey);
            if (fail) throw new java.io.IOException("HTTP 503");
            String profile = URLDecoder.decode(url.substring(url.indexOf("profile=") + 8), StandardCharsets.UTF_8);
            return ("{\"locale\":\"" + profile.split(":")[0] + "\",\"strings\":{\"k\":\"v" + urls.size() + "\"}}")
                .getBytes(StandardCharsets.UTF_8);
        }
    }

    /** A network-enabled engine whose fetches hit the recorder and whose clock the test drives. */
    private static Engine online(Recorder rec, AtomicLong clock) {
        Engine e = new Engine("sdk_server_x", null, "development", Boolean.FALSE, Boolean.TRUE, LogLevel.WARN)
            .tagDefaults("sdk_client_abc", "en:prod", null, "https://cdn.example.test");
        e.i18nLabelsForTest().fetcherForTest(rec);
        e.i18nLabelsForTest().clockForTest(clock::get);
        return e;
    }

    @Test
    void fetchesTheProfileBlobWithTheClientKeyAndCachesForTheTtl() {
        Recorder rec = new Recorder();
        AtomicLong clock = new AtomicLong(1_000_000);
        try (Engine e = online(rec, clock)) {
            assertEquals("v1", e.t("k", null, "pt-BR:prod"));
            assertEquals(List.of("https://cdn.example.test/sdk/i18n/strings?profile=pt-BR%3Aprod"), rec.urls);
            assertEquals(List.of("sdk_client_abc"), rec.keys); // the PUBLIC key, never the server key
            assertEquals("pt-BR", e.i18nLocale("pt-BR:prod"));
            assertEquals("v1", e.t("k", null, "pt-BR:prod"));
            assertEquals(1, rec.urls.size(), "served from cache inside the TTL");

            clock.addAndGet(60_001);
            assertEquals("v2", e.t("k", null, "pt-BR:prod"));
            assertEquals(2, rec.urls.size(), "refetched after the default 60s TTL");
        }
    }

    @Test
    void ttlIsConfigurable() {
        Recorder rec = new Recorder();
        AtomicLong clock = new AtomicLong(0);
        try (Engine e = online(rec, clock).i18nCacheTtl(Duration.ofSeconds(5))) {
            e.t("k");
            clock.addAndGet(5_001);
            e.t("k");
            assertEquals(2, rec.urls.size());
        }
    }

    @Test
    void aFailedFetchKeepsTheLastGoodBlobAndBacksOff() {
        Recorder rec = new Recorder();
        AtomicLong clock = new AtomicLong(0);
        try (Engine e = online(rec, clock)) {
            assertEquals("v1", e.t("k"));
            rec.fail = true;
            clock.addAndGet(61_000);
            assertEquals("v1", e.t("k"), "stale copy beats raw keys");
            int calls = rec.urls.size();
            assertEquals("v1", e.t("k"));
            assertEquals(calls, rec.urls.size(), "a failure is remembered for a short backoff");
        }
    }

    @Test
    void aFailedFirstFetchReturnsTheKeyAndNeverThrows() {
        Recorder rec = new Recorder();
        rec.fail = true;
        try (Engine e = online(rec, new AtomicLong(0))) {
            assertEquals("k", e.t("k"));
            assertEquals("", e.i18nInlineData());
            assertEquals("en", e.i18nLocale());
        }
    }

    @Test
    void anOfflineEngineNeverFetches() {
        Recorder rec = new Recorder();
        Engine e = new Engine("sdk_server_x", null, "development", Boolean.FALSE, Boolean.FALSE, LogLevel.WARN)
            .tagDefaults("sdk_client_abc", "en:prod", null, null);
        e.i18nLabelsForTest().fetcherForTest(rec);
        assertEquals("k", e.t("k"));
        assertTrue(rec.urls.isEmpty());
        e.close();
    }

    @Test
    void noClientKeyMeansNoFetch() {
        Recorder rec = new Recorder();
        Engine e = new Engine("sdk_server_x", null, "development", Boolean.FALSE, Boolean.TRUE, LogLevel.WARN);
        e.i18nLabelsForTest().fetcherForTest(rec);
        assertEquals("k", e.t("k"));
        assertTrue(rec.urls.isEmpty());
        e.close();
    }

    @Test
    void optionsCarryTheTtl() {
        assertEquals(Duration.ofSeconds(9), Shipeasy.options("x").i18nCacheTtl(Duration.ofSeconds(9)).i18nCacheTtl);
        assertNull(Shipeasy.options("x").i18nCacheTtl);
    }
}
