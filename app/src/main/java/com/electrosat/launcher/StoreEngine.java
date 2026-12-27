package com.electrosat.launcher;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The App store without its screen: the list from the dashboard, and each app's way from link to
 * installed. Everything public is called from the main thread.
 */
final class StoreEngine {
    enum Status { AVAILABLE, UPDATE, FINDING, DOWNLOADING, WAITING, CHECKING, READY, INSTALLED }

    interface Listener { void onListChanged(); void onProgress(); }

    static final class State {
        Status status;
        int percent = -1;
        int error;
        PackageInfo installed;
        boolean busy() { return status == Status.FINDING || status == Status.DOWNLOADING || status == Status.WAITING || status == Status.CHECKING; }
    }

    /** What a downloaded file says about itself. */
    static final class Found {
        String label = "";
        String version = "";
        Drawable icon;
    }

    interface LookUp { void onResult(AppCatalog.Entry entry, int problem); }

    /** Apps from a Downloader code are kept under this name, and only while their page is open. */
    private static final String CODE = "code:";
    private static final String PREF_CATALOG = "store_catalog_json";
    private static final String PREF_STATE = "store_state_json";
    private static final int MAX_ICON_BYTES = 2 * 1024 * 1024;

    private final ElectroSatActivity host;
    private final SharedPreferences prefs;
    private final DownloadManager downloads;
    private final LiveRepo repo;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final ExecutorService files = Executors.newSingleThreadExecutor();
    private final ExecutorService links = Executors.newCachedThreadPool();
    private final Map<String, Bitmap> icons = new HashMap<>();
    private final Set<String> iconRequests = new HashSet<>();
    private final Set<String> checking = new HashSet<>();
    /** Apps whose link is being followed, each with its current attempt. */
    private final Map<String, Object> searching = new HashMap<>();
    private final Runnable fetch = this::fetch;

    private final Map<String, Found> found = new HashMap<>();
    private List<AppCatalog.Entry> entries = new ArrayList<>();
    /** Per app name: the package and version last installed, plus a download in progress. */
    private JSONObject saved;
    private String shownCatalog;
    private boolean failed;
    private String installWhenReady;
    private PageDownload page;
    private AppCatalog.Entry pageApp;
    private Listener listener;
    private boolean resumed = true;

    StoreEngine(ElectroSatActivity host, LiveRepo repo) {
        this.host = host;
        this.repo = repo;
        prefs = Language.prefs(host);
        downloads = (DownloadManager) host.getSystemService(Context.DOWNLOAD_SERVICE);
        try { saved = new JSONObject(prefs.getString(PREF_STATE, "{}")); }
        catch (JSONException e) { saved = new JSONObject(); }
        clearCodes();
        String catalog = prefs.getString(PREF_CATALOG, null);
        if (catalog != null) try {
            entries = AppCatalog.parse(catalog);
            shownCatalog = catalog;
        } catch (JSONException ignored) { }
    }

    /** The open store page, or null when it closes. */
    void attach(Listener next) {
        listener = next;
        if (next != null) { fetch(); return; }
        installWhenReady = null;
        searching.clear();
        if (page != null) page.cancel();
        page = null;
        pageApp = null;
    }

    void onResume() {
        resumed = true;
        fetch();
        if (listener != null) listener.onProgress();
    }

    void onPause() {
        resumed = false;
        handler.removeCallbacks(fetch);
    }

    void close() {
        attach(null);
        network.shutdownNow();
        files.shutdown();
        links.shutdownNow();
    }

    List<AppCatalog.Entry> entries() { return entries; }

    /** Installed apps for which the dashboard has a newer version, in the store's order. */
    List<AppCatalog.Entry> updates() {
        List<AppCatalog.Entry> newer = new ArrayList<>();
        for (AppCatalog.Entry entry : entries) {
            if (info(entry).optLong("id", -1L) >= 0) state(entry); // an install that has just ended is noted first
            JSONObject info = info(entry);
            PackageInfo app = installed(entry, info);
            if (app != null && hasUpdate(entry, info, app)) newer.add(entry);
        }
        return newer;
    }

    boolean isLoaded() { return shownCatalog != null; }

    boolean isUnreachable() { return failed; }

    /* ---------- an app from a Downloader code ---------- */

