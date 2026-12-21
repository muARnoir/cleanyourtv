package com.gathin.tvhome;

import android.view.KeyEvent;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What a gamepad button does on the launcher's home screen, from {@code config.json} key
 * {@code pad_map}: {@code { "BUTTON_X": "tile_menu", "BUTTON_L1": "row_prev" }}.
 *
 * The G Cloud's pad is a platform HID device (Vendor_046d_Product_0af9.kl), so the launcher reads
 * the buttons as ordinary KeyEvents while it is the focused window - no mapper, no permission
 * (DEVICE-NOTES §10). D-pad is left alone: it navigates natively and must stay that way.
 *
 * Absent entries fall back to {@link #DEFAULTS}, which is what the launcher does out of the box.
 * An unknown action name or an unknown button is ignored, like every other key in the overlay.
 *
 * Pure class, no Android types beyond KeyEvent constants: the JVM tests exercise the parsing.
 */
final class PadKeys {
    /** Actions the launcher knows how to run. */
    static final String TILE_MENU = "tile_menu";
    static final String ROW_PREV = "row_prev";
    static final String ROW_NEXT = "row_next";
    static final String BACK = "back";
    static final String KEYBOARD = "keyboard";
    static final String APPS = "app_library";
    static final String SEARCH = "search";
    /** Agent bridge: the launcher hands the action to Termux's RUN_COMMAND service (~/.gcloud/pad.sh). */
    static final String AGENT_ENTER = "agent_enter";
    static final String AGENT_ESCAPE = "agent_escape";
    static final String AGENT_STOP = "agent_stop";
    static final String AGENT_PREV = "agent_prev";
    static final String AGENT_NEXT = "agent_next";
    static final String AGENT_STATUS = "agent_status";
    /** Install the newest APK in shared Download via Termux's on-device adb client. */
    static final String AGENT_INSTALL = "agent_install";
    /** Launcher-side: measure candidate servers in Incy and connect to the best one. */
    static final String BEST_SERVER = "best_server";

    static final String[] ACTIONS = {
            TILE_MENU, ROW_PREV, ROW_NEXT, BACK, KEYBOARD, APPS, SEARCH,
            AGENT_ENTER, AGENT_ESCAPE, AGENT_STOP, AGENT_PREV, AGENT_NEXT, AGENT_STATUS, AGENT_INSTALL,
            BEST_SERVER
    };

    /** True when the action is one the Termux bridge understands (PadAgent.java). */
    static boolean isAgentAction(String action) {
        return AGENT_ENTER.equals(action) || AGENT_ESCAPE.equals(action) || AGENT_STOP.equals(action)
                || AGENT_PREV.equals(action) || AGENT_NEXT.equals(action) || AGENT_STATUS.equals(action)
                || AGENT_INSTALL.equals(action);
    }

    /** The pad.sh argument an agent action stands for, or "" when it is not an agent action. */
    static String agentArgument(String action) {
        if (AGENT_ENTER.equals(action)) return "enter";
        if (AGENT_ESCAPE.equals(action)) return "escape";
        if (AGENT_STOP.equals(action)) return "stop";
        if (AGENT_PREV.equals(action)) return "prev";
        if (AGENT_NEXT.equals(action)) return "next";
        if (AGENT_STATUS.equals(action)) return "status";
        if (AGENT_INSTALL.equals(action)) return "install";
        return "";
    }

    /**
     * What the buttons do unless a theme says otherwise. Chosen from the G Cloud's measured pad
     * map: A opens a tile (KeyEvent handling already treats BUTTON_A as OK), B is back, X the tile
     * menu, Y the app library, START/SELECT nothing on the home screen.
     */
    static final Map<String, String> DEFAULTS;

    static {
        Map<String, String> d = new LinkedHashMap<>();
        d.put("BUTTON_B", BACK);
        d.put("BUTTON_X", TILE_MENU);
        d.put("BUTTON_Y", APPS);
        d.put("BUTTON_L1", ROW_PREV);
        d.put("BUTTON_R1", ROW_NEXT);
        DEFAULTS = Collections.unmodifiableMap(d);
    }

    private final Map<String, String> byButton;

    private PadKeys(Map<String, String> byButton) {
        this.byButton = Collections.unmodifiableMap(byButton);
    }

    static final PadKeys DEFAULT = new PadKeys(new LinkedHashMap<>(DEFAULTS));

    /** Button name to action, defaults overridden by whatever the config names. */
    static PadKeys parse(Map<String, String> fromConfig) {
        Map<String, String> out = new LinkedHashMap<>(DEFAULTS);
        if (fromConfig != null) {
            for (Map.Entry<String, String> e : fromConfig.entrySet()) {
                String button = normalise(e.getKey());
                String action = e.getValue() == null ? "" : e.getValue().trim();
                if (button.isEmpty() || action.isEmpty()) continue;
                if (!isAction(action)) continue;
                out.put(button, action);
            }
        }
        return new PadKeys(out);
    }

    /** "Button X", "BUTTON_X" and "button_x" all name the same key; the canonical form is upper case. */
    static String normalise(String button) {
        if (button == null) return "";
        String b = button.trim();
        if (b.startsWith("Button ")) b = "BUTTON_" + b.substring(7);
        return b.toUpperCase(java.util.Locale.ROOT);
    }

    static boolean isAction(String action) {
        for (String a : ACTIONS) if (a.equals(action)) return true;
        return false;
    }

    /** The action a key code runs, or "" when the button is not bound. */
    String actionFor(int keyCode) {
        String name = nameOf(keyCode);
        if (name.isEmpty()) return "";
        String a = byButton.get(name);
        return a == null ? "" : a;
    }

    /** The canonical name of a KeyEvent code, or "" for keys the pad mapping does not cover. */
    static String nameOf(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_A: return "BUTTON_A";
            case KeyEvent.KEYCODE_BUTTON_B: return "BUTTON_B";
            case KeyEvent.KEYCODE_BUTTON_X: return "BUTTON_X";
            case KeyEvent.KEYCODE_BUTTON_Y: return "BUTTON_Y";
            case KeyEvent.KEYCODE_BUTTON_L1: return "BUTTON_L1";
            case KeyEvent.KEYCODE_BUTTON_R1: return "BUTTON_R1";
            case KeyEvent.KEYCODE_BUTTON_L2: return "BUTTON_L2";
            case KeyEvent.KEYCODE_BUTTON_R2: return "BUTTON_R2";
            case KeyEvent.KEYCODE_BUTTON_START: return "BUTTON_START";
            case KeyEvent.KEYCODE_BUTTON_SELECT: return "BUTTON_SELECT";
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return "BUTTON_THUMBL";
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return "BUTTON_THUMBR";
            case KeyEvent.KEYCODE_BUTTON_MODE: return "BUTTON_MODE";
            default: return "";
        }
    }

    /** True when the key code is one of the pad's buttons (not a D-pad key or a stick axis). */
    static boolean isPadButton(int keyCode) {
        return !nameOf(keyCode).isEmpty();
    }

    Map<String, String> all() {
        return byButton;
    }
}
