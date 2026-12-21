package com.gathin.tvhome;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The themes stored under {@code files/themes/<name>/} on this TV, picked from Launcher settings.
 *
 * The launcher owns that directory, so it can copy a saved theme into the root itself -- no adb, no host
 * script and no package id to get wrong. Only the files {@link ThemeFiles} knows are touched: the saved
 * themes stay where they are, and nothing outside the launcher's own files directory is read or written.
 */
final class ThemePicker {
    static final String ROOT = "themes";
    /** A folder name is a plain name: no path, no dot, no separator. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,40}");

    private ThemePicker() {}

    /** Saved themes with a usable config, sorted by folder name. */
    static List<String> names(File dir) {
        List<String> found = new ArrayList<>();
        if (dir == null) return found;
        File[] folders = new File(dir, ROOT).listFiles(File::isDirectory);
        if (folders != null) {
            for (File folder : folders) {
                if (NAME.matcher(folder.getName()).matches()
                        && new File(folder, Config.FILE_NAME).isFile()) found.add(folder.getName());
            }
        }
        Collections.sort(found);
        return found;
    }

    /**
     * Replace the active theme with the named one. Returns false without changing anything if the name is
     * not a saved theme; an I/O failure part-way through is reported as false and the settings row says so.
     */
    static boolean apply(File dir, String name) {
        if (dir == null || name == null || !NAME.matcher(name).matches()) return false;
        File source = new File(new File(dir, ROOT), name);
        if (!source.isDirectory() || !new File(source, Config.FILE_NAME).isFile()) return false;

        // Clear only what a theme owns, so a short collection cannot leave pictures from the old one.
        ThemeFiles.deleteTheme(dir);
        try {
            copy(new File(source, Config.FILE_NAME), new File(dir, Config.FILE_NAME));
            File single = new File(source, Config.WALLPAPER_NAME);
            if (single.isFile()) copy(single, new File(dir, Config.WALLPAPER_NAME));
            File collection = new File(source, ThemeFiles.WALLPAPERS);
            File[] images = collection.listFiles((parent, file) ->
                    ThemeFiles.collectionImage(file) || WallpaperCaptions.FILE_NAME.equals(file));
            if (images != null) {
                File target = new File(dir, ThemeFiles.WALLPAPERS);
                if (!target.isDirectory() && !target.mkdirs()) return false;
                for (File image : images) copy(image, new File(target, image.getName()));
            }
            // A new revision makes Config drop on-TV layout choices the old theme may have left behind.
            Files.write(new File(dir, "theme_revision").toPath(),
                    Long.toHexString(System.currentTimeMillis()).getBytes(StandardCharsets.US_ASCII));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static void copy(File from, File to) throws IOException {
        Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
