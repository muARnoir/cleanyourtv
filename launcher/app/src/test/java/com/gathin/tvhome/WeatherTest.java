package com.gathin.tvhome;

import org.junit.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The weather line's arithmetic, without a network and without a device.
 *
 * The one measured case that shaped this file is {@link #windowIsRollingNotACalendarDay()}: a calendar
 * day ran out at 22:29 and the CleanMyTV line read "0 / 0" for the rest of the evening.
 */
public class WeatherTest {

    /** A recorded shape from api.met.no/weatherapi/locationforecast/2.0/compact, cut down. */
    private static final String PAYLOAD = "{"
            + "\"type\":\"Feature\","
            + "\"geometry\":{\"type\":\"Point\",\"coordinates\":[37.6173,55.7558,156]},"
            + "\"properties\":{\"meta\":{\"updated_at\":\"2026-11-08T04:03:03Z\"},"
            + "\"timeseries\":["
            + "{\"time\":\"2026-11-08T05:00:00Z\",\"data\":{\"instant\":{\"details\":{\"air_temperature\":-2.4}},"
            + "\"next_1_hours\":{\"summary\":{\"symbol_code\":\"clearsky_day\"},\"details\":{}}}},"
            + "{\"time\":\"2026-11-08T06:00:00Z\",\"data\":{\"instant\":{\"details\":{\"air_temperature\":1.0}},"
            + "\"next_1_hours\":{\"summary\":{\"symbol_code\":\"partlycloudy_day\"},\"details\":{}}}},"
            + "{\"time\":\"2026-11-08T12:00:00Z\",\"data\":{\"instant\":{\"details\":{\"air_temperature\":4.6}},"
            + "\"next_6_hours\":{\"summary\":{\"symbol_code\":\"rain\"},\"details\":{}}}},"
            + "{\"time\":\"2026-11-08T18:00:00Z\",\"data\":{\"instant\":{\"details\":{\"air_temperature\":3.1}},"
            + "\"next_1_hours\":{\"summary\":{\"symbol_code\":\"rain\"},\"details\":{}}}}"
            + "]}}";

    private static long at(String iso) {
        return Instant.parse(iso).toEpochMilli();
    }

    private static Weather.Reading reading(String iso, double celsius, String symbol) {
        return new Weather.Reading(at(iso), celsius, symbol);
    }

    // -- parsing ---------------------------------------------------------------------------------

    @Test public void readsTimeTemperatureAndSymbol() {
        List<Weather.Reading> readings = WeatherClient.parse(PAYLOAD);
        assertEquals(4, readings.size());
        assertEquals(at("2026-11-08T05:00:00Z"), readings.get(0).timeMillis);
        assertEquals(-2.4, readings.get(0).celsius, 0.001);
        assertEquals("clearsky_day", readings.get(0).symbol);
        // No next_1_hours on this step: the six-hour symbol stands in.
        assertEquals("rain", readings.get(2).symbol);
    }

    @Test public void aBrokenPayloadIsAnEmptySeriesNotAThrownException() {
        assertTrue(WeatherClient.parse("not json at all").isEmpty());
        assertTrue(WeatherClient.parse("{\"properties\":{}}").isEmpty());
        assertTrue(WeatherClient.parse("").isEmpty());
        assertTrue(WeatherClient.parse(null).isEmpty());
    }

    @Test public void aStepWithoutATemperatureIsLeftOut() {
        String body = "{\"properties\":{\"timeseries\":["
                + "{\"time\":\"2026-11-08T05:00:00Z\",\"data\":{\"instant\":{\"details\":{}}}},"
                + "{\"time\":\"2026-11-08T06:00:00Z\",\"data\":{\"instant\":{\"details\":{\"air_temperature\":2}}}}"
                + "]}}";
        List<Weather.Reading> readings = WeatherClient.parse(body);
        assertEquals(1, readings.size());
        assertEquals(2.0, readings.get(0).celsius, 0.001);
    }

    // -- the window ------------------------------------------------------------------------------

    @Test public void currentIsTheLatestStepAtOrBeforeNow() {
        Weather forecast = Weather.of(Arrays.asList(
                reading("2026-11-08T05:00:00Z", 1, "clearsky_day"),
                reading("2026-11-08T06:00:00Z", 2, "clearsky_day")));
        assertEquals(1.0, forecast.current(at("2026-11-08T05:30:00Z")).celsius, 0.001);
        assertEquals(2.0, forecast.current(at("2026-11-08T06:00:00Z")).celsius, 0.001);
    }

    @Test public void beforeTheSeriesTheFirstStepSpeaks() {
        Weather forecast = Weather.of(Arrays.asList(
                reading("2026-11-08T05:00:00Z", 1, "clearsky_day"),
                reading("2026-11-08T06:00:00Z", 2, "clearsky_day")));
        assertEquals(1.0, forecast.current(at("2026-11-08T01:00:00Z")).celsius, 0.001);
    }

    @Test public void anEmptySeriesHasNoSummary() {
        assertTrue(Weather.of(new ArrayList<>()).isEmpty());
        assertNull(Weather.of(null).summarise(at("2026-11-08T05:00:00Z")));
    }

    /**
     * The reason this class exists in this shape: at 22:29 the reading for "today" was -2, and a
     * calendar-day high/low had nothing left to compare against, so the line said "0 / 0". The window
     * must reach into the next calendar day.
     */
    @Test public void windowIsRollingNotACalendarDay() {
        Weather forecast = Weather.of(Arrays.asList(
                reading("2026-11-08T22:00:00Z", -2, "clearsky_night"),
                reading("2026-11-09T03:00:00Z", -6, "clearsky_night"),
                reading("2026-11-09T12:00:00Z", 4, "rain")));
        Weather.Summary summary = forecast.summarise(at("2026-11-08T22:29:00Z"));
        assertEquals(-2.0, summary.celsius, 0.001);
        assertEquals(-6.0, summary.low, 0.001);
        assertEquals(4.0, summary.high, 0.001);
    }

    @Test public void theWindowStopsTwentyFourHoursAhead() {
        Weather forecast = Weather.of(Arrays.asList(
                reading("2026-11-08T10:00:00Z", 0, "rain"),
                reading("2026-11-09T09:00:00Z", 5, "rain"),     // inside: 23 h ahead
                reading("2026-11-09T11:00:00Z", 20, "rain")));  // outside: 25 h ahead
        Weather.Summary summary = forecast.summarise(at("2026-11-08T10:00:00Z"));
        assertEquals(5.0, summary.high, 0.001);
    }

    // -- units and words -------------------------------------------------------------------------

    @Test public void celsiusToFahrenheitIsConvertedInOnePlace() {
        assertEquals(4.0, Weather.degrees(4, "c"), 0.001);
        assertEquals(32.0, Weather.degrees(0, "f"), 0.001);
        assertEquals(39.2, Weather.degrees(4, "f"), 0.001);
        assertEquals(212.0, Weather.degrees(100, "F"), 0.001);
        assertEquals("anything but f stays Celsius", -4.0, Weather.degrees(-4, "celsius"), 0.001);
        assertEquals("4°", Weather.format(4, "c"));
        assertEquals("39°", Weather.format(4, "f"));
        assertEquals("-3°", Weather.format(-3.4, "c"));
    }

    @Test public void conditionsAreWordsNotGlyphs() {
        assertEquals("Clear sky", Weather.condition("clearsky_day"));
        assertEquals("Clear sky", Weather.condition("clearsky_night"));
        assertEquals("Partly cloudy", Weather.condition("partlycloudy_day"));
        assertEquals("Heavy showers, thunder", Weather.condition("heavyrainshowersandthunder_polartwilight"));
        assertEquals("Light snow, thunder", Weather.condition("lightsnowandthunder_day"));
        assertEquals("Fog", Weather.condition("fog"));
        assertEquals("", Weather.condition(""));
        assertEquals("", Weather.condition(null));
        // A code MET adds later still reads as words instead of vanishing from the line.
        assertEquals("Sandstorm", Weather.condition("sandstorm_day"));
        assertEquals("Weird code", Weather.condition("weird_code"));
    }

    // -- settings --------------------------------------------------------------------------------

    @Test public void configuredNeedsAFlagAndAPointThatIsNotZeroZero() {
        assertFalse(settings(false, 55.75, 37.61).configured());
        assertFalse("0/0 means the theme forgot the coordinates", settings(true, 0, 0).configured());
        assertFalse(settings(true, 91, 37.61).configured());
        assertFalse(settings(true, 55.75, 181).configured());
        assertTrue(settings(true, 55.75, 37.61).configured());
    }

    @Test public void theUnitAndSourceAreNormalisedOnce() {
        Weather.Settings upper = new Weather.Settings(true, " MET-NO ", " Moscow ", 55.75, 37.61, "F", true);
        assertEquals("f", upper.unit);
        assertEquals("met-no", upper.source);
        assertEquals("Moscow", upper.place);
        assertEquals("c", new Weather.Settings(true, "met-no", "", 1, 1, "kelvin", true).unit);
    }

    private static Weather.Settings settings(boolean show, double lat, double lon) {
        return new Weather.Settings(show, "met-no", "Moscow", lat, lon, "c", true);
    }

    // -- the line --------------------------------------------------------------------------------

    @Test public void theLineCarriesEverythingTheViewerNeeds() {
        Weather.Summary summary = new Weather.Summary("Partly cloudy", 4.2, 6.4, -0.6);
        assertEquals("4°  ·  Partly cloudy  ·  H 6° L -1°  ·  Moscow  ·  MET Norway",
                WeatherText.line(summary, settings(true, 55.75, 37.61)));
    }

    @Test public void theLineDropsWhatIsNotThere() {
        Weather.Summary bare = new Weather.Summary("", -3.0, null, null);
        assertEquals("-3°", WeatherText.line(bare, new Weather.Settings(true, "met-no", "", 1, 1, "c", false)));
    }

    @Test public void theCreditIsOnUnlessTheThemeSaysOtherwise() {
        Weather.Summary summary = new Weather.Summary("Rain", 2, null, null);
        assertTrue(WeatherText.line(summary, settings(true, 55.75, 37.61)).endsWith("MET Norway"));
        assertFalse(WeatherText.line(summary, new Weather.Settings(true, "met-no", "", 1, 1, "c", false))
                .contains("MET Norway"));
    }

    @Test public void noSummaryMeansNoLine() {
        assertEquals("", WeatherText.line(null, settings(true, 55.75, 37.61)));
    }

    @Test public void fahrenheitReachesTheScreen() {
        Weather.Summary summary = new Weather.Summary("Rain", 4, 4.0, 4.0);
        String line = WeatherText.line(summary, new Weather.Settings(true, "met-no", "", 1, 1, "f", false));
        assertEquals("39°  ·  Rain  ·  H 39° L 39°", line);
    }
}
