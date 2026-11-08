package com.gathin.tvhome;

import android.content.Context;
import android.content.res.Resources;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * The only class that goes online: MET Norway's keyless location forecast, plus the copy of the last
 * good answer kept in {@code files/weather.json}.
 *
 * Why MET Norway (measured on the box, 2026-11-08; see docs/DEVICE-NOTES.md 2 in the attune repo):
 * the ISP filtered api.open-meteo.com by address -- a config key could not have fixed that -- while
 * api.met.no answered. The service needs no key, covers the whole world, and asks two things in
 * return: an identifying User-Agent, and that the client not fetch the same forecast on every draw.
 * Both are honoured: the User-Agent names this app, and a cached body is revalidated with
 * If-Modified-Since instead of being replaced every 15 minutes.
 *
 * CC BY 4.0 / NLOD: the credit in the line is not decoration, it is the licence condition. A theme can
 * turn it off with "weather_credit": false; it is on by default.
 */
final class WeatherClient {
    static final String TAG = "TvHome.Weather";
    /** Names this app, as MET Norway requires; the version comes from the installed package. */
    static final String USER_AGENT_PREFIX = "cleanyourtv-home/";

    /**
     * The User-Agent sent with every request. Read from the package rather than a constant, so a build
     * with a new versionName cannot leave a stale identity behind (this module generates no BuildConfig).
     */
    static String userAgent(Context ctx) {
        String version = "";
        try {
            version = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) {
            // A package manager that cannot describe its own package: the name alone still identifies us.
        }
        if (version == null || version.trim().isEmpty()) version = "unknown";
        return USER_AGENT_PREFIX + version.trim() + " (Android TV launcher; attune fork)";
    }
    static final String ENDPOINT = "https://api.met.no/weatherapi/locationforecast/2.0/compact";
    static final String CACHE_NAME = "weather.json";
    /** The provider this class implements; a theme naming anything else is told so, once. */
    static final String SOURCE = "met-no";
    private static final int TIMEOUT_MS = 10_000;
    private static final int MAX_BODY = 2 * 1024 * 1024;

    private WeatherClient() {
    }

    /** The overlay's weather keys over the config.xml defaults. Badly typed values keep the default. */
    static Weather.Settings settings(Resources res, JSONObject json) {
        boolean show = res.getBoolean(R.bool.weather_show);
        String source = res.getString(R.string.weather_source).trim();
        String place = res.getString(R.string.weather_place).trim();
        double latitude = decimal(res.getString(R.string.weather_lat), 0);
        double longitude = decimal(res.getString(R.string.weather_lon), 0);
        String unit = res.getString(R.string.weather_unit).trim();
        boolean credit = res.getBoolean(R.bool.weather_credit);
        String lang = res.getString(R.string.weather_lang).trim();
        if (json != null) {
            show = bool(json, "weather_show", show);
            source = string(json, "weather_source", source);
            place = string(json, "weather_place", place);
            latitude = decimal(json.opt("weather_lat"), latitude);
            longitude = decimal(json.opt("weather_lon"), longitude);
            unit = string(json, "weather_unit", unit);
            credit = bool(json, "weather_credit", credit);
            lang = string(json, "weather_lang", lang);
        }
        return new Weather.Settings(show, source, place, latitude, longitude, unit, credit, lang);
    }

    /**
     * The forecast to draw, or an empty series. Never throws and never blocks the caller's thread by
     * itself: the caller runs this off the main thread.
     */
    static List<Weather.Reading> readings(Context ctx, Weather.Settings settings) {
        if (!settings.configured()) return new ArrayList<>();
        if (!SOURCE.equals(settings.source)) {
            Log.i(TAG, "weather_source " + settings.source + " is not one this launcher knows;"
                    + " nothing fetched (only " + SOURCE + " is implemented)");
            return new ArrayList<>();
        }
        File cache = cacheFile(ctx);
        String fresh = fetch(url(settings), cache, userAgent(ctx));
        if (fresh != null) {
            List<Weather.Reading> parsed = parse(fresh);
            if (!parsed.isEmpty()) {
                write(cache, fresh);
                Log.i(TAG, "fetched " + parsed.size() + " readings for " + where(settings)
                        + " (" + Weather.format(parsed.get(0).celsius, settings.unit) + " now)");
                return parsed;
            }
            Log.w(TAG, "the forecast answered, but no readings could be read out of it");
        }
        String cached = read(cache);
        if (cached == null) return new ArrayList<>();
        List<Weather.Reading> parsed = parse(cached);
        Log.i(TAG, "no network answer; drawing the cached forecast (" + parsed.size() + " readings)");
        return parsed;
    }

    private static String where(Weather.Settings settings) {
        String name = settings.place.isEmpty() ? "the configured point" : settings.place;
        return name + " " + settings.latitude + "," + settings.longitude;
    }

    static String url(Weather.Settings settings) {
        return ENDPOINT + "?lat=" + round(settings.latitude) + "&lon=" + round(settings.longitude);
    }

    /** MET asks for two decimals and no exponent; a plain formatter avoids Locale surprises. */
    private static String round(double value) {
        return String.format(java.util.Locale.ROOT, "%.4f", value);
    }

