package ai.shipeasy;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plural selection for {@link Engine#t(String, Map, String)}, a port of
 * sdk-ruby's {@code Shipeasy::I18n::Plurals} (which mirrors sdk-ts's
 * {@code i18n.t()}), so every SDK picks the same form for the same count:
 *
 * <ol>
 *   <li>Suffix keys: with a numeric {@code count}, {@code t("q.count", {count: 5})}
 *       looks up {@code q.count.<category>} (zero/one/two/few/many/other), then
 *       {@code q.count.other}, then {@code q.count}.</li>
 *   <li>ICU blocks in a value: {@code {count, plural, =0 {...} one {# ...} other {# ...}}};
 *       {@code #} is the count and an exact {@code =N} branch wins over the category.</li>
 * </ol>
 *
 * <p>The CLDR cardinal rules for common locales are inlined rather than read
 * from ICU4J: the SDK must not pull a multi-megabyte dependency for six
 * categories, and the JDK has no public plural-rules API. Any other locale
 * uses the English rule, exactly like the Ruby table.
 */
final class I18nPlurals {
    private I18nPlurals() {}

    /** One CLDR cardinal rule: (integer part, has-no-fraction) to category. */
    private interface Rule {
        String apply(long i, boolean integer);
    }

    private static final Rule ONE_OTHER = (i, integer) -> integer && i == 1 ? "one" : "other";
    private static final Rule OTHER = (i, integer) -> "other";
    // fr, pt: 0 and 1 (and 0.x / 1.x) are "one" — the rule reads only the integer part.
    private static final Rule ZERO_ONE = (i, integer) -> i == 0 || i == 1 ? "one" : "other";
    private static final Rule EAST_SLAVIC = (i, integer) -> {
        if (!integer) return "other";
        long m10 = i % 10;
        long m100 = i % 100;
        if (m10 == 1 && m100 != 11) return "one";
        if (m10 >= 2 && m10 <= 4 && !(m100 >= 12 && m100 <= 14)) return "few";
        return "many";
    };
    private static final Rule POLISH = (i, integer) -> {
        if (!integer) return "other";
        long m10 = i % 10;
        long m100 = i % 100;
        if (i == 1) return "one";
        if (m10 >= 2 && m10 <= 4 && !(m100 >= 12 && m100 <= 14)) return "few";
        return "many";
    };
    private static final Rule CZECH = (i, integer) -> {
        if (!integer) return "many";
        if (i == 1) return "one";
        if (i >= 2 && i <= 4) return "few";
        return "other";
    };
    private static final Rule ARABIC = (i, integer) -> {
        if (!integer) return "other";
        long m100 = i % 100;
        if (i == 0) return "zero";
        if (i == 1) return "one";
        if (i == 2) return "two";
        if (m100 >= 3 && m100 <= 10) return "few";
        if (m100 >= 11 && m100 <= 99) return "many";
        return "other";
    };

    private static final Map<String, Rule> RULES = new HashMap<>();
    static {
        for (String l : new String[] {"en", "de", "nl", "sv", "da", "nb", "no", "fi", "et", "it",
                "es", "ca", "el", "hu", "tr", "bg", "he"}) {
            RULES.put(l, ONE_OTHER);
        }
        RULES.put("fr", ZERO_ONE);
        RULES.put("pt", ZERO_ONE);
        RULES.put("ru", EAST_SLAVIC);
        RULES.put("uk", EAST_SLAVIC);
        RULES.put("be", EAST_SLAVIC);
        RULES.put("pl", POLISH);
        RULES.put("cs", CZECH);
        RULES.put("sk", CZECH);
        RULES.put("ar", ARABIC);
        for (String l : new String[] {"ja", "zh", "ko", "vi", "th", "id", "ms"}) {
            RULES.put(l, OTHER);
        }
    }

    /** The language subtag of a locale or profile name ({@code ru} for {@code ru:prod} / {@code ru-RU}). */
    static String language(String locale) {
        if (locale == null) return "";
        String head = locale.split("[:_\\-]", 2)[0];
        return head.toLowerCase(Locale.ROOT);
    }

    /** CLDR cardinal category of {@code n} in {@code locale}; unknown locales use English. */
    static String category(String locale, Number n) {
        boolean integer;
        long i;
        if (n instanceof Integer || n instanceof Long || n instanceof Short || n instanceof Byte) {
            integer = true;
            i = Math.abs(n.longValue());
        } else if (n instanceof BigInteger) {
            integer = true;
            i = ((BigInteger) n).abs().longValue();
        } else if (n instanceof BigDecimal) {
            BigDecimal b = ((BigDecimal) n).abs();
            integer = b.signum() == 0 || b.stripTrailingZeros().scale() <= 0;
            i = b.longValue();
        } else {
            double d = Math.abs(n.doubleValue());
            integer = d == Math.floor(d);
            i = (long) Math.floor(d);
        }
        Rule rule = RULES.getOrDefault(language(locale), ONE_OTHER);
        return rule.apply(i, integer);
    }

    /** True for a finite number — a NaN / infinite count selects nothing, like a non-numeric one. */
    static boolean isFiniteNumber(Object v) {
        if (!(v instanceof Number)) return false;
        if (v instanceof Double) return Double.isFinite((Double) v);
        if (v instanceof Float) return Float.isFinite((Float) v);
        return true;
    }

    /** Numeric {@code count} from the variables, else {@code null}. */
    static Number countOf(Map<String, ?> variables) {
        if (variables == null) return null;
        Object c = variables.get("count");
        return isFiniteNumber(c) ? (Number) c : null;
    }

    /** Keys to try, in order, for {@code key} given the variables. */
    static List<String> candidateKeys(String key, Map<String, ?> variables, String locale) {
        Number n = countOf(variables);
        List<String> out = new ArrayList<>(3);
        if (n == null) {
            out.add(key);
            return out;
        }
        String cat = category(locale, n);
        if (!"other".equals(cat)) out.add(key + "." + cat);
        out.add(key + ".other");
        out.add(key);
        return out;
    }

    /** A count as the ICU {@code #} / {@code =N} text: {@code 5.0} reads {@code 5}, like Ruby's fmt_num. */
    static String formatNumber(Number v) {
        if (v instanceof BigDecimal) return ((BigDecimal) v).stripTrailingZeros().toPlainString();
        if (v instanceof Double || v instanceof Float) {
            double d = v.doubleValue();
            if (d == Math.floor(d) && Math.abs(d) < 1e15) return Long.toString((long) d);
            return v.toString();
        }
        return v.toString();
    }

    private static final Pattern HEAD = Pattern.compile("\\{\\s*(\\w+)\\s*,\\s*plural\\s*,");

    /**
     * Expand ICU plural blocks. A malformed block, or a variable that is missing
     * or not a number, leaves that block verbatim: copy must never vanish
     * because a translator's braces don't balance.
     */
    static String format(String text, Map<String, ?> variables, String locale) {
        if (text == null || !text.contains("plural")) return text;
        StringBuilder out = new StringBuilder();
        int last = 0;
        int pos = 0;
        Matcher m = HEAD.matcher(text);
        while (pos <= text.length() && m.find(pos)) {
            int start = m.start();
            pos = m.end();
            int blockEnd = balancedEnd(text, start);
            Object v = variables == null ? null : variables.get(m.group(1));
            if (blockEnd < 0 || !isFiniteNumber(v)) continue;

            Map<String, String> branches = parseBranches(text.substring(m.end(), blockEnd - 1));
            if (branches == null) continue;

            Number n = (Number) v;
            String num = formatNumber(n);
            String chosen = branches.get("=" + num);
            if (chosen == null) chosen = branches.get(category(locale, n));
            if (chosen == null) chosen = branches.get("other");
            if (chosen == null) continue;

            out.append(text, last, start).append(format(chosen, variables, locale).replace("#", num));
            last = pos = blockEnd;
        }
        if (last == 0) return text;
        return out.append(text.substring(last)).toString();
    }

    /** Index just past the closing brace that balances the opening brace at {@code open}, or -1. */
    private static int balancedEnd(String s, int open) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) return i + 1;
            }
        }
        return -1;
    }

    private static Map<String, String> parseBranches(String spec) {
        Map<String, String> branches = new LinkedHashMap<>();
        int i = 0;
        int len = spec.length();
        while (true) {
            while (i < len && Character.isWhitespace(spec.charAt(i))) i++;
            if (i >= len) break;
            int selStart = i;
            while (i < len && spec.charAt(i) != '{' && !Character.isWhitespace(spec.charAt(i))) i++;
            String selector = spec.substring(selStart, i);
            while (i < len && Character.isWhitespace(spec.charAt(i))) i++;
            if (selector.isEmpty() || i >= len || spec.charAt(i) != '{') return null;
            int close = balancedEnd(spec, i);
            if (close < 0) return null;
            branches.put(selector, spec.substring(i + 1, close - 1));
            i = close;
        }
        return branches;
    }
}
