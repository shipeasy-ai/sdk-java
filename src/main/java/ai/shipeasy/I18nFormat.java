package ai.shipeasy;

import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.chrono.IsoChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.FormatStyle;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Currency;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Locale-bound formatters for server-rendered copy: dates, times, numbers,
 * money, lists and relative times in the locale of an i18n profile, so Russian
 * copy comes with Russian dates and numbers. Obtain one with
 * {@code Shipeasy.i18nFormat(profile)}; it is bound to
 * {@code Shipeasy.i18nLocale(profile)}.
 *
 * <p>Same semantics and defaults as sdk-ts {@code i18n.format}: {@code date}
 * defaults to the locale's short numeric date, {@code time} to hour and minute,
 * {@code list} to a conjunction, {@code relative} to {@code Numeric.AUTO}
 * ("yesterday" rather than "1 day ago").
 *
 * <p>Backed by the JDK's own locale data ({@code java.text} /
 * {@code java.time}), so there is no extra dependency. The JDK this SDK targets
 * (11) has no list or relative-time formatter, so those two use a small built-in
 * table for common languages; any other language gets a locale-neutral list and
 * English relative times.
 *
 * <p><strong>Never throws.</strong> An unparseable date renders
 * {@code "Invalid Date"} (what JavaScript prints), an unknown currency code
 * renders the plain number followed by the code, and a malformed locale formats
 * in the locale-neutral root locale. One bad value must not take a page down.
 *
 * <p>Date inputs ({@code Object value}) accept {@link Instant}, {@link Date},
 * {@link Calendar}, {@link ZonedDateTime}, {@link OffsetDateTime},
 * {@link LocalDateTime}, {@link LocalDate}, epoch milliseconds as a
 * {@link Number}, or an ISO-8601 string. Values without a zone are read in, and
 * instants are shown in, the zone passed (default: the system zone, like
 * {@code Intl} on a server); a zoned value keeps its own zone unless one is
 * passed.
 */
public final class I18nFormat {

    /** Relative-time unit for {@link #relative(Number, Unit)}. */
    public enum Unit { YEAR, MONTH, WEEK, DAY, HOUR, MINUTE, SECOND }

    /**
     * {@code AUTO} (default) uses words where the language has them
     * ("yesterday", "next week"); {@code ALWAYS} keeps the number ("1 day ago").
     */
    public enum Numeric { AUTO, ALWAYS }

    /** {@code CONJUNCTION} ("a, b and c", the default) or {@code DISJUNCTION} ("a, b or c"). */
    public enum ListType { CONJUNCTION, DISJUNCTION }

    /** What JavaScript renders for an invalid date — shared across SDKs. */
    static final String INVALID_DATE = "Invalid Date";

    // Profiles are named <locale>:<env>; a head that is not a BCP 47-shaped
    // tag (a custom "marketing" profile) names no locale. Same rule as sdk-ts.
    private static final Pattern LOCALE_TAG = Pattern.compile("^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$");

    private final String tag;
    private final Locale locale;
    private final String lang;

    private I18nFormat(String tag) {
        this.tag = tag;
        this.locale = toLocale(tag);
        this.lang = locale.getLanguage();
    }

    /**
     * Formatters for a BCP 47 locale tag ({@code "ru"}, {@code "pt-BR"}). A
     * null or malformed tag formats in the locale-neutral root locale.
     */
    public static I18nFormat of(String localeTag) {
        return new I18nFormat(localeTag);
    }

    /** The locale tag these formatters are bound to, as given. */
    public String locale() {
        return tag;
    }

    /** True when {@code s} is shaped like a BCP 47 tag ({@code ru}, {@code pt-BR}, {@code zh-Hant}). */
    static boolean isLocaleTag(String s) {
        return s != null && LOCALE_TAG.matcher(s).matches();
    }

