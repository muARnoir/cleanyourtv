package com.gathin.tvhome;

import org.json.JSONObject;

/**
 * What the G Cloud's analogue sticks do on the launcher's home screen, from {@code config.json}:
 * {@code {"stick_mode": "focus", "stick_deadzone": 0.25, "stick_speed": 1.0}}.
 *
 * The pad is a platform HID device, so the launcher receives the sticks as plain
 * {@code MotionEvent}s (SOURCE_JOYSTICK) while it is the focused window - no mapper, no permission
 * (DEVICE-NOTES §10). Axes only arrive when they change, so MainActivity keeps a tick running while
 * the stick is held; this class does the arithmetic: dead zone in, per-tick steps out.
 *
 * Values that are missing, of the wrong JSON type or out of range fall back to the defaults - the
 * same tolerance every other key in the overlay has.
 */
final class Sticks {
    /** Left stick walks the focus from tile to tile; right stick scrolls the grid. */
    static final String FOCUS = "focus";
    /** Both sticks scroll the grid (left: sideways, right: up and down); no focus is moved. */
    static final String SCROLL = "scroll";
    /** Sticks do nothing; only the buttons and the D-pad work. */
    static final String OFF = "off";

    static final double DEFAULT_DEADZONE = 0.25;
    static final double DEFAULT_SPEED = 1.0;
    /** One frame of the held-stick loop. */
    static final int TICK_MS = 16;

    /** Ticks a full push has to burn before the focus moves one tile: 16 ms x 6 is about 100 ms. */
    static final double FOCUS_TICKS_PER_TILE = 6.0;
    /** A full push scrolls this many pixels per tick. */
    static final double SCROLL_PX_PER_TICK = 22.0;
    private static final double MIN_SPEED = 0.2;
    private static final double MAX_SPEED = 4.0;
    private static final double MIN_DEADZONE = 0.02;
    private static final double MAX_DEADZONE = 0.9;


    static final Sticks DEFAULT = new Sticks(FOCUS, DEFAULT_DEADZONE, DEFAULT_SPEED);

    final String mode;
    final double deadzone;
    final double speed;

    Sticks(String mode, double deadzone, double speed) {
        this.mode = mode;
        this.deadzone = deadzone;
        this.speed = speed;
    }

    /** Reads the three keys; anything unusable falls back to {@link #DEFAULT}. */
    static Sticks parse(JSONObject json) {
        if (json == null) return DEFAULT;
        String mode = FOCUS;
        Object rawMode = json.opt("stick_mode");
        if (rawMode instanceof String) {
            String value = ((String) rawMode).trim().toLowerCase(java.util.Locale.ROOT);
            if (FOCUS.equals(value) || SCROLL.equals(value) || OFF.equals(value)) mode = value;
        }
        return new Sticks(mode, number(json, "stick_deadzone", DEFAULT_DEADZONE, MIN_DEADZONE, MAX_DEADZONE),
                number(json, "stick_speed", DEFAULT_SPEED, MIN_SPEED, MAX_SPEED));
    }

    private static double number(JSONObject json, String key, double fallback, double min, double max) {
        Object raw = json.opt(key);
        if (!(raw instanceof Number)) return fallback;
        double value = ((Number) raw).doubleValue();
        if (!(value >= min) || value > max) return fallback;   // NaN fails the first test
        return value;
    }

    boolean enabled() {
        return !OFF.equals(mode);
    }

    /**
     * One axis pair (x, y, each -1..1) as a step: a stick inside the dead zone gives zero, and the
     * rest of the travel is rescaled so it starts gently and reaches full speed at the rim instead of
     * jumping. Direction is kept, so a stick held just past the edge creeps.
     */
    double[] shape(double x, double y) {
        double[] out = new double[2];
        double len = Math.sqrt(x * x + y * y);
        if (!(len > deadzone)) return out;            // centred, inside the dead zone, or NaN
        if (len > 1.0) len = 1.0;
        double pushed = Math.min(1.0, (len - deadzone) / (1.0 - deadzone)) * speed;
        out[0] = x / len * pushed;
        out[1] = y / len * pushed;
        return out;
    }

    /** Raw axis value in its own units as -1..1; the G Cloud's sticks rest off centre, hence the centre bias. */
    static double normalise(float value, float min, float max) {
        if (!(max > min)) return 0f;
        double half = (max - min) / 2.0;
        double centre = (max + min) / 2.0;
        double out = (value - centre) / half;
        if (out > 1.0) out = 1.0;
        if (out < -1.0) out = -1.0;
        return out;
    }
}
