package com.electrosat.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Installed apps, the home screen's favourites and the TV app. Used from the main thread. */
final class AppLibrary {
    static final int MAX_FAVORITES = 12;
    private static final String PREF_FAVORITES = "favorites";
    private static final String PREF_TV = "tv_app";

    private final Context context;
    private final SharedPreferences prefs;
    private final Runnable onChange;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    /** Artwork is kept while an app's version stays the same, so a refresh costs almost nothing. */
    private final Map<String, AppInfo> cache = new HashMap<>();
    private final List<String> favorites = new ArrayList<>();
    private List<AppInfo> apps = new ArrayList<>();
    private String tvPackage;
    private boolean loaded;

    AppLibrary(Context context, Runnable onChange) {
        this.context = context;
        this.onChange = onChange;
        prefs = Language.prefs(context);
        tvPackage = prefs.getString(PREF_TV, null);
        String saved = prefs.getString(PREF_FAVORITES, null);
        if (saved != null && !saved.isEmpty()) favorites.addAll(Arrays.asList(saved.split("\n")));
    }

    void close() { worker.shutdownNow(); }

    void reload() {
        if (worker.isShutdown()) return;
        worker.execute(() -> {
            List<AppInfo> found = scan();
            main.post(() -> {
                boolean same = loaded && found.equals(apps);
                apps = found;
                loaded = true;
                if (prefs.getString(PREF_FAVORITES, null) == null) chooseFirstFavorites();
                if (!same) onChange.run();
            });
        });
    }

    private List<AppInfo> scan() {
        PackageManager pm = context.getPackageManager();
        List<AppInfo> found = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo info : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), 0)) {
                String pkg = info.activityInfo.packageName;
                if (pkg.equals(context.getPackageName()) || !seen.add(pkg)) continue;
                String key = pkg + '/' + info.activityInfo.name + '/' + updated(pm, pkg);
                AppInfo app = cache.get(key);
                if (app == null) {
                    try {
                        Drawable banner = info.activityInfo.loadBanner(pm);
                        if (banner == null) banner = info.activityInfo.applicationInfo.loadBanner(pm);
                        app = new AppInfo(pkg, info.activityInfo.name, info.loadLabel(pm).toString().trim(), info.loadIcon(pm), banner);
                    } catch (RuntimeException e) { continue; } // Removed while it was being read.
                    cache.put(key, app);
                }
                found.add(app);
            }
        }
        Collator order = Collator.getInstance();
        order.setStrength(Collator.PRIMARY);
        found.sort((a, b) -> order.compare(a.name, b.name));
        return found;
    }

    private static long updated(PackageManager pm, String pkg) {
        try {
            PackageInfo info = pm.getPackageInfo(pkg, 0);
            return info.lastUpdateTime;
        } catch (PackageManager.NameNotFoundException e) { return 0L; }
    }

    private void chooseFirstFavorites() {
        for (String wanted : new String[]{"youtube", "netflix", "play store", "media player", "file manager"}) {
            for (AppInfo app : apps) {
                if (app.name.toLowerCase().contains(wanted) && !favorites.contains(app.pkg)) {
                    favorites.add(app.pkg);
                    break;
                }
            }
        }
        for (AppInfo app : apps) if (favorites.size() < 5 && !favorites.contains(app.pkg)) favorites.add(app.pkg);
        if (loaded && !apps.isEmpty()) save();
    }

    boolean isLoaded() { return loaded; }

    List<AppInfo> all() { return apps; }

    AppInfo find(String pkg) {
        for (AppInfo app : apps) if (app.pkg.equals(pkg)) return app;
        return null;
    }

    AppInfo findByName(String name) {
        for (AppInfo app : apps) if (app.name.equalsIgnoreCase(name)) return app;
        return null;
    }

    AppInfo tvApp() { return tvPackage == null ? null : find(tvPackage); }

    void setTvApp(AppInfo app) {
        tvPackage = app.pkg;
        prefs.edit().putString(PREF_TV, app.pkg).apply();
        onChange.run();
    }

    /** Favourites that are installed now. Others keep their place in case their app returns. */
    List<AppInfo> favorites() {
        List<AppInfo> shown = new ArrayList<>();
        for (String pkg : favorites) {
            AppInfo app = find(pkg);
            if (app != null) shown.add(app);
        }
        return shown;
    }

    boolean isFavorite(AppInfo app) { return favorites.contains(app.pkg); }

    boolean addFavorite(AppInfo app) {
        if (favorites.contains(app.pkg)) return true;
        if (favorites().size() >= MAX_FAVORITES) return false;
        favorites.add(app.pkg);
        save();
        onChange.run();
        return true;
    }

    void removeFavorite(AppInfo app) {
        if (!favorites.remove(app.pkg)) return;
        save();
        onChange.run();
    }

    /** Swaps with the next installed favourite on that side. Returns false at the end of the row. */
    boolean moveFavorite(AppInfo app, int step) {
        List<AppInfo> shown = favorites();
        int target = shown.indexOf(app) + step;
        if (target < 0 || target >= shown.size()) return false;
        int from = favorites.indexOf(app.pkg);
        int to = favorites.indexOf(shown.get(target).pkg);
        favorites.set(from, favorites.get(to));
        favorites.set(to, app.pkg);
        save();
        return true;
    }

    private void save() { prefs.edit().putString(PREF_FAVORITES, String.join("\n", favorites)).apply(); }

    boolean launch(AppInfo app) {
        try {
            context.startActivity(new Intent(Intent.ACTION_MAIN)
                    .setComponent(new ComponentName(app.pkg, app.activity))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            return true;
        } catch (RuntimeException e) {
            PackageManager pm = context.getPackageManager();
            Intent other = pm.getLeanbackLaunchIntentForPackage(app.pkg);
            if (other == null) other = pm.getLaunchIntentForPackage(app.pkg);
            if (other == null) return false;
            try {
                context.startActivity(other.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (RuntimeException failed) { return false; }
        }
    }
}
