package com.electrosat.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;

import java.util.List;

/** The launcher. It owns the parts and decides which one the remote is talking to. */
public final class ElectroSatActivity extends Activity {
    private static final String REPO = "Dali-jobrane/electro-sat-launcher";
    /** Set while the screen is rebuilt in another language, to come back to the same place. */
    private static boolean returnToSettings;

    private AppLibrary library;
    private Home home;
    private Layers layers;
    private StoreEngine store;
    private Updater updater;
    private LiveFile<AnnouncementFeed> announcements;
    private LiveFile<List<Contact>> contacts;
    private DeviceStatus device;
    private Toast message;
    private int releasedKey = -1;

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(Language.wrap(base)); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Ui.prepare(this);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        hideBars();

        LiveRepo repo = new LiveRepo(REPO);
        library = new AppLibrary(this, this::onAppsChanged);
        updater = new Updater(this, REPO, this::onUpdateChanged);
        store = new StoreEngine(this, repo);
        home = new Home(this, library);
        layers = new Layers(this, home, home::focusFirst);
        layers.setLayoutDirection(getResources().getConfiguration().getLayoutDirection());
        announcements = new LiveFile<>(Language.prefs(this), "announcements_json", repo, "announcements.json", AnnouncementFeed::parse, home.ticker::show);
        contacts = new LiveFile<>(Language.prefs(this), "contact_json", repo, "contact.json", Contact::parse, this::onContactsChanged);
        device = new DeviceStatus(this, home::showStatus, library::reload);
        setContentView(layers);
        home.render();
        home.focusTv();
        onUpdateChanged();
        if (returnToSettings) {
            returnToSettings = false;
            openSettings();
        }
    }

    @Override protected void onStart() {
        super.onStart();
        device.start();
        library.reload();
    }

    @Override protected void onResume() {
        super.onResume();
        hideBars();
        announcements.onResume();
        contacts.onResume();
        store.onResume();
        updater.onResume();
        for (Layer layer : layers.all()) layer.onResume();
    }

    @Override protected void onPause() {
        for (Layer layer : layers.all()) layer.onPause();
        home.stopMoving();
        announcements.onPause();
        home.ticker.stop();
        contacts.onPause();
        store.onPause();
        updater.onPause();
        super.onPause();
    }

    @Override protected void onStop() {
        device.stop();
        super.onStop();
    }

    @Override protected void onDestroy() {
        store.close();
        announcements.close();
        contacts.close();
        library.close();
        super.onDestroy();
    }

    /** The Home button while the launcher is already open. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!intent.hasCategory(Intent.CATEGORY_HOME)) return;
        layers.closeAll();
        home.focusTv();
    }

    @SuppressWarnings("deprecation")
    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    /* ---------- the remote ---------- */

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_UP && code == releasedKey) {
            releasedKey = -1; // The key that ended a move must not also open the app.
            return true;
        }
        if (home != null && home.isMoving() && code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN
                && code != KeyEvent.KEYCODE_VOLUME_MUTE) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && (event.getRepeatCount() == 0 || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                home.movingKey(code);
                if (!home.isMoving()) releasedKey = code;
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_MENU && event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            View focused = getCurrentFocus();
            if (focused != null && focused.performLongClick()) return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (back()) return;
        if (isDefaultHome()) home.focusTv(); else super.onBackPressed();
    }

    boolean back() { return layers.back(); }

    /* ---------- places ---------- */

    void openApps() { layers.open(new AppsPage(this, AppsPage.Purpose.OPEN)); }

    void pickTvApp() { layers.open(new AppsPage(this, AppsPage.Purpose.TV)); }

    void pickFavorite() { layers.open(new AppsPage(this, AppsPage.Purpose.FAVORITE)); }

    void openStore() { layers.open(new StorePage(this, store)); }

    void openSettings() { layers.open(new SettingsPage(this, false)); }

    void openUpdate() { layers.open(new SettingsPage(this, true)); }

    void openContact() { layers.open(new ContactPage(this)); }

    List<Contact> contacts() { return contacts.value() == null ? Contact.FIRST : contacts.value(); }

    private void onContactsChanged(List<Contact> list) {
        home.showContact(!list.isEmpty());
        for (Layer layer : layers.all()) if (layer instanceof ContactPage) ((ContactPage) layer).fill();
    }

    void openOptions(AppInfo app, boolean isTv) {
        boolean favorite = library.isFavorite(app);
        Sheet sheet = new Sheet(this, app.name, Tile.copy(app.icon));
        sheet.add(R.drawable.ic_open, getString(R.string.open), false, () -> launch(app));
        if (isTv) sheet.add(R.drawable.ic_tv, getString(R.string.change_tv), false, this::pickTvApp);
        else {
            if (favorite && layers.isHome() && library.favorites().size() > 1) sheet.add(R.drawable.ic_move, getString(R.string.move), false, () -> home.startMoving(app));
            if (favorite) sheet.add(R.drawable.ic_remove, getString(R.string.remove), false, () -> library.removeFavorite(app));
            else sheet.add(R.drawable.ic_add, getString(R.string.add), false, () -> {
                if (!library.addFavorite(app)) say(getString(R.string.home_full, AppLibrary.MAX_FAVORITES));
            });
            if (library.tvApp() != app) sheet.add(R.drawable.ic_tv, getString(R.string.use_tv), false, () -> library.setTvApp(app));
        }
        sheet.add(R.drawable.ic_info, getString(R.string.app_info), false,
                () -> start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.pkg))));
        if (canUninstall(app)) sheet.add(R.drawable.ic_delete, getString(R.string.uninstall), false,
                () -> start(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.pkg))));
        layers.open(sheet);
    }

    private boolean canUninstall(AppInfo app) {
        try { return (getPackageManager().getApplicationInfo(app.pkg, 0).flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    void chooseLanguage() {
        Sheet sheet = new Sheet(this, getString(R.string.language), null);
        String current = Language.code(this);
        for (String code : Language.CODES) {
            sheet.add(R.drawable.ic_language, Language.name(this, code), code.equals(current), () -> {
                if (code.equals(current)) return;
                Language.choose(this, code);
                returnToSettings = true;
                recreate();
            });
        }
        layers.open(sheet);
    }

    void openTvSettings() { start(new Intent(Settings.ACTION_SETTINGS)); }

    void openHomeSettings() { start(new Intent(Settings.ACTION_HOME_SETTINGS)); }

    private void start(Intent intent) {
        try { startActivity(intent); } catch (RuntimeException e) { say(getString(R.string.unavailable)); }
    }

    boolean isDefaultHome() {
        ResolveInfo info = getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        return info != null && info.activityInfo != null && getPackageName().equals(info.activityInfo.packageName);
    }

    /* ---------- shared with the parts ---------- */

    AppLibrary library() { return library; }

    Updater updater() { return updater; }

    View root() { return layers; }

    boolean isHomeShown() { return layers != null && layers.isHome(); }

    void launch(AppInfo app) { if (!library.launch(app)) say(getString(R.string.cannot_open, app.name)); }

    void launchPackage(String pkg, String name) {
        AppInfo app = library.find(pkg);
        if (app != null) { launch(app); return; }
        // Installed a moment ago, before the list was read again.
        Intent intent = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if (intent == null) intent = getPackageManager().getLaunchIntentForPackage(pkg);
        if (intent == null) say(getString(R.string.cannot_open, name)); else start(intent);
    }

    void say(String text) {
        if (message != null) message.cancel();
        message = Toast.makeText(this, text, Toast.LENGTH_LONG);
        message.show();
    }

    private void onAppsChanged() {
        if (home == null || layers == null) return;
        home.render();
        for (Layer layer : layers.all()) layer.onAppsChanged();
    }

    private void onUpdateChanged() {
        if (home == null || layers == null) return;
        home.showUpdate(updater.available());
        for (Layer layer : layers.all()) if (layer instanceof SettingsPage) ((SettingsPage) layer).refresh();
    }
}
