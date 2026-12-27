package com.electrosat.launcher;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** Keeps the launcher itself up to date. It looks by itself twice a day, but only installs when asked. */
final class Updater {
    enum Status { IDLE, CHECKING, CURRENT, AVAILABLE, DOWNLOADING, READY, FAILED }

    private static final String PREF_ID = "update_download_id";
    private static final String PREF_VERSION = "update_version";
    private static final String PREF_NOTES = "update_notes_json";
    private static final String PREF_TOLD = "update_told";
    private static final String PREF_CHECKED = "update_checked_at";
    private static final long QUIET_MS = 12 * 60 * 60 * 1000L;
    private static final long POLL_MS = 600L;
    private static final int MAX_NOTES = 4;

    private final ElectroSatActivity host;
    private final String repoUrl;
    private final LiveRepo files;
    private final SharedPreferences prefs;
    private final DownloadManager downloads;
    private final Runnable onChange;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::readDownload;
    private Status status = Status.IDLE;
    private String available;
    private int percent;
    private boolean installWhenReady;

    Updater(ElectroSatActivity host, String repo, LiveRepo files, Runnable onChange) {
        this.host = host;
        this.onChange = onChange;
        this.files = files;
        repoUrl = "https://github.com/" + repo;
        prefs = Language.prefs(host);
        downloads = (DownloadManager) host.getSystemService(Context.DOWNLOAD_SERVICE);
        String version = prefs.getString(PREF_VERSION, null);
        if (version != null && Installer.compareVersions(version, installedVersion()) > 0) {
            available = version;
            status = Status.AVAILABLE;
        } else {
            forget(); // Installed since then, or left by an older launcher.
        }
    }

    Status status() { return status; }

    int percent() { return percent; }

    /** A newer version, or null. */
    String available() { return available; }

    /** What the newer version brings, in the launcher's language. Empty when nothing was written about it. */
    List<String> notes() {
        List<String> lines = new ArrayList<>();
        try {
            JSONObject languages = new JSONObject(prefs.getString(PREF_NOTES, "{}")).optJSONObject(String.valueOf(available));
            if (languages == null) return lines;
            JSONArray list = languages.optJSONArray(host.getString(R.string.language_code));
            if (list == null) list = languages.optJSONArray("en");
            for (int i = 0; list != null && i < list.length() && lines.size() < MAX_NOTES; i++) {
                String line = list.optString(i, "").replaceAll("\\s+", " ").trim();
                if (!line.isEmpty()) lines.add(line.length() > 90 ? line.substring(0, 90) + "…" : line);
            }
        } catch (JSONException ignored) { }
        return lines;
    }

    /** True once for each version: the message about it comes by itself only one time. */
    boolean tellOnce() {
        if (available == null || status != Status.AVAILABLE || available.equals(prefs.getString(PREF_TOLD, null))) return false;
        prefs.edit().putString(PREF_TOLD, available).apply();
        return true;
    }