    /**
     * The body, or null when the network cannot answer. A {@code 304} means the cache is still current,
     * so the cache's own bytes are returned instead of downloading them again.
     */
    private static String fetch(String url, File cache, String userAgent) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("User-Agent", userAgent);
            connection.setRequestProperty("Accept", "application/json");
            if (cache != null && cache.isFile()) {
                // Revalidate rather than refetch: this is what MET Norway asks a client to do.
                connection.setIfModifiedSince(cache.lastModified());
            }
            int code = connection.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) return read(cache);
            if (code != HttpURLConnection.HTTP_OK) {
                Log.i(TAG, "the provider answered HTTP " + code + "; keeping the cache");
                return null;
            }
            return readStream(connection.getInputStream());
        } catch (IOException e) {
            Log.i(TAG, "fetch failed: " + e);
            return null;
        } catch (RuntimeException e) {
            // A malformed URL or a security manager: the line simply stays as it was.
            Log.i(TAG, "fetch failed: " + e);
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String readStream(InputStream in) throws IOException {
        if (in == null) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) > 0) {
            if (out.size() + read > MAX_BODY) throw new IOException("forecast body over " + MAX_BODY + " bytes");
            out.write(buffer, 0, read);
        }
        in.close();
        return new String(out.toByteArray(), Charset.forName("UTF-8"));
    }

    /**
     * MET Norway's compact series: every entry has a time, an air temperature, and a symbol for the next
     * hour when it is close enough to be precise, otherwise for the next six or twelve.
     *
     * Package-private and free of Android types so that src/test can feed it a recorded payload.
     */
    static List<Weather.Reading> parse(String body) {
        List<Weather.Reading> readings = new ArrayList<>();
        if (body == null || body.isEmpty()) return readings;
        JSONObject root;
        try {
            root = new JSONObject(body);
        } catch (JSONException e) {
            Log.w(TAG, "the forecast is not JSON: " + e.getMessage());
            return readings;
        }
        JSONObject properties = root.optJSONObject("properties");
        JSONArray series = properties == null ? null : properties.optJSONArray("timeseries");
        if (series == null) return readings;
        for (int i = 0; i < series.length(); i++) {
            JSONObject step = series.optJSONObject(i);
            if (step == null) continue;
            long time = time(step.optString("time", ""));
            if (time <= 0) continue;
            JSONObject data = step.optJSONObject("data");
            if (data == null) continue;
            JSONObject instant = data.optJSONObject("instant");
            JSONObject details = instant == null ? null : instant.optJSONObject("details");
            if (details == null || !details.has("air_temperature")) continue;
            double celsius = details.optDouble("air_temperature", Double.NaN);
            if (Double.isNaN(celsius)) continue;
            readings.add(new Weather.Reading(time, celsius, symbol(data)));
        }
        return readings;
    }

    /** The most precise symbol in the step: an hour's forecast, then six, then twelve. */
    private static String symbol(JSONObject data) {
        for (String window : new String[] {"next_1_hours", "next_6_hours", "next_12_hours"}) {
            JSONObject block = data.optJSONObject(window);
            JSONObject summary = block == null ? null : block.optJSONObject("summary");
            if (summary != null) {
                String code = summary.optString("symbol_code", "").trim();
                if (!code.isEmpty()) return code;
            }
        }
        return "";
    }

    private static long time(String text) {
        if (text == null || text.isEmpty()) return -1;
        try {
            return Instant.parse(text).toEpochMilli();
        } catch (DateTimeParseException e) {
            return -1;
        }
    }

    private static File cacheFile(Context ctx) {
        File dir = Config.dir(ctx);
        return dir == null ? null : new File(dir, CACHE_NAME);
    }

    private static String read(File file) {
        if (file == null || !file.isFile()) return null;
        try {
            return new String(java.nio.file.Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
        } catch (IOException | RuntimeException e) {
            Log.i(TAG, "the cached forecast cannot be read: " + e);
            return null;
        }
    }

    private static void write(File file, String body) {
        if (file == null) return;
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(file);
            out.write(body.getBytes(Charset.forName("UTF-8")));
        } catch (IOException | RuntimeException e) {
            // A cache that cannot be written costs one fetch after a reboot, never the line.
            Log.i(TAG, "the forecast cannot be cached: " + e);
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                    // nothing left to do about it
                }
            }
        }
    }

    // -- the same tolerant readers Config uses, for the same reason: a bad value keeps the default --

    /**
     * A flag, from a JSON boolean or from the text "true"/"false". Both are needed: a person writes
     * {@code "weather_show": true}, while a recipe (attune) substitutes its params as text, so the same
     * key arrives as {@code "true"} -- and ignoring that would look like the setting did nothing.
     */
    private static boolean bool(JSONObject o, String key, boolean fallback) {
        Object value = o.opt(key);
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof String) {
            String text = ((String) value).trim();
            if ("true".equalsIgnoreCase(text)) return true;
            if ("false".equalsIgnoreCase(text)) return false;
        }
        return fallback;
    }

    private static String string(JSONObject o, String key, String fallback) {
        Object v = o.opt(key);
        return v instanceof String && !((String) v).trim().isEmpty() ? ((String) v).trim() : fallback;
    }

    /**
     * A coordinate, from a number or from a numeric string. Both are needed: a person writes
     * {@code "weather_lat": 55.752} by hand, while a recipe (attune) substitutes its params as text, so
     * the same key arrives as {@code "55.752"}.
     */
    private static double decimal(Object value, double fallback) {
        if (value instanceof String) {
            try {
                return Double.parseDouble(((String) value).trim());
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
        return fallback;
    }
}
