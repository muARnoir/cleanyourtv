package com.gathin.tvhome;

import android.Manifest;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.provider.MediaStore;
import android.text.format.DateFormat;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * TV-friendly screen behind the "Install APK" Home tile (like ServerPickerActivity for best server).
 *
 * Lists the APKs in shared Download with their app label, version and whether they are a new
 * install or an update, and lets the owner pick another file through the system document picker.
 * The actual install goes through Termux's fixed ~/.gcloud/install-apk.sh over on-device adb:
 * secure_frp_mode=1 refuses PackageInstaller commits from any non-privileged app (DEVICE-NOTES §9).
 * All shared-storage reads go through MediaStore/ContentResolver (targetSdk 34 has no direct File
 * access to Download), and the script's status file is shown verbatim instead of guessing success.
 */
public class ApkInstallActivity extends Activity {
    private static final String TAG = "ApkInstall";
    /** Written by install-apk.sh via adb shell into our own external files dir (always readable by us). */
    static final String STATUS_NAME = "apk-install-status.txt";
    private static final int REQ_READ = 1;
    private static final int REQ_PICK = 2;
    private static final long INSTALL_TIMEOUT_MS = 180_000L;

    private static final class Candidate {
        final String path;
        final String title;
        final String detail;
        final String label;
        final long modified;

        Candidate(String path, String title, String detail, String label, long modified) {
            this.path = path;
            this.title = title;
            this.detail = detail;
            this.label = label;
            this.modified = modified;
        }

        @Override public String toString() {
            return title + "\n" + detail;
        }
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private ArrayAdapter<Candidate> adapter;
    private TextView status;
    private Button go;
    private List<Candidate> candidates = new ArrayList<>();
    private Candidate selected;
    private volatile boolean installing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_apk_install);

