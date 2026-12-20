package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Keeps the connected server's name for the launcher's status bar.
 *
 * Incy publishes `serverName` only in an internal broadcast sent to its own package with a
 * signature-level permission, so another app cannot read it. The name is on Incy's own screen:
 * the selected server is drawn as "<flag> Country\u3164". This service watches Incy alone, does not
 * filter keys and does not interact with the UI; it only caches that text for Home.
 *
 * Enable over adb:
 *   settings put secure enabled_accessibility_services \
 *       com.gathin.tvhome.gcloud/com.gathin.tvhome.VpnServerObserver
 *   settings put secure accessibility_enabled 1
 */
public class VpnServerObserver extends AccessibilityService {

    /** Shared with MainActivity; the app's own private preferences, not a readable file on /sdcard. */
    public static final String PREFS = "gcloud_status";
    public static final String KEY_SERVER = "vpn_server";
    private static final String INCY = "llc.itdev.incy";

    /** restore_key_services was on when the config was read: ServiceRepair puts this helper back after a force stop. */
    private boolean repairRecord;
    private long lastScan;

    @Override
    public void onServiceConnected() {
        Config config = Config.load(this);
        repairRecord = config.restoreKeyServices;
        if (repairRecord) ServiceRepair.connected(this, getClass());
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!INCY.equals(String.valueOf(event.getPackageName()))) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastScan < 700) return;   // content changes arrive in bursts while Incy redraws
        lastScan = now;
        String server = readServer();
        if (server.isEmpty()) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!server.equals(prefs.getString(KEY_SERVER, ""))) {
            prefs.edit().putString(KEY_SERVER, server).apply();
        }
    }

    @Override
    public boolean onUnbind(Intent intent) {
        // Unbound by Android: the user turned the helper off, so Home must not put it back.
        if (repairRecord) ServiceRepair.disconnected(this, getClass());
        return super.onUnbind(intent);
    }

    @Override
    public void onInterrupt() {
        // Nothing to undo: the last server stays cached until Incy reports a different one.
    }

    /** The selected server is the node Incy pads with U+3164; other labels there are not. */
    private String readServer() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "";
        try {
            String found = scan(root);
            return found == null ? "" : found;
        } finally {
            root.recycle();
        }
    }

    private String scan(AccessibilityNodeInfo node) {
        if (node == null) return null;
        CharSequence text = node.getText();
        if (text != null) {
            String value = text.toString();
            int filler = value.indexOf('\u3164');
            if (filler >= 0) {
                String clean = value.replace("\u3164", "").trim();
                if (!clean.isEmpty()) return clean;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            String found = scan(child);
            if (child != null) child.recycle();
            if (found != null) return found;
        }
        return null;
    }
}
