package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps the connected server's name for the launcher's status bar and drives Incy's UI for the
 * pad action "best_server".
 *
 * Incy publishes `serverName` only in an internal broadcast sent to its own package with a
 * signature-level permission, so another app cannot read it. The name is on Incy's own screen:
 * either padded with U+3164 or drawn as "<flag> Country · protocol". This service watches Incy
 * alone, does not filter keys and does not read any other app.
 *
 * Enable over adb, together with Key Mapper's service (the list is colon-separated):
 *   settings put secure enabled_accessibility_services \
 *       io.github.sds100.keymapper/io.github.sds100.keymapper.system.accessibility.MyAccessibilityService:com.gathin.tvhome.gcloud/com.gathin.tvhome.VpnServerObserver
 *   settings put secure accessibility_enabled 1
 */
public class VpnServerObserver extends AccessibilityService {

    /** Shared with MainActivity; the app's own private preferences, not a readable file on /sdcard. */
    public static final String PREFS = "gcloud_status";
    public static final String KEY_SERVER = "vpn_server";
    private static final String INCY = "llc.itdev.incy";
    private static final Pattern PING = Pattern.compile("^(\\d+)ms$");

    /** The launcher's server picker uses this to drive Incy's UI; null while the helper is off. */
    public static volatile VpnServerObserver instance;

    /** restore_key_services was on when the config was read: ServiceRepair puts this helper back after a force stop. */
    private boolean repairRecord;
    private long lastScan;

    @Override
    public void onServiceConnected() {
        Config config = Config.load(this);
        repairRecord = config.restoreKeyServices;
        instance = this;
        if (repairRecord) ServiceRepair.connected(this, getClass());
    }

