package com.electrosat.launcher;

import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * App store panel. Its list comes from catalog.json in the repository, so apps added on the
 * dashboard appear without a launcher update. Android still asks the viewer to confirm each install.
 */
final class AppStore {
    private static final String PREF_CATALOG = "store_catalog_json";
    private static final String PREF_STATE = "store_state_json";
    private static final int MAX_CATALOG_BYTES = 512 * 1024;
    private static final int MAX_ICON_BYTES = 2 * 1024 * 1024;
    private static final long REFRESH_MS = 60000L;
    private static final long POLL_MS = 700L;

    private enum Status { AVAILABLE, UPDATE, SEARCHING, DOWNLOADING, CHECKING, READY, INSTALLED }

    private static final class Row {
        AppCatalog.Entry entry;
        View view;
        ImageView icon;
        TextView letter;
        TextView detail;
        TextView button;
    }

    private final ElectroSatActivity host;
    private final SharedPreferences prefs;
    private final DownloadManager downloads;
    private final String catalogUrl;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final ExecutorService files = Executors.newSingleThreadExecutor();
    private final ExecutorService links = Executors.newCachedThreadPool();
    private final Map<String, Bitmap> icons = new HashMap<>();
    private final Set<String> iconRequests = new HashSet<>();
    private final Set<String> checking = new HashSet<>();
    /** Apps whose link is being followed, each with its current attempt. */
    private final Map<String, Object> searching = new HashMap<>();
    private final List<Row> rows = new ArrayList<>();
    private final Runnable fetch = this::fetchCatalog;
    private final Runnable poll = this::refreshRows;

    private List<AppCatalog.Entry> entries = new ArrayList<>();
    /** Per app name: package, code and version of the last install, plus id/file of a running download. */
    private JSONObject state;
    private String shownCatalog;
    private boolean loadFailed;
    private String installWhenReady;
    private PageDownload page;
    private AppCatalog.Entry pageApp;
    private LinearLayout list;
    private boolean open;
    private boolean resumed = true;

    AppStore(ElectroSatActivity host, SharedPreferences prefs, String repo) {
        this.host = host;
        this.prefs = prefs;
        downloads = (DownloadManager) host.getSystemService(Context.DOWNLOAD_SERVICE);
        catalogUrl = "https://raw.githubusercontent.com/" + repo + "/main/catalog.json";
        try { state = new JSONObject(prefs.getString(PREF_STATE, "{}")); }
        catch (JSONException e) { state = new JSONObject(); }
        String saved = prefs.getString(PREF_CATALOG, null);
        if (saved != null) try { entries = AppCatalog.parse(saved); shownCatalog = saved; } catch (JSONException ignored) { }
    }

