package com.gathin.tvhome;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * What the home screen needs from a forecast: the temperature now, the condition now, and the high and
 * low for the next day.
 *
 * Plain Java on purpose -- no Android, no JSON. This arithmetic is the whole feature, and it is tested
 * in src/test like {@link StatsText} and {@link ClockFormat}. {@link WeatherClient} is the only class
 * that talks to the network and reads JSON.
 *
 * <b>The window is 24 hours from now, not a calendar day.</b> Measured on a Mi Box 4 (2026-11-08) with a
 * calendar-day window: at 22:29 the day's forecast had run out, so the line read "0 / 0" for the whole
 * evening. A rolling window has an answer at every hour.
 */
final class Weather {
    /** One step of the forecast series: in Celsius, with MET Norway's symbol code kept as published. */
    static final class Reading {
        final long timeMillis;
        final double celsius;
        final String symbol;

        Reading(long timeMillis, double celsius, String symbol) {
            this.timeMillis = timeMillis;
            this.celsius = celsius;
            this.symbol = symbol == null ? "" : symbol;
        }
    }

    /** A forecast the line can be drawn from. Any field but the temperature may be missing. */
    static final class Summary {
        final String condition;
        final double celsius;
        final Double high;
        final Double low;

        Summary(String condition, double celsius, Double high, Double low) {
            this.condition = condition;
            this.celsius = celsius;
            this.high = high;
            this.low = low;
        }
    }

    /**
     * The launcher's weather settings: config.xml defaults, with a theme's config.json over the top.
     *
     * Declared here, built by {@link WeatherClient#settings}, so that this file stays free of Android
     * and of org.json while {@link #configured()} can still be tested.
     */
    static final class Settings {
        /** Off by default: nothing is fetched, and the header does not move, unless a theme turns it on. */
        final boolean show;
        /** The provider's name as it is published; only "met-no" is implemented, and it is keyless. */
        final String source;
        /** Shown at the end of the line, e.g. "Moscow". Empty leaves it out. */
        final String place;
        final double latitude;
        final double longitude;
        /** "c" or "f"; anything else keeps Celsius. */
        final String unit;
        /** Whether the line carries the provider's credit. MET Norway's data is CC BY 4.0: keep it on. */
        final boolean credit;

        Settings(boolean show, String source, String place, double latitude, double longitude,
                 String unit, boolean credit) {
            this.show = show;
            this.source = source == null ? "" : source.trim().toLowerCase(Locale.ROOT);
            this.place = place == null ? "" : place.trim();
            this.latitude = latitude;
            this.longitude = longitude;
            this.unit = "f".equalsIgnoreCase(String.valueOf(unit).trim()) ? "f" : "c";
            this.credit = credit;
        }

        /**
         * Whether there is anything to fetch. A latitude and a longitude of exactly 0 mean "not set":
         * 0/0 is a real point in the Gulf of Guinea, but no one puts a TV there, and the alternative --
         * drawing the forecast for a place nobody chose -- is worse than drawing nothing.
         */
        boolean configured() {
            if (!show) return false;
            if (latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) return false;
            return latitude != 0 || longitude != 0;
        }
    }

    static final long HOUR = 3_600_000L;
    /** How far ahead the high and low look, and the same span back for the reading that counts as "now". */
    static final long WINDOW = 24 * HOUR;

    /** Sorted by time; never null. */
    final List<Reading> series;

    private Weather(List<Reading> series) {
        this.series = series;
    }

    static Weather of(List<Reading> series) {
        List<Reading> sorted = new ArrayList<>(series == null ? Collections.<Reading>emptyList() : series);
        Collections.sort(sorted, new Comparator<Reading>() {
            @Override
            public int compare(Reading a, Reading b) {
                return Long.compare(a.timeMillis, b.timeMillis);
            }
        });
        return new Weather(Collections.unmodifiableList(sorted));
    }

    boolean isEmpty() {
        return series.isEmpty();
    }

    /** The step that speaks for {@code now}: the latest one at or before it, else the earliest there is. */
    Reading current(long nowMillis) {
        Reading best = null;
        for (Reading reading : series) {
            if (reading.timeMillis <= nowMillis) best = reading;
            else if (best == null) return reading;   // all of them are ahead of us
        }
        return best == null ? null : best;
    }

    /** The steps that fall inside the rolling window: from the reading that counts as "now" to now + 24 h. */
    List<Reading> window(long nowMillis) {
        Reading first = current(nowMillis);
        if (first == null) return Collections.emptyList();
        long end = nowMillis + WINDOW;
        List<Reading> inside = new ArrayList<>();
        for (Reading reading : series) {
            if (reading.timeMillis < first.timeMillis) continue;
            if (reading.timeMillis > end) break;
            inside.add(reading);
        }
        return inside;
    }

    /** Everything the line needs, or null when the series is empty. */
    Summary summarise(long nowMillis) {
        Reading now = current(nowMillis);
        if (now == null) return null;
        Double high = null;
        Double low = null;
        for (Reading reading : window(nowMillis)) {
            if (high == null || reading.celsius > high) high = reading.celsius;
            if (low == null || reading.celsius < low) low = reading.celsius;
        }
        return new Summary(condition(now.symbol), now.celsius, high, low);
    }

    /** Celsius to the requested unit. The one place a unit is converted, so it can be tested. */
    static double degrees(double celsius, String unit) {
        return "f".equalsIgnoreCase(String.valueOf(unit).trim()) ? celsius * 9.0 / 5.0 + 32.0 : celsius;
    }

    /** A rounded temperature with its degree sign: {@code 4°}, {@code -3°}, {@code 0°}. */
    static String format(double celsius, String unit) {
        return Math.round(degrees(celsius, unit)) + "°";
    }

    /**
     * A readable condition for a MET Norway {@code symbol_code}: {@code partlycloudy_day} becomes
     * "Partly cloudy".
     *
     * Words, not emoji: the launcher's header draws with a bundled text font, and a weather glyph would
     * be a missing character there. The code is still data from the payload, so this is a lookup, not a
     * second forecast.
     */
    static String condition(String symbol) {
        if (symbol == null) return "";
        String code = symbol.trim().toLowerCase(Locale.ROOT);
        for (String suffix : new String[] {"_day", "_night", "_polartwilight"}) {
            if (code.endsWith(suffix)) {
                code = code.substring(0, code.length() - suffix.length());
                break;
            }
        }
        if (code.isEmpty()) return "";
        String known = CONDITIONS.get(code);
        if (known != null) return known;
        // A code we have not seen: keep it readable rather than dropping the line's middle.
        String words = code.replace("andthunder", ", thunder").replace('_', ' ');
        return words.isEmpty() ? "" : Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    /**
     * The documented MET Norway symbol set, in words. A table on purpose: the codes are a published,
     * finite list, and inventing a rule that turns "heavysleetshowersandthunder" into English would be
     * cleverness the reader has to reverse-engineer.
     */
    private static final java.util.Map<String, String> CONDITIONS = buildConditions();

    private static java.util.Map<String, String> buildConditions() {
        java.util.Map<String, String> map = new java.util.HashMap<>();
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
}