    @Override
    public boolean onUnbind(Intent intent) {
        // Unbound by Android: the user turned the helper off, so Home must not put it back.
        if (repairRecord) ServiceRepair.disconnected(this, getClass());
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
        // Nothing to undo: the last server stays cached until Incy reports a different one.
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!INCY.equals(String.valueOf(event.getPackageName()))) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastScan < 700) return;   // content changes arrive in bursts while Incy redraws
        lastScan = now;
        String server = readServer();
        if (server.isEmpty()) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!server.equals(prefs.getString(KEY_SERVER, ""))) {
            prefs.edit().putString(KEY_SERVER, server).apply();
        }
    }

    /** The selected server is either padded with U+3164 or a single "<flag> Country · protocol" line. */
    private String readServer() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "";
        try {
            String found = scan(root, true);
            if (found == null) found = scan(root, false);
            return found == null ? "" : found;
        } finally {
            root.recycle();
        }
    }

    private String scan(AccessibilityNodeInfo node, boolean paddedOnly) {
        if (node == null) return null;
        CharSequence text = node.getText();
        if (text != null) {
            String value = text.toString();
            String clean = null;
            if (value.indexOf('\u3164') >= 0) {
                clean = value.replace("\u3164", "").trim();
            } else if (!paddedOnly && value.length() > 2 && Character.isHighSurrogate(value.charAt(0))
                    && !value.contains("@") && value.length() < 40) {
                // Regional-indicator flag: two surrogate pairs, U+1F1E6..U+1F1FF.
                clean = value.replaceAll("^[\uD83C\uDDE6-\uD83C\uDDFF]{2}\\s*", "").trim();
                int sep = clean.indexOf(" · ");
                if (sep > 0) clean = clean.substring(0, sep).trim();
                // Only a country, optionally with a number ("Польша 2"). Incy also draws promo
                // rows such as "Белые списки" in the same style — those are not a server name.
                if (!clean.matches("[А-Яа-яЁё]+(?: [0-9]+)?")) clean = null;
            }
            if (clean != null && !clean.isEmpty()) return clean;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            String found = scan(child, paddedOnly);
            if (child != null) child.recycle();
            if (found != null) return found;
        }
        return null;
    }

    // ------------------------------------------------------------------ server picker helpers

    /** Clicks a button by its visible text or content description; used for "Test Latency". */
    public boolean clickText(String wanted) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        try {
            return clickMatching(root, wanted, false);
        } finally {
            root.recycle();
        }
    }

    /** Clicks a bottom/top tab by content description only, so a same-named heading is not hit. */
    public boolean clickDesc(String wanted) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        try {
            return clickDescIn(root, wanted);
        } finally {
            root.recycle();
        }
    }

    /** Clicks the smallest clickable node containing the row's text — no gesture coordinates. */
    public boolean clickRow(String wanted) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        try {
            Rect label = findBounds(root, wanted, true, false);
            if (label == null) return false;
            AccessibilityNodeInfo best = null;
            long bestArea = Long.MAX_VALUE;
            best = clickableHolder(root, label, best, new long[]{bestArea});
            return best != null && best.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        } finally {
            root.recycle();
        }
    }

    private Rect findBounds(AccessibilityNodeInfo node, String wanted, boolean startsWith, boolean descOnly) {
        if (node == null) return null;
        CharSequence t = node.getText();
        CharSequence d = node.getContentDescription();
        String value = descOnly ? (d != null ? d.toString() : "")
                : (t != null ? t.toString() : (d != null ? d.toString() : ""));
        if (startsWith ? value.startsWith(wanted) : value.equals(wanted)) {
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            if (!r.isEmpty()) return r;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            Rect found = findBounds(child, wanted, startsWith, descOnly);
            if (child != null) child.recycle();
            if (found != null) return found;
        }
        return null;
    }

    private AccessibilityNodeInfo clickableHolder(AccessibilityNodeInfo node, Rect label,
                                                  AccessibilityNodeInfo best, long[] area) {
        if (node == null) return best;
        if (node.isClickable()) {
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            long candidate = (long) r.width() * r.height();
            if (!r.isEmpty() && r.contains(label) && candidate < area[0]) {
                area[0] = candidate;
                best = node;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            best = clickableHolder(child, label, best, area);
            // Children are left to the framework here: one of them may be the click target.
        }
        return best;
    }

    private boolean clickMatching(AccessibilityNodeInfo node, String wanted, boolean startsWith) {
        if (node == null) return false;
        CharSequence t = node.getText();
        CharSequence d = node.getContentDescription();
        String value = t != null ? t.toString() : (d != null ? d.toString() : "");
        boolean match = startsWith ? value.startsWith(wanted) : value.equals(wanted);
        if (match) {
            AccessibilityNodeInfo target = node;
            for (int up = 0; up < 5 && target != null && !target.isClickable(); up++) {
                AccessibilityNodeInfo parent = target.getParent();
                if (parent == null) break;
                target = parent;
            }
            if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            boolean done = clickMatching(child, wanted, startsWith);
            if (child != null) child.recycle();
            if (done) return true;
        }
        return false;
    }

    private boolean clickDescIn(AccessibilityNodeInfo node, String wanted) {
        if (node == null) return false;
        CharSequence d = node.getContentDescription();
        if (d != null && wanted.equals(d.toString())) {
            AccessibilityNodeInfo target = node;
            for (int up = 0; up < 5 && target != null && !target.isClickable(); up++) {
                AccessibilityNodeInfo parent = target.getParent();
                if (parent == null) break;
                target = parent;
            }
            if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            boolean done = clickDescIn(child, wanted);
            if (child != null) child.recycle();
            if (done) return true;
        }
        return false;
    }

    /** Taps the centre of a node by gesture; Compose rows often refuse performAction(CLICK). */
    public boolean tapText(String wanted, boolean startsWith, boolean descOnly) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        int[] point = findPoint(root, wanted, startsWith, descOnly);
        root.recycle();
        return point != null && tapAt(point[0], point[1]);
    }

    private int[] findPoint(AccessibilityNodeInfo node, String wanted, boolean startsWith, boolean descOnly) {
        if (node == null) return null;
        CharSequence t = node.getText();
        CharSequence d = node.getContentDescription();
        String value = descOnly ? (d != null ? d.toString() : "")
                : (t != null ? t.toString() : (d != null ? d.toString() : ""));
        boolean match = startsWith ? value.startsWith(wanted) : value.equals(wanted);
        if (match) {
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            if (!r.isEmpty()) return new int[]{r.centerX(), r.centerY()};
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            int[] found = findPoint(child, wanted, startsWith, descOnly);
            if (child != null) child.recycle();
            if (found != null) return found;
        }
        return null;
    }

    public boolean tapAt(int x, int y) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 90)).build();
        return dispatchGesture(gesture, null, null);
    }

    /** Scrolls the visible list by a real swipe gesture. */
    public boolean swipeList() {
        return swipe(900, 900, 900, 300);
    }

    public boolean swipe(int x1, int y1, int x2, int y2) {
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 350)).build();
        return dispatchGesture(gesture, null, null);
    }

    /** Finds a server row in the composable list, scrolling until it is visible, then taps it. */
    public boolean tapRow(String name) {
        for (int i = 0; i < 16; i++) {
            if (tapText(name, true, false)) return true;
            swipeList();
            SystemClock.sleep(300);
        }
        for (int i = 0; i < 16; i++) {
            swipe(900, 300, 900, 900);
            SystemClock.sleep(300);
            if (tapText(name, true, false)) return true;
        }
        return false;
    }

    /** Pairs country names with the latency text that follows them in the composable tree. */
    public List<String[]> serverRows(String[] countries) {
        List<String[]> rows = new ArrayList<>();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return rows;
        try {
            walk(root, new Scan(countries, rows));
        } finally {
            root.recycle();
        }
        return rows;
    }

    private static final class Scan {
        final String[] countries;
        final List<String[]> rows;
        String name;
        Scan(String[] countries, List<String[]> rows) {
            this.countries = countries;
            this.rows = rows;
        }
    }

    private void walk(AccessibilityNodeInfo node, Scan scan) {
        if (node == null) return;
        CharSequence t = node.getText();
        if (t != null) {
            String value = t.toString().trim();
            for (String country : scan.countries) {
                if (value.contains(country)) {
                    scan.name = value;
                    break;
                }
            }
            Matcher m = PING.matcher(value);
            if (m.matches() && scan.name != null) {
                String[] row = {scan.name, value};
                boolean seen = false;
                for (String[] old : scan.rows) if (old[0].equals(row[0])) seen = true;
                if (!seen) scan.rows.add(row);
                scan.name = null;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            walk(child, scan);
            if (child != null) child.recycle();
        }
    }

    /** Scrolls the Incy list by one page with performAction, a fallback for swipes. */
    public boolean scrollList() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        try {
            return scrollIn(root);
        } finally {
            root.recycle();
        }
    }

    private boolean scrollIn(AccessibilityNodeInfo node) {
        if (node == null) return false;
        if (node.isScrollable() && node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            boolean done = scrollIn(child);
            if (child != null) child.recycle();
            if (done) return true;
        }
        return false;
    }

    /** True when the row's label is in the current accessibility tree. */
    public boolean hasRow(String name) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        int[] point = findPoint(root, name, true, false);
        root.recycle();
        return point != null;
    }

    /** Scrolls until the winner is on screen, then stops there — no click. */
    public boolean focusRow(String name) {
        for (int i = 0; i < 20; i++) {
            if (hasRow(name)) return true;
            swipeList();
            SystemClock.sleep(300);
        }
        for (int i = 0; i < 20; i++) {
            swipe(900, 300, 900, 900);
            SystemClock.sleep(300);
            if (hasRow(name)) return true;
        }
        return false;
    }
}
