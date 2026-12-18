package com.gathin.tvhome;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The {@code rows} key, as the overlay reads it: four named rows on the G Cloud, and nothing at all
 * when the key is absent (which must keep the dock-and-grid home of 3.4-attune.3 byte for byte).
 */
public class RowsTest {

    private static JSONObject json(String text) throws Exception {
        return new JSONObject(text);
    }

    @Test public void absentRowsLeavesTheOldHomeAlone() throws Exception {
        Rows rows = Rows.parse(json("{\"columns\": 4}"));
        assertTrue(rows.isEmpty());
        assertEquals(0, rows.count());
    }

    @Test public void fourNamedRowsParseInOrder() throws Exception {
        String text = "{\"rows\":["
                + "{\"title\":\"Agents\",\"apps\":[\"com.termux\",\"su.happ.proxyutility\"]},"
                + "{\"title\":\"Cloud\",\"apps\":[\"com.redphx.betterxc\"]},"
                + "{\"title\":\"Media\",\"apps\":[\"com.android.chrome\",\"com.google.android.youtube\"]},"
                + "{\"title\":\"Read\",\"apps\":[\"org.telegram.messenger\"]}]}";
        Rows rows = Rows.parse(json(text));
        assertEquals(4, rows.count());
        assertEquals("Agents", rows.row(0).title);
        assertEquals("Cloud", rows.row(1).title);
        assertEquals("Media", rows.row(2).title);
        assertEquals("Read", rows.row(3).title);
        assertEquals(2, rows.row(0).apps.size());
        assertTrue(rows.contains("com.termux"));
        assertFalse(rows.contains("com.nothing.here"));
        assertEquals(2, rows.indexOfPackage("com.google.android.youtube"));
        assertEquals(2, rows.indexOfKey("com.google.android.youtube/com.google.android.youtube.HomeActivity"));
    }

    @Test public void aRowWithoutAppsIsDroppedAndUnknownTypesAreIgnored() throws Exception {
        String text = "{\"rows\":["
                + "{\"title\":\"Empty\",\"apps\":[]},"
                + "{\"title\":\"Bad\",\"apps\":\"not an array\"},"
                + "{\"title\":\"Good\",\"apps\":[\"com.termux\", 42, \"  \"]}]}";
        Rows rows = Rows.parse(json(text));
        assertEquals(1, rows.count());
        assertEquals("Good", rows.row(0).title);
        assertEquals(1, rows.row(0).apps.size());
    }

    @Test public void limitsHold() throws Exception {
        JSONArray apps = new JSONArray();
        for (int i = 0; i < 30; i++) apps.put("pkg" + i);
        JSONArray list = new JSONArray();
        for (int i = 0; i < 20; i++) {
            JSONObject r = new JSONObject();
            r.put("title", "R" + i);
            r.put("apps", apps);
            list.put(r);
        }
        JSONObject root = new JSONObject();
        root.put("rows", list);
        Rows rows = Rows.parse(root);
        assertEquals(Rows.MAX_ROWS, rows.count());
        assertEquals(Rows.MAX_APPS, rows.row(0).apps.size());
    }

    @Test public void duplicatePackagesInsideARowCollapse() throws Exception {
        Rows rows = Rows.parse(json("{\"rows\":[{\"title\":\"A\",\"apps\":[\"com.termux\",\"com.termux\"]}]}"));
        assertEquals(1, rows.row(0).apps.size());
    }

    @Test public void rowsKeyOfTheWrongTypeIsIgnored() throws Exception {
        assertTrue(Rows.parse(json("{\"rows\":\"Agents\"}")).isEmpty());
        assertTrue(Rows.parse(json("{\"rows\":42}")).isEmpty());
        assertTrue(Rows.parse(null).isEmpty());
    }
}
