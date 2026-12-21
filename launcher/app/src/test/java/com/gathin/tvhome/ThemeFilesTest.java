package com.gathin.tvhome;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ThemeFilesTest {
    @Test public void themeFilesAreAllowed() {
        assertEquals("config.json", ThemeFiles.path(Collections.singletonList("config.json")));
        assertEquals("wallpaper.jpg", ThemeFiles.path(Collections.singletonList("wallpaper.jpg")));
        assertEquals("theme_revision", ThemeFiles.path(Collections.singletonList("theme_revision")));
    }

    @Test public void collectionImagesAreAllowed() {
        assertEquals("wallpapers/dusk.jpg", ThemeFiles.path(Arrays.asList("wallpapers", "dusk.jpg")));
        assertEquals("wallpapers/Night_2.WEBP", ThemeFiles.path(Arrays.asList("wallpapers", "Night_2.WEBP")));
    }

    @Test public void theCollectionsCaptionsAreAllowed() {
        assertEquals("wallpapers/captions.txt", ThemeFiles.path(Arrays.asList("wallpapers", "captions.txt")));
        assertNull(ThemeFiles.path(Collections.singletonList("captions.txt")));
        assertNull(ThemeFiles.path(Arrays.asList("wallpapers", "notes.txt")));
        assertFalse(ThemeFiles.collectionImage("captions.txt"));
    }

    @Test public void anythingElseIsRefused() {
        assertNull(ThemeFiles.path(null));
        assertNull(ThemeFiles.path(Collections.emptyList()));
        assertNull(ThemeFiles.path(Collections.singletonList("cards.json")));
        assertNull(ThemeFiles.path(Collections.singletonList("..")));
        assertNull(ThemeFiles.path(Arrays.asList("..", "config.json")));
        assertNull(ThemeFiles.path(Arrays.asList("wallpapers", "..")));
        assertNull(ThemeFiles.path(Arrays.asList("wallpapers", "run.sh")));
        assertNull(ThemeFiles.path(Arrays.asList("wallpapers", "a b.jpg")));
        assertNull(ThemeFiles.path(Arrays.asList("wallpapers", "../config.jpg")));
        assertNull(ThemeFiles.path(Arrays.asList("wallpapers", ".jpg")));
        assertNull(ThemeFiles.path(Arrays.asList("other", "dusk.jpg")));
        assertNull(ThemeFiles.path(Arrays.asList("wallpapers", "sub", "dusk.jpg")));
    }

    @Test public void onlyTheBareFolderIsTheCollection() {
        assertTrue(ThemeFiles.isCollection(Collections.singletonList("wallpapers")));
        assertFalse(ThemeFiles.isCollection(Arrays.asList("wallpapers", "dusk.jpg")));
        assertFalse(ThemeFiles.isCollection(Collections.singletonList("config.json")));
    }

    @Test public void deletingAThemeRemovesOnlyThemeFiles() throws IOException {
        File dir = Files.createTempDirectory("theme-delete").toFile();
        try {
            touch(new File(dir, "config.json"));
            touch(new File(dir, "wallpaper.jpg"));
            touch(new File(dir, "theme_revision"));
            touch(new File(dir, "my-photo.jpg"));
            File collection = new File(dir, "wallpapers");
            assertTrue(collection.mkdirs());
            touch(new File(collection, "a.jpg"));
            touch(new File(collection, "captions.txt"));
            touch(new File(collection, "notes.txt"));   // not a theme file: stays

            assertEquals(5, ThemeFiles.deleteTheme(dir));
            assertFalse(new File(dir, "config.json").exists());
            assertFalse(new File(dir, "wallpaper.jpg").exists());
            assertFalse(new File(dir, "theme_revision").exists());
            assertFalse(new File(collection, "a.jpg").exists());
            assertFalse(new File(collection, "captions.txt").exists());
            assertTrue(new File(collection, "notes.txt").exists());
            assertTrue(collection.isDirectory());       // not empty, so not removed
            assertTrue(new File(dir, "my-photo.jpg").exists());
            assertEquals(0, ThemeFiles.deleteTheme(new File(dir, "missing")));
        } finally {
            remove(dir);
        }
    }

    @Test public void deletingAnEmptyThemeRemovesTheCollectionFolderToo() throws IOException {
        File dir = Files.createTempDirectory("theme-empty").toFile();
        try {
            File collection = new File(dir, "wallpapers");
            assertTrue(collection.mkdirs());
            assertEquals(0, ThemeFiles.deleteTheme(dir));
            assertFalse(collection.exists());
        } finally {
            remove(dir);
        }
    }

    private static void touch(File file) throws IOException {
        Files.write(file.toPath(), "x".getBytes(StandardCharsets.UTF_8));
    }

    private static void remove(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) remove(child);
        file.delete();
    }
}
