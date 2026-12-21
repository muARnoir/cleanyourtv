package com.gathin.tvhome;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ThemePickerTest {
    @Test
    public void listsOnlySavedThemesSorted() throws IOException {
        File dir = Files.createTempDirectory("picker-names").toFile();
        try {
            write(new File(dir, "themes/new-year/config.json"), "{}");
            write(new File(dir, "themes/christmas/config.json"), "{}");
            write(new File(dir, "themes/notes/README.md"), "not a theme");
            assertEquals(Arrays.asList("christmas", "new-year"), ThemePicker.names(dir));
            assertTrue(ThemePicker.names(null).isEmpty());
        } finally {
            remove(dir);
        }
    }

    @Test
    public void applyingReplacesTheActiveThemeWithoutMixingPictures() throws IOException {
        File dir = Files.createTempDirectory("picker-apply").toFile();
        try {
            write(new File(dir, "themes/old/config.json"), "{\"old\":true}");
            write(new File(dir, "themes/old/wallpapers/a.jpg"), "old");
            write(new File(dir, "themes/new-year/config.json"), "{\"seasonal_skin\":\"new-year\"}");
            write(new File(dir, "themes/new-year/wallpapers/01.jpg"), "new");
            write(new File(dir, "themes/new-year/wallpapers/captions.txt"), "01.jpg\tFireworks");

            assertTrue(ThemePicker.apply(dir, "new-year"));
            assertEquals("{\"seasonal_skin\":\"new-year\"}", read(new File(dir, "config.json")));
            assertEquals("new", read(new File(dir, "wallpapers/01.jpg")));
            assertTrue(new File(dir, "wallpapers/captions.txt").isFile());
            assertFalse(new File(dir, "wallpapers/a.jpg").exists());   // no picture from the old theme
            assertTrue(new File(dir, "theme_revision").isFile());
            assertTrue(new File(dir, "themes/old/config.json").isFile());   // saved themes stay put
        } finally {
            remove(dir);
        }
    }

    @Test
    public void refusesUnknownAndTraversingNames() throws IOException {
        File dir = Files.createTempDirectory("picker-refuse").toFile();
        try {
            write(new File(dir, "themes/new-year/config.json"), "{}");
            assertFalse(ThemePicker.apply(dir, "christmas"));         // never saved
            assertFalse(ThemePicker.apply(dir, "../new-year"));        // no path
            assertFalse(ThemePicker.apply(dir, "new-year/.."));
            assertFalse(ThemePicker.apply(null, "new-year"));
            assertFalse(new File(dir, "config.json").exists());
        } finally {
            remove(dir);
        }
    }

    private static void write(File file, String text) throws IOException {
        File parent = file.getParentFile();
        if (parent != null) parent.mkdirs();
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static void remove(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) remove(child);
        file.delete();
    }
}
