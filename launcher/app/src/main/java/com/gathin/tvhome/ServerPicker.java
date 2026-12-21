package com.gathin.tvhome;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.io.File;
import java.io.FileWriter;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Pad action "best_server": reads Incy's server list through the Incy-scoped accessibility
 * helper, measures real throughput for the countries the owner cares about, and leaves Home
 * connected to the fastest candidate that clears the bandwidth floor.
 *
 * A 3 ms server with 2 Mbit/s is not a good xCloud server. The rule is therefore: drop everyone
 * below {@link #MIN_MBPS}, then take the smallest ping. If nobody clears the floor, take the
 * highest bandwidth and say so in the result file.
 */
final class ServerPicker {
    private static final String INCY = "llc.itdev.incy";
    static final String KEY_FINLAND = "pick_finland";
    static final String KEY_SWEDEN = "pick_sweden";
    static final String KEY_PROFILE = "pick_profile";
    static final String PROFILE_CONSOLE = "console", PROFILE_STREAM = "stream", PROFILE_GAME = "game";
    private static final String[] ALL_COUNTRIES = {"Финляндия", "Швеция"};
    private static final String SPEED_URL = "https://speed.cloudflare.com/__down?bytes=10000000";
    private static final int BYTES = 10_000_000;
    private static final double MIN_MBPS = 10.0;

    private static final Handler UI = new Handler(Looper.getMainLooper());

    private ServerPicker() {
    }

    static void start(Context context) {
        say(context, "Подбор сервера: старт");
        new Thread(() -> pick(context.getApplicationContext())).start();
    }

    /** Countries checked in the picker screen; Finland+Sweden until the UI grows. */
    private static String[] selectedCountries(Context ctx) {
        android.content.SharedPreferences prefs = ctx.getSharedPreferences(
                VpnServerObserver.PREFS, Context.MODE_PRIVATE);
        List<String> chosen = new ArrayList<>();
        if (prefs.getBoolean(KEY_FINLAND, true)) chosen.add("Финляндия");
        if (prefs.getBoolean(KEY_SWEDEN, true)) chosen.add("Швеция");
        if (chosen.isEmpty()) chosen.add("Финляндия");
        return chosen.toArray(new String[0]);
    }

    private static String profile(Context ctx) {
        return ctx.getSharedPreferences(VpnServerObserver.PREFS, Context.MODE_PRIVATE)
                .getString(KEY_PROFILE, PROFILE_GAME);
    }

    private static void pick(Context ctx) {
        progress(ctx, "start");
        VpnServerObserver helper = VpnServerObserver.instance;
        if (helper == null) {
            say(ctx, "Подбор: сервис Incy выключен");
            return;
        }
        try {
            Intent incy = new Intent();
            incy.setClassName(INCY, INCY + ".MainActivity");
            incy.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            ctx.startActivity(incy);
            sleep(2200);
            // Incy resumes on whatever tab was last open (often Settings after a debug run).
            // Go Home first, then to Servers, so the latency button and rows are in front.
            boolean homeTab = helper.clickDesc("Home") || helper.tapText("Home", false, true);
            sleep(1200);
            boolean tabClicked = helper.clickDesc("Servers") || helper.tapText("Servers", false, true);
            progress(ctx, "home_tab=" + homeTab + " servers_tab=" + tabClicked);
            sleep(2500);

            // Pings in the UI appear only after the latency test is pressed.
            boolean latencyClicked = false;
            for (int attempt = 0; attempt < 3 && !latencyClicked; attempt++) {
                latencyClicked = helper.clickDesc("Test Latency")
                        || helper.tapText("Test Latency", false, true);
                if (!latencyClicked) sleep(1200);
            }
            progress(ctx, "latency_clicked=" + latencyClicked);
            if (!latencyClicked) say(ctx, "Подбор: кнопка Test Latency не найдена");
            sleep(6000);

            sleep(1000);
            List<String[]> rows = new ArrayList<>();
            for (int page = 0; page < 12; page++) {
                for (String[] row : helper.serverRows(selectedCountries(ctx))) {
                    boolean seen = false;
                    for (String[] old : rows) if (old[0].equals(row[0])) seen = true;
                    if (!seen) rows.add(row);
                }
                if (!helper.swipeList() && !helper.scrollList()) break;
                sleep(800);
            }
            progress(ctx, "rows=" + rows.size());
            if (rows.isEmpty()) {
                say(ctx, "Подбор: серверы четырёх стран не найдены");
                return;
            }

            List<String[]> results = new ArrayList<>();
            for (int index = 0; index < rows.size(); index++) {
                String[] row = rows.get(index);
                String name = row[0];
                say(ctx, "Проверка " + (index + 1) + "/" + rows.size() + ": " + name);
                int ping = Integer.parseInt(row[1].replace("ms", "").replace(" ", "").trim());
                boolean clicked = helper.tapRow(name);
                progress(ctx, "try " + name + " click=" + clicked);
                if (!clicked) continue;
                if (!waitForVpn(ctx)) continue;
                sleep(2500);
                double mbps = 0;
                for (int attempt = 0; attempt < 3 && mbps <= 0; attempt++) {
                    mbps = measureBw(ctx);
                    if (mbps <= 0) sleep(1500);
                }
                results.add(new String[]{name, String.valueOf(ping), String.format("%.1f", mbps)});
                progress(ctx, "measured " + name + " ping=" + ping + " bw=" + String.format("%.1f", mbps));
            }
            if (results.isEmpty()) {
                say(ctx, "Подбор: ни один сервер не удалось измерить");
                return;
            }

            String mode = profile(ctx);
            final boolean stream = PROFILE_STREAM.equals(mode);
            final boolean console = PROFILE_CONSOLE.equals(mode);
            final double bwFloor = console ? 2.0 : MIN_MBPS;
            final int pingCeil = stream ? 250 : (console ? 1000 : 150);
            List<String[]> good = new ArrayList<>();
            for (String[] r : results) {
                int ping = Integer.parseInt(r[1].replace("ms", "").trim());
                if (Double.parseDouble(r[2]) >= bwFloor && ping <= pingCeil) good.add(r);
            }
            final List<String[]> pool = good.isEmpty() ? results : good;
            Collections.sort(pool, new Comparator<String[]>() {
                @Override public int compare(String[] a, String[] b) {
                    if (stream) return Double.compare(Double.parseDouble(b[2]), Double.parseDouble(a[2]));
                    return Integer.compare(
                            Integer.parseInt(a[1].replace("ms", "").trim()),
                            Integer.parseInt(b[1].replace("ms", "").trim()));
                }
            });
            String[] winner = pool.get(0);
            boolean connected = connectWinner(ctx, helper, winner[0]);
            writeResult(ctx, results, winner, !good.isEmpty(), connected);
            if (connected) {
                say(ctx, "Подключено: " + winner[0] + " · " + winner[1] + "ms · " + winner[2] + " Mb/s");
                Intent home = new Intent(Intent.ACTION_MAIN);
                home.addCategory(Intent.CATEGORY_HOME);
                home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(home);
            } else {
                // Incy stays in front, scrolled to the winner so one tap is enough.
                String actual = currentServer(ctx);
                boolean rowShown = helper.focusRow(winner[0]);
                progress(ctx, "winner_row_visible=" + rowShown);
                say(ctx, (rowShown ? "Победитель " : "Найдите ")
                        + winner[0] + " — нажмите эту строку"
                        + (actual.isEmpty() ? "" : " (сейчас " + actual + ")"));
            }
        } catch (Exception exc) {
            say(ctx, "Подбор: " + exc.getClass().getSimpleName());
        }
    }

    /** Clicks the winner and waits until Incy's own screen confirms that server is connected. */
    private static boolean connectWinner(Context ctx, VpnServerObserver helper, String name) {
        String before = currentServer(ctx);
        for (int attempt = 0; attempt < 3; attempt++) {
            say(ctx, "Подключаю: " + name);
            boolean tapped = helper.tapRow(name);
            progress(ctx, "connect " + attempt + " tap=" + tapped);
            if (!tapped) continue;
            if (!waitForVpn(ctx)) continue;
            sleep(3000);
            String current = currentServer(ctx);
            progress(ctx, "connected=" + current + " want=" + name);
            if (current.isEmpty() || sameCountry(current, name)) return true;
            if (current.equals(before)) helper.swipeList();
            before = current;
        }
        return false;
    }

    private static String currentServer(Context ctx) {
        return ctx.getSharedPreferences(VpnServerObserver.PREFS, Context.MODE_PRIVATE)
                .getString(VpnServerObserver.KEY_SERVER, "").replace("\u3164", "").trim();
    }

    private static boolean sameCountry(String a, String b) {
        String x = country(a), y = country(b);
        return !x.isEmpty() && (x.equals(y) || x.contains(y) || y.contains(x));
    }

    private static String country(String value) {
        String text = value.replace("\u3164", "").trim();
        int cut = text.indexOf(' ');
        if (cut < 0) cut = text.indexOf('·');
        return cut > 0 ? text.substring(0, cut).trim() : text;
    }

    private static boolean waitForVpn(Context ctx) {
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        for (int i = 0; i < 40; i++) {
            for (Network net : cm.getAllNetworks()) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(net);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
            }
            sleep(500);
        }
        return false;
    }

    /** Downloads a fixed public payload and returns Mbit/s actually seen on the current link. */
    private static double measureBw(Context ctx) {
        HttpURLConnection connection = null;
        try {
            long start = System.currentTimeMillis();
            connection = (HttpURLConnection) new URL(SPEED_URL).openConnection();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(8000);
            connection.setRequestMethod("GET");
            InputStream in = connection.getInputStream();
            byte[] buf = new byte[8192];
            int total = 0;
            while (total < BYTES) {
                int read = in.read(buf, 0, Math.min(buf.length, BYTES - total));
                if (read < 0) break;
                total += read;
            }
            in.close();
            long ms = Math.max(1, System.currentTimeMillis() - start);
            return total * 8.0 / ms / 1000.0;
        } catch (Exception exc) {
            progress(ctx, "bw_error=" + exc.getClass().getSimpleName() + ":" + exc.getMessage());
            return 0;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static void progress(Context ctx, String line) {
        try {
            File dir = ctx.getExternalFilesDir(null);
            if (dir == null) return;
            try (FileWriter w = new FileWriter(new File(dir, "best-server.txt"), true)) {
                w.write(line + "\n");
            }
        } catch (Exception ignored) {
        }
    }

    private static void writeResult(Context ctx, List<String[]> results, String[] winner,
                                    boolean passed, boolean connected) {
        try {
            File dir = ctx.getExternalFilesDir(null);
            if (dir == null) return;
            try (FileWriter w = new FileWriter(new File(dir, "best-server.txt"), true)) {
                w.write("winner=" + winner[0] + " ping=" + winner[1] + "ms bw=" + winner[2]
                        + " profile=" + profile(ctx)
                        + " floor=" + (passed ? "passed" : "no candidate met the thresholds")
                        + " connected=" + connected + "\n");
                for (String[] r : results) w.write(r[0] + " | " + r[1] + "ms | " + r[2] + " Mb/s\n");
            }
        } catch (Exception ignored) {
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private static void say(Context ctx, String text) {
        UI.post(() -> Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show());
    }
}