    /** Problems: 2 the answer was not understood, 3 no internet, 5 no such code. */
    void lookUp(String code, LookUp listener) {
        if (links.isShutdown()) return;
        links.execute(() -> {
            AppCatalog.Entry entry = null;
            int problem = 0;
            try {
                String address = DownloaderCode.destination(code);
                if (address == null) problem = 5;
                else {
                    // Only https is opened, so that nobody on the way can swap the file.
                    if (address.regionMatches(true, 0, "http://", 0, 7)) address = "https://" + address.substring(7);
                    String site = new URL(address).getHost().replaceFirst("^www\\.", "");
                    if (!address.regionMatches(true, 0, "https://", 0, 8) || site.isEmpty()) problem = 2;
                    else entry = new AppCatalog.Entry(CODE + code, "", site, address, "");
                }
            } catch (IOException | RuntimeException e) { problem = online() ? 2 : 3; }
            final AppCatalog.Entry result = entry;
            final int reason = problem;
            handler.post(() -> listener.onResult(result, reason));
        });
    }

    Found found(AppCatalog.Entry entry) { return found.get(entry.name); }

    /** Forgets an app from a code, with its file. What was installed stays installed. */
    void drop(AppCatalog.Entry entry) {
        if (pageApp != null && pageApp.name.equals(entry.name)) closePage();
        searching.remove(entry.name);
        forget(entry, true);
        saved.remove(entry.name);
        found.remove(entry.name);
        prefs.edit().putString(PREF_STATE, saved.toString()).apply();
    }

    /** Left behind when the launcher was closed in the middle. */
    private void clearCodes() {
        List<String> old = new ArrayList<>();
        for (Iterator<String> names = saved.keys(); names.hasNext(); ) {
            String name = names.next();
            if (name.startsWith(CODE)) old.add(name);
        }
        for (String name : old) drop(new AppCatalog.Entry(name, "", "", "", ""));
    }

    /* ---------- the list ---------- */

    private void fetch() {
        handler.removeCallbacks(fetch);
        if (!resumed || network.isShutdown()) return;
        network.execute(() -> {
            String body = null;
            List<AppCatalog.Entry> received = null;
            try {
                body = repo.read("catalog.json");
                received = AppCatalog.parse(body);
            } catch (IOException | JSONException | RuntimeException ignored) { }
            final String json = body;
            final List<AppCatalog.Entry> result = received;
            handler.post(() -> {
                boolean changed = result != null && !json.equals(shownCatalog);
                boolean lost = failed != (result == null);
                failed = result == null;
                if (changed) {
                    entries = result;
                    shownCatalog = json;
                    prefs.edit().putString(PREF_CATALOG, json).apply();
                }
                if (changed) host.onStoreChanged();
                if (listener != null && (changed || (lost && entries.isEmpty()))) listener.onListChanged();
                handler.removeCallbacks(fetch);
                if (resumed) handler.postDelayed(fetch, LiveRepo.REFRESH_MS);
            });
        });
    }

    /** The app's icon from the dashboard, once it has been loaded. */
    Bitmap icon(AppCatalog.Entry entry) {
        String url = entry.iconUrl;
        Bitmap ready = icons.get(url);
        if (ready == null && !url.isEmpty() && !links.isShutdown() && iconRequests.add(url)) {
            links.execute(() -> {
                Bitmap loaded = null;
                try { loaded = decode(download(url)); } catch (IOException | RuntimeException ignored) { }
                final Bitmap result = loaded;
                if (result != null) handler.post(() -> {
                    icons.put(url, result);
                    if (listener != null) listener.onProgress();
                });
            });
        }
        return ready;
    }

