package com.gathin.tvhome;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The stick keys the launcher reads from config.json: what a centred stick does (nothing), what a
 * pushed one does (a gentle step that grows to full speed at the rim), and that a config with no
 * stick keys at all keeps the focus-walking default.
 */
public class SticksTest {

    private static JSONObject json(String text) throws Exception {
        return new JSONObject(text);
    }

    @Test public void absentKeysKeepTheFocusMode() throws Exception {
        Sticks s = Sticks.parse(json("{\"columns\": 4}"));
        assertEquals(Sticks.FOCUS, s.mode);
        assertEquals(Sticks.DEFAULT_DEADZONE, s.deadzone, 1e-9);
        assertEquals(Sticks.DEFAULT_SPEED, s.speed, 1e-9);
        assertTrue(s.enabled());
    }

    @Test public void explicitKeysAreRead() throws Exception {
        Sticks s = Sticks.parse(json("{\"stick_mode\":\"scroll\",\"stick_deadzone\":0.4,\"stick_speed\":2}"));
        assertEquals(Sticks.SCROLL, s.mode);
        assertEquals(0.4, s.deadzone, 1e-9);
        assertEquals(2.0, s.speed, 1e-9);
    }

    @Test public void wrongTypesAndOutOfRangeFallBack() throws Exception {
        Sticks s = Sticks.parse(json("{\"stick_mode\":7,\"stick_deadzone\":\"0.4\",\"stick_speed\":99}"));
        assertEquals(Sticks.FOCUS, s.mode);
        assertEquals(Sticks.DEFAULT_DEADZONE, s.deadzone, 1e-9);
        assertEquals(Sticks.DEFAULT_SPEED, s.speed, 1e-9);
    }

    @Test public void offMeansNoSticksAtAll() throws Exception {
        assertFalse(Sticks.parse(json("{\"stick_mode\":\"off\"}")).enabled());
    }

    @Test public void deadZoneGivesNothing() {
        Sticks s = Sticks.DEFAULT;
        double[] step = s.shape(0.1, 0.1);       // length 0.14, inside 0.25
        assertEquals(0.0, step[0], 1e-9);
        assertEquals(0.0, step[1], 1e-9);
    }

    @Test public void rimPushIsFullSpeedInTheSameDirection() {
        Sticks s = Sticks.DEFAULT;
        double[] right = s.shape(1.0, 0.0);
        assertEquals(1.0, right[0], 1e-9);
        assertEquals(0.0, right[1], 1e-9);
        double[] down = s.shape(0.0, 1.0);
        assertEquals(1.0, down[1], 1e-9);
    }

    @Test public void justPastTheDeadZoneCreeps() {
        Sticks s = Sticks.DEFAULT;
        // 0.30 of the way out, dead zone 0.25: (0.30 - 0.25) / (1 - 0.25) = 0.0667 of full speed.
        assertEquals(0.05 / 0.75, s.shape(0.30, 0.0)[0], 1e-9);
    }

    @Test public void speedScalesTheStep() {
        Sticks fast = new Sticks(Sticks.FOCUS, 0.25, 2.0);
        assertEquals(2 * 0.05 / 0.75, fast.shape(0.30, 0.0)[0], 1e-9);
    }

    @Test public void axisIsReadAgainstItsOwnRange() {
        // The G Cloud's left stick: 950..3000, resting at the middle of that range.
        assertEquals(0.0, Sticks.normalise(1975f, 950f, 3000f), 1e-9);
        assertEquals(1.0, Sticks.normalise(3000f, 950f, 3000f), 1e-9);
        assertEquals(-1.0, Sticks.normalise(950f, 950f, 3000f), 1e-9);
        assertEquals(0.0, Sticks.normalise(5f, 0f, 0f), 1e-9);       // a device that declares nothing
    }
}