        status = findViewById(R.id.apkStatus);
        ListView list = findViewById(R.id.apkList);
        adapter = new ArrayAdapter<Candidate>(this, R.layout.apk_list_item,
                R.id.apkRowTitle, candidates) {
            @Override
            public android.view.View getView(int position, android.view.View reuse,
                                             android.view.ViewGroup parent) {
                android.view.View v = super.getView(position, reuse, parent);
                Candidate c = getItem(position);
                ((TextView) v.findViewById(R.id.apkRowTitle)).setText(c.title);
                ((TextView) v.findViewById(R.id.apkRowDetail)).setText(c.detail);
                return v;
            }
        };
        list.setAdapter(adapter);
        list.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (installing) return;
            selected = candidates.get(position);
            status.setText(getString(R.string.apk_install_selected, selected.title));
        });

        go = findViewById(R.id.apkGo);
        go.setOnClickListener(v -> {
            if (installing) return;
            if (selected == null) status.setText(R.string.apk_install_select_first);
            else install(selected);
        });

        Button pick = findViewById(R.id.apkPick);
        pick.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/vnd.android.package-archive");
            try {
                startActivityForResult(intent, REQ_PICK);
            } catch (Exception e) {
                status.setText(getString(R.string.apk_install_no_picker, e.getClass().getSimpleName()));
            }
        });

        Button refresh = findViewById(R.id.apkRefresh);
        refresh.setOnClickListener(v -> load());

        if (Build.VERSION.SDK_INT <= 32
                && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            status.setText(R.string.apk_install_need_permission);
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_READ);
        } else {
            load();
        }
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_READ) {
            load();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        status.setText(R.string.apk_install_copying);
        worker.execute(() -> {
            String name = displayName(uri);
            if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                name = "selected.apk";
            }
            final String chosen = ApkInstall.safeName(name);
            String path = copyToDownload(uri, chosen);
            ui.post(() -> {
                if (path == null) {
                    status.setText(R.string.apk_install_copy_failed);
                    return;
                }
                load();
                selected = new Candidate(path, chosen, path, chosen,
                        System.currentTimeMillis());
                status.setText(getString(R.string.apk_install_selected, selected.title));
            });
        });
    }

    /** Reads the APKs in shared Download, newest first, with their installed status. */
    private void load() {
        load(true);
    }

    /** announce=false refreshes the list without wiping the install result shown in status. */
    private void load(boolean announce) {
        if (announce) status.setText(R.string.apk_install_scanning);
        worker.execute(() -> {
            List<Candidate> found = scan();
            ui.post(() -> {
                candidates = found;
                adapter.clear();
                adapter.addAll(found);
                adapter.notifyDataSetChanged();
                if (selected != null) {
                    Candidate keep = null;
                    for (Candidate c : found) if (c.path.equals(selected.path)) keep = c;
                    selected = keep;
                }
                if (announce) {
                    status.setText(found.isEmpty()
                            ? getString(R.string.apk_install_empty)
                            : getString(R.string.apk_install_hint, found.size()));
                }
            });
        });
    }

    private List<Candidate> scan() {
        List<Candidate> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        PackageManager pm = getPackageManager();
        File dir = new File(ApkInstall.DOWNLOAD);
        File[] direct = dir.listFiles();
        Log.d(TAG, "direct /sdcard/Download=" + (direct == null ? "null" : direct.length)
                + " perm=" + checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                + " files=" + (direct == null ? "" : java.util.Arrays.toString(direct)));

        // Direct listing first: freshly copied or pushed APKs appear before MediaStore indexes them.
        if (direct != null) {
            for (File f : direct) {
                String path = f.getAbsolutePath();
                if (!f.isFile() || !ApkInstall.isAllowedPath(path) || !seen.add(canonical(path))) continue;
                addCandidate(out, pm, path, f.length(), f.lastModified(), null);
            }
        }
        // MediaStore covers subfolders and devices where direct File access is denied.
        boolean modern = Build.VERSION.SDK_INT >= 29;
        Uri collection = modern ? MediaStore.Downloads.EXTERNAL_CONTENT_URI
                : MediaStore.Files.getContentUri("external");
        String[] projection = new String[]{MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.DATA};
        try (Cursor c = getContentResolver().query(collection, projection, null, null, null)) {
            Log.d(TAG, "query " + collection + " count=" + (c == null ? -1 : c.getCount()));
            if (c != null) {
                int colId = c.getColumnIndex(MediaStore.MediaColumns._ID);
                int colSize = c.getColumnIndex(MediaStore.MediaColumns.SIZE);
                int colDate = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED);
                int colData = c.getColumnIndex(MediaStore.MediaColumns.DATA);
                while (c.moveToNext()) {
                    String path = colData >= 0 ? c.getString(colData) : null;
                    if (path == null || !ApkInstall.isAllowedPath(path) || !seen.add(canonical(path))) continue;
                    Uri uri = colId >= 0
                            ? ContentUris.withAppendedId(collection, c.getLong(colId)) : null;
                    addCandidate(out, pm, path,
                            colSize >= 0 ? c.getLong(colSize) : 0,
                            colDate >= 0 ? c.getLong(colDate) : 0, uri);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "scan failed", e);
            ui.post(() -> status.setText(getString(R.string.apk_install_scan_error,
                    e.getClass().getSimpleName())));
        }
        Log.d(TAG, "candidates=" + out.size());
        out.sort(Comparator.comparingLong((Candidate c) -> c.modified).reversed());
        return out;
    }

    private static String canonical(String path) {
        return path.replace("/storage/emulated/0/Download/", ApkInstall.DOWNLOAD);
    }

    private void addCandidate(List<Candidate> out, PackageManager pm, String path,
                              long size, long modified, Uri uri) {
        String name = new File(path).getName();
        String label = name;
        String version = "";
        String installed = "";
        PackageInfo archive = archiveInfo(uri, path);
        try {
            if (archive != null) {
                if (archive.applicationInfo != null) {
                    CharSequence l = archive.applicationInfo.loadLabel(pm);
                    if (l != null && l.length() > 0) label = l.toString();
                }
                version = archive.versionName == null ? "" : archive.versionName;
                try {
                    PackageInfo inst = pm.getPackageInfo(archive.packageName, 0);
                    installed = inst.versionName == null ? "?" : inst.versionName;
                } catch (PackageManager.NameNotFoundException ignored) {
                    // Not installed yet: a fresh install, not an update.
                }
            } else {
                label = "! " + name;
            }
        } finally {
            new File(getCacheDir(), "preview.apk").delete();
        }
        String title = label + (version.isEmpty() ? "" : " " + version)
                + (installed.isEmpty() ? "   [" + getString(R.string.apk_new) + "]"
                : "   [" + getString(R.string.apk_update, installed) + "]");
        String humanSize = String.format(Locale.ROOT, "%.1f", size / 1048576.0);
        String date = DateFormat.format("dd.MM HH:mm", new Date(modified)).toString();
        String detail = name + " · " + humanSize + " MB · " + date;
        out.add(new Candidate(path, title, detail, label, modified));
    }

    /** Direct path works with READ_EXTERNAL_STORAGE on SDK 30; a ContentResolver copy is the fallback. */
    @SuppressWarnings("deprecation")
    private PackageInfo archiveInfo(Uri uri, String path) {
        PackageManager pm = getPackageManager();
        try {
            PackageInfo info = pm.getPackageArchiveInfo(path, 0);
            if (info != null) return info;
            if (uri != null) {
                File cache = new File(getCacheDir(), "preview.apk");
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(cache)) {
                    if (in == null) return null;
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                return pm.getPackageArchiveInfo(cache.getAbsolutePath(), 0);
            }
        } catch (Exception e) {
            Log.d(TAG, "archiveInfo " + path + ": " + e.getClass().getSimpleName());
        }
        return null;
    }

    private void install(Candidate c) {
        if (installing || c == null) return;
        if (!ApkInstall.isAllowedPath(c.path)) {
            status.setText(R.string.apk_install_bad_path);
            return;
        }
        installing = true;
        go.setEnabled(false);
        String before = readStatus();
        status.setText(getString(R.string.apk_install_running, c.label));
        if (!PadAgent.sendInstall(this, c.path)) {
            status.setText(PadAgent.lastError());
            installing = false;
            go.setEnabled(true);
            return;
        }
        worker.execute(() -> {
            String result = waitForResult(before);
            ui.post(() -> {
                installing = false;
                go.setEnabled(true);
                status.setText(result.isEmpty() ? getString(R.string.apk_install_timeout) : result);
                boolean ok = result.startsWith("Success");
                Toast.makeText(this, ok ? getString(R.string.apk_install_done, c.label)
                        : getString(R.string.apk_install_failed, lastLine(result)),
                        Toast.LENGTH_LONG).show();
                ui.postDelayed(() -> load(false), 800);
            });
        });
    }

    /** Polls the script's own status file until it changes from the pre-install content. */
    private String waitForResult(String before) {
        long start = System.currentTimeMillis();
        String lastLogged = null;
        while (System.currentTimeMillis() - start < INSTALL_TIMEOUT_MS) {
            String s = readStatus();
            if (!s.equals(lastLogged)) {
                Log.d(TAG, "status=" + s.replace('\n', '|'));
                lastLogged = s;
            }
            if (!s.isEmpty() && !s.equals(before) && isFinal(s)) return s;
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return "";
            }
        }
        return "";
    }

    /** Own app files dir first (written by adb shell), then the legacy Download status copy. */
    private String readStatus() {
        File own = new File(getExternalFilesDir(null), STATUS_NAME);
        String s = readText(own);
        if (s != null && !s.isEmpty()) return s;
        s = readText(new File(ApkInstall.DOWNLOAD, "install-status.txt"));
        if (s != null && !s.isEmpty()) return s;
        // Last resort when the adb tunnel is down: MediaStore's copy of the Download status file.
        if (Build.VERSION.SDK_INT >= 29) {
            try (Cursor c = getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.MediaColumns._ID},
                    MediaStore.MediaColumns.DISPLAY_NAME + "=?",
                    new String[]{"install-status.txt"}, null)) {
                if (c != null && c.moveToNext()) {
                    Uri uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            c.getLong(0));
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in != null) return readStream(in);
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    private static String readStream(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
        return new String(buf.toByteArray(), StandardCharsets.UTF_8).trim();
    }

    private static String readText(File f) {
        if (f == null || !f.isFile()) return null;
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            return readStream(in);   // Android 11 has no InputStream.readAllBytes() (Java 9 API)
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isFinal(String s) {
        if (s == null || s.trim().isEmpty()) return false;
        if (!s.startsWith("installing:")) return true;   // script refused early
        String last = lastLine(s).toLowerCase(Locale.ROOT);
        return last.contains("success") || last.contains("failure") || last.contains("error")
                || last.contains("refused") || last.contains("not found")
                || last.contains("failed") || last.contains("cannot connect")
                || last.contains("no devices");
    }

    private static String lastLine(String s) {
        String[] lines = s.split("\\R");
        return lines.length == 0 ? "" : lines[lines.length - 1].trim();
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Copies a picked document into shared Download so Termux's adb can install it by path. */
    private String copyToDownload(Uri uri, String name) {
        ContentResolver cr = getContentResolver();
        try {
            Uri out;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive");
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                out = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (out == null) return null;
            } else {
                String path = ApkInstall.DOWNLOAD + name;
                out = Uri.fromFile(new File(path));
            }
            try (InputStream in = cr.openInputStream(uri); OutputStream os = cr.openOutputStream(out)) {
                if (in == null || os == null) return null;
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            if (Build.VERSION.SDK_INT >= 29) {
                try (Cursor c = cr.query(out, new String[]{MediaStore.MediaColumns.DATA},
                        null, null, null)) {
                    if (c != null && c.moveToFirst()) {
                        String path = c.getString(0);
                        return ApkInstall.isAllowedPath(path) ? path : null;
                    }
                }
            }
            return ApkInstall.DOWNLOAD + name;
        } catch (Exception e) {
            return null;
        }
    }
}
