package ai.shipeasy;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Port of sdk-ruby spec/shipeasy/i18n_plurals_spec.rb (the cross-SDK test vectors). */
class I18nPluralsTest {

    @Test
    void coversLocaleFamilies() {
        assertEquals("few", I18nPlurals.category("pl", 22));
        assertEquals("many", I18nPlurals.category("pl", 25));
        assertEquals("few", I18nPlurals.category("cs", 3));
        assertEquals("one", I18nPlurals.category("fr", 0));
        assertEquals("two", I18nPlurals.category("ar", 2));
        assertEquals("other", I18nPlurals.category("ja", 1));
        assertEquals("one", I18nPlurals.category("xx-unknown", 1));
        assertEquals("many", I18nPlurals.category("ru:prod", 5));
    }

    @Test
    void eastSlavicAndFractions() {
        assertEquals("one", I18nPlurals.category("ru", 1));
        assertEquals("few", I18nPlurals.category("ru", 3));
        assertEquals("many", I18nPlurals.category("ru", 11));
        assertEquals("one", I18nPlurals.category("ru", 21));
        assertEquals("other", I18nPlurals.category("ru", 1.5));
        assertEquals("one", I18nPlurals.category("ru", 21.0)); // integral double counts as integer
        assertEquals("many", I18nPlurals.category("cs", 1.5));
        assertEquals("other", I18nPlurals.category("en", 1.5));
        assertEquals("one", I18nPlurals.category("en-GB", -1));
        assertEquals("zero", I18nPlurals.category("ar", 0));
        assertEquals("few", I18nPlurals.category("ar", 103));
        assertEquals("many", I18nPlurals.category("ar", 11));
        assertEquals("other", I18nPlurals.category("ar", 100));
    }

    @Test
    void candidateKeysTryCategoryThenOtherThenKey() {
        assertEquals(List.of("q.few", "q.other", "q"), I18nPlurals.candidateKeys("q", Map.of("count", 3), "ru"));
        assertEquals(List.of("q.other", "q"), I18nPlurals.candidateKeys("q", Map.of("count", 2), "en"));
        assertEquals(List.of("q"), I18nPlurals.candidateKeys("q", Map.of("count", "2"), "en"));
        assertEquals(List.of("q"), I18nPlurals.candidateKeys("q", Map.of("count", Double.NaN), "en"));
        assertEquals(List.of("q"), I18nPlurals.candidateKeys("q", null, "en"));
    }

    @Test
    void leavesMalformedBlocksAndMissingVariablesVerbatim() {
        assertEquals("{n, plural, one {x}", I18nPlurals.format("{n, plural, one {x}", Map.of("n", 1), "en"));
        assertEquals("{n, plural, one {x} other {y}}",
            I18nPlurals.format("{n, plural, one {x} other {y}}", Map.of(), "en"));
        assertEquals("a 3 ms", I18nPlurals.format(
            "{n, plural, one {a {m, plural, one {# m} other {# ms}}} other {# n}}", Map.of("n", 1, "m", 3), "en"));
    }

    @Test
    void exactBranchWinsAndHashIsTheCount() {
        String t = "У вас {count, plural, =0 {нет вопросов} one {# вопрос} few {# вопроса} many {# вопросов} other {# вопроса}}";
        assertEquals("У вас нет вопросов", I18nPlurals.format(t, Map.of("count", 0), "ru"));
        assertEquals("У вас 2 вопроса", I18nPlurals.format(t, Map.of("count", 2), "ru"));
        assertEquals("У вас 25 вопросов", I18nPlurals.format(t, Map.of("count", 25), "ru"));
        assertEquals("У вас 25 вопросов", I18nPlurals.format(t, Map.of("count", 25.0), "ru"));
        Map<String, Object> vars = new HashMap<>();
        vars.put("count", null);
        assertEquals(t, I18nPlurals.format(t, vars, "ru"));
    }

    @Test
    void skipsABadBlockButExpandsTheNextOne() {
        String t = "{x, plural, other {X}} and {n, plural, one {# thing} other {# things}}";
        assertEquals("{x, plural, other {X}} and 4 things", I18nPlurals.format(t, Map.of("n", 4), "en"));
    }
}