    void show() {
        LinearLayout panel = host.dialogPanel();
        panel.addView(host.dialogHeading("APP STORE", "Apps selected by Electro-Sat"));
        ScrollView scroll = new ScrollView(host);
        list = new LinearLayout(host);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        panel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { }
            @Override public void onViewDetachedFromWindow(View view) {
                open = false;
                installWhenReady = null;
                stopTimers();
                stopSearching();
            }
        });
        open = true;
        buildRows();
        host.showPanel(panel, host.dp(700), host.dp(520));
        fetchCatalog();
    }

    void onResume() {
        resumed = true;
        if (!open) return;
        fetchCatalog();
        refreshRows();
    }

    void onPause() {
        resumed = false;
        stopTimers();
    }

    void onDestroy() {
        open = false;
        stopTimers();
        network.shutdownNow();
        files.shutdown();
        stopSearching();
        links.shutdownNow();
    }

    private void stopSearching() {
        searching.clear();
        if (page != null) page.cancel();
        page = null;
        pageApp = null;
    }

    private void stopTimers() {
        handler.removeCallbacks(fetch);
        handler.removeCallbacks(poll);
    }

    /* ---------- catalog ---------- */

    private void fetchCatalog() {
        handler.removeCallbacks(fetch);
        if (!open || !resumed || network.isShutdown()) return;
        network.execute(() -> {
            String body = null;
            List<AppCatalog.Entry> received = null;
            try {
                body = new String(download(catalogUrl + "?time=" + System.currentTimeMillis(), MAX_CATALOG_BYTES), StandardCharsets.UTF_8);
                received = AppCatalog.parse(body);
            } catch (IOException | JSONException | RuntimeException ignored) { }
            final String json = body;
            final List<AppCatalog.Entry> result = received;
            handler.post(() -> {
                loadFailed = result == null;
                if (result != null && !json.equals(shownCatalog)) {
                    entries = result;
                    shownCatalog = json;
                    prefs.edit().putString(PREF_CATALOG, json).apply();
                    if (open) buildRows();
                } else if (open && rows.isEmpty()) {
                    buildRows();
                }
                if (open && resumed) {
                    handler.removeCallbacks(fetch);
                    handler.postDelayed(fetch, REFRESH_MS);
                }
            });
        });
    }

    private static byte[] download(String address, int limit) throws IOException {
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
                    if (out.size() > limit) throw new IOException("Too large");
                }
            }
            return out.toByteArray();
        } finally { connection.disconnect(); }
    }

    /* ---------- rows ---------- */

    private void buildRows() {
        String focused = null;
        for (Row row : rows) if (row.view.hasFocus()) focused = row.entry.name;
        list.removeAllViews();
        rows.clear();
        if (entries.isEmpty()) {
            TextView empty = host.text(shownCatalog != null ? "No apps here yet"
                    : loadFailed ? "Couldn't load the app list. Check the internet connection." : "Loading apps…",
                    16, 0xFF999999, Typeface.NORMAL);
            empty.setPadding(host.dp(8), host.dp(20), host.dp(8), host.dp(20));
            list.addView(empty);
            return;
        }
        for (AppCatalog.Entry entry : entries) {
            Row row = createRow(entry);
            rows.add(row);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, host.dp(70));
            params.bottomMargin = host.dp(8);
            list.addView(row.view, params);
            if (entry.name.equals(focused)) row.view.requestFocus();
        }
        if (focused == null || !list.hasFocus()) rows.get(0).view.requestFocus();
        refreshRows();
    }

    private Row createRow(AppCatalog.Entry entry) {
        Row row = new Row();
        row.entry = entry;
        LinearLayout view = new LinearLayout(host);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(host.dp(14), 0, host.dp(14), 0);
        view.setBackground(host.tileDrawable(false));
        view.setFocusable(true);
        view.setClickable(true);
        view.setOnFocusChangeListener((v, focused) -> v.setBackground(host.tileDrawable(focused)));
        view.setOnClickListener(v -> act(row));
        view.setOnLongClickListener(v -> cancel(row));

        FrameLayout art = new FrameLayout(host);
        GradientDrawable artShape = new GradientDrawable();
        artShape.setColor(0xFF30271A);
        artShape.setCornerRadius(host.dp(12));
        art.setBackground(artShape);
        art.setClipToOutline(true);
        row.letter = host.text(entry.name.substring(0, entry.name.offsetByCodePoints(0, 1)).toUpperCase(), 20, 0xFFFFC45A, Typeface.BOLD);
        row.letter.setGravity(Gravity.CENTER);
        art.addView(row.letter, new FrameLayout.LayoutParams(-1, -1));
        row.icon = new ImageView(host);
        row.icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        art.addView(row.icon, new FrameLayout.LayoutParams(-1, -1));
        view.addView(art, new LinearLayout.LayoutParams(host.dp(46), host.dp(46)));

        LinearLayout copy = new LinearLayout(host);
        copy.setOrientation(LinearLayout.VERTICAL);
        TextView name = host.text(entry.name, 16, 0xFFFFFFFF, Typeface.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(name);
        row.detail = host.text("", 12, 0xFF999999, Typeface.NORMAL);
        row.detail.setSingleLine(true);
        row.detail.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(row.detail);
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, -2, 1f);
        copyParams.setMargins(host.dp(14), 0, host.dp(14), 0);
        view.addView(copy, copyParams);

        row.button = host.text("", 12, 0xFF181614, Typeface.BOLD);
        row.button.setGravity(Gravity.CENTER);
        view.addView(row.button, new LinearLayout.LayoutParams(host.dp(92), host.dp(36)));
        row.view = view;
        return row;
    }

    private void refreshRows() {
        handler.removeCallbacks(poll);
        if (!open) return;
        boolean busy = false;
        for (Row row : rows) {
            Status status = bind(row);
            busy |= status == Status.SEARCHING || status == Status.DOWNLOADING || status == Status.CHECKING;
        }
        if (busy && resumed) handler.postDelayed(poll, POLL_MS);
    }

    private Status bind(Row row) {
        AppCatalog.Entry entry = row.entry;
        JSONObject saved = saved(entry);
        PackageInfo installed = installedPackage(entry, saved);
        String version = entry.version.isEmpty() ? "" : "Version " + entry.version;
        String about = entry.description.isEmpty() ? version : entry.description;
        Status status = installed == null ? Status.AVAILABLE : hasUpdate(entry, saved, installed) ? Status.UPDATE : Status.INSTALLED;
        String button = status == Status.INSTALLED ? "OPEN" : status == Status.UPDATE ? "UPDATE" : "INSTALL";
        String detail = status == Status.INSTALLED ? "Installed" + (about.isEmpty() ? "" : " · " + about)
                : status == Status.UPDATE ? (version + " is available") : about;

        long id = saved.optLong("id", -1L);
        if (searching.containsKey(entry.name)) {
            status = Status.SEARCHING;
            button = "…";
            detail = "Finding the app file · Hold OK to cancel";
        } else if (id >= 0) {
            try (Cursor cursor = downloads == null ? null : downloads.query(new DownloadManager.Query().setFilterById(id))) {
                int code = cursor != null && cursor.moveToFirst()
                        ? cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) : -1;
                if (code == -1) {
                    forget(entry, false);
                } else if (code == DownloadManager.STATUS_FAILED) {
                    int reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                    forget(entry, true);
                    put(entry, "error", reason == DownloadManager.ERROR_INSUFFICIENT_SPACE
                            ? "Not enough storage space" : "Download failed. Select to try again.");
                } else if (code != DownloadManager.STATUS_SUCCESSFUL) {
                    long total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                    long received = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                    status = Status.DOWNLOADING;
                    button = total > 0 ? Math.min(100, received * 100 / total) + "%" : "…";
                    detail = code == DownloadManager.STATUS_PAUSED ? "Waiting for the network · Hold OK to cancel" : "Downloading · Hold OK to cancel";
                } else if (!saved.has("downloadedPackage")) {
                    status = Status.CHECKING;
                    button = "…";
                    detail = "Checking the file";
                    inspect(entry, saved);
                } else if (installed != null && installed.packageName.equals(saved.optString("downloadedPackage"))
                        && versionCode(installed) >= saved.optLong("downloadedCode")) {
                    // The install finished. Remember this catalog version and free the space.
                    put(entry, "version", saved.optString("downloadedVersion"));
                    forget(entry, true);
                    status = Status.INSTALLED;
                    button = "OPEN";
                    detail = "Installed" + (about.isEmpty() ? "" : " · " + about);
                    host.onAppsChanged();
                } else {
                    status = Status.READY;
                    button = "INSTALL";
                    detail = "Ready to install";
                }
            } catch (RuntimeException e) { detail = "Couldn't read the download status"; }
        }
        String error = saved(entry).optString("error");
        if (!error.isEmpty() && status != Status.SEARCHING && saved(entry).optLong("id", -1L) < 0) detail = error;

        row.detail.setText(detail);
        row.detail.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
        row.button.setText(button);
        boolean strong = status == Status.AVAILABLE || status == Status.UPDATE || status == Status.READY;
        row.button.setTextColor(strong ? 0xFF181614 : 0xFFF1EEE8);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(host.dp(11));
        shape.setColor(strong ? 0xFFE9B858 : 0xFF34353A);
        row.button.setBackground(shape);
        row.view.setContentDescription(entry.name + ", " + button + ", " + detail);
        bindIcon(row, installed);
        return status;
    }

    private void bindIcon(Row row, PackageInfo installed) {
        if (row.icon.getDrawable() != null) return;
        String url = row.entry.iconUrl;
        Bitmap bitmap = icons.get(url);
        if (bitmap != null) {
            row.icon.setImageBitmap(bitmap);
        } else if (installed != null) {
            Drawable icon = installed.applicationInfo == null ? null : installed.applicationInfo.loadIcon(host.getPackageManager());
            row.icon.setImageDrawable(icon);
        } else if (!url.isEmpty() && iconRequests.add(url) && !network.isShutdown()) {
            network.execute(() -> {
                Bitmap loaded = null;
                try { loaded = decodeIcon(download(url, MAX_ICON_BYTES)); } catch (IOException | RuntimeException ignored) { }
                final Bitmap result = loaded;
                if (result != null) handler.post(() -> { icons.put(url, result); refreshRows(); });
            });
        }
        if (row.icon.getDrawable() != null) row.letter.setVisibility(View.GONE);
    }

    private static Bitmap decodeIcon(byte[] data) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        int sample = 1;
        while (Math.max(options.outWidth, options.outHeight) / (sample * 2) >= 128) sample *= 2;
        options.inJustDecodeBounds = false;
        options.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(data, 0, data.length, options);
    }

    /* ---------- actions ---------- */

    private void act(Row row) {
        AppCatalog.Entry entry = row.entry;
        switch (bind(row)) {
            case INSTALLED:
                PackageInfo app = installedPackage(entry, saved(entry));
                if (app != null) host.launchPackage(app.packageName, entry.name);
                break;
            case READY:
                install(entry);
                break;
            case AVAILABLE:
            case UPDATE:
                startDownload(entry);
                break;
            default:
                break;
        }
    }

    private boolean cancel(Row row) {
        if (searching.containsKey(row.entry.name)) {
            if (pageApp != null && pageApp.name.equals(row.entry.name)) {
                page.cancel();
                page = null;
                pageApp = null;
            }
            stopSearch(row.entry, null);
            return true;
        }
        if (saved(row.entry).optLong("id", -1L) < 0) return false;
        forget(row.entry, true);
        refreshRows();
        return true;
    }

    /** Finds the file first, because a link may be a page that starts the download by itself. */
    private void startDownload(AppCatalog.Entry entry) {
        if (files.isShutdown() || searching.containsKey(entry.name)) return;
        final Object search = new Object();
        searching.put(entry.name, search);
        put(entry, "error", null);
        installWhenReady = entry.name;
        refreshRows();
        links.execute(() -> {
            LinkResolver.Result found = null;
            boolean unreachable = false;
            try { found = new LinkResolver(true).resolve(entry.apkUrl); }
            catch (IOException | RuntimeException e) { unreachable = true; }
            final LinkResolver.Result result = found;
            final boolean failed = unreachable;
            handler.post(() -> {
                if (searching.get(entry.name) != search) return;
                if (result != null) { enqueue(entry, result, LinkResolver.USER_AGENT); return; }
                if (failed && !online()) { stopSearch(entry, "Couldn't open the link. Check the internet connection."); return; }
                if (page != null) page.cancel();
                if (pageApp != null && !pageApp.name.equals(entry.name)) stopSearch(pageApp, "Download stopped. Select to try again.");
                pageApp = entry;
                page = new PageDownload(host, entry.apkUrl, (file, userAgent) -> {
                    page = null;
                    pageApp = null;
                    if (searching.get(entry.name) != search) return;
                    if (file != null) enqueue(entry, file, userAgent);
                    else stopSearch(entry, "No Android app was found at this link");
                });
            });
        });
    }

    private void stopSearch(AppCatalog.Entry entry, String error) {
        searching.remove(entry.name);
        if (error != null) put(entry, "error", error);
        refreshRows();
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
                    .setTitle(entry.name)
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
        } catch (RuntimeException e) { host.toast("Could not start the download"); }
        refreshRows();
    }

    /** Reads the package name from the APK, so the dashboard never has to ask for it. */
    private void inspect(AppCatalog.Entry entry, JSONObject saved) {
        final long id = saved.optLong("id");
        final File file = new File(host.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), saved.optString("file"));
        if (files.isShutdown() || !checking.add(entry.name)) return;
        files.execute(() -> {
            PackageInfo info = null;
            try { info = host.getPackageManager().getPackageArchiveInfo(file.getPath(), 0); } catch (RuntimeException ignored) { }
            final PackageInfo result = info;
            handler.post(() -> {
                checking.remove(entry.name);
                if (saved(entry).optLong("id", -1L) != id) return;
                if (result == null) {
                    forget(entry, true);
                    put(entry, "error", "This link is not a valid Android app");
                } else {
                    put(entry, "downloadedPackage", result.packageName);
                    put(entry, "downloadedCode", versionCode(result));
                    put(entry, "package", result.packageName);
                }
                refreshRows();
                if (result != null && open && resumed && entry.name.equals(installWhenReady)
                        && saved(entry).optLong("id", -1L) == id) install(entry);
            });
        });
    }

    private void install(AppCatalog.Entry entry) {
        installWhenReady = null;
        Uri apk = downloads.getUriForDownloadedFile(saved(entry).optLong("id", -1L));
        if (apk == null) {
            forget(entry, true);
            refreshRows();
            return;
        }
        if (!host.getPackageManager().canRequestPackageInstalls()) {
            host.toast("Allow installs from Electro-Sat Launcher, then press Install again");
            try { host.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + host.getPackageName()))); }
            catch (RuntimeException e) { host.toast("Allow app installs in Android settings, then press Install again"); }
            return;
        }
        try {
            host.startActivity(new Intent(Intent.ACTION_INSTALL_PACKAGE)
                    .setDataAndType(apk, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (RuntimeException e) { host.toast("Android could not open the installer"); }
    }

    /* ---------- saved state ---------- */

    private JSONObject saved(AppCatalog.Entry entry) {
        JSONObject value = state.optJSONObject(entry.name);
        return value == null ? new JSONObject() : value;
    }

    private void put(AppCatalog.Entry entry, String key, Object value) {
        try {
            JSONObject app = saved(entry);
            app.put(key, value);
            state.put(entry.name, app);
            prefs.edit().putString(PREF_STATE, state.toString()).apply();
        } catch (JSONException ignored) { }
    }

    private void forget(AppCatalog.Entry entry, boolean deleteFile) {
        long id = saved(entry).optLong("id", -1L);
        if (deleteFile && id >= 0 && downloads != null) downloads.remove(id);
        for (String key : new String[]{"id", "file", "downloadedPackage", "downloadedCode", "downloadedVersion", "error"}) put(entry, key, null);
    }

    private PackageInfo installedPackage(AppCatalog.Entry entry, JSONObject saved) {
        String name = saved.optString("package");
        if (name.isEmpty()) name = host.packageForName(entry.name);
        if (name == null) return null;
        try { return host.getPackageManager().getPackageInfo(name, 0); }
        catch (PackageManager.NameNotFoundException e) { return null; }
    }

    private boolean hasUpdate(AppCatalog.Entry entry, JSONObject saved, PackageInfo installed) {
        // The saved version stops an endless update when the dashboard's number differs from the APK's own.
        return !entry.version.isEmpty() && !entry.version.equals(saved.optString("version"))
                && installed.versionName != null && host.compareVersions(installed.versionName, entry.version) < 0;
    }

    @SuppressWarnings("deprecation")
    private static long versionCode(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }
}
