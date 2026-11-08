package com.gathin.tvhome;

/**
 * The one line under the clock: {@code 4°  ·  Partly cloudy  ·  H 6° L 0°  ·  Moscow  ·  MET Norway},
 * or the same in Russian: {@code -4°  ·  Переменная облачность  ·  макс. 6° мин. 0°  ·  Москва  ·  MET Norway}.
 *
 * Pure formatting, no Android: {@link Weather} does the arithmetic and this decides what a viewer
 * reads. Split out for the same reason {@link StatsText} is -- the shape of a line is easy to get
 * subtly wrong and cheap to test.
 *
 * The condition words come from {@link WeatherWords} in the language {@link Weather.Settings#language()}
 * resolves, and so do the two prefixes: MET Norway publishes codes, not translations, so the language
 * of this line is entirely ours to choose. The provider's credit stays as it is published.
 */
final class WeatherText {
    /** The separator the rest of the header uses between its parts. */
    private static final String SEP = "  ·  ";

    private WeatherText() {
    }

    /** The full line, or an empty string when there is nothing worth drawing. */
    static String line(Weather.Summary summary, Weather.Settings settings) {
        if (summary == null) return "";
        StringBuilder line = new StringBuilder();
        append(line, Weather.format(summary.celsius, settings.unit));
        append(line, summary.condition);
        if (summary.high != null && summary.low != null) {
            String language = settings.language();
            append(line, WeatherWords.high(language) + " " + Weather.format(summary.high, settings.unit)
                    + " " + WeatherWords.low(language) + " "
                    + Weather.format(summary.low, settings.unit));
        }
        append(line, settings.place);
        // The licence, not a flourish: MET Norway's data is CC BY 4.0 and NLOD. A theme may drop it,
        // and that is the theme author's call to defend, not ours to make quietly.
        if (settings.credit) append(line, credit(settings.source));
        return line.toString();
    }

    /** The provider as it should be named on screen. */
    static String credit(String source) {
        if (WeatherClient.SOURCE.equals(source)) return "MET Norway";
        return source == null ? "" : source.trim();
    }

    private static void append(StringBuilder line, String part) {
        if (part == null || part.trim().isEmpty()) return;
        if (line.length() > 0) line.append(SEP);
        line.append(part.trim());
    }
}
