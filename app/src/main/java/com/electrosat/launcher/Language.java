package com.electrosat.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.UserManager;

import java.util.Locale;

/** The launcher's own language choice; an empty code follows the TV. */
final class Language {
    static final String[] CODES = {"", "ar", "fr", "en"};
    private static final String PREF = "language";

    private Language() { }

    /** In the first moments after a start nothing that was saved can be read yet. */
    static boolean isStorageReady(Context context) {
        UserManager user = context.getSystemService(UserManager.class);
        return user == null || user.isUserUnlocked();
    }

    static SharedPreferences prefs(Context context) { return context.getSharedPreferences("electro_sat", Context.MODE_PRIVATE); }

    static String code(Context context) { return prefs(context).getString(PREF, ""); }

    static void choose(Context context, String code) { prefs(context).edit().putString(PREF, code).apply(); }

    static Context wrap(Context base) {
        String code = isStorageReady(base) ? code(base) : "";
        if (code.isEmpty()) {
            Locale.setDefault(Resources.getSystem().getConfiguration().getLocales().get(0));
            return base;
        }
        // Tunisian Arabic keeps the 0-9 digits people there use.
        Locale locale = code.equals("ar") ? new Locale("ar", "TN") : new Locale(code);
        Locale.setDefault(locale); // The clock and the date read this one.
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.setLocale(locale);
        config.setLayoutDirection(locale);
        return base.createConfigurationContext(config);
    }

    static String name(Context context, String code) {
        switch (code) {
            case "ar": return "العربية";
            case "fr": return "Français";
            case "en": return "English";
            default: return context.getString(R.string.language_auto);
        }
    }
}
