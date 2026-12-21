package com.gathin.tvhome;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class ArtKeyTest {
    @Test
    public void theSameAppAndApkKeepsItsKey() {
        String key = AppAdapter.artKey("com.foo/.Main", "Foo", 1234L);
        assertEquals(key, AppAdapter.artKey("com.foo/.Main", "Foo", 1234L));
    }

    @Test
    public void aNewComponentLabelOrApkInvalidatesThePicture() {
        String key = AppAdapter.artKey("com.foo/.Main", "Foo", 1234L);
        assertNotEquals(key, AppAdapter.artKey("com.foo/.Other", "Foo", 1234L));
        assertNotEquals(key, AppAdapter.artKey("com.foo/.Main", "Bar", 1234L));
        assertNotEquals(key, AppAdapter.artKey("com.foo/.Main", "Foo", 1235L));
    }

    @Test
    public void aSeparatorInALabelCannotForgeAnotherAppsKey() {
        assertNotEquals(AppAdapter.artKey("a", "b|c|99", 1L),
                AppAdapter.artKey("a|b", "c", 99L));
    }
}
