package com.gathin.tvhome;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Pure path rules shared by the APK install screen and Termux's install-apk.sh. */
public class ApkInstallTest {

    @Test public void allowsApksInSharedDownload() {
        assertTrue(ApkInstall.isAllowedPath("/sdcard/Download/app-release.apk"));
        assertTrue(ApkInstall.isAllowedPath("/storage/emulated/0/Download/My App (1).APK"));
    }

    @Test public void refusesAnythingOutsideDownload() {
        assertFalse(ApkInstall.isAllowedPath("/sdcard/Download/sub/new.apk"));
        assertFalse(ApkInstall.isAllowedPath("/sdcard/Documents/app.apk"));
        assertFalse(ApkInstall.isAllowedPath("/data/local/tmp/app.apk"));
        assertFalse(ApkInstall.isAllowedPath("/sdcard/Download/../app.apk"));
        assertFalse(ApkInstall.isAllowedPath("/sdcard/Download/.hidden.apk"));
        assertFalse(ApkInstall.isAllowedPath("/sdcard/Download/readme.txt"));
        assertFalse(ApkInstall.isAllowedPath(null));
    }

    @Test public void refusesShellSyntaxAndControlChars() {
        assertFalse(ApkInstall.isAllowedPath("/sdcard/Download/a;rm -rf /.apk"));
        assertFalse(ApkInstall.isAllowedPath("/sdcard/Download/a$(id).apk"));
        assertFalse(ApkInstall.isAllowedPath("/sdcard/Download/a\nb.apk"));
        assertFalse(ApkInstall.isAllowedPath("/sdcard/Download/a'b.apk"));
        assertFalse(ApkInstall.isAllowedPath("/sdcard/Download/a\\b.apk"));
    }

    @Test public void sanitisesPickedNames() {
        assertEquals("app-release.apk", ApkInstall.safeName("app-release.apk"));
        assertEquals("My App (1).apk", ApkInstall.safeName("My App (1)"));
        assertEquals("selected.apk", ApkInstall.safeName("  "));
        assertEquals("selected.hidden.apk", ApkInstall.safeName(".hidden.apk"));
        assertEquals("a_b.apk", ApkInstall.safeName("a..b.apk"));
        assertEquals("a__b.apk", ApkInstall.safeName("a....b.apk"));
        assertTrue(ApkInstall.isAllowedPath(ApkInstall.downloadPath("a..b.apk")));
        assertEquals("/sdcard/Download/app.apk", ApkInstall.downloadPath("app.apk"));
    }
}
