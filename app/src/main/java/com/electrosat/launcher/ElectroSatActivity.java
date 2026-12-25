package com.electrosat.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.database.Cursor;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ElectroSatActivity extends Activity {
    private static final int GOLD = Color.rgb(217, 155, 54);
    private static final int BASE = Color.rgb(11, 11, 13);
    private static final int WHITE = Color.WHITE;
    private static final int MUTED = Color.rgb(153, 153, 153);
    private static final int MAX_FAVORITES = 5;
    private static final String PREF_ANNOUNCEMENTS = "announcements_json";
    private static final int MAX_ANNOUNCEMENT_CHARS = 65536;
    private static final String PREF_UPDATE_DOWNLOAD_ID = "update_download_id";
    private static final int REQUEST_INSTALL_UPDATE = 603;
    private static final String DEFAULT_UPDATE_REPO = "Dali-jobrane/electro-sat-launcher";
    private static final String SUPPORT_WHATSAPP_NUMBER = "+216 21 073 516";

    private final List<App> installed = new ArrayList<>();
    private final List<String> favorites = new ArrayList<>();
    private SharedPreferences prefs;
    private LinearLayout favoriteRow;
    private LinearLayout statusIcons;
    private FrameLayout homeScreen;
    private LinearLayout updateNotice;
    private TextView updateNoticeMessage;
    private ProgressBar updateProgress;
    private TextView updateActionButton;
    private LinearLayout homeContent;
    private AnnouncementBar announcementBar;
    private AppStore appStore;
    private AnnouncementFeed announcementFeed;
    private long serverClockOffset;
    private boolean announcementsActive;
    private int announcementRequest;
    private long installingDownloadId = -1L;
    private final Handler updateHandler = new Handler(Looper.getMainLooper());
    private final Runnable updatePoll = () -> refreshUpdateNotice(true);
    private final Runnable dismissUpdateNotice = this::hideUpdateNotice;
    private final Runnable refreshAnnouncements = this::loadAnnouncements;
    private String tvPackage;
    private AlertDialog activeDialog;
    private boolean networkCallbackRegistered;
    private boolean storageReceiverRegistered;
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(android.net.Network network) { runOnUiThread(ElectroSatActivity.this::refreshStatusIcons); }
        @Override public void onLost(android.net.Network network) { runOnUiThread(ElectroSatActivity.this::refreshStatusIcons); }
        @Override public void onCapabilitiesChanged(android.net.Network network, NetworkCapabilities capabilities) { runOnUiThread(ElectroSatActivity.this::refreshStatusIcons); }
    };
    private final BroadcastReceiver storageReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { refreshStatusIcons(); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(BASE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        prefs = getSharedPreferences("electro_sat", MODE_PRIVATE);
        tvPackage = prefs.getString("tv_app", null);
        loadApps();
        loadFavorites();
        restoreAnnouncements();
        appStore = new AppStore(this, prefs, DEFAULT_UPDATE_REPO);
        setContentView(buildHome());
    }

    @Override protected void onResume() {
        super.onResume();
        if (prefs != null && favoriteRow != null) {
            loadApps();
            loadFavorites();
            renderFavorites();
            refreshStatusIcons();
            restoreUpdateNotice();
            announcementsActive = true;
            renderAnnouncements();
            loadAnnouncements();
            appStore.onResume();
        }
    }

    @Override protected void onDestroy() {
        if (appStore != null) appStore.onDestroy();
        super.onDestroy();
    }

    @Override protected void onPause() {
        announcementsActive = false;
        announcementRequest++;
        if (announcementBar != null) announcementBar.stop();
        if (appStore != null) appStore.onPause();
        updateHandler.removeCallbacks(refreshAnnouncements);
        updateHandler.removeCallbacks(updatePoll);
        super.onPause();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_INSTALL_UPDATE || installingDownloadId < 0) return;
        if (resultCode != RESULT_OK) {
            prefs.edit().putLong(PREF_UPDATE_DOWNLOAD_ID, installingDownloadId).apply();
        }
        installingDownloadId = -1L;
        restoreUpdateNotice();
    }

    @Override protected void onStart() {
        super.onStart();
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm != null && !networkCallbackRegistered) {
            try { cm.registerDefaultNetworkCallback(networkCallback); networkCallbackRegistered = true; }
            catch (RuntimeException ignored) { }
        }
        IntentFilter media = new IntentFilter();
        media.addAction(Intent.ACTION_MEDIA_MOUNTED);
        media.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        media.addAction(Intent.ACTION_MEDIA_EJECT);
        media.addAction(Intent.ACTION_MEDIA_REMOVED);
        media.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        media.addDataScheme("file");
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(storageReceiver, media, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(storageReceiver, media);
            storageReceiverRegistered = true;
        } catch (RuntimeException ignored) { }
        refreshStatusIcons();
    }

    @Override protected void onStop() {
        if (networkCallbackRegistered) {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm != null) try { cm.unregisterNetworkCallback(networkCallback); } catch (RuntimeException ignored) { }
            networkCallbackRegistered = false;
        }
        if (storageReceiverRegistered) {
            try { unregisterReceiver(storageReceiver); } catch (RuntimeException ignored) { }
            storageReceiverRegistered = false;
        }
        super.onStop();
    }

    private void loadApps() {
        installed.clear();
        PackageManager pm = getPackageManager();
        Set<String> seen = new HashSet<>();
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent query = new Intent(Intent.ACTION_MAIN);
            query.addCategory(category);
            List<ResolveInfo> found = pm.queryIntentActivities(query, 0);
            for (ResolveInfo info : found) {
                String packageName = info.activityInfo.packageName;
                if (packageName.equals(getPackageName()) || !seen.add(packageName)) continue;
                installed.add(new App(packageName, info.activityInfo.name, info.loadLabel(pm).toString(), info.loadIcon(pm), info.activityInfo.loadBanner(pm)));
            }
        }
        Collections.sort(installed, Comparator.comparing(a -> a.name.toLowerCase()));
    }

    private void loadFavorites() {
        favorites.clear();
        String saved = prefs.getString("favorites", null);
        if (saved != null) {
            for (String value : saved.split("\\n")) if (containsPackage(value) && favorites.size() < MAX_FAVORITES) favorites.add(value);
        } else {
            String[] wanted = {"youtube", "netflix", "play store", "media player", "file manager"};
            for (String needle : wanted) {
                for (App app : installed) {
                    String name = app.name.toLowerCase();
                    if (name.contains(needle) && !favorites.contains(app.pkg)) { favorites.add(app.pkg); break; }
                }
            }
            for (App app : installed) if (favorites.size() < 5 && !favorites.contains(app.pkg)) favorites.add(app.pkg);
            saveFavorites();
        }
    }

    private boolean containsPackage(String pkg) { for (App app : installed) if (app.pkg.equals(pkg)) return true; return false; }
    private App find(String pkg) { for (App app : installed) if (app.pkg.equals(pkg)) return app; return null; }
    private void saveFavorites() { prefs.edit().putString("favorites", String.join("\n", favorites)).apply(); }

    private View buildHome() {
        if (updateNotice != null) hideUpdateNotice();
        if (announcementBar != null) announcementBar.stop();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(58), dp(24), dp(58), dp(6));
        root.setBackgroundColor(Color.TRANSPARENT);

        root.addView(buildTopBar(), new LinearLayout.LayoutParams(-1, dp(72)));
        FrameLayout centre = new FrameLayout(this);
        centre.addView(buildTvWidget(), new FrameLayout.LayoutParams(dp(430), dp(156), Gravity.CENTER));
        root.addView(centre, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout favoritesHeader = new LinearLayout(this);
        favoritesHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Favorite apps", 20, WHITE, Typeface.BOLD);
        favoritesHeader.addView(title, new LinearLayout.LayoutParams(0, -1, 1f));
        root.addView(favoritesHeader, new LinearLayout.LayoutParams(-1, dp(48)));

        ScrollView favoriteScroll = new ScrollView(this);
        favoriteScroll.setHorizontalScrollBarEnabled(false);
        favoriteScroll.setFillViewport(false);
        favoriteRow = new LinearLayout(this);
        favoriteRow.setOrientation(LinearLayout.HORIZONTAL);
        favoriteRow.setGravity(Gravity.TOP | Gravity.START);
        favoriteScroll.addView(favoriteRow, new ScrollView.LayoutParams(-2, -1));
        root.addView(favoriteScroll, new LinearLayout.LayoutParams(-1, dp(140)));
        renderFavorites();
        FrameLayout screen = new FrameLayout(this);
        screen.addView(new GlowBackground(), new FrameLayout.LayoutParams(-1, -1));
        screen.addView(root, new FrameLayout.LayoutParams(-1, -1));
        homeContent = root;
        announcementBar = new AnnouncementBar(this, height ->
                homeContent.setPadding(dp(58), dp(24), dp(58), dp(6) + height));
        screen.addView(announcementBar, new FrameLayout.LayoutParams(-1, dp(24), Gravity.BOTTOM));
        renderAnnouncements();
        homeScreen = screen;
        return screen;
    }

    /** Shows the last announcements that were received, so the bar survives a restart or an outage. */
    private void restoreAnnouncements() {
        String saved = prefs.getString(PREF_ANNOUNCEMENTS, null);
        if (saved == null) return;
        try { announcementFeed = AnnouncementFeed.parse(saved); }
        catch (JSONException e) { prefs.edit().remove(PREF_ANNOUNCEMENTS).apply(); }
    }

    private void renderAnnouncements() {
        if (!announcementsActive || announcementBar == null || announcementFeed == null) return;
        announcementBar.show(announcementFeed, System.currentTimeMillis() + serverClockOffset);
    }

    private void loadAnnouncements() {
        if (!announcementsActive) return;
        updateHandler.removeCallbacks(refreshAnnouncements);
        final int request = ++announcementRequest;
        new Thread(() -> {
            HttpURLConnection connection = null;
            AnnouncementFeed received = null;
            String body = null;
            long serverTime = 0L;
            try {
                URL url = new URL("https://raw.githubusercontent.com/" + DEFAULT_UPDATE_REPO + "/main/announcements.json?time=" + System.currentTimeMillis());
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(8000);
                if (connection.getResponseCode() == HttpURLConnection.HTTP_OK) {
                    serverTime = connection.getDate();
                    StringBuilder text = new StringBuilder();
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                        char[] buffer = new char[4096];
                        int count;
                        while ((count = reader.read(buffer)) != -1) {
                            text.append(buffer, 0, count);
                            if (text.length() > MAX_ANNOUNCEMENT_CHARS) throw new IOException("Announcements are too large");
                        }
                    }
                    body = text.toString();
                    received = AnnouncementFeed.parse(body);
                }
            } catch (Exception ignored) {
                received = null;
            } finally {
                if (connection != null) connection.disconnect();
            }
            final AnnouncementFeed feed = received;
            final String json = body;
            // TV boxes often have a wrong clock, so schedules follow the server's time.
            final long offset = serverTime > 0 ? serverTime - System.currentTimeMillis() : 0L;
            runOnUiThread(() -> {
                if (!announcementsActive || request != announcementRequest) return;
                if (feed != null) {
                    announcementFeed = feed;
                    serverClockOffset = offset;
                    if (!json.equals(prefs.getString(PREF_ANNOUNCEMENTS, null))) prefs.edit().putString(PREF_ANNOUNCEMENTS, json).apply();
                }
                renderAnnouncements();
                updateHandler.postDelayed(refreshAnnouncements, 60000L);
            });
        }, "electrosat-announcements").start();
    }

    private View buildTopBar() {
        FrameLayout bar = new FrameLayout(this);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.electro_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        bar.addView(logo, new FrameLayout.LayoutParams(dp(188), dp(64), Gravity.LEFT | Gravity.CENTER_VERTICAL));

        TextClock clock = new TextClock(this);
        clock.setFormat24Hour("HH:mm");
        clock.setFormat12Hour("h:mm");
        clock.setGravity(Gravity.CENTER);
        clock.setTextColor(WHITE);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 42);
        clock.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        bar.addView(clock, new FrameLayout.LayoutParams(dp(160), dp(64), Gravity.CENTER));

        LinearLayout right = new LinearLayout(this);
        right.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        right.setOrientation(LinearLayout.HORIZONTAL);
        right.setClipChildren(false);
        statusIcons = new LinearLayout(this);
        statusIcons.setGravity(Gravity.CENTER_VERTICAL);
        statusIcons.setOrientation(LinearLayout.HORIZONTAL);
        right.addView(statusIcons, new LinearLayout.LayoutParams(-2, dp(42)));
        refreshStatusIcons();
        right.addView(actionIcon(R.drawable.home_apps, "All apps", this::showAllApps), new LinearLayout.LayoutParams(dp(38), dp(42)));
        ImageView settings = actionIcon(R.drawable.launcher_settings, "Android settings", this::openAndroidSettings);
        LinearLayout.LayoutParams settingsParams = new LinearLayout.LayoutParams(dp(38), dp(42));
        settingsParams.rightMargin = dp(5);
        right.addView(settings, settingsParams);
        right.addView(actionIcon(R.drawable.launcher_tune, "Launcher settings", this::showLauncherSettings), new LinearLayout.LayoutParams(dp(38), dp(42)));
        bar.addView(right, new FrameLayout.LayoutParams(-2, -1, Gravity.RIGHT | Gravity.CENTER_VERTICAL));
        return bar;
    }

    private View buildTvWidget() {
        App selected = find(tvPackage);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setPadding(dp(22), dp(18), dp(22), dp(18));
        content.setBackground(tvWidgetDrawable(false));
        content.setFocusable(true);
        content.setOnFocusChangeListener((view, focused) -> {
            view.setBackground(tvWidgetDrawable(focused));
            view.animate().scaleX(focused ? 1.035f : 1f).scaleY(focused ? 1.035f : 1f).setDuration(170).start();
        });
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.tv_widget);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(58), dp(58));
        iconParams.rightMargin = dp(18);
        content.addView(icon, iconParams);
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        TextView eyebrow = text("YOUR TV", 12, 0xFFE2B970, Typeface.BOLD);
        TextView title = text(selected == null ? "Open TV app" : selected.name, 24, WHITE, Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView detail = text(selected == null ? "Live TV, channels and entertainment" : "Start watching now", 14, 0xFFB7B4AE, Typeface.NORMAL);
        detail.setSingleLine(true);
        detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        copy.addView(eyebrow);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.topMargin = dp(5);
        copy.addView(title, titleParams);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
        detailParams.topMargin = dp(4);
        copy.addView(detail, detailParams);
        content.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
        content.setContentDescription(selected == null ? "Choose a TV app" : "Open " + selected.name);
        content.setOnClickListener(view -> {
            App app = find(tvPackage);
            if (app == null) showTvPicker(); else launch(app);
        });
        content.setOnLongClickListener(view -> { showTvPicker(); return true; });
        return content;
    }

    private void showTvPicker() {
        showAppGrid("SELECT TV APP", "Choose the app this tile should open", installed, selected -> {
            tvPackage = selected.pkg;
            prefs.edit().putString("tv_app", tvPackage).apply();
            setContentView(buildHome());
            launch(selected);
        }, null);
    }

    private GradientDrawable tvWidgetDrawable(boolean focused) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xF0342C21, 0xEE1C1D20, 0xEE141518});
        drawable.setCornerRadius(dp(22));
        drawable.setStroke(dp(focused ? 2 : 1), focused ? 0xFFFFC45A : 0x667A705E);
        return drawable;
    }

    private void openAndroidSettings() {
        try { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        catch (Exception e) { toast("Android settings are unavailable"); }
    }

    private void openDefaultHomeSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        } catch (RuntimeException e) {
            toast("Home app settings are unavailable on this device");
        }
    }

    private void addStatus(LinearLayout row, String kind, String label) {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkCapabilities caps = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
        boolean active;
        if (kind.equals("wifi")) active = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        else if (kind.equals("ethernet")) active = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        else {
            try {
                StorageManager sm = (StorageManager) getSystemService(STORAGE_SERVICE);
                active = false;
                if (sm != null) for (android.os.storage.StorageVolume volume : sm.getStorageVolumes()) if (volume.isRemovable() && Environment.MEDIA_MOUNTED.equals(volume.getState())) active = true;
            } catch (Exception e) { active = false; }
        }
        if (!active) return;
        ImageView icon = new ImageView(this);
        icon.setImageResource(kind.equals("wifi") ? R.drawable.status_wifi : kind.equals("ethernet") ? R.drawable.status_ethernet : R.drawable.status_usb);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setPadding(dp(7), dp(7), dp(7), dp(7));
        icon.setColorFilter(0xFFFFC35A);
        icon.setContentDescription(label + (active ? " connected" : " unavailable"));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(34), dp(36));
        p.rightMargin = dp(8);
        row.addView(icon, p);
    }

    private ImageView actionIcon(int drawable, String description, Runnable action) {
        ImageView icon = new ImageView(this);
        icon.setImageResource(drawable);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setPadding(dp(8), dp(8), dp(8), dp(8));
        icon.setColorFilter(0xFFF1EEE8);
        icon.setContentDescription(description);
        icon.setFocusable(true);
        icon.setBackgroundColor(Color.TRANSPARENT);
        icon.setOnFocusChangeListener((v, focused) -> {
            v.setBackground(focused ? chipDrawable(true) : null);
            v.setAlpha(focused ? 1f : .88f);
        });
        icon.setOnClickListener(v -> action.run());
        return icon;
    }

    private void refreshStatusIcons() {
        if (statusIcons == null) return;
        statusIcons.removeAllViews();
        addStatus(statusIcons, "wifi", "Wi-Fi");
        addStatus(statusIcons, "ethernet", "Ethernet");
        addStatus(statusIcons, "usb", "USB");
    }

    private void renderFavorites() {
        if (favoriteRow == null) return;
        favoriteRow.removeAllViews();
        int screen = Math.round(getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density);
        int cell = Math.min(dp(172), Math.max(dp(72), dp((screen - 84 - 5 * 12) / 6)));
        int tileHeight = favoriteTileHeight(cell);
        for (String pkg : new ArrayList<>(favorites)) {
            App app = find(pkg);
            if (app != null) {
                LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(cell, tileHeight + dp(35));
                cardParams.rightMargin = dp(12);
                favoriteRow.addView(favoriteCard(app, cell), cardParams);
            }
        }
        if (favorites.size() < MAX_FAVORITES) {
            FrameLayout add = addCard(cell, tileHeight);
            LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(cell, tileHeight);
            favoriteRow.addView(add, addParams);
        }
    }

    private int favoriteTileHeight(int width) { return Math.min(dp(100), Math.max(dp(66), Math.round(width * .58f))); }

    private View favoriteCard(App app, int width) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        int tileHeight = favoriteTileHeight(width);
        TextView name = text(app.name, 12, 0xFFECE8E1, Typeface.BOLD);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-1, dp(32));
        nameParams.topMargin = dp(3);
        FrameLayout surface = new FrameLayout(this);
        surface.setFocusable(true);
        surface.setClickable(true);
        surface.setBackground(favoriteTileSurfaceDrawable());
        FrameLayout artworkFrame = new FrameLayout(this);
        GradientDrawable artworkShape = new GradientDrawable();
        artworkShape.setColor(0xFF17181B);
        artworkShape.setCornerRadius(dp(15));
        artworkFrame.setBackground(artworkShape);
        artworkFrame.setClipToOutline(true);
        ImageView artwork = new ImageView(this);
        boolean hasBanner = app.banner != null;
        artwork.setImageDrawable(hasBanner ? app.banner : app.icon);
        artwork.setScaleType(hasBanner ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams artworkParams = hasBanner
                ? new FrameLayout.LayoutParams(-1, -1)
                : new FrameLayout.LayoutParams(Math.min(dp(76), Math.max(dp(54), Math.round(tileHeight * .76f))),
                        Math.min(dp(76), Math.max(dp(54), Math.round(tileHeight * .76f))), Gravity.CENTER);
        artworkFrame.addView(artwork, artworkParams);
        if (hasBanner) {
            View shade = new View(this);
            GradientDrawable tint = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x11000000, 0x22000000, 0x33000000});
            tint.setCornerRadius(dp(15));
            shade.setBackground(tint);
            artworkFrame.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        }
        FrameLayout.LayoutParams artworkFrameParams = new FrameLayout.LayoutParams(-1, -1);
        artworkFrameParams.setMargins(dp(3), dp(3), dp(3), dp(3));
        surface.addView(artworkFrame, artworkFrameParams);
        View focusOutline = addAppFocusOutline(surface, 17);
        surface.setOnFocusChangeListener((v, focus) -> {
            updateAppFocus(v, focusOutline, 17, focus);
            if (hasBanner) {
                View shade = artworkFrame.getChildAt(1);
                if (shade != null) shade.setAlpha(focus ? 0f : 1f);
            }
            name.setVisibility(focus ? View.VISIBLE : View.INVISIBLE);
        });
        surface.setContentDescription(app.name);
        surface.setOnClickListener(v -> launch(app));
        surface.setOnLongClickListener(v -> {
            showFavoriteOptions(app);
            return true;
        });
        item.addView(surface, new LinearLayout.LayoutParams(-1, tileHeight));
        item.addView(name, nameParams);
        return item;
    }

    private FrameLayout addCard(int width, int height) {
        FrameLayout add = new FrameLayout(this);
        add.setFocusable(true);
        add.setClickable(true);
        add.setBackground(favoriteTileSurfaceDrawable());
        LinearLayout inner = new LinearLayout(this);
        inner.setGravity(Gravity.CENTER);
        inner.setOrientation(LinearLayout.HORIZONTAL);
        TextView addLabel = text("ADD APP", 13, 0xFFECE8E1, Typeface.BOLD);
        TextView plus = text("+", 22, 0xFFFFC45A, Typeface.NORMAL);
        plus.setGravity(Gravity.CENTER);
        GradientDrawable plusBg = new GradientDrawable();
        plusBg.setColor(0xFF2B261E); plusBg.setCornerRadius(dp(16)); plusBg.setStroke(dp(1), 0x99795D35);
        plus.setBackground(plusBg);
        LinearLayout.LayoutParams plusParams = new LinearLayout.LayoutParams(dp(30), dp(30));
        plusParams.leftMargin = dp(8);
        inner.addView(addLabel);
        inner.addView(plus, plusParams);
        add.addView(inner, new FrameLayout.LayoutParams(-1, height));
        View outline = addAppFocusOutline(add, 17);
        add.setOnFocusChangeListener((v, focus) -> updateAppFocus(v, outline, 17, focus));
        add.setContentDescription("Add favorite app");
        add.setOnClickListener(v -> chooseFavoriteApp());
        return add;
    }

    private void chooseFavoriteApp() {
        List<App> choices = new ArrayList<>();
        for (App app : installed) if (!favorites.contains(app.pkg)) choices.add(app);
        if (choices.isEmpty()) { toast("No available apps"); return; }
        if (favorites.size() >= MAX_FAVORITES) { toast("All 5 favorite slots are used"); return; }
        showAppGrid("ADD FAVORITE", "Choose an installed app", choices, selected -> {
            favorites.add(selected.pkg);
            saveFavorites();
            renderFavorites();
            favoriteNotice(selected.name + " added");
        }, null);
    }

    private void showLauncherSettings() {
        LinearLayout panel = dialogPanel();
        panel.addView(dialogHeading("SETTINGS", "Personalize Electro-Sat"));
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        addActionRow(rows, "App store", "Download apps selected by Electro-Sat", appStore::show);
        addActionRow(rows, "TV app", find(tvPackage) == null ? "Choose the app opened by the TV tile" : "Change the app opened by the TV tile", this::showTvPicker);
        addActionRow(rows, "System update", "Check the installed version and download updates", () -> checkLatestUpdate(DEFAULT_UPDATE_REPO));
        addActionRow(rows, "Set to default", "Choose Electro-Sat as the default home launcher", this::openDefaultHomeSettings);
        addActionRow(rows, "Favorite apps", favorites.size() + " of " + MAX_FAVORITES + " visible slots in use", this::showAllApps);
        addActionRow(rows, "Contact seller", "WhatsApp · " + SUPPORT_WHATSAPP_NUMBER, this::showSupportContact);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(rows);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        showPanel(panel, dp(650), dp(520));
    }

    private void downloadLatestUpdate(String repo) {
        try {
            DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            if (manager == null) { toast("Android downloads are unavailable"); return; }
            Uri url = Uri.parse("https://github.com/" + repo + "/releases/latest/download/Electro-Sat-Launcher.apk");
            DownloadManager.Request request = new DownloadManager.Request(url)
                    .setTitle("Electro-Sat Launcher update")
                    .setDescription("Downloading the latest APK")
                    .setMimeType("application/vnd.android.package-archive")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,
                            "Electro-Sat-Launcher-update-" + System.currentTimeMillis() + ".apk");
            long downloadId = manager.enqueue(request);
            prefs.edit().putLong(PREF_UPDATE_DOWNLOAD_ID, downloadId).apply();
            showUpdateNotice();
            refreshUpdateNotice(true);
        } catch (RuntimeException e) { toast("Could not start the update download"); }
    }

    private void checkLatestUpdate(String repo) {
        showUpdateNotice();
        if (updateNoticeMessage == null) return;
        updateNoticeMessage.setText("Checking for updates…");
        updateProgress.setIndeterminate(true);
        updateProgress.setVisibility(View.VISIBLE);
        updateActionButton.setVisibility(View.GONE);
        Thread check = new Thread(() -> {
            HttpURLConnection connection = null;
            String latestVersion = null;
            try {
                URL url = new URL("https://api.github.com/repos/" + repo + "/releases/latest");
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                connection.setRequestProperty("Accept", "application/vnd.github+json");
                connection.setRequestProperty("User-Agent", "Electro-Sat-Launcher");
                if (connection.getResponseCode() == HttpURLConnection.HTTP_OK) {
                    StringBuilder body = new StringBuilder();
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()))) {
                        String line;
                        while ((line = reader.readLine()) != null) body.append(line);
                    }
                    latestVersion = new JSONObject(body.toString()).optString("tag_name", "").replaceFirst("^[vV]", "");
                }
            } catch (Exception ignored) {
                latestVersion = null;
            } finally {
                if (connection != null) connection.disconnect();
            }
            final String result = latestVersion;
            runOnUiThread(() -> {
                if (updateNoticeMessage == null) return;
                String currentVersion = getInstalledVersionName();
                updateProgress.setVisibility(View.GONE);
                if (result == null || result.trim().isEmpty()) {
                    updateNoticeMessage.setText("Couldn't check for updates. Try again.");
                    updateActionButton.setText("RETRY");
                    updateActionButton.setVisibility(View.VISIBLE);
                } else if (compareVersions(currentVersion, result) >= 0) {
                    updateNoticeMessage.setText("Version " + currentVersion + " · App is up to date");
                    updateActionButton.setVisibility(View.GONE);
                    updateHandler.removeCallbacks(dismissUpdateNotice);
                    updateHandler.postDelayed(dismissUpdateNotice, 5000L);
                } else {
                    updateNoticeMessage.setText("Version " + result + " available · Starting download…");
                    downloadLatestUpdate(repo);
                }
            });
        }, "electrosat-update-check");
        check.start();
    }

    private String getInstalledVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "unknown";
        }
    }

    int compareVersions(String first, String second) {
        String[] a = first.replaceFirst("^[vV]", "").split("[.-]");
        String[] b = second.replaceFirst("^[vV]", "").split("[.-]");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            long left = i < a.length ? leadingNumber(a[i]) : 0;
            long right = i < b.length ? leadingNumber(b[i]) : 0;
            if (left != right) return Long.compare(left, right);
        }
        return 0;
    }

    private long leadingNumber(String part) {
        int end = 0;
        while (end < part.length() && Character.isDigit(part.charAt(end))) end++;
        try { return end == 0 ? 0 : Long.parseLong(part.substring(0, end)); }
        catch (NumberFormatException e) { return 0; }
    }

    private void restoreUpdateNotice() {
        long downloadId = prefs.getLong(PREF_UPDATE_DOWNLOAD_ID, -1L);
        if (downloadId < 0) {
            hideUpdateNotice();
            return;
        }
        showUpdateNotice();
        refreshUpdateNotice(true);
    }

    private void showUpdateNotice() {
        if (homeScreen == null) return;
        updateHandler.removeCallbacks(dismissUpdateNotice);
        if (updateNotice != null && updateNotice.getParent() == homeScreen) return;

        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(10), dp(12), dp(10));
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xF52A2926, 0xF51A1B1E});
        background.setCornerRadius(dp(18));
        background.setStroke(dp(1), 0xCCB7894B);
        card.setBackground(background);
        card.setElevation(dp(12));

        TextView badge = text("↓", 22, 0xFFFFC45A, Typeface.BOLD);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBackground = new GradientDrawable();
        badgeBackground.setColor(0xFF30271A);
        badgeBackground.setCornerRadius(dp(12));
        badge.setBackground(badgeBackground);
        card.addView(badge, new LinearLayout.LayoutParams(dp(38), dp(38)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("System update", 14, WHITE, Typeface.BOLD);
        updateNoticeMessage = text("Preparing download…", 12, MUTED, Typeface.NORMAL);
        updateNoticeMessage.setSingleLine(true);
        updateNoticeMessage.setEllipsize(android.text.TextUtils.TruncateAt.END);
        copy.addView(title, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(-1, -2);
        messageParams.topMargin = dp(2);
        copy.addView(updateNoticeMessage, messageParams);
        updateProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        updateProgress.setMax(100);
        updateProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFFFFC45A));
        updateProgress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF454448));
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(-1, dp(5));
        progressParams.topMargin = dp(5);
        copy.addView(updateProgress, progressParams);
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, -2, 1f);
        copyParams.leftMargin = dp(12);
        copyParams.rightMargin = dp(12);
        card.addView(copy, copyParams);

        updateActionButton = text("INSTALL", 12, 0xFF181614, Typeface.BOLD);
        updateActionButton.setGravity(Gravity.CENTER);
        updateActionButton.setPadding(dp(13), 0, dp(13), 0);
        updateActionButton.setBackground(updateActionDrawable(false));
        updateActionButton.setFocusable(true);
        updateActionButton.setClickable(true);
        updateActionButton.setVisibility(View.GONE);
        updateActionButton.setContentDescription("Install downloaded launcher update");
        updateActionButton.setOnFocusChangeListener((view, focused) -> view.setBackground(updateActionDrawable(focused)));
        updateActionButton.setOnClickListener(view -> {
            if (updateActionButton.getText().toString().equals("RETRY")) {
                prefs.edit().remove(PREF_UPDATE_DOWNLOAD_ID).apply();
                checkLatestUpdate(DEFAULT_UPDATE_REPO);
            } else {
                installDownloadedUpdate();
            }
        });
        card.addView(updateActionButton, new LinearLayout.LayoutParams(dp(82), dp(40)));

        updateNotice = card;
        FrameLayout.LayoutParams noticeParams = new FrameLayout.LayoutParams(dp(440), dp(72), Gravity.TOP | Gravity.RIGHT);
        noticeParams.topMargin = dp(96);
        noticeParams.rightMargin = dp(40);
        homeScreen.addView(card, noticeParams);
    }

    private GradientDrawable updateActionDrawable(boolean focused) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(focused ? 0xFFFFD278 : 0xFFE9B858);
        drawable.setCornerRadius(dp(12));
        drawable.setStroke(dp(focused ? 2 : 1), focused ? WHITE : 0x66FFE0A2);
        return drawable;
    }

    private void hideUpdateNotice() {
        updateHandler.removeCallbacks(dismissUpdateNotice);
        updateHandler.removeCallbacks(updatePoll);
        if (updateNotice != null && updateNotice.getParent() instanceof FrameLayout) {
            ((FrameLayout) updateNotice.getParent()).removeView(updateNotice);
        }
        updateNotice = null;
        updateNoticeMessage = null;
        updateProgress = null;
        updateActionButton = null;
    }

    private void refreshUpdateNotice(boolean pollAgain) {
        if (prefs == null || updateNoticeMessage == null) return;
        long downloadId = prefs.getLong(PREF_UPDATE_DOWNLOAD_ID, -1L);
        DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        if (downloadId < 0 || manager == null) { hideUpdateNotice(); return; }

        boolean downloading = false;
        try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(downloadId))) {
            if (cursor == null || !cursor.moveToFirst()) {
                updateNoticeMessage.setText("Download unavailable. Try again.");
                updateProgress.setVisibility(View.GONE);
                updateActionButton.setText("RETRY");
                updateActionButton.setVisibility(View.VISIBLE);
                return;
            }
            int status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                updateNoticeMessage.setText("Download complete · ready to install");
                updateProgress.setVisibility(View.GONE);
                updateActionButton.setText("INSTALL");
                updateActionButton.setVisibility(View.VISIBLE);
                if (!updateActionButton.hasFocus()) updateActionButton.requestFocus();
            } else if (status == DownloadManager.STATUS_FAILED) {
                prefs.edit().remove(PREF_UPDATE_DOWNLOAD_ID).apply();
                updateNoticeMessage.setText("Download failed. Try again.");
                updateProgress.setVisibility(View.GONE);
                updateActionButton.setText("RETRY");
                updateActionButton.setVisibility(View.VISIBLE);
            } else {
                downloading = true;
                long total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                long received = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                if (total > 0) {
                    int percent = (int) Math.min(100, (received * 100L) / total);
                    updateProgress.setIndeterminate(false);
                    updateProgress.setProgress(percent);
                    updateNoticeMessage.setText((status == DownloadManager.STATUS_PAUSED ? "Download paused" : "Downloading update") + " · " + percent + "%");
                } else {
                    updateProgress.setIndeterminate(true);
                    updateNoticeMessage.setText(status == DownloadManager.STATUS_PAUSED ? "Waiting for network…" : "Preparing update download…");
                }
                updateProgress.setVisibility(View.VISIBLE);
                updateActionButton.setVisibility(View.GONE);
            }
        } catch (RuntimeException e) {
            updateNoticeMessage.setText("Could not read download status. Try again.");
            updateProgress.setVisibility(View.GONE);
            updateActionButton.setText("RETRY");
            updateActionButton.setVisibility(View.VISIBLE);
        }
        updateHandler.removeCallbacks(updatePoll);
        if (pollAgain && downloading) updateHandler.postDelayed(updatePoll, 650L);
    }

    private void installDownloadedUpdate() {
        long downloadId = prefs.getLong(PREF_UPDATE_DOWNLOAD_ID, -1L);
        DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        Uri apk = manager == null || downloadId < 0 ? null : manager.getUriForDownloadedFile(downloadId);
        if (apk == null) {
            toast("The downloaded update is unavailable");
            refreshUpdateNotice(false);
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
                toast("Allow installs from Electro-Sat Launcher, then press Install again");
            } catch (RuntimeException e) { toast("Allow app installs in Android settings, then press Install again"); }
            return;
        }
        Intent install = new Intent(Intent.ACTION_INSTALL_PACKAGE);
        install.setDataAndType(apk, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        install.putExtra(Intent.EXTRA_RETURN_RESULT, true);
        installingDownloadId = downloadId;
        prefs.edit().remove(PREF_UPDATE_DOWNLOAD_ID).apply();
        updateHandler.removeCallbacks(updatePoll);
        try {
            startActivityForResult(install, REQUEST_INSTALL_UPDATE);
        } catch (RuntimeException e) {
            prefs.edit().putLong(PREF_UPDATE_DOWNLOAD_ID, downloadId).apply();
            installingDownloadId = -1L;
            toast("Android could not open the installer");
            restoreUpdateNotice();
        }
    }

    private void showNotifications() {
        LinearLayout panel = dialogPanel();
        panel.addView(dialogHeading("NOTIFICATIONS", "Short, unobtrusive favorite app notices"));
        addActionRow(panel, "Favorite app notices", prefs.getBoolean("favorite_notices", true) ? "On · Small on-screen messages" : "Off", () -> {
            boolean enabled = !prefs.getBoolean("favorite_notices", true);
            prefs.edit().putBoolean("favorite_notices", enabled).apply();
            toast("Favorite app notices " + (enabled ? "on" : "off"));
        });
        showPanel(panel, dp(560), dp(210));
    }

    private void showSupportContact() {
        LinearLayout panel = dialogPanel();
        panel.addView(dialogHeading("CONTACT SELLER", "Electro-Sat customer support"));
        LinearLayout contact = new LinearLayout(this);
        contact.setGravity(Gravity.CENTER_VERTICAL);
        contact.setPadding(dp(18), dp(12), dp(18), dp(12));
        contact.setBackground(tileDrawable(false));
        TextView whatsappIcon = text("☎", 23, 0xFF62D68A, Typeface.BOLD);
        whatsappIcon.setGravity(Gravity.CENTER);
        GradientDrawable iconBackground = new GradientDrawable();
        iconBackground.setColor(0xFF20352A);
        iconBackground.setCornerRadius(dp(15));
        whatsappIcon.setBackground(iconBackground);
        contact.addView(whatsappIcon, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.addView(text("WhatsApp", 16, WHITE, Typeface.BOLD));
        TextView number = text(SUPPORT_WHATSAPP_NUMBER, 14, MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams numberParams = new LinearLayout.LayoutParams(-1, -2);
        numberParams.topMargin = dp(4);
        details.addView(number, numberParams);
        LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(0, -2, 1f);
        detailsParams.leftMargin = dp(16);
        contact.addView(details, detailsParams);
        contact.setFocusable(false);
        contact.setClickable(false);
        panel.addView(contact, new LinearLayout.LayoutParams(-1, dp(76)));
        showPanel(panel, dp(560), dp(220));
    }

    private void showAllApps() {
        showAppGrid("ALL APPS", installed.size() + " apps • Select to open • Hold to manage favorites", installed, this::launch, app -> {
            if (favorites.contains(app.pkg)) showFavoriteOptions(app);
            else if (favorites.size() >= MAX_FAVORITES) toast("All 5 favorite slots are used");
            else { favorites.add(app.pkg); saveFavorites(); renderFavorites(); toast(app.name + " added to favorites"); }
        });
    }

    private interface AppAction { void run(App app); }

    private void showAppGrid(String title, String subtitle, List<App> apps, AppAction tap, AppAction hold) {
        LinearLayout panel = dialogPanel();
        panel.addView(dialogHeading(title, subtitle));
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Search apps");
        search.setTextColor(WHITE);
        search.setHintTextColor(MUTED);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        search.setPadding(dp(16), 0, dp(16), 0);
        search.setBackground(tileDrawable(false));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, dp(46));
        searchParams.bottomMargin = dp(12);
        panel.addView(search, searchParams);
        ScrollView scroll = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(grid);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        fillAppGrid(grid, apps, tap, hold, "");
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { fillAppGrid(grid, apps, tap, hold, s.toString()); }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });
        showPanel(panel, dp(760), dp(560));
    }

    private void fillAppGrid(LinearLayout grid, List<App> apps, AppAction tap, AppAction hold, String filter) {
        grid.removeAllViews();
        List<App> matches = new ArrayList<>();
        for (App app : apps) if (app.name.toLowerCase().contains(filter.toLowerCase())) matches.add(app);
        for (int i = 0; i < matches.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < Math.min(i + 2, matches.size()); j++) {
                App app = matches.get(j);
                FrameLayout cell = new FrameLayout(this);
                cell.setFocusable(true);
                cell.setClickable(true);
                LinearLayout content = new LinearLayout(this);
                content.setGravity(Gravity.CENTER_VERTICAL);
                content.setPadding(dp(12), dp(8), dp(12), dp(8));
                content.setBackground(appCardSurfaceDrawable());
                ImageView icon = new ImageView(this);
                icon.setImageDrawable(app.icon);
                icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                content.addView(icon, new LinearLayout.LayoutParams(dp(46), dp(46)));
                TextView label = text(app.name, 15, WHITE, Typeface.BOLD);
                label.setSingleLine(true);
                label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1f);
                labelParams.leftMargin = dp(10);
                content.addView(label, labelParams);
                cell.addView(content, new FrameLayout.LayoutParams(-1, -1));
                View outline = addAppFocusOutline(cell, 14);
                cell.setOnFocusChangeListener((v, focus) -> updateAppFocus(v, outline, 14, focus));
                cell.setContentDescription(app.name);
                cell.setOnClickListener(v -> { if (activeDialog != null) activeDialog.dismiss(); tap.run(app); });
                if (hold != null) cell.setOnLongClickListener(v -> { if (activeDialog != null) activeDialog.dismiss(); hold.run(app); return true; });
                LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(0, dp(64), 1f);
                cellParams.setMargins(dp(4), dp(4), dp(4), dp(4));
                row.addView(cell, cellParams);
            }
            row.setClipChildren(false);
            row.setClipToPadding(false);
            grid.addView(row, new LinearLayout.LayoutParams(-1, dp(72)));
        }
        if (matches.isEmpty()) {
            TextView empty = text("No apps match your search", 16, MUTED, Typeface.NORMAL);
            empty.setPadding(dp(12), dp(20), dp(12), dp(20));
            grid.addView(empty);
        }
    }

    private void showFavoriteOptions(App app) {
        boolean isFavorite = favorites.contains(app.pkg);
        LinearLayout panel = dialogPanel();
        panel.addView(favoriteActionHeading(app, isFavorite));
        if (!isFavorite) {
            addCompactActionRow(panel, "Add to favorites", "+", () -> {
                if (favorites.size() >= MAX_FAVORITES) toast("All 5 favorite slots are used");
                else { favorites.add(app.pkg); saveFavorites(); renderFavorites(); favoriteNotice(app.name + " added"); }
            });
        } else {
            addCompactActionRow(panel, "Open app", "▶", () -> launch(app));
            addCompactActionRow(panel, "Change place", "↔", () -> showFavoriteArrange(app));
            addCompactActionRow(panel, "Remove from favorites", "−", () -> {
                favorites.remove(app.pkg);
                saveFavorites();
                renderFavorites();
                favoriteNotice(app.name + " removed");
            });
        }
        showPanel(panel, dp(460), dp(isFavorite ? 290 : 170));
    }

    private void addCompactActionRow(LinearLayout panel, String label, String mark, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), 0, dp(14), 0);
        row.setBackground(tileDrawable(false));
        row.setFocusable(true);
        row.setOnFocusChangeListener((view, focused) -> view.setBackground(tileDrawable(focused)));
        row.setOnClickListener(view -> { if (activeDialog != null) activeDialog.dismiss(); action.run(); });
        TextView glyph = text(mark, 19, 0xFFE4BD7E, Typeface.BOLD);
        glyph.setGravity(Gravity.CENTER);
        GradientDrawable glyphBg = new GradientDrawable();
        glyphBg.setColor(0x332E261B);
        glyphBg.setCornerRadius(dp(10));
        glyph.setBackground(glyphBg);
        row.addView(glyph, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView title = text(label, 15, WHITE, Typeface.BOLD);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1f);
        titleParams.leftMargin = dp(12);
        row.addView(title, titleParams);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(44));
        params.bottomMargin = dp(7);
        panel.addView(row, params);
    }

    private void showFavoriteArrange(App app) {
        int source = favorites.indexOf(app.pkg);
        if (source < 0 || favorites.size() < 2) return;
        LinearLayout panel = dialogPanel();
        panel.addView(dialogHeading("CHANGE PLACE", "Use ← / → to choose a slot, then press OK"));
        LinearLayout slots = new LinearLayout(this);
        slots.setGravity(Gravity.CENTER);
        slots.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < favorites.size(); i++) {
            final int target = i;
            App slotApp = find(favorites.get(i));
            if (slotApp == null) continue;
            LinearLayout slot = new LinearLayout(this);
            slot.setGravity(Gravity.CENTER);
            slot.setOrientation(LinearLayout.VERTICAL);
            slot.setPadding(dp(5), dp(7), dp(5), dp(5));
            slot.setBackground(positionSlotDrawable(false, i == source));
            slot.setFocusable(true);
            slot.setContentDescription(slotApp.name + ", position " + (i + 1) + (i == source ? ", moving app" : ""));
            slot.setOnFocusChangeListener((view, focused) -> {
                view.setBackground(positionSlotDrawable(focused, target == source));
                view.animate().scaleX(focused ? 1.08f : 1f).scaleY(focused ? 1.08f : 1f).setDuration(130).start();
            });
            ImageView image = new ImageView(this);
            image.setImageDrawable(slotApp.icon);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            slot.addView(image, new LinearLayout.LayoutParams(dp(42), dp(42)));
            TextView number = text(String.valueOf(i + 1), 12, target == source ? 0xFFFFC45A : MUTED, Typeface.BOLD);
            number.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams numberParams = new LinearLayout.LayoutParams(-1, dp(17));
            numberParams.topMargin = dp(3);
            slot.addView(number, numberParams);
            slot.setOnClickListener(view -> {
                if (activeDialog != null) activeDialog.dismiss();
                if (target != source) {
                    Collections.swap(favorites, source, target);
                    saveFavorites();
                    renderFavorites();
                    favoriteNotice(app.name + " moved to position " + (target + 1));
                }
            });
            LinearLayout.LayoutParams slotParams = new LinearLayout.LayoutParams(dp(72), dp(78));
            slotParams.leftMargin = dp(4);
            slotParams.rightMargin = dp(4);
            slots.addView(slot, slotParams);
            if (target == source) slot.requestFocus();
        }
        panel.addView(slots, new LinearLayout.LayoutParams(-1, dp(88)));
        showPanel(panel, dp(500), dp(240));
        if (source >= 0 && source < slots.getChildCount()) slots.getChildAt(source).requestFocus();
    }

    private GradientDrawable positionSlotDrawable(boolean focused, boolean source) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                focused || source ? new int[]{0xFF33291A, 0xFF1D1D1D} : new int[]{0xFF242528, 0xFF191A1C});
        drawable.setCornerRadius(dp(13));
        drawable.setStroke(dp(focused ? 2 : 1), focused ? 0xFFFFC45A : source ? 0xFFB7894B : 0x555F6064);
        return drawable;
    }

    private void favoriteNotice(String message) {
        if (prefs.getBoolean("favorite_notices", true)) toast(message);
    }

    private View favoriteActionHeading(App app, boolean isFavorite) {
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setPadding(dp(2), dp(2), dp(2), dp(16));
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(app.icon);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        GradientDrawable iconSurface = new GradientDrawable();
        iconSurface.setColor(0xFF2A2B2E);
        iconSurface.setCornerRadius(dp(12));
        iconSurface.setStroke(dp(1), 0x557E7669);
        icon.setBackground(iconSurface);
        icon.setPadding(dp(8), dp(8), dp(8), dp(8));
        heading.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text(app.name, 19, WHITE, Typeface.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        copy.addView(name);
        TextView hint = text(isFavorite ? "Favorite app" : "App shortcut", 13, MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-1, -2);
        hintParams.topMargin = dp(4);
        copy.addView(hint, hintParams);
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, dp(48), 1f);
        copyParams.leftMargin = dp(14);
        heading.addView(copy, copyParams);
        return heading;
    }

    LinearLayout dialogPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(22), dp(20), dp(22), dp(20));
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF202124, 0xFF151619});
        background.setCornerRadius(dp(20));
        background.setStroke(dp(1), 0xFF80623A);
        panel.setBackground(background);
        return panel;
    }

    View dialogHeading(String title, String subtitle) {
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setPadding(dp(4), dp(2), dp(4), dp(14));
        heading.addView(text(title, 20, WHITE, Typeface.BOLD));
        TextView sub = text(subtitle, 13, MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(-1, -2);
        subParams.topMargin = dp(5);
        heading.addView(sub, subParams);
        return heading;
    }

    private void addActionRow(LinearLayout panel, String title, String subtitle, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(8), dp(16), dp(8));
        row.setBackground(tileDrawable(false));
        row.setFocusable(true);
        row.setOnFocusChangeListener((v, focus) -> v.setBackground(tileDrawable(focus)));
        row.setOnClickListener(v -> { if (activeDialog != null) activeDialog.dismiss(); action.run(); });
        row.addView(text(title, 16, WHITE, Typeface.BOLD));
        TextView detail = text(subtitle, 12, MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
        detailParams.topMargin = dp(3);
        row.addView(detail, detailParams);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, dp(62));
        rowParams.bottomMargin = dp(8);
        panel.addView(row, rowParams);
    }

    void showPanel(View panel, int width, int height) {
        AlertDialog dialog = new AlertDialog.Builder(this).create();
        dialog.setView(panel);
        dialog.setOnDismissListener(d -> { if (activeDialog == dialog) activeDialog = null; });
        dialog.show();
        activeDialog = dialog;
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(Math.min(width, getResources().getDisplayMetrics().widthPixels - dp(48)), Math.min(height, getResources().getDisplayMetrics().heightPixels - dp(48)));
        }
    }

    private void launch(App app) {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
            intent.setComponent(new ComponentName(app.pkg, app.activity));
            startActivity(intent);
        } catch (Exception first) {
            try {
                Intent intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(Intent.CATEGORY_LAUNCHER);
                intent.setComponent(new ComponentName(app.pkg, app.activity));
                startActivity(intent);
            } catch (Exception second) { toast("Could not open " + app.name); }
        }
    }

    /** Opens an app that may have been installed after the app list was read. */
    void launchPackage(String pkg, String name) {
        if (find(pkg) == null) onAppsChanged();
        App app = find(pkg);
        if (app == null) { toast("Could not open " + name); return; }
        if (activeDialog != null) activeDialog.dismiss();
        launch(app);
    }

    void onAppsChanged() {
        loadApps();
        loadFavorites();
        renderFavorites();
    }

    String packageForName(String name) {
        for (App app : installed) if (app.name.equalsIgnoreCase(name)) return app.pkg;
        return null;
    }

    GradientDrawable tileDrawable(boolean focused) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF252629, 0xFF1A1B1E});
        d.setCornerRadius(dp(14));
        d.setStroke(dp(focused ? 2 : 1), focused ? 0xFFDEB16A : 0x555F6064);
        return d;
    }

    private GradientDrawable favoriteTileDrawable(boolean focused) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                focused ? new int[]{0xE13A3021, 0xE11B1A17, 0xE118191D} : new int[]{0xD923252A, 0xD7191A1F, 0xE1121317});
        d.setCornerRadius(dp(17));
        d.setStroke(dp(focused ? 2 : 1), focused ? 0xFFFFC45A : 0x667E7669);
        return d;
    }

    private GradientDrawable favoriteTileSurfaceDrawable() {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF292A2D, 0xFF191A1D});
        d.setCornerRadius(dp(17));
        return d;
    }

    private View addAppFocusOutline(FrameLayout card, int radiusDp) {
        View outline = new View(this);
        outline.setBackground(appFocusOutlineDrawable(radiusDp, false));
        card.addView(outline, new FrameLayout.LayoutParams(-1, -1));
        return outline;
    }

    private void updateAppFocus(View card, View outline, int radiusDp, boolean focused) {
        outline.setBackground(appFocusOutlineDrawable(radiusDp, focused));
        card.setElevation(focused ? dp(8) : 0f);
        card.animate().scaleX(focused ? 1.02f : 1f).scaleY(focused ? 1.02f : 1f).setDuration(140).start();
    }

    private GradientDrawable appFocusOutlineDrawable(int radiusDp, boolean focused) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.TRANSPARENT);
        d.setCornerRadius(dp(radiusDp));
        d.setStroke(dp(focused ? 2 : 1), focused ? 0xFFFFC45A : 0x667E7669);
        return d;
    }

    private GradientDrawable appCardSurfaceDrawable() {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF292A2D, 0xFF191A1D});
        d.setCornerRadius(dp(14));
        return d;
    }

    private GradientDrawable chipDrawable(boolean focused) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(focused ? 0xFF30271A : 0xFF1C1D20);
        d.setCornerRadius(dp(22));
        d.setStroke(dp(focused ? 2 : 1), focused ? 0xFFE0B66F : 0x665E5A52);
        return d;
    }

    TextView text(String value, int size, int color, int style) {
        TextView tv = new TextView(this);
        tv.setText(value);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        tv.setTypeface(Typeface.create("sans-serif", style));
        return tv;
    }

    int dp(int value) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics())); }
    private int dp(float value) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics())); }
    void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }

    private static final class App {
        final String pkg, activity, name;
        final android.graphics.drawable.Drawable icon;
        final android.graphics.drawable.Drawable banner;
        App(String pkg, String activity, String name, android.graphics.drawable.Drawable icon, android.graphics.drawable.Drawable banner) {
            this.pkg = pkg; this.activity = activity; this.name = name; this.icon = icon; this.banner = banner;
        }
    }

    private final class GlowBackground extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        GlowBackground() { super(ElectroSatActivity.this); setWillNotDraw(false); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.drawColor(BASE);
            paint.setShader(new RadialGradient(getWidth() * .73f, getHeight() * .53f, getWidth() * .65f, new int[]{0x553D2A0F, 0x2222190C, 0x000B0B0D}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
            paint.setShader(new RadialGradient(getWidth() * .03f, getHeight() * .88f, getWidth() * .45f, new int[]{0x332D230F, 0x000B0B0D}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
            paint.setShader(null);
        }
    }

}
