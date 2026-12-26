package com.gathin.tvhome;

/**
 * Pure rules for the on-device APK install shortcut (ApkInstallActivity + ~/.gcloud/install-apk.sh).
 *
 * The launcher cannot install an APK itself on this box: secure_frp_mode=1 makes
 * PackageInstallerSession.commit throw SecurityException for every non-privileged app
 * (DEVICE-NOTES §9, §14). Shell/adbd can, so the launcher only chooses a file under shared
 * Download and hands its path to Termux's fixed install script, which runs on-device adb.
 * Both sides check the path prefix, so a theme or a picked file name cannot point the script
 * outside Download or inject shell syntax.
 */
final class ApkInstall {
    static final String DOWNLOAD = "/sdcard/Download/";
    static final String LEGACY_DOWNLOAD = "/storage/emulated/0/Download/";

    private ApkInstall() {
    }

    /** True when the path is an APK in shared Download with no traversal or control characters. */
    static boolean isAllowedPath(String path) {
        if (path == null || !path.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) return false;
        String prefix = path.startsWith(DOWNLOAD) ? DOWNLOAD
                : path.startsWith(LEGACY_DOWNLOAD) ? LEGACY_DOWNLOAD : null;
        // Flat Download only: install-apk.sh's case whitelist does not accept subdirectories.
        if (prefix == null || path.indexOf('/', prefix.length()) >= 0) return false;
        if (path.contains("..") || path.contains("/.")) return false;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c < 0x20 || c == 0x7f || c == '\\' || c == '\'' || c == '"'
                    || c == '$' || c == '`' || c == ';' || c == '|' || c == '&') return false;
        }
        return true;
    }

    /** Turns a SAF display name into a plain file name for Download; always ends with .apk. */
    static String safeName(String displayName) {
        String name = displayName == null ? "" : displayName.trim();
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < name.length() && out.length() < 100; i++) {
            char c = name.charAt(i);
            if (c == '.' || c == '-' || c == '_' || c == ' ' || c == '('
                    || c == ')' || Character.isLetterOrDigit(c)) {
                out.append(c);
            } else {
                out.append('_');
            }
        }
        String s = out.toString().trim();
        if (s.isEmpty()) s = "selected";
        if (!s.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) s += ".apk";
        if (s.startsWith(".")) s = "selected" + s;
        // isAllowedPath refuses "..", so collapse any run of dots to keep picked files installable.
        while (s.contains("..")) s = s.replace("..", "_");
        return s;
    }

    /** Shared-Download path for a file copied from SAF. */
    static String downloadPath(String displayName) {
        return DOWNLOAD + safeName(displayName);
    }
}
