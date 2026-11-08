package com.gathin.tvhome;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The words the weather line is drawn with, per language.
 *
 * MET Norway publishes {@code symbol_code}s ({@code partlycloudy_day}) and nothing else: the API has no
 * {@code lang} parameter, so "the forecast in Russian" can only mean "our words in Russian". This class
 * is that table, and nothing else -- the payload stays English, and every number in the line comes from
 * {@link Weather}.
 *
 * Plain Java, no Android: the table is what a test can pin, and a missing word is a test failure rather
 * than a screen with a hole in it. The languages are the ones this launcher can draw; "auto" resolves
 * against the device locale in {@link Weather.Settings#language()}.
 */
final class WeatherWords {

    /** The language used when the setting names one we do not have. */
    static final String FALLBACK = "en";

    private WeatherWords() {
    }

    /** Codes the table covers, in the order they were written. Used by the tests to prove no gap. */
    static Iterable<String> codes() {
        return EN.keySet();
    }

    /**
     * The words for a MET Norway symbol, or a readable best effort for a code we have never seen.
     *
     * The suffix ({@code _day}, {@code _night}, {@code _polartwilight}) is dropped first: it changes the
     * light, not the weather, and a Russian line does not say "день" after every word.
     */
    static String condition(String symbol, String language) {
        String code = base(symbol);
        if (code.isEmpty()) return "";
        Map<String, String> words = table(language);
        String known = words.get(code);
        if (known != null) return known;
        return unknown(code);
    }

    /** The prefix before the day's high: {@code H 6°} in English, {@code макс. 6°} in Russian. */
    static String high(String language) {
        return "ru".equals(language) ? "макс." : "H";
    }

    /** The prefix before the day's low. */
    static String low(String language) {
        return "ru".equals(language) ? "мин." : "L";
    }

    /** Whether a language has its own table; anything else falls back to {@link #FALLBACK}. */
    static boolean speaks(String language) {
        return RU_KEY.equals(language) || FALLBACK.equals(language);
    }

    private static final String RU_KEY = "ru";

    private static Map<String, String> table(String language) {
        return RU_KEY.equals(language) ? RU : EN;
    }

    /** `partlycloudy_day` → `partlycloudy`; a code without a suffix is returned as it is. */
    private static String base(String symbol) {
        if (symbol == null) return "";
        String code = symbol.trim().toLowerCase(Locale.ROOT);
        for (String suffix : new String[] {"_day", "_night", "_polartwilight"}) {
            if (code.endsWith(suffix)) return code.substring(0, code.length() - suffix.length());
        }
        return code;
    }

    /**
     * A code we have not seen. Kept readable rather than dropped, because the line's middle going blank
     * looks like a bug in the launcher, while "Heavy rain and thunder" or "sandstorm" looks like a code
     * from a newer MET Norway table -- which is what it is.
     */
    private static String unknown(String code) {
        String words = code.replace("andthunder", ", thunder").replace('_', ' ');
        return words.isEmpty() ? "" : Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    /** The documented MET Norway symbol set, in words. A table on purpose -- see {@link #EN}. */
    private static final Map<String, String> EN = build();
    private static final Map<String, String> RU = buildRu();

    private static Map<String, String> build() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("clearsky", "Clear sky");
        map.put("cloudy", "Cloudy");
        map.put("fair", "Fair");
        map.put("fog", "Fog");
        map.put("partlycloudy", "Partly cloudy");
        map.put("rain", "Rain");
        map.put("rainandthunder", "Rain, thunder");
        map.put("rainshowers", "Showers");
        map.put("rainshowersandthunder", "Showers, thunder");
        map.put("sleet", "Sleet");
        map.put("sleetandthunder", "Sleet, thunder");
        map.put("sleetshowers", "Sleet showers");
        map.put("sleetshowersandthunder", "Sleet showers, thunder");
        map.put("snow", "Snow");
        map.put("snowandthunder", "Snow, thunder");
        map.put("snowshowers", "Snow showers");
        map.put("snowshowersandthunder", "Snow showers, thunder");
        map.put("lightrain", "Light rain");
        map.put("lightrainandthunder", "Light rain, thunder");
        map.put("lightrainshowers", "Light showers");
        map.put("lightrainshowersandthunder", "Light showers, thunder");
        map.put("lightsleet", "Light sleet");
        map.put("lightsleetandthunder", "Light sleet, thunder");
        map.put("lightsleetshowers", "Light sleet showers");
        map.put("lightsnow", "Light snow");
        map.put("lightsnowandthunder", "Light snow, thunder");
        map.put("lightsnowshowers", "Light snow showers");
        map.put("heavyrain", "Heavy rain");
        map.put("heavyrainandthunder", "Heavy rain, thunder");
        map.put("heavyrainshowers", "Heavy showers");
        map.put("heavyrainshowersandthunder", "Heavy showers, thunder");
        map.put("heavysleet", "Heavy sleet");
        map.put("heavysleetandthunder", "Heavy sleet, thunder");
        map.put("heavysleetshowers", "Heavy sleet showers");
        map.put("heavysleetshowersandthunder", "Heavy sleet showers, thunder");
        map.put("heavysnow", "Heavy snow");
        map.put("heavysnowandthunder", "Heavy snow, thunder");
        map.put("heavysnowshowers", "Heavy snow showers");
        map.put("heavysnowshowersandthunder", "Heavy snow showers, thunder");
        return Collections.unmodifiableMap(map);
    }

    /**
     * The same keys, in Russian. Short on purpose: the line shares one row with the clock and the place
     * name, and "Небольшой снег с прояснениями" would push the credit off the screen on a 1080p TV at
     * the sizes this header uses.
     */
    private static Map<String, String> buildRu() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("clearsky", "Ясно");
        map.put("cloudy", "Облачно");
        map.put("fair", "Малооблачно");
        map.put("fog", "Туман");
        map.put("partlycloudy", "Переменная облачность");
        map.put("rain", "Дождь");
        map.put("rainandthunder", "Дождь, гроза");
        map.put("rainshowers", "Ливень");
        map.put("rainshowersandthunder", "Ливень, гроза");
        map.put("sleet", "Мокрый снег");
        map.put("sleetandthunder", "Мокрый снег, гроза");
        map.put("sleetshowers", "Мокрый снег с дождём");
        map.put("sleetshowersandthunder", "Мокрый снег с дождём, гроза");
        map.put("snow", "Снег");
        map.put("snowandthunder", "Снег, гроза");
        map.put("snowshowers", "Снегопад");
        map.put("snowshowersandthunder", "Снегопад, гроза");
        map.put("lightrain", "Небольшой дождь");
        map.put("lightrainandthunder", "Небольшой дождь, гроза");
        map.put("lightrainshowers", "Небольшой ливень");
        map.put("lightrainshowersandthunder", "Небольшой ливень, гроза");
        map.put("lightsleet", "Небольшой мокрый снег");
        map.put("lightsleetandthunder", "Небольшой мокрый снег, гроза");
        map.put("lightsleetshowers", "Небольшой мокрый снег с дождём");
        map.put("lightsnow", "Небольшой снег");
        map.put("lightsnowandthunder", "Небольшой снег, гроза");
        map.put("lightsnowshowers", "Небольшой снегопад");
        map.put("heavyrain", "Сильный дождь");
        map.put("heavyrainandthunder", "Сильный дождь, гроза");
        map.put("heavyrainshowers", "Сильный ливень");
        map.put("heavyrainshowersandthunder", "Сильный ливень, гроза");
        map.put("heavysleet", "Сильный мокрый снег");
        map.put("heavysleetandthunder", "Сильный мокрый снег, гроза");
        map.put("heavysleetshowers", "Сильный мокрый снег с дождём");
        map.put("heavysleetshowersandthunder", "Сильный мокрый снег с дождём, гроза");
        map.put("heavysnow", "Сильный снег");
        map.put("heavysnowandthunder", "Сильный снег, гроза");
        map.put("heavysnowshowers", "Сильный снегопад");
        map.put("heavysnowshowersandthunder", "Сильный снегопад, гроза");
        return Collections.unmodifiableMap(map);
    }
}
