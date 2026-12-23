package com.electrosat.launcher;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

public final class UpdateInstallReceiver extends BroadcastReceiver {
    static final String PREFS = "electro_sat";
    static final String KEY_DOWNLOAD_ID = "update_download_id";
    static final String KEY_PENDING_INSTALL_ID = "pending_update_install";

    @Override public void onReceive(Context context, Intent intent) {
        if (!DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) return;
        long completedId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
        if (completedId < 0) return;

        android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (prefs.getLong(KEY_DOWNLOAD_ID, -1L) != completedId) return;
        DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        Uri apk = manager == null ? null : manager.getUriForDownloadedFile(completedId);
        prefs.edit().remove(KEY_DOWNLOAD_ID).apply();
        if (apk == null) {
            Toast.makeText(context, "Update download failed. Please try again.", Toast.LENGTH_LONG).show();
            return;
        }

        if (Build.VERSION.SDK_INT >= 26 && !context.getPackageManager().canRequestPackageInstalls()) {
            prefs.edit().putLong(KEY_PENDING_INSTALL_ID, completedId).apply();
            Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + context.getPackageName()));
            settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            Toast.makeText(context, "Allow installs from Electro-Sat Launcher, then return to continue.", Toast.LENGTH_LONG).show();
            context.startActivity(settings);
            return;
        }
        launchInstaller(context, completedId);
    }

    static void launchInstaller(Context context, long downloadId) {
        DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        Uri apk = manager == null ? null : manager.getUriForDownloadedFile(downloadId);
        if (apk == null) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_PENDING_INSTALL_ID).apply();
            Toast.makeText(context, "Downloaded update is unavailable.", Toast.LENGTH_LONG).show();
            return;
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_PENDING_INSTALL_ID).apply();
        Intent install = new Intent(Intent.ACTION_INSTALL_PACKAGE);
        install.setDataAndType(apk, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            context.startActivity(install);
        } catch (RuntimeException e) {
            Toast.makeText(context, "Android could not open the installer.", Toast.LENGTH_LONG).show();
        }
    }
}
