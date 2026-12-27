package com.electrosat.launcher;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Environment;
import android.os.StatFs;

import java.io.File;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** How full the TV is, and the apps that can be removed from it. */
final class Storage {
    private static final long GB = 1_000_000_000L;
    private static final long LOW = 1_200_000_000L;

    static final class Space {
        final long free;
        final long total;

        Space(long free, long total) {
            this.free = free;
            this.total = total;
        }

        /** Without room for a few downloads and updates. */
        boolean isLow() { return total > 0 && free < LOW; }

        int usedPercent() { return total <= 0 ? 0 : (int) Math.max(1, Math.min(100, (total - free) * 100 / total)); }
    }

    static final class App {
        final String pkg;
        final String name;
        final Drawable icon;
        final long size;

        App(String pkg, String name, Drawable icon, long size) {
            this.pkg = pkg;
            this.name = name;
            this.icon = icon;
            this.size = size;
        }
    }

    private Storage() { }

    /** The part of the memory in which apps are installed. */
    static Space space() {
        try {
            StatFs disk = new StatFs(Environment.getDataDirectory().getPath());
            return new Space(disk.getAvailableBytes(), disk.getTotalBytes());
        } catch (RuntimeException e) { return new Space(0L, 0L); }
    }

    /** Apps that did not come with the system, largest first. Called from a background thread. */
    static List<App> removable(Context context) {
        PackageManager pm = context.getPackageManager();
        List<App> apps = new ArrayList<>();
        for (ApplicationInfo info : pm.getInstalledApplications(0)) {
            if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || info.packageName.equals(context.getPackageName())) continue;
            // Parts of Android that updated themselves have nothing to open, and nobody would know what they are.
            if (pm.getLeanbackLaunchIntentForPackage(info.packageName) == null && pm.getLaunchIntentForPackage(info.packageName) == null) continue;
            try { apps.add(new App(info.packageName, info.loadLabel(pm).toString().replaceAll("\\s+", " ").trim(), info.loadIcon(pm), size(info))); }
            catch (RuntimeException ignored) { } // Removed while it was being read.
        }
        Collator order = Collator.getInstance();
        apps.sort((a, b) -> a.size != b.size ? Long.compare(b.size, a.size) : order.compare(a.name, b.name));
        return apps;
    }

    /** The app's own files. Android keeps the size of its data for apps with a special permission. */
    private static long size(ApplicationInfo info) {
        long size = info.sourceDir == null ? 0L : new File(info.sourceDir).length();
        if (info.splitSourceDirs != null) for (String part : info.splitSourceDirs) size += new File(part).length();
        File[] libraries = info.nativeLibraryDir == null ? null : new File(info.nativeLibraryDir).listFiles();
        if (libraries != null) for (File library : libraries) size += library.length();
        return size;
    }

    static String size(Context context, long bytes) {
        if (bytes >= GB) {
            String value = String.format(Locale.ROOT, "%.1f", bytes / (double) GB);
            if (context.getString(R.string.language_code).equals("fr")) value = value.replace('.', ',');
            return context.getString(R.string.size_gb, value);
        }
        return context.getString(R.string.size_mb, String.valueOf(bytes <= 0 ? 0 : Math.max(1, Math.round(bytes / 1e6))));
    }
}
