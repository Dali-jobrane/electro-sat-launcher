package com.electrosat.launcher;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The few things worth changing, each with its current value beside it. */
final class SettingsPage extends Page {
    private TextView language;
    private TextView tv;
    private TextView home;
    private TextView update;
    private TextView storage;

    SettingsPage(ElectroSatActivity host) {
        super(host, R.string.settings, R.string.settings_info);
    }

    @Override void fill() {
        language = row(R.drawable.ic_language, host.getString(R.string.language), null, host::chooseLanguage);
        tv = row(R.drawable.ic_tv, host.getString(R.string.tv_app), null, host::pickTvApp);
        home = row(R.drawable.ic_home, host.getString(R.string.default_home), host.getString(R.string.default_info), host::becomeHome);
        storage = row(R.drawable.ic_disk, host.getString(R.string.storage), host.getString(R.string.storage_hint), host::openStorage);
        update = row(R.drawable.ic_update, host.getString(R.string.updates), host.getString(R.string.version, host.updater().installedVersion()), host.updater()::act);
        refresh();
    }

    private TextView row(int icon, String label, String detail, Runnable action) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.u(20), 0, Ui.u(20), 0);
        row.setBackground(Ui.shape(Ui.SURFACE, 14));
        row.setFocusable(true);
        row.setClickable(true);
        row.setOnFocusChangeListener((v, focused) -> Ui.focus(v, focused, 14, 1.012f));
        row.setOnClickListener(v -> action.run());
        row.addView(Ui.icon(host, icon, Ui.SIGNAL), new LinearLayout.LayoutParams(Ui.u(26), Ui.u(26)));
        LinearLayout copy = new LinearLayout(host);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(Ui.line(host, label, 17, Ui.CREAM, true));
        if (detail != null) {
            TextView under = Ui.line(host, detail, 13, Ui.SOFT, false);
            under.setPadding(0, Ui.u(5), 0, 0);
            copy.addView(under);
        }
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, -2, 1f);
        copyParams.setMarginStart(Ui.u(18));
        row.addView(copy, copyParams);
        TextView value = Ui.line(host, "", 15, Ui.CREAM, false);
        value.setMaxWidth(Ui.u(330));
        LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(-2, -2);
        valueParams.setMarginStart(Ui.u(16));
        row.addView(value, valueParams);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Ui.u(66));
        params.bottomMargin = Ui.u(10);
        body.addView(row, params);
        return value;
    }

    void refresh() {
        if (language == null) return;
        language.setText(Language.name(host, Language.code(host)));
        AppInfo app = host.library().tvApp();
        tv.setText(app == null ? host.getString(R.string.not_chosen) : app.name);
        EarlyHome early = EarlyHome.of(host);
        boolean unfinished = host.isDefaultHome() && (early.isReady() || early.isBlocked() || BootReceiver.needsPermission(host));
        home.setText(unfinished ? R.string.boot_finish : host.isDefaultHome() ? R.string.default_yes : R.string.default_no);
        home.setTextColor(host.isDefaultHome() && !unfinished ? Ui.CREAM : Ui.SIGNAL);
        Storage.Space space = Storage.space();
        storage.setText(host.getString(space.isLow() ? R.string.storage_only : R.string.storage_free, Storage.size(host, space.free)));
        storage.setTextColor(space.isLow() ? Ui.ALERT : Ui.CREAM);
        Updater updater = host.updater();
        String text;
        switch (updater.status()) {
            case CHECKING: text = host.getString(R.string.checking); break;
            case CURRENT: text = host.getString(R.string.up_to_date); break;
            case AVAILABLE: text = host.getString(R.string.get_update, updater.available()); break;
            case DOWNLOADING: text = host.getString(R.string.downloading, updater.percent()); break;
            case READY: text = host.getString(R.string.install_update); break;
            case FAILED: text = host.getString(R.string.update_failed); break;
            default: text = host.getString(R.string.check_update); break;
        }
        update.setText(text);
        boolean call = updater.status() == Updater.Status.AVAILABLE || updater.status() == Updater.Status.READY || updater.status() == Updater.Status.FAILED;
        update.setTextColor(call ? Ui.SIGNAL : Ui.CREAM);
    }

    @Override void onResume() { refresh(); }

    @Override void onAppsChanged() { refresh(); }
}
