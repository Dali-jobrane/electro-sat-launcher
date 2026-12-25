package com.electrosat.launcher;

import android.app.DownloadManager;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

/** Hands a downloaded APK to Android, which always asks the viewer to confirm. */
final class Installer {
    private Installer() { }

    /** Returns false when the downloaded file is gone. */
    static boolean open(ElectroSatActivity host, DownloadManager downloads, long id) {
        Uri apk = downloads == null || id < 0 ? null : downloads.getUriForDownloadedFile(id);
        if (apk == null) return false;
        try {
            if (!host.getPackageManager().canRequestPackageInstalls()) {
                host.say(host.getString(R.string.allow_installs));
                host.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + host.getPackageName())));
            } else {
                host.startActivity(new Intent(Intent.ACTION_INSTALL_PACKAGE)
                        .setDataAndType(apk, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            }
        } catch (RuntimeException e) { host.say(host.getString(R.string.unavailable)); }
        return true;
    }

    @SuppressWarnings("deprecation")
    static long versionCode(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    static int compareVersions(String first, String second) {
        String[] a = first.replaceFirst("^[vV]", "").split("[.-]");
        String[] b = second.replaceFirst("^[vV]", "").split("[.-]");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            long left = i < a.length ? number(a[i]) : 0;
            long right = i < b.length ? number(b[i]) : 0;
            if (left != right) return Long.compare(left, right);
        }
        return 0;
    }

    private static long number(String part) {
        int end = 0;
        while (end < part.length() && end < 15 && Character.isDigit(part.charAt(end))) end++;
        return end == 0 ? 0 : Long.parseLong(part.substring(0, end));
    }
}
