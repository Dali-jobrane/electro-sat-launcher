package com.electrosat.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;

import java.util.List;

/**
 * Android chooses the home screen of a start before the storage is unlocked, among the launchers marked
 * direct boot aware. A box whose own launcher is marked (X96Q) therefore shows that one after every start,
 * although Electro-Sat is the default and the Home button opens it.
 *
 * Marking Electro-Sat for everyone would be worse: Android forgets the default as soon as the launchers it
 * can choose from differ from those it saw before, so any unmarked launcher beside a marked default makes it
 * ask again after every start. The marked activity is therefore used only when all the others are marked too.
 */
final class EarlyHome {
    static final String CHOOSE = "choose_home";

    private final boolean on;
    private final boolean needed;
    /** An unmarked launcher that has to go first, or null. */
    final String blocker;
    /** Set when the blocker was installed by someone and can be removed. */
    final boolean removable;

    private EarlyHome(boolean on, boolean needed, String blocker, boolean removable) {
        this.on = on;
        this.needed = needed;
        this.blocker = blocker;
        this.removable = removable;
    }

    boolean isReady() { return !on && needed && blocker == null; }

    boolean isBlocked() { return !on && needed && blocker != null && removable; }

    /** Another launcher was installed since, and Android would ask again after every start. */
    boolean isSpoiled() { return on && blocker != null; }

    static EarlyHome of(Context context) {
        // Before version 10 BootReceiver can simply open the launcher.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !isOn(context)) return new EarlyHome(false, false, null, false);
        PackageManager pm = context.getPackageManager();
        List<ResolveInfo> homes = pm.queryIntentActivities(home(), PackageManager.MATCH_DEFAULT_ONLY
                | PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE);
        boolean needed = false;
        String blocker = null;
        boolean removable = false;
        for (ResolveInfo home : homes) {
            ActivityInfo activity = home.activityInfo;
            if (activity == null || activity.packageName.equals(context.getPackageName())) continue;
            // Android's own empty screen for the first moments has a priority far below zero.
            if (activity.directBootAware) needed |= home.priority >= 0;
            else if (blocker == null || removable) {
                blocker = home.loadLabel(pm).toString().trim();
                removable = (activity.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
            }
        }
        return new EarlyHome(isOn(context), needed, blocker, removable);
    }

    static boolean isOn(Context context) {
        return context.getPackageManager().getComponentEnabledSetting(new ComponentName(context, EarlyHomeActivity.class))
                == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    static Class<?> activity(Context context) { return isOn(context) ? EarlyHomeActivity.class : ElectroSatActivity.class; }

    static Intent home() { return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME); }

    /** Whether going home now shows Android's own question with all the launchers. */
    static boolean willAsk(Context context) {
        ResolveInfo next = context.getPackageManager().resolveActivity(home(), PackageManager.MATCH_DEFAULT_ONLY);
        return next != null && next.activityInfo != null && next.activityInfo.packageName.equals("android");
    }

    /** Opens the launcher under its other name, which then finishes the change. */
    static void change(ElectroSatActivity host) {
        Class<?> other = other(host);
        set(host, other, PackageManager.COMPONENT_ENABLED_STATE_ENABLED);
        host.startActivity(new Intent(host, other).putExtra(CHOOSE, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** With the old name gone nothing is the default any more, so Android asks which home screen to use. */
    static void leaveOther(ElectroSatActivity host) { set(host, other(host), PackageManager.COMPONENT_ENABLED_STATE_DISABLED); }

    private static Class<?> other(ElectroSatActivity host) {
        return host instanceof EarlyHomeActivity ? ElectroSatActivity.class : EarlyHomeActivity.class;
    }

    private static void set(Context context, Class<?> activity, int state) {
        context.getPackageManager().setComponentEnabledSetting(new ComponentName(context, activity), state, PackageManager.DONT_KILL_APP);
    }
}
