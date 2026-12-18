package com.gathin.tvhome;

import android.view.KeyEvent;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The {@code pad_map} key of the overlay (PadKeys.java): the G Cloud's buttons bound to what the
 * launcher does, with the defaults a theme that says nothing gets.
 */
public class PadKeysTest {

    @Test public void defaultsMatchTheDocumentedMapping() {
        PadKeys d = PadKeys.DEFAULT;
        assertEquals(PadKeys.BACK, d.actionFor(KeyEvent.KEYCODE_BUTTON_B));
        assertEquals(PadKeys.TILE_MENU, d.actionFor(KeyEvent.KEYCODE_BUTTON_X));
        assertEquals(PadKeys.APPS, d.actionFor(KeyEvent.KEYCODE_BUTTON_Y));
        assertEquals(PadKeys.ROW_PREV, d.actionFor(KeyEvent.KEYCODE_BUTTON_L1));
        assertEquals(PadKeys.ROW_NEXT, d.actionFor(KeyEvent.KEYCODE_BUTTON_R1));
    }

    @Test public void theDPadIsNeverAPadButton() {
        // D-pad navigates natively and must stay out of pad_map.
        assertFalse(PadKeys.isPadButton(KeyEvent.KEYCODE_DPAD_DOWN));
        assertFalse(PadKeys.isPadButton(KeyEvent.KEYCODE_DPAD_CENTER));
        assertFalse(PadKeys.isPadButton(KeyEvent.KEYCODE_ENTER));
        assertTrue(PadKeys.isPadButton(KeyEvent.KEYCODE_BUTTON_A));
    }

    @Test public void aConfigOverridesASingleButtonAndLeavesTheRest() {
        Map<String, String> cfg = new LinkedHashMap<>();
        cfg.put("BUTTON_B", PadKeys.ROW_NEXT);
        PadKeys keys = PadKeys.parse(cfg);
        assertEquals(PadKeys.ROW_NEXT, keys.actionFor(KeyEvent.KEYCODE_BUTTON_B));
        assertEquals(PadKeys.TILE_MENU, keys.actionFor(KeyEvent.KEYCODE_BUTTON_X));
    }

    @Test public void buttonNamesAreForgiven() {
        Map<String, String> cfg = new LinkedHashMap<>();
        cfg.put("Button X", PadKeys.APPS);
        cfg.put("button_y", PadKeys.BACK);
        PadKeys keys = PadKeys.parse(cfg);
        assertEquals(PadKeys.APPS, keys.actionFor(KeyEvent.KEYCODE_BUTTON_X));
        assertEquals(PadKeys.BACK, keys.actionFor(KeyEvent.KEYCODE_BUTTON_Y));
    }

    @Test public void anUnknownActionOrButtonIsIgnored() {
        Map<String, String> cfg = new LinkedHashMap<>();
        cfg.put("BUTTON_X", "explode");
        cfg.put("BUTTON_Z", PadKeys.BACK);
        PadKeys keys = PadKeys.parse(cfg);
        assertEquals(PadKeys.TILE_MENU, keys.actionFor(KeyEvent.KEYCODE_BUTTON_X));
        assertEquals("", keys.actionFor(KeyEvent.KEYCODE_BUTTON_L2));
    }

    @Test public void unbindingIsPossible() {
        // A theme that wants B to do nothing: the empty string is not an action, so the default wins
        // ... unless it names a real action. This documents the current contract.
        Map<String, String> cfg = new LinkedHashMap<>();
        cfg.put("BUTTON_B", "");
        assertEquals(PadKeys.BACK, PadKeys.parse(cfg).actionFor(KeyEvent.KEYCODE_BUTTON_B));
    }

    @Test public void agentActionsMapOntoTheScriptSubcommands() {
        assertEquals("enter", PadKeys.agentArgument(PadKeys.AGENT_ENTER));
        assertEquals("escape", PadKeys.agentArgument(PadKeys.AGENT_ESCAPE));
        assertEquals("stop", PadKeys.agentArgument(PadKeys.AGENT_STOP));
        assertEquals("prev", PadKeys.agentArgument(PadKeys.AGENT_PREV));
        assertEquals("next", PadKeys.agentArgument(PadKeys.AGENT_NEXT));
        assertEquals("status", PadKeys.agentArgument(PadKeys.AGENT_STATUS));
        assertEquals("", PadKeys.agentArgument(PadKeys.TILE_MENU));
    }

    @Test public void agentActionsAreBindableAndLeaveTheOtherButtonsAlone() {
        Map<String, String> cfg = new LinkedHashMap<>();
        cfg.put("BUTTON_A", PadKeys.AGENT_ENTER);
        cfg.put("BUTTON_L2", PadKeys.AGENT_PREV);
        PadKeys keys = PadKeys.parse(cfg);
        assertEquals(PadKeys.AGENT_ENTER, keys.actionFor(KeyEvent.KEYCODE_BUTTON_A));
        assertEquals(PadKeys.AGENT_PREV, keys.actionFor(KeyEvent.KEYCODE_BUTTON_L2));
        assertEquals(PadKeys.BACK, keys.actionFor(KeyEvent.KEYCODE_BUTTON_B));
        assertTrue(PadKeys.isAgentAction(PadKeys.AGENT_STATUS));
        assertTrue(!PadKeys.isAgentAction(PadKeys.BACK));
    }

    @Test public void installActionMapsOntoTheInstallSubcommand() {
        assertEquals("install", PadKeys.agentArgument(PadKeys.AGENT_INSTALL));
        assertTrue(PadKeys.isAgentAction(PadKeys.AGENT_INSTALL));
        Map<String, String> cfg = new LinkedHashMap<>();
        cfg.put("BUTTON_MODE", PadKeys.AGENT_INSTALL);
        assertEquals(PadKeys.AGENT_INSTALL,
                PadKeys.parse(cfg).actionFor(KeyEvent.KEYCODE_BUTTON_MODE));
    }
}
