package ai.shipeasy;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.FormatStyle;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ports sdk-ts src/__tests__/i18n-format.test.ts: formatters bound to the
 * profile's locale (shipeasy #743) — Russian copy with Russian dates, numbers
 * and lists.
 */
class I18nFormatTest {
    private static final Instant D = Instant.parse("2026-12-11T12:00:00Z");
    private static final ZoneOffset UTC = ZoneOffset.UTC;
    private final I18nFormat ru = I18nFormat.of("ru");
    private final I18nFormat en = I18nFormat.of("en");

    @Test
    void datesAndTimesInTheLocale() {
        assertTrue(ru.date(D, FormatStyle.FULL, UTC).contains("декабря"), ru.date(D, FormatStyle.FULL, UTC));
        // Default: the locale's short numeric date, with the full year like Intl.
        assertEquals("11.12.2026", ru.date(D, null, UTC));
        assertEquals("12/11/2026", en.date(D, null, UTC));
        assertEquals("11.12.2026", I18nFormat.of("de").date(D, null, UTC));
        assertEquals("12:00", ru.time(D, null, UTC));
        String enTime = en.time(D, null, UTC);
        assertTrue(enTime.startsWith("12:00") && enTime.endsWith("PM"), enTime);
        // epoch ms, ISO strings, java.util.Date and LocalDate all read as dates
        assertEquals(ru.date(D.toEpochMilli(), null, UTC), ru.date(D.toString(), null, UTC));
        assertEquals(ru.date(Date.from(D), null, UTC), ru.date(LocalDate.of(2026, 12, 11), null, UTC));
        assertEquals("11.12.2026", ru.date("2026-12-11T12:00:00+05:00", null, UTC));
    }

    @Test
    void fullYearOnlyWidensTwoLetterYears() {
        assertEquals("M/d/y", I18nFormat.fullYear("M/d/yy"));
        assertEquals("dd.MM.y", I18nFormat.fullYear("dd.MM.y"));
        assertEquals("yyyy-MM-dd", I18nFormat.fullYear("yyyy-MM-dd"));
        assertEquals("'yy' d.M.y", I18nFormat.fullYear("'yy' d.M.yy"));
    }

    @Test
    void numbersCurrencyAndListsInTheLocale() {
        assertEquals(NumberFormat.getNumberInstance(Locale.forLanguageTag("ru")).format(1234567.5), ru.number(1234567.5));
        assertTrue(ru.number(1234567.5).endsWith(",5"));
        assertEquals("1,234,567.5", en.number(1234567.5));
        assertEquals("1.235", en.number(1.2345)); // half-up like Intl, 3 fraction digits
        assertEquals("12,345,678,901,234.5", en.number(new BigDecimal("12345678901234.5")));
        String eur = ru.currency(10, "EUR");
        assertTrue(eur.contains("10,00") && eur.contains("€"), eur);
        assertEquals("€10.00", en.currency(10, "EUR"));
        assertEquals("¥1,235", en.currency(1234.5, "jpy")); // JPY has no minor unit
        assertEquals("портале пациента и email", ru.list(List.of("портале пациента", "email")));
        assertEquals("a или b", ru.list(new LinkedHashSet<>(List.of("a", "b")), I18nFormat.ListType.DISJUNCTION));
        assertEquals("a, b и c", ru.list(List.of("a", "b", "c")));
        assertEquals("a and b", en.list(List.of("a", "b")));
        assertEquals("a, b, and c", en.list(List.of("a", "b", "c")));
        assertEquals("a, b or c", I18nFormat.of("en-GB").list(List.of("a", "b", "c"), I18nFormat.ListType.DISJUNCTION));
        assertEquals("Francia e Italia", I18nFormat.of("es").list(List.of("Francia", "Italia")));
        assertEquals("siete u ocho", I18nFormat.of("es").list(List.of("siete", "ocho"), I18nFormat.ListType.DISJUNCTION));
        assertEquals("a、b和c", I18nFormat.of("zh").list(List.of("a", "b", "c")));
        assertEquals("solo", en.list(List.of("solo")));
        assertEquals("", en.list(List.of()));
        // unknown language: locale-neutral rendering
        assertEquals("a, b, c", I18nFormat.of("xx").list(List.of("a", "b", "c")));
    }

    @Test
    void relativeTimeFromADateOrAnAmount() {
        long now = D.toEpochMilli();
        long day = 24L * 3600 * 1000;
        assertEquals("в прошлом месяце", ru.relative(now - 31 * day, now));
        assertEquals("3 дня назад", ru.relative(now - 3 * day, now));
        assertEquals("через 2 часа", ru.relative(now + 2 * 3600 * 1000, now));
        assertEquals("сейчас", ru.relative(now, now));
        assertEquals("вчера", ru.relative(-1, I18nFormat.Unit.DAY));
        assertEquals("1 день назад", ru.relative(-1, I18nFormat.Unit.DAY, I18nFormat.Numeric.ALWAYS));
        assertEquals("5 лет назад", ru.relative(-5, I18nFormat.Unit.YEAR));
        assertEquals("через 21 минуту", ru.relative(21, I18nFormat.Unit.MINUTE));
        assertEquals("yesterday", en.relative(-1, I18nFormat.Unit.DAY));
        assertEquals("in 3 weeks", en.relative(3, I18nFormat.Unit.WEEK));
        assertEquals("1 hour ago", en.relative(Instant.ofEpochMilli(now - 3600 * 1000), Instant.ofEpochMilli(now)));
        assertEquals("vor 2 Tagen", I18nFormat.of("de").relative(-2, I18nFormat.Unit.DAY, I18nFormat.Numeric.ALWAYS));
        assertEquals("il y a 2 jours", I18nFormat.of("fr").relative(-2, I18nFormat.Unit.DAY, I18nFormat.Numeric.ALWAYS));
        assertEquals("dentro de 1 mes", I18nFormat.of("es").relative(1, I18nFormat.Unit.MONTH, I18nFormat.Numeric.ALWAYS));
        // a language without a table reads English
        assertEquals("in 2 days", I18nFormat.of("ja").relative(2, I18nFormat.Unit.DAY));
    }

    @Test
    void neverThrowsOnBadInput() {
        assertEquals("Invalid Date", en.date("not a date"));
        assertEquals("Invalid Date", en.time(null));
        assertEquals("Invalid Date", en.relative("not a date"));
        assertEquals("Invalid Date", en.date(Double.NaN));
        I18nFormat bad = I18nFormat.of("not_a_locale!");
        assertDoesNotThrow(() -> bad.number(1));
        assertDoesNotThrow(() -> bad.date(D));
        assertDoesNotThrow(() -> bad.relative(-1, I18nFormat.Unit.DAY));
        assertNotNull(I18nFormat.of(null).number(1.5));
        assertEquals("1.5", I18nFormat.of(null).number(1.5));
        assertEquals("10 NOPE", en.currency(10, "NOPE"));
        assertEquals("NaN", en.number(null));
        assertEquals("NaN", en.relative(Double.NaN, I18nFormat.Unit.DAY));
    }

    @Test
    void localeFromProfile() {
        assertEquals("ru", I18nFormat.localeFromProfile("ru:prod"));
        assertEquals("pt-BR", I18nFormat.localeFromProfile("pt-BR:staging"));
        assertEquals("zh-Hant", I18nFormat.localeFromProfile("zh-Hant:prod"));
        assertEquals(null, I18nFormat.localeFromProfile("marketing"));
        assertEquals(null, I18nFormat.localeFromProfile(""));
        assertEquals(null, I18nFormat.localeFromProfile(null));
    }
}