    String installedVersion() {
        try { return host.getPackageManager().getPackageInfo(host.getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException e) { return "0"; }
    }

    void onResume() {
        if (prefs.getLong(PREF_ID, -1L) >= 0) readDownload();
        long since = System.currentTimeMillis() - prefs.getLong(PREF_CHECKED, 0L);
        if (status != Status.DOWNLOADING && status != Status.READY && (since > QUIET_MS || since < 0)) check(true);
    }

    void onPause() { handler.removeCallbacks(poll); }

    /** The one button: looks for a version, downloads it, then installs it. */
    void act() {
        if (status == Status.READY) install();
        else if (available != null && status != Status.CHECKING && status != Status.DOWNLOADING) download();
        else if (status != Status.CHECKING && status != Status.DOWNLOADING) check(false);
    }

    private void check(boolean quiet) {
        if (!quiet) set(Status.CHECKING);
        new Thread(() -> {
            String found = null;
            try { found = latest(repoUrl); } catch (IOException | RuntimeException ignored) { }
            final String version = found;
            String news = null;
            if (version != null && Installer.compareVersions(version, installedVersion()) > 0) {
                try { news = new JSONObject(files.read("whats-new.json")).toString(); }
                catch (IOException | JSONException | RuntimeException ignored) { } // The message does without it.
            }
            final String notes = news;
            handler.post(() -> {
                if (status == Status.DOWNLOADING || status == Status.READY) return;
                if (version == null) {
                    if (!quiet) set(Status.FAILED);
                    return;
                }
                prefs.edit().putLong(PREF_CHECKED, System.currentTimeMillis()).apply();
                if (Installer.compareVersions(version, installedVersion()) > 0) {
                    available = version;
                    prefs.edit().putString(PREF_VERSION, version).putString(PREF_NOTES, notes).apply();
                    set(Status.AVAILABLE);
                } else {
                    available = null;
                    set(quiet ? Status.IDLE : Status.CURRENT);
                }
            });
        }, "electrosat-update").start();
    }

    /** The newest release's address ends in its version, and asking for it has no hourly limit. */
    static String latest(String repoUrl) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(repoUrl + "/releases/latest").openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setRequestMethod("HEAD");
            int code = connection.getResponseCode();
            String location = connection.getHeaderField("Location");
            int tag = location == null ? -1 : location.lastIndexOf("/tag/v");
            if (code < 300 || code >= 400 || tag < 0) throw new IOException("HTTP " + code);
            String version = location.substring(tag + 6);
            if (!version.matches("[0-9][0-9.]{0,20}")) throw new IOException("Unexpected version");
            return version;
        } finally { connection.disconnect(); }
    }

    private void download() {
        try {
            long old = prefs.getLong(PREF_ID, -1L);
            if (old >= 0) downloads.remove(old);
            long id = downloads.enqueue(new DownloadManager.Request(Uri.parse(repoUrl + "/releases/download/v" + available + "/Electro-Sat-Launcher.apk"))
                    .setTitle(host.getString(R.string.updates))
                    .setMimeType("application/vnd.android.package-archive")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                    .setDestinationInExternalFilesDir(host, Environment.DIRECTORY_DOWNLOADS, "update-" + System.currentTimeMillis() + ".apk"));
            prefs.edit().putLong(PREF_ID, id).apply();
            percent = 0;
            installWhenReady = true;
            set(Status.DOWNLOADING);
            handler.postDelayed(poll, POLL_MS);
        } catch (RuntimeException e) { set(Status.FAILED); }
    }

    private void readDownload() {
        handler.removeCallbacks(poll);
        long id = prefs.getLong(PREF_ID, -1L);
        if (id < 0 || downloads == null) return;
        try (Cursor cursor = downloads.query(new DownloadManager.Query().setFilterById(id))) {
            if (cursor == null || !cursor.moveToFirst()) {
                prefs.edit().remove(PREF_ID).apply();
                set(available == null ? Status.IDLE : Status.AVAILABLE);
                return;
            }
            int code = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            if (code == DownloadManager.STATUS_SUCCESSFUL) {
                set(Status.READY);
                if (installWhenReady) install();
            } else if (code == DownloadManager.STATUS_FAILED) {
                downloads.remove(id);
                prefs.edit().remove(PREF_ID).apply();
                set(Status.FAILED);
            } else {
                long total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                long received = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                percent = total > 0 ? (int) Math.min(100, received * 100 / total) : 0;
                set(Status.DOWNLOADING);
                handler.postDelayed(poll, POLL_MS);
            }
        } catch (RuntimeException e) { set(Status.FAILED); }
    }

    private void install() {
        installWhenReady = false;
        if (Installer.open(host, downloads, prefs.getLong(PREF_ID, -1L))) return;
        prefs.edit().remove(PREF_ID).apply();
        set(Status.FAILED);
    }

    private void forget() {
        long id = prefs.getLong(PREF_ID, -1L);
        if (id >= 0 && downloads != null) downloads.remove(id);
        prefs.edit().remove(PREF_ID).remove(PREF_VERSION).remove(PREF_NOTES).apply();
    }

    private void set(Status next) {
        status = next;
        onChange.run();
    }
}
