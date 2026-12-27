package com.electrosat.launcher;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

/**
 * A second way in, beside EarlyHome: some boxes open their own launcher when they start, whatever the default is. When Electro-Sat is the
 * default it then opens itself, and looks twice more in case the box's launcher came after it.
 */
public final class BootReceiver extends BroadcastReceiver {
    static final String FROM_BOOT = "from_boot";
    private static final String MISSED = "boot_missed";
    /** Set by the launcher once Android has let an attempt through. */
    static boolean opened;
    private static final long[] LOOKS_MS = {0L, 3000L, 5000L};

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action) && !"android.intent.action.QUICKBOOT_POWERON".equals(action)) return;
        if (!ElectroSatActivity.isDefaultHome(context)) return;
        opened = false;
        look(context.getApplicationContext(), goAsync(), 0, false);
    }

    private static void look(Context context, PendingResult result, int step, boolean tried) {
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            // Whoever is already using the launcher, or an app opened from it, is left alone.
            boolean done = ElectroSatActivity.isUsed();
            if (!done && step < LOOKS_MS.length - 1) {
                boolean trying = !ElectroSatActivity.isOnScreen();
                if (trying) open(context);
                look(context, result, step + 1, tried || trying);
                return;
            }
            // The Home button may have brought it up meanwhile, so being on the screen proves nothing.
            if (tried) Language.prefs(context).edit().putBoolean(MISSED, !opened).apply();
            else if (ElectroSatActivity.hasStartedLocked()) Language.prefs(context).edit().remove(MISSED).apply();
            result.finish();
        }, LOOKS_MS[step]);
    }

    private static void open(Context context) {
        try {
            context.startActivity(EarlyHome.home().setClass(context, EarlyHome.activity(context)).putExtra(FROM_BOOT, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) { } // The permission below is then asked for.
    }

    /** Since version 10 Android may stop an app from opening itself, unless it is allowed to show over others. */
    static boolean needsPermission(Context context) {
        // Boxes with little memory do not have this permission at all.
        if (context.getSystemService(ActivityManager.class).isLowRamDevice()) return false;
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && Language.prefs(context).getBoolean(MISSED, false)
                && !Settings.canDrawOverlays(context) && ElectroSatActivity.isDefaultHome(context);
    }
}