    /** The locale a profile serves ({@code pt-BR} for {@code pt-BR:staging}), or {@code null}. */
    static String localeFromProfile(String profile) {
        if (profile == null) return null;
        String head = profile.split(":", 2)[0];
        return isLocaleTag(head) ? head : null;
    }

    private static Locale toLocale(String tag) {
        if (tag == null || tag.isEmpty()) return Locale.ROOT;
        try {
            Locale l = Locale.forLanguageTag(tag.replace('_', '-'));
            return l.getLanguage().isEmpty() ? Locale.ROOT : l;
        } catch (RuntimeException e) {
            return Locale.ROOT;
        }
    }

    // ---- dates and times --------------------------------------------------

    /** The locale's short numeric date, in the system zone. */
    public String date(Object value) {
        return date(value, null, null);
    }

    /** A date in {@code style} (null = the short numeric default), in the system zone. */
    public String date(Object value, FormatStyle style) {
        return date(value, style, null);
    }

    /**
     * A date in {@code style} (null = the short numeric default) in
     * {@code zone} (null = the value's own zone, else the system zone).
     */
    public String date(Object value, FormatStyle style, ZoneId zone) {
        try {
            ZonedDateTime z = toZoned(value, zone);
            if (z == null) return INVALID_DATE;
            return dateFormatter(style).format(z);
        } catch (RuntimeException e) {
            return INVALID_DATE;
        }
    }

    /** Time of day (hour and minute) in the system zone. */
    public String time(Object value) {
        return time(value, null, null);
    }

    /** Time of day in {@code style} (null = hour and minute), in the system zone. */
    public String time(Object value, FormatStyle style) {
        return time(value, style, null);
    }

    /** Time of day in {@code style} (null = hour and minute) in {@code zone}. */
    public String time(Object value, FormatStyle style, ZoneId zone) {
        try {
            ZonedDateTime z = toZoned(value, zone);
            if (z == null) return INVALID_DATE;
            return cachedFormatter("t|" + style, () -> DateTimeFormatter
                .ofLocalizedTime(style == null ? FormatStyle.SHORT : style)
                .withLocale(locale)).format(z);
        } catch (RuntimeException e) {
            return INVALID_DATE;
        }
    }

