package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

/**
 * The agent bridge: one gamepad action -> Termux's RUN_COMMAND service -> {@code ~/.gcloud/pad.sh}
 * -> the tmux session that holds the agent (DEVICE-NOTES 13).
 *
 * The launcher holds no ssh client and no keys. It only starts a background command whose path and
 * argument are fixed here: the pad's actions map onto the subcommands of that one script, so a
 * config.json typo cannot turn a pad button into an arbitrary command. The pieces the device needs:
 *
 * - {@code com.termux} installed and its {@code RunCommandService} resolvable (the manifest declares
 *   {@code com.termux.permission.RUN_COMMAND} and a {@code <queries>} entry for the package);
 * - {@code allow-external-apps=true} in {@code ~/.termux/termux.properties} (Termux refuses the
 *   intent otherwise, in its own log);
 * - the permission granted: {@code pm grant com.gathin.tvhome.gcloud com.termux.permission.RUN_COMMAND}.
 *
 * A missing piece is reported as a Toast naming it, never as a silent no-op, so the owner can tell
 * "the bridge is unset" from "the bridge fired and the agent did nothing".
 */
final class PadAgent {
    static final String TERMUX_PACKAGE = "com.termux";
    static final String TERMUX_SERVICE = "com.termux/.app.RunCommandService";
    static final String ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND";
    static final String EXTRA_PATH = "com.termux.RUN_COMMAND_PATH";
    static final String EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS";
    static final String EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND";
    static final String EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR";
    static final String SCRIPT = "/data/data/com.termux/files/home/.gcloud/pad.sh";
    static final String INSTALL_SCRIPT = "/data/data/com.termux/files/home/.gcloud/install-apk.sh";
    static final String WORKDIR = "/data/data/com.termux/files/home";

    private static String lastError = "";

    private PadAgent() {
    }

    /** What went wrong on the last send(), for the Toast; empty when it was sent. */
    static String lastError() {
        return lastError;
    }

    /**
     * Starts the command, or returns false and leaves a reason in {@link #lastError()}.
     * The argument is one of the subcommands PadKeys.agentArgument() names (enter, escape, stop,
     * prev, next, status) - an empty one is refused before anything is sent.
     */
    static boolean send(Context ctx, String argument) {
        return sendScript(ctx, SCRIPT, argument, "Pad bridge: unknown action");
    }

    /**
     * Starts ~/.gcloud/install-apk.sh with one explicit APK path under shared Download.
     * With no argument the same script still installs the newest APK in Download (the G button).
     */
    static boolean sendInstall(Context ctx, String apkPath) {
        if (!ApkInstall.isAllowedPath(apkPath)) {
            lastError = "Install: path must be an APK in /sdcard/Download";
            return false;
        }
        return sendScript(ctx, INSTALL_SCRIPT, apkPath, "Install: no APK chosen");
    }

    private static boolean sendScript(Context ctx, String script, String argument, String emptyReason) {
        lastError = "";
        if (argument == null || argument.isEmpty()) {
            lastError = emptyReason;
            return false;
        }
        Intent intent = new Intent(ACTION_RUN_COMMAND);
        intent.setComponent(ComponentName.unflattenFromString(TERMUX_SERVICE));
        intent.putExtra(EXTRA_PATH, script);
        intent.putExtra(EXTRA_ARGUMENTS, new String[]{argument});
        intent.putExtra(EXTRA_BACKGROUND, true);
        intent.putExtra(EXTRA_WORKDIR, WORKDIR);
        if (ctx.getPackageManager().resolveService(intent, 0) == null) {
            lastError = "Pad bridge: Termux is not installed";
            return false;
        }
        if (ctx.checkSelfPermission("com.termux.permission.RUN_COMMAND")
                != PackageManager.PERMISSION_GRANTED) {
            lastError = "Pad bridge: grant com.termux.permission.RUN_COMMAND to this app";
            return false;
        }
        try {
            // startForegroundService: Termux's RunCommandService shows its own notification and is
            // started from the background, which Android 8+ only allows as a foreground service.
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent);
            } else {
                ctx.startService(intent);
            }
            return true;
        } catch (SecurityException e) {
            lastError = "Pad bridge: RUN_COMMAND was refused";
            return false;
        } catch (IllegalStateException e) {
            lastError = "Pad bridge: " + e.getMessage();
            return false;
        } catch (RuntimeException e) {
            lastError = "Pad bridge: " + e.getClass().getSimpleName();
            return false;
        }
    }
}