    private static byte[] download(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + connection.getResponseCode());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                    if (out.size() > MAX_ICON_BYTES) throw new IOException("Too large");
                }
            }
            return out.toByteArray();
        } finally { connection.disconnect(); }
    }

    private static Bitmap decode(byte[] data) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        int sample = 1;
        while (Math.max(options.outWidth, options.outHeight) / (sample * 2) >= 144) sample *= 2;
        options.inJustDecodeBounds = false;
        options.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(data, 0, data.length, options);
    }

    /* ---------- one app ---------- */

    State state(AppCatalog.Entry entry) {
        State state = new State();
        JSONObject info = info(entry);
        state.installed = installed(entry, info);
        state.status = state.installed == null ? Status.AVAILABLE : hasUpdate(entry, info, state.installed) ? Status.UPDATE : Status.INSTALLED;
        long id = info.optLong("id", -1L);
        if (searching.containsKey(entry.name)) {
            state.status = Status.FINDING;
            return state;
        }
        if (id >= 0) readDownload(entry, info, id, state);
        if (info(entry).optLong("id", -1L) < 0) state.error = info(entry).optInt("problem", 0);
        return state;
    }

    private void readDownload(AppCatalog.Entry entry, JSONObject info, long id, State state) {
        try (Cursor cursor = downloads == null ? null : downloads.query(new DownloadManager.Query().setFilterById(id))) {
            if (cursor == null || !cursor.moveToFirst()) {
                forget(entry, false);
                return;
            }
            int code = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            if (code == DownloadManager.STATUS_FAILED) {
                int reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                forget(entry, true);
                put(entry, "problem", reason == DownloadManager.ERROR_INSUFFICIENT_SPACE ? 1 : 2);
            } else if (code != DownloadManager.STATUS_SUCCESSFUL) {
                long total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                long received = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                state.status = code == DownloadManager.STATUS_PAUSED ? Status.WAITING : Status.DOWNLOADING;
                state.percent = total > 0 ? (int) Math.min(100, received * 100 / total) : 0;
            } else if (!info.has("downloadedPackage")) {
                state.status = Status.CHECKING;
                inspect(entry, info);
            } else if (state.installed != null && state.installed.packageName.equals(info.optString("downloadedPackage"))
                    && Installer.versionCode(state.installed) >= info.optLong("downloadedCode")) {
                // Installed. The dashboard's version is remembered and the file's space is freed.
                put(entry, "version", info.optString("downloadedVersion"));
                forget(entry, true);
                state.status = Status.INSTALLED;
            } else {
                state.status = Status.READY;
            }
        } catch (RuntimeException e) { state.error = 2; }
    }

    void act(AppCatalog.Entry entry) {
        State state = state(entry);
        switch (state.status) {
            case INSTALLED:
                host.launchPackage(state.installed.packageName, entry.name);
                break;
            case READY:
                install(entry);
                break;
            case AVAILABLE:
            case UPDATE:
                find(entry);
                break;
            default:
                break;
        }
    }

    boolean cancel(AppCatalog.Entry entry) {
        if (searching.containsKey(entry.name)) {
            if (pageApp != null && pageApp.name.equals(entry.name)) closePage();
            stopFinding(entry, 0);
            return true;
        }
        if (info(entry).optLong("id", -1L) < 0) return false;
        forget(entry, true);
        changed();
        return true;
    }

    /** Finds the file first, because a link may be a page that starts the download by itself. */
    private void find(AppCatalog.Entry entry) {
        if (links.isShutdown() || searching.containsKey(entry.name)) return;
        final Object attempt = new Object();
        searching.put(entry.name, attempt);
        put(entry, "problem", null);
        if (!entry.name.startsWith(CODE)) installWhenReady = entry.name; // the app behind a code is shown first
        changed();
        links.execute(() -> {
            LinkResolver.Result found = null;
            boolean unreachable = false;
            try { found = new LinkResolver(true).resolve(entry.apkUrl); }
            catch (IOException | RuntimeException e) { unreachable = true; }
            final LinkResolver.Result result = found;
            final boolean offline = unreachable && !online();
            handler.post(() -> {
                if (searching.get(entry.name) != attempt) return;
                if (result != null) enqueue(entry, result, LinkResolver.USER_AGENT);
                else if (offline) stopFinding(entry, 3);
                else openPage(entry, attempt);
            });
        });
    }

    private void openPage(AppCatalog.Entry entry, Object attempt) {
        if (pageApp != null) {
            AppCatalog.Entry other = pageApp;
            closePage();
            if (!other.name.equals(entry.name)) stopFinding(other, 2);
        }
        pageApp = entry;
        page = new PageDownload(host, entry.apkUrl, (file, userAgent) -> {
            page = null;
            pageApp = null;
            if (searching.get(entry.name) != attempt) return;
            if (file != null) enqueue(entry, file, userAgent); else stopFinding(entry, 4);
        });
    }

    private void closePage() {
        if (page != null) page.cancel();
        page = null;
        pageApp = null;
    }

    private void stopFinding(AppCatalog.Entry entry, int problem) {
        searching.remove(entry.name);
        put(entry, "problem", problem == 0 ? null : problem);
        changed();
    }

    private boolean online() {
        ConnectivityManager manager = (ConnectivityManager) host.getSystemService(Context.CONNECTIVITY_SERVICE);
        return manager != null && manager.getActiveNetwork() != null;
    }

    private void enqueue(AppCatalog.Entry entry, LinkResolver.Result source, String userAgent) {
        searching.remove(entry.name);
        try {
            String file = "store-" + System.currentTimeMillis() + ".apk";
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(source.url))
                    .setTitle(entry.name.startsWith(CODE) ? entry.description : entry.name)
                    .setMimeType("application/vnd.android.package-archive")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                    .setDestinationInExternalFilesDir(host, Environment.DIRECTORY_DOWNLOADS, file);
            if (userAgent != null) request.addRequestHeader("User-Agent", userAgent);
            if (source.referer != null) request.addRequestHeader("Referer", source.referer);
            if (source.cookies != null) request.addRequestHeader("Cookie", source.cookies);
            long id = downloads.enqueue(request);
            put(entry, "file", file);
            put(entry, "downloadedVersion", entry.version);
            put(entry, "id", id);
        } catch (RuntimeException e) { put(entry, "problem", 2); }
        changed();
    }

    /** Reads the package name from the APK, so the dashboard never has to ask for it. */
    private void inspect(AppCatalog.Entry entry, JSONObject info) {
        final long id = info.optLong("id");
        final File file = new File(host.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), info.optString("file"));
        if (files.isShutdown() || !checking.add(entry.name)) return;
        files.execute(() -> {
            PackageInfo read = null;
            try { read = host.getPackageManager().getPackageArchiveInfo(file.getPath(), 0); } catch (RuntimeException ignored) { }
            final PackageInfo result = read;
            final Found about = read == null || !entry.name.startsWith(CODE) ? null : describe(read, file);
            handler.post(() -> {
                checking.remove(entry.name);
                if (info(entry).optLong("id", -1L) != id) return;
                if (about != null) found.put(entry.name, about);
                if (result == null) {
                    forget(entry, true);
                    put(entry, "problem", 4);
                } else {
                    put(entry, "downloadedPackage", result.packageName);
                    put(entry, "downloadedCode", Installer.versionCode(result));
                    put(entry, "package", result.packageName);
                }
                changed();
                if (result != null && listener != null && resumed && entry.name.equals(installWhenReady)
                        && info(entry).optLong("id", -1L) == id) install(entry);
            });
        });
    }

    private Found describe(PackageInfo app, File file) {
        Found about = new Found();
        if (app.versionName != null) about.version = app.versionName.length() > 24 ? app.versionName.substring(0, 24) : app.versionName;
        if (app.applicationInfo == null) return about;
        app.applicationInfo.sourceDir = file.getPath();
        app.applicationInfo.publicSourceDir = file.getPath();
        try {
            String label = app.applicationInfo.loadLabel(host.getPackageManager()).toString().replaceAll("\\s+", " ").trim();
            about.label = label.length() > 60 ? label.substring(0, 60) : label;
        } catch (RuntimeException ignored) { }
        try { about.icon = app.applicationInfo.loadIcon(host.getPackageManager()); } catch (RuntimeException ignored) { }
        return about;
    }

    private void install(AppCatalog.Entry entry) {
        installWhenReady = null;
        if (Installer.open(host, downloads, info(entry).optLong("id", -1L))) return;
        forget(entry, true);
        put(entry, "problem", 2);
        changed();
    }

    private void changed() { if (listener != null) listener.onProgress(); }

    /* ---------- what is remembered ---------- */

    private JSONObject info(AppCatalog.Entry entry) {
        JSONObject value = saved.optJSONObject(entry.name);
        return value == null ? new JSONObject() : value;
    }

    private void put(AppCatalog.Entry entry, String key, Object value) {
        try {
            JSONObject app = info(entry);
            app.put(key, value);
            saved.put(entry.name, app);
            prefs.edit().putString(PREF_STATE, saved.toString()).apply();
        } catch (JSONException ignored) { }
    }

    private void forget(AppCatalog.Entry entry, boolean deleteFile) {
        long id = info(entry).optLong("id", -1L);
        if (deleteFile && id >= 0 && downloads != null) downloads.remove(id);
        for (String key : new String[]{"id", "file", "downloadedPackage", "downloadedCode", "downloadedVersion", "problem"}) put(entry, key, null);
    }

    private PackageInfo installed(AppCatalog.Entry entry, JSONObject info) {
        String pkg = info.optString("package");
        if (pkg.isEmpty()) {
            AppInfo app = host.library().findByName(entry.name);
            if (app == null) return null;
            pkg = app.pkg;
        }
        try { return host.getPackageManager().getPackageInfo(pkg, 0); }
        catch (PackageManager.NameNotFoundException e) { return null; }
    }

    private static boolean hasUpdate(AppCatalog.Entry entry, JSONObject info, PackageInfo installed) {
        // The saved version stops an endless update when the dashboard's number differs from the APK's own.
        return !entry.version.isEmpty() && !entry.version.equals(info.optString("version"))
                && installed.versionName != null && Installer.compareVersions(installed.versionName, entry.version) < 0;
    }
}