    private DateTimeFormatter dateFormatter(FormatStyle style) {
        if (style != null) {
            return cachedFormatter("d|" + style, () -> DateTimeFormatter.ofLocalizedDate(style).withLocale(locale));
        }
        // Intl's default date is numeric day/month/YEAR; CLDR's SHORT pattern
        // often abbreviates the year (en: M/d/yy), so widen it to the full year
        // to read the same as the browser SDK on the same page.
        return cachedFormatter("d|default", () -> {
            String pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                FormatStyle.SHORT, null, IsoChronology.INSTANCE, locale);
            return DateTimeFormatter.ofPattern(fullYear(pattern), locale);
        });
    }

    /** Replace a two-letter {@code yy} year field (outside quoted literals) with {@code y}. */
    static String fullYear(String pattern) {
        StringBuilder out = new StringBuilder(pattern.length());
        boolean quoted = false;
        int i = 0;
        while (i < pattern.length()) {
            char c = pattern.charAt(i);
            if (c == '\'') {
                quoted = !quoted;
                out.append(c);
                i++;
                continue;
            }
            if (!quoted && c == 'y') {
                int j = i;
                while (j < pattern.length() && pattern.charAt(j) == 'y') j++;
                out.append(j - i == 2 ? "y" : pattern.substring(i, j));
                i = j;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    // DateTimeFormatter is immutable and thread-safe; construction is the
    // expensive part and call sites format in loops (table cells), so reuse one
    // per (locale, kind). Bounded so ever-changing locales cannot grow it forever.
    private static final int MAX_CACHED = 200;
    private static final Map<String, DateTimeFormatter> FORMATTERS = new ConcurrentHashMap<>();

    private DateTimeFormatter cachedFormatter(String kind, java.util.function.Supplier<DateTimeFormatter> make) {
        String id = locale.toLanguageTag() + "|" + kind;
        DateTimeFormatter hit = FORMATTERS.get(id);
        if (hit != null) return hit;
        DateTimeFormatter f = make.get();
        if (FORMATTERS.size() >= MAX_CACHED) FORMATTERS.clear();
        FORMATTERS.put(id, f);
        return f;
    }

    /** A date input as a zoned date-time, or {@code null} when it is not a date. */
    static ZonedDateTime toZoned(Object value, ZoneId zone) {
        ZoneId z = zone == null ? ZoneId.systemDefault() : zone;
        try {
            if (value == null) return null;
            if (value instanceof ZonedDateTime) {
                return zone == null ? (ZonedDateTime) value : ((ZonedDateTime) value).withZoneSameInstant(zone);
            }
            if (value instanceof OffsetDateTime) {
                OffsetDateTime o = (OffsetDateTime) value;
                return zone == null ? o.toZonedDateTime() : o.atZoneSameInstant(zone);
            }
            if (value instanceof Instant) return ((Instant) value).atZone(z);
            if (value instanceof Date) return ((Date) value).toInstant().atZone(z);
            if (value instanceof Calendar) return ((Calendar) value).toInstant().atZone(z);
            if (value instanceof LocalDateTime) return ((LocalDateTime) value).atZone(z);
            if (value instanceof LocalDate) return ((LocalDate) value).atStartOfDay(z);
            if (value instanceof Number) {
                if (!I18nPlurals.isFiniteNumber(value)) return null;
                return Instant.ofEpochMilli(((Number) value).longValue()).atZone(z);
            }
            if (value instanceof CharSequence) return parseIso(value.toString().trim(), zone, z);
            if (value instanceof TemporalAccessor) return ZonedDateTime.from((TemporalAccessor) value);
        } catch (RuntimeException e) {
            return null;
        }
        return null;
    }

    private static ZonedDateTime parseIso(String s, ZoneId explicit, ZoneId z) {
        try {
            ZonedDateTime parsed = ZonedDateTime.parse(s);
            return explicit == null ? parsed : parsed.withZoneSameInstant(explicit);
        } catch (RuntimeException ignore) {
            // not a zoned/offset date-time
        }
        try {
            return Instant.parse(s).atZone(z);
        } catch (RuntimeException ignore) {
            // not an instant
        }
        try {
            return LocalDateTime.parse(s).atZone(z);
        } catch (RuntimeException ignore) {
            // not a local date-time
        }
        try {
            return LocalDate.parse(s).atStartOfDay(z);
        } catch (RuntimeException ignore) {
            return null;
        }
    }

    // ---- numbers and money ------------------------------------------------

    /** A number in the locale (grouping, decimal mark; up to 3 fraction digits, like Intl). */
    public String number(Number value) {
        if (value == null) return "NaN";
        try {
            NumberFormat nf = NumberFormat.getNumberInstance(locale);
            // Intl rounds half away from zero; the JDK default is half-even.
            nf.setRoundingMode(RoundingMode.HALF_UP);
            return nf.format(decimal(value));
        } catch (RuntimeException e) {
            return String.valueOf(value);
        }
    }

    /**
     * A double rounds from its shortest decimal form, as Intl does: 1.2345 is
     * really 1.23449999... in binary, and DecimalFormat would round that down
     * to 1.234 where every other SDK prints 1.235.
     */
    private static Object decimal(Number value) {
        if (value instanceof Double && Double.isFinite((Double) value)) return new java.math.BigDecimal(value.toString());
        if (value instanceof Float && Float.isFinite((Float) value)) return new java.math.BigDecimal(value.toString());
        return value;
    }

    /**
     * A money amount in ISO 4217 {@code currencyCode} ({@code "EUR"}), with the
     * currency's own fraction digits. An unknown code renders the number then
     * the code ({@code "10 XYZ"}).
     */
    public String currency(Number value, String currencyCode) {
        if (value == null) return "NaN";
        Currency c;
        try {
            c = Currency.getInstance(currencyCode.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            return number(value) + " " + currencyCode;
        }
        try {
            NumberFormat nf = NumberFormat.getCurrencyInstance(locale);
            nf.setCurrency(c);
            int digits = c.getDefaultFractionDigits();
            if (digits >= 0) {
                nf.setMinimumFractionDigits(digits);
                nf.setMaximumFractionDigits(digits);
            }
            nf.setRoundingMode(RoundingMode.HALF_UP);
            return nf.format(decimal(value));
        } catch (RuntimeException e) {
            return number(value) + " " + currencyCode;
        }
    }

    // ---- lists ------------------------------------------------------------

    /** A conjunction list in the locale: {@code "a, b and c"} (en: {@code "a, b, and c"}). */
    public String list(Iterable<?> items) {
        return list(items, ListType.CONJUNCTION);
    }

    /** A conjunction or disjunction list in the locale. */
    public String list(Iterable<?> items, ListType type) {
        List<String> xs = new ArrayList<>();
        try {
            if (items != null) for (Object o : items) xs.add(String.valueOf(o));
            return ListStyle.forLocale(locale).format(xs, type == ListType.DISJUNCTION);
        } catch (RuntimeException e) {
            return String.join(", ", xs);
        }
    }

    /**
     * CLDR list patterns for common languages. The JDK gained
     * {@code java.text.ListFormat} only in 22; this SDK targets 11, so the
     * patterns are inlined. {@code {0}}/{@code {1}} are the accumulated head and
     * the next item.
     */
    static final class ListStyle {
        final String middle; // between all but the last two
        final String andPair;
        final String andEnd;
        final String orPair;
        final String orEnd;
        final String lang;

        ListStyle(String lang, String middle, String andPair, String andEnd, String orPair, String orEnd) {
            this.lang = lang;
            this.middle = middle;
            this.andPair = andPair;
            this.andEnd = andEnd;
            this.orPair = orPair;
            this.orEnd = orEnd;
        }

        /** A "{0} WORD {1}" pattern for both pair and end. */
        static ListStyle words(String lang, String and, String or) {
            String a = "{0} " + and + " {1}";
            String o = "{0} " + or + " {1}";
            return new ListStyle(lang, "{0}, {1}", a, a, o, o);
        }

        private static final Map<String, ListStyle> BY_LANG = new HashMap<>();
        private static final ListStyle NEUTRAL = new ListStyle("", "{0}, {1}", "{0}, {1}", "{0}, {1}", "{0}, {1}", "{0}, {1}");
        // English (US and most regions) uses the serial comma; these regions do not.
        private static final ListStyle EN_NO_SERIAL = words("en", "and", "or");
        private static final java.util.Set<String> EN_NO_SERIAL_REGIONS =
            java.util.Set.of("GB", "AU", "NZ", "IE", "IN", "ZA");

        static {
            BY_LANG.put("en", new ListStyle("en", "{0}, {1}", "{0} and {1}", "{0}, and {1}", "{0} or {1}", "{0}, or {1}"));
            put(words("ru", "и", "или"));
            put(words("uk", "і", "або"));
            put(words("bg", "и", "или"));
            put(words("de", "und", "oder"));
            put(words("fr", "et", "ou"));
            put(words("es", "y", "o"));
            put(words("pt", "e", "ou"));
            put(words("it", "e", "o"));
            put(words("ca", "i", "o"));
            put(words("nl", "en", "of"));
            put(words("sv", "och", "eller"));
            put(words("da", "og", "eller"));
            put(words("nb", "og", "eller"));
            put(words("no", "og", "eller"));
            put(words("fi", "ja", "tai"));
            put(words("et", "ja", "või"));
            put(words("pl", "i", "lub"));
            put(words("cs", "a", "nebo"));
            put(words("sk", "a", "alebo"));
            put(words("tr", "ve", "veya"));
            put(words("hu", "és", "vagy"));
            put(words("el", "και", "ή"));
            put(words("vi", "và", "hoặc"));
            put(words("ko", "및", "또는"));
            put(new ListStyle("ja", "{0}、{1}", "{0}、{1}", "{0}、{1}", "{0}または{1}", "{0}、または{1}"));
            put(new ListStyle("zh", "{0}、{1}", "{0}和{1}", "{0}和{1}", "{0}或{1}", "{0}或{1}"));
            put(new ListStyle("ar", "{0} و{1}", "{0} و{1}", "{0} و{1}", "{0} أو {1}", "{0} أو {1}"));
            put(new ListStyle("he", "{0}, {1}", "{0} ו{1}", "{0} ו{1}", "{0} או {1}", "{0} או {1}"));
        }

        private static void put(ListStyle s) {
            BY_LANG.put(s.lang, s);
        }

        static ListStyle forLocale(Locale l) {
            String lang = l.getLanguage();
            if ("en".equals(lang) && EN_NO_SERIAL_REGIONS.contains(l.getCountry())) return EN_NO_SERIAL;
            return BY_LANG.getOrDefault(lang, NEUTRAL);
        }

        String format(List<String> xs, boolean or) {
            int n = xs.size();
            if (n == 0) return "";
            if (n == 1) return xs.get(0);
            if (n == 2) return join(or ? orPair : andPair, xs.get(0), xs.get(1), or);
            String head = xs.get(0);
            for (int i = 1; i < n - 1; i++) head = join(middle, head, xs.get(i), or);
            return join(or ? orEnd : andEnd, head, xs.get(n - 1), or);
        }

        private String join(String pattern, String a, String b, boolean or) {
            String p = pattern;
            if ("es".equals(lang)) p = spanish(p, b, or);
            if ("he".equals(lang) && !or && !b.isEmpty() && !isHebrew(b.charAt(0))) p = p.replace("ו{1}", "ו-{1}");
            return p.replace("{0}", a).replace("{1}", b);
        }

        // Spanish swaps "y" for "e" before an /i/ sound and "o" for "u" before
        // an /o/ sound (CLDR/ICU do the same), so "Francia e Italia".
        private static String spanish(String p, String next, boolean or) {
            String w = next.toLowerCase(Locale.ROOT);
            if (!or && (w.startsWith("i") || (w.startsWith("hi") && !w.matches("^hi[aeou].*")))) {
                return p.replace(" y ", " e ");
            }
            if (or && (w.startsWith("o") || w.startsWith("ho") || w.startsWith("8") || w.startsWith("11"))) {
                return p.replace(" o ", " u ");
            }
            return p;
        }

        private static boolean isHebrew(char c) {
            return c >= '֐' && c <= '׿';
        }
    }

    // ---- relative time ----------------------------------------------------

    /**
     * "3 days ago" / "in 2 hours" for a date, with the unit picked from its
     * distance to now. Default {@link Numeric#AUTO}, so a day back reads
     * "yesterday".
     */
    public String relative(Object value) {
        return relative(value, null, Numeric.AUTO);
    }

    /** {@link #relative(Object)} measured from {@code now} (any date input; null = the current instant). */
    public String relative(Object value, Object now) {
        return relative(value, now, Numeric.AUTO);
    }

    /** {@link #relative(Object, Object)} with an explicit {@link Numeric} style. */
    public String relative(Object value, Object now, Numeric numeric) {
        try {
            ZonedDateTime target = toZoned(value, null);
            ZonedDateTime ref = now == null ? ZonedDateTime.now() : toZoned(now, null);
            if (target == null || ref == null) return INVALID_DATE;
            long diff = ChronoUnit.MILLIS.between(ref.toInstant(), target.toInstant());
            for (Unit u : Unit.values()) {
                long ms = unitMillis(u);
                if (Math.abs(diff) >= ms || u == Unit.SECOND) {
                    return relative(Math.round((double) diff / ms), u, numeric);
                }
            }
            return relative(0, Unit.SECOND, numeric);
        } catch (RuntimeException e) {
            return INVALID_DATE;
        }
    }

    /** An amount of {@code unit}: {@code relative(-3, Unit.DAY)} reads "3 days ago". Default {@link Numeric#AUTO}. */
    public String relative(Number amount, Unit unit) {
        return relative(amount, unit, Numeric.AUTO);
    }

    /** An amount of {@code unit} with an explicit {@link Numeric} style. */
    public String relative(Number amount, Unit unit, Numeric numeric) {
        if (amount == null || unit == null || !I18nPlurals.isFiniteNumber(amount)) return "NaN";
        try {
            RelativeStyle style = RelativeStyle.forLanguage(lang);
            double v = amount.doubleValue();
            if (numeric != Numeric.ALWAYS && v == Math.rint(v)) {
                String phrase = style.phrase(unit, (long) v);
                if (phrase != null) return phrase;
            }
            Locale numLocale = style.lang.equals(lang) ? locale : Locale.ENGLISH;
            Number abs = v < 0 ? negate(amount) : amount;
            String num = I18nFormat.of(numLocale.toLanguageTag()).number(abs);
            String noun = style.noun(unit, I18nPlurals.category(style.lang, abs));
            boolean past = v < 0 || (v == 0 && 1 / v < 0);
            return (past ? style.past : style.future).replace("{0}", num).replace("{u}", noun);
        } catch (RuntimeException e) {
            return String.valueOf(amount) + " " + unit.name().toLowerCase(Locale.ROOT);
        }
    }

    private static Number negate(Number n) {
        if (n instanceof java.math.BigDecimal) return ((java.math.BigDecimal) n).negate();
        if (n instanceof java.math.BigInteger) return ((java.math.BigInteger) n).negate();
        if (n instanceof Integer || n instanceof Long || n instanceof Short || n instanceof Byte) return -n.longValue();
        return -n.doubleValue();
    }

    private static long unitMillis(Unit u) {
        switch (u) {
            case YEAR: return 365L * 24 * 3600 * 1000;
            case MONTH: return 30L * 24 * 3600 * 1000;
            case WEEK: return 7L * 24 * 3600 * 1000;
            case DAY: return 24L * 3600 * 1000;
            case HOUR: return 3600L * 1000;
            case MINUTE: return 60L * 1000;
            default: return 1000L;
        }
    }

    /**
     * CLDR "long" relative-time data for a few languages (the JDK has no
     * relative-time formatter). {@code {0}} is the formatted amount and
     * {@code {u}} the unit noun in the amount's plural form; phrases are the
     * {@code numeric: "auto"} words keyed {@code UNIT:offset}.
     */
    static final class RelativeStyle {
        final String lang;
        final String future;
        final String past;
        private final Map<Unit, Map<String, String>> nouns = new HashMap<>();
        private final Map<String, String> phrases = new HashMap<>();

        private RelativeStyle(String lang, String future, String past) {
            this.lang = lang;
            this.future = future;
            this.past = past;
        }

        private RelativeStyle noun(Unit u, String... categoryForm) {
            Map<String, String> m = new HashMap<>();
            for (int i = 0; i + 1 < categoryForm.length; i += 2) m.put(categoryForm[i], categoryForm[i + 1]);
            nouns.put(u, m);
            return this;
        }

        private RelativeStyle phrase(Unit u, long offset, String text) {
            phrases.put(u + ":" + offset, text);
            return this;
        }

        String noun(Unit u, String category) {
            Map<String, String> m = nouns.get(u);
            String s = m.get(category);
            return s != null ? s : m.get("other");
        }

        String phrase(Unit u, long offset) {
            return phrases.get(u + ":" + offset);
        }

        private static final Map<String, RelativeStyle> BY_LANG = new HashMap<>();

        static RelativeStyle forLanguage(String lang) {
            RelativeStyle s = BY_LANG.get(lang);
            return s != null ? s : BY_LANG.get("en");
        }

        private static void put(RelativeStyle s) {
            BY_LANG.put(s.lang, s);
        }

        private static RelativeStyle thisNextLast(RelativeStyle s, Unit u, String last, String self, String next) {
            return s.phrase(u, -1, last).phrase(u, 0, self).phrase(u, 1, next);
        }

        static {
            RelativeStyle en = new RelativeStyle("en", "in {0} {u}", "{0} {u} ago")
                .noun(Unit.YEAR, "one", "year", "other", "years")
                .noun(Unit.MONTH, "one", "month", "other", "months")
                .noun(Unit.WEEK, "one", "week", "other", "weeks")
                .noun(Unit.DAY, "one", "day", "other", "days")
                .noun(Unit.HOUR, "one", "hour", "other", "hours")
                .noun(Unit.MINUTE, "one", "minute", "other", "minutes")
                .noun(Unit.SECOND, "one", "second", "other", "seconds")
                .phrase(Unit.HOUR, 0, "this hour")
                .phrase(Unit.MINUTE, 0, "this minute")
                .phrase(Unit.SECOND, 0, "now");
            thisNextLast(en, Unit.YEAR, "last year", "this year", "next year");
            thisNextLast(en, Unit.MONTH, "last month", "this month", "next month");
            thisNextLast(en, Unit.WEEK, "last week", "this week", "next week");
            thisNextLast(en, Unit.DAY, "yesterday", "today", "tomorrow");
            put(en);

            RelativeStyle ru = new RelativeStyle("ru", "через {0} {u}", "{0} {u} назад")
                .noun(Unit.YEAR, "one", "год", "few", "года", "many", "лет", "other", "года")
                .noun(Unit.MONTH, "one", "месяц", "few", "месяца", "many", "месяцев", "other", "месяца")
                .noun(Unit.WEEK, "one", "неделю", "few", "недели", "many", "недель", "other", "недели")
                .noun(Unit.DAY, "one", "день", "few", "дня", "many", "дней", "other", "дня")
                .noun(Unit.HOUR, "one", "час", "few", "часа", "many", "часов", "other", "часа")
                .noun(Unit.MINUTE, "one", "минуту", "few", "минуты", "many", "минут", "other", "минуты")
                .noun(Unit.SECOND, "one", "секунду", "few", "секунды", "many", "секунд", "other", "секунды")
                .phrase(Unit.DAY, -2, "позавчера")
                .phrase(Unit.DAY, 2, "послезавтра")
                .phrase(Unit.HOUR, 0, "в этот час")
                .phrase(Unit.MINUTE, 0, "в эту минуту")
                .phrase(Unit.SECOND, 0, "сейчас");
            thisNextLast(ru, Unit.YEAR, "в прошлом году", "в этом году", "в следующем году");
            thisNextLast(ru, Unit.MONTH, "в прошлом месяце", "в этом месяце", "в следующем месяце");
            thisNextLast(ru, Unit.WEEK, "на прошлой неделе", "на этой неделе", "на следующей неделе");
            thisNextLast(ru, Unit.DAY, "вчера", "сегодня", "завтра");
            put(ru);

            RelativeStyle de = new RelativeStyle("de", "in {0} {u}", "vor {0} {u}")
                .noun(Unit.YEAR, "one", "Jahr", "other", "Jahren")
                .noun(Unit.MONTH, "one", "Monat", "other", "Monaten")
                .noun(Unit.WEEK, "one", "Woche", "other", "Wochen")
                .noun(Unit.DAY, "one", "Tag", "other", "Tagen")
                .noun(Unit.HOUR, "one", "Stunde", "other", "Stunden")
                .noun(Unit.MINUTE, "one", "Minute", "other", "Minuten")
                .noun(Unit.SECOND, "one", "Sekunde", "other", "Sekunden")
                .phrase(Unit.DAY, -2, "vorgestern")
                .phrase(Unit.DAY, 2, "übermorgen")
                .phrase(Unit.HOUR, 0, "in dieser Stunde")
                .phrase(Unit.MINUTE, 0, "in dieser Minute")
                .phrase(Unit.SECOND, 0, "jetzt");
            thisNextLast(de, Unit.YEAR, "letztes Jahr", "dieses Jahr", "nächstes Jahr");
            thisNextLast(de, Unit.MONTH, "letzten Monat", "diesen Monat", "nächsten Monat");
            thisNextLast(de, Unit.WEEK, "letzte Woche", "diese Woche", "nächste Woche");
            thisNextLast(de, Unit.DAY, "gestern", "heute", "morgen");
            put(de);

            RelativeStyle fr = new RelativeStyle("fr", "dans {0} {u}", "il y a {0} {u}")
                .noun(Unit.YEAR, "one", "an", "other", "ans")
                .noun(Unit.MONTH, "one", "mois", "other", "mois")
                .noun(Unit.WEEK, "one", "semaine", "other", "semaines")
                .noun(Unit.DAY, "one", "jour", "other", "jours")
                .noun(Unit.HOUR, "one", "heure", "other", "heures")
                .noun(Unit.MINUTE, "one", "minute", "other", "minutes")
                .noun(Unit.SECOND, "one", "seconde", "other", "secondes")
                .phrase(Unit.DAY, -2, "avant-hier")
                .phrase(Unit.DAY, 2, "après-demain")
                .phrase(Unit.HOUR, 0, "cette heure-ci")
                .phrase(Unit.MINUTE, 0, "cette minute-ci")
                .phrase(Unit.SECOND, 0, "maintenant");
            thisNextLast(fr, Unit.YEAR, "l’année dernière", "cette année", "l’année prochaine");
            thisNextLast(fr, Unit.MONTH, "le mois dernier", "ce mois-ci", "le mois prochain");
            thisNextLast(fr, Unit.WEEK, "la semaine dernière", "cette semaine", "la semaine prochaine");
            thisNextLast(fr, Unit.DAY, "hier", "aujourd’hui", "demain");
            put(fr);

            RelativeStyle es = new RelativeStyle("es", "dentro de {0} {u}", "hace {0} {u}")
                .noun(Unit.YEAR, "one", "año", "other", "años")
                .noun(Unit.MONTH, "one", "mes", "other", "meses")
                .noun(Unit.WEEK, "one", "semana", "other", "semanas")
                .noun(Unit.DAY, "one", "día", "other", "días")
                .noun(Unit.HOUR, "one", "hora", "other", "horas")
                .noun(Unit.MINUTE, "one", "minuto", "other", "minutos")
                .noun(Unit.SECOND, "one", "segundo", "other", "segundos")
                .phrase(Unit.DAY, -2, "anteayer")
                .phrase(Unit.DAY, 2, "pasado mañana")
                .phrase(Unit.HOUR, 0, "esta hora")
                .phrase(Unit.MINUTE, 0, "este minuto")
                .phrase(Unit.SECOND, 0, "ahora");
            thisNextLast(es, Unit.YEAR, "el año pasado", "este año", "el próximo año");
            thisNextLast(es, Unit.MONTH, "el mes pasado", "este mes", "el próximo mes");
            thisNextLast(es, Unit.WEEK, "la semana pasada", "esta semana", "la próxima semana");
            thisNextLast(es, Unit.DAY, "ayer", "hoy", "mañana");
            put(es);
        }
    }

    @Override
    public String toString() {
        return "I18nFormat(" + tag + ")";
    }
}
