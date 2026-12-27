package com.electrosat.launcher;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.BidiFormatter;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** The launcher. It owns the parts and decides which one the remote is talking to. */
public class ElectroSatActivity extends Activity {
    private static final String REPO = "Dali-jobrane/electro-sat-launcher";
    private static final int ASK_HOME = 1;
    private static final String HOME_ASKED = "home_asked";
    private static final String HOME_BLOCKED = "home_blocked";
    private static final String BOOT_ASKED = "boot_asked";
    private static final String EARLY_ASKED = "early_asked";
    /** Set while the screen is rebuilt in another language, to come back to the same place. */
    private static boolean returnToSettings;
    /** What the start of the box has to know: whether the launcher is showing, and whether someone has touched it. */
    private static boolean onScreen;
    private static boolean used;
    private static boolean startedLocked;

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
    private long askedAt;
    private boolean resumed;
    /** The box has just started and its storage is still locked: only the logo is shown. */
    private boolean waiting;
    private final Handler starting = new Handler(Looper.getMainLooper());

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(Language.wrap(base)); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        waiting = !Language.isStorageReady(this);
        if (waiting) {
            startedLocked = true;
            showLogo();
            starting.post(this::waitForStorage);
            return;
        }
        if (getIntent().getBooleanExtra(BootReceiver.FROM_BOOT, false)) BootReceiver.opened = true;
        Ui.prepare(this);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        hideBars();

        LiveRepo repo = new LiveRepo(REPO);
        library = new AppLibrary(this, this::onAppsChanged);
        updater = new Updater(this, REPO, repo, this::onUpdateChanged);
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
        onStoreChanged();
        if (returnToSettings) {
            returnToSettings = false;
            openSettings();
        }
    }

    private void showLogo() {
        Ui.prepare(this);
        hideBars();
        FrameLayout screen = new FrameLayout(this);
        screen.setBackgroundColor(Ui.NIGHT);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        screen.addView(logo, new FrameLayout.LayoutParams(Ui.u(280), Ui.u(96), Gravity.CENTER));
        setContentView(screen);
    }

    private void waitForStorage() {
        if (isFinishing() || isDestroyed()) return;
        if (!Language.isStorageReady(this)) {
            starting.postDelayed(this::waitForStorage, 200L);
        } else if (isDefaultHome()) {
            recreate();
        } else {
            // Chosen only because the real home screen could not start yet.
            start(EarlyHome.home().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        }
    }

    static boolean hasStartedLocked() { return startedLocked; }

    @Override protected void onStart() {
        super.onStart();
        if (waiting) return;
        device.start();
        library.reload();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        onScreen = true;
        if (waiting) return;
        hideBars();
        announcements.onResume();
        contacts.onResume();
        store.onResume();
        updater.onResume();
        for (Layer layer : layers.all()) layer.onResume();
        onStoreChanged();
        if (getIntent().getBooleanExtra(EarlyHome.CHOOSE, false)) {
            chooseHome();
            return;
        }
        checkDefaultHome();
        tellAboutUpdate();
    }

    @Override protected void onPause() {
        resumed = false;
        onScreen = false;
        if (waiting) { super.onPause(); return; }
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
        if (!waiting) device.stop();
        super.onStop();
    }

    @Override protected void onDestroy() {
        starting.removeCallbacksAndMessages(null);
        if (!waiting) {
            store.close();
            announcements.close();
            contacts.close();
            library.close();
        }
        super.onDestroy();
    }

    static boolean isOnScreen() { return onScreen; }

    static boolean isUsed() { return used; }

    @Override public void onUserInteraction() {
        super.onUserInteraction();
        used = true;
    }

    /** The Home button while the launcher is already open. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getBooleanExtra(BootReceiver.FROM_BOOT, false)) {
            BootReceiver.opened = true;
            return;
        }
        if (waiting || !intent.hasCategory(Intent.CATEGORY_HOME)) return;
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
        if (event.getAction() == KeyEvent.ACTION_DOWN && layers != null && layers.top() != null && layers.top().onKey(code)) return true;
        if (code == KeyEvent.KEYCODE_MENU && event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            View focused = getCurrentFocus();
            if (focused != null && focused.performLongClick()) return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (waiting) return;
        if (back()) return;
        if (isDefaultHome()) home.focusTv(); else super.onBackPressed();
    }

    boolean back() { return layers.back(); }

    /* ---------- places ---------- */

    void openApps() { layers.open(new AppsPage(this, AppsPage.Purpose.OPEN)); }

    void pickTvApp() { layers.open(new AppsPage(this, AppsPage.Purpose.TV)); }

    void pickFavorite() { layers.open(new AppsPage(this, AppsPage.Purpose.FAVORITE)); }

    void openStore() { layers.open(new StorePage(this, store)); }

    void openCode(StorePage from) { layers.open(new CodePage(this, store, from)); }

    void openSettings() { layers.open(new SettingsPage(this)); }

    void openUpdate() { layers.open(new UpdateNotice(this, false)); }

    void openStorage() { layers.open(new StoragePage(this)); }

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

    /* ---------- being the TV's home screen ---------- */

    /** The button stays on the home screen until this is done. The question itself is asked only once. */
    private void checkDefaultHome() {
        SharedPreferences prefs = Language.prefs(this);
        boolean wanted = !isDefaultHome() && !prefs.getBoolean(HOME_BLOCKED, false);
        home.showBecomeHome(wanted);
        if (layers.isHome() && EarlyHome.isOn(this) && EarlyHome.of(this).isSpoiled()) {
            EarlyHome.change(this);
            return;
        }
        if (!wanted && layers.isHome() && !prefs.getBoolean(EARLY_ASKED, false)) {
            EarlyHome early = EarlyHome.of(this);
            if (early.isReady() || early.isBlocked()) {
                prefs.edit().putBoolean(EARLY_ASKED, true).apply();
                offerEarlyHome(early);
                return;
            }
        }
        if (!wanted && layers.isHome() && BootReceiver.needsPermission(this) && !prefs.getBoolean(BOOT_ASKED, false)) askAboutBoot(prefs);
        if (!wanted || !layers.isHome() || prefs.getBoolean(HOME_ASKED, false)) return;
        prefs.edit().putBoolean(HOME_ASKED, true).apply();
        layers.open(new Sheet(this, getString(R.string.home_ask_title), null).explain(getString(R.string.home_ask_text))
                .add(R.drawable.ic_home, getString(R.string.home_ask_yes), true, this::becomeHome)
                .add(R.drawable.ic_later, getString(R.string.home_ask_later), false, () -> { }));
    }

    /** For boxes that show their own launcher first after every start. */
    private void offerEarlyHome(EarlyHome early) {
        if (early.isReady()) {
            layers.open(new Sheet(this, getString(R.string.early_title), null).explain(getString(R.string.early_text))
                    .add(R.drawable.ic_home, getString(R.string.early_yes), true, () -> EarlyHome.change(this))
                    .add(R.drawable.ic_later, getString(R.string.home_ask_later), false, () -> { }));
        } else {
            layers.open(new Sheet(this, getString(R.string.early_title), null).explain(getString(R.string.early_blocked, plain(early.blocker)))
                    .add(R.drawable.ic_disk, getString(R.string.storage), true, this::openStorage)
                    .add(R.drawable.ic_later, getString(R.string.home_ask_later), false, () -> { }));
        }
    }

    /** The launcher has just been opened under its other name: the old one goes, and Android asks for the home screen. */
    private void chooseHome() {
        getIntent().removeExtra(EarlyHome.CHOOSE);
        EarlyHome.leaveOther(this);
        starting.postDelayed(() -> {
            if (!isDefaultHome() && EarlyHome.willAsk(this)) start(EarlyHome.home().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            else if (!isDefaultHome()) becomeHome();
        }, 800L);
    }

    /** Only on boxes that were seen to open their own launcher first, and only once. The settings keep it afterwards. */
    private void askAboutBoot(SharedPreferences prefs) {
        prefs.edit().putBoolean(BOOT_ASKED, true).apply();
        layers.open(new Sheet(this, getString(R.string.boot_title), null).explain(getString(R.string.boot_text))
                .add(R.drawable.ic_home, getString(R.string.boot_yes), true, this::allowBoot)
                .add(R.drawable.ic_later, getString(R.string.home_ask_later), false, () -> { }));
    }

    private void allowBoot() {
        Uri self = Uri.parse("package:" + getPackageName());
        for (String action : new String[] {Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Settings.ACTION_APPLICATION_DETAILS_SETTINGS}) {
            Intent intent = new Intent(action, self);
            ResolveInfo screen = getPackageManager().resolveActivity(intent, 0);
            if (screen == null || screen.activityInfo == null || screen.activityInfo.name.contains("Stub")) continue;
            try {
                startActivity(intent);
                say(getString(R.string.boot_how));
                return;
            } catch (RuntimeException ignored) { }
        }
        say(getString(R.string.unavailable));
    }

    /** Android always leaves the last word to the person: in its own dialog since version 10, in the settings before. */
    void becomeHome() {
        EarlyHome early = EarlyHome.of(this);
        if (early.isReady() || early.isBlocked()) { offerEarlyHome(early); return; }
        if (BootReceiver.needsPermission(this)) { allowBoot(); return; }
        // The dialog below answers for the whole app, and says nothing after a change of name.
        if (!isDefaultHome() && EarlyHome.isOn(this) && EarlyHome.willAsk(this)) {
            start(EarlyHome.home().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !isDefaultHome()) {
            try {
                Intent dialog = HomeDialog.intent(this);
                if (dialog != null) {
                    askedAt = SystemClock.elapsedRealtime();
                    startActivityForResult(dialog, ASK_HOME);
                    return;
                }
            } catch (RuntimeException ignored) { } // Some boxes leave the dialog out.
        }
        openHomeSettings();
    }

    /** Kept apart so that Android 8 and 9, which have no RoleManager, never load it. */
    @TargetApi(Build.VERSION_CODES.Q)
    private static final class HomeDialog {
        static Intent intent(Context context) {
            RoleManager roles = context.getSystemService(RoleManager.class);
            return roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME) ? roles.createRequestRoleIntent(RoleManager.ROLE_HOME) : null;
        }
    }

    @SuppressWarnings("deprecation")
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        // An answer faster than anyone can press means that the box showed nothing.
        if (request == ASK_HOME && SystemClock.elapsedRealtime() - askedAt < 600L && !isDefaultHome()) {
            if (EarlyHome.willAsk(this)) start(EarlyHome.home().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); else openHomeSettings();
        }
    }

    private void openHomeSettings() {
        for (String action : new String[] {Settings.ACTION_HOME_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS}) {
            Intent intent = new Intent(action);
            ResolveInfo screen = getPackageManager().resolveActivity(intent, 0);
            // Android TV answers for the screens it does not have with an empty one called a stub.
            if (screen == null || screen.activityInfo == null || screen.activityInfo.name.contains("Stub")) continue;
            try {
                startActivity(intent);
                return;
            } catch (RuntimeException ignored) { }
        }
        if (isDefaultHome()) { say(getString(R.string.unavailable)); return; }
        Language.prefs(this).edit().putBoolean(HOME_BLOCKED, true).apply();
        home.showBecomeHome(false);
        say(getString(R.string.home_blocked));
    }

    void start(Intent intent) {
        try { startActivity(intent); } catch (RuntimeException e) { say(getString(R.string.unavailable)); }
    }

    boolean isDefaultHome() { return isDefaultHome(this); }

    static boolean isDefaultHome(Context context) {
        ResolveInfo info = context.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        return info != null && info.activityInfo != null && context.getPackageName().equals(info.activityInfo.packageName);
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

    /** Keeps a name or a version readable inside a sentence of the other direction. */
    String plain(String text) { return BidiFormatter.getInstance(Ui.rtl(layers)).unicodeWrap(text); }

    void say(String text) {
        if (message != null) message.cancel();
        message = Toast.makeText(this, text, Toast.LENGTH_LONG);
        message.show();
    }

    private void onAppsChanged() {
        if (home == null || layers == null) return;
        home.render();
        for (Layer layer : layers.all()) layer.onAppsChanged();
        onStoreChanged();
        tellAboutUpdate(); // it waits for the apps, so that the screen behind it is complete
    }

    /** Counts the store's updates again, after its list or the installed apps changed. */
    void onStoreChanged() {
        if (home == null || layers == null) return;
        List<AppCatalog.Entry> updates = store.updates();
        List<String> names = new ArrayList<>();
        for (AppCatalog.Entry entry : updates) if (names.size() < 3) names.add(plain(entry.name));
        String listed = String.join(getString(R.string.comma), names) + (updates.size() > names.size() ? "…" : "");
        home.showStoreUpdates(updates.size(), getResources().getQuantityString(R.plurals.store_news_info, updates.size(), updates.size(), listed));
    }

    private void onUpdateChanged() {
        if (home == null || layers == null) return;
        home.showUpdate(updater.available());
        for (Layer layer : layers.all()) {
            if (layer instanceof SettingsPage) ((SettingsPage) layer).refresh();
            if (layer instanceof UpdateNotice) ((UpdateNotice) layer).refresh();
        }
        tellAboutUpdate();
    }

    /** The message about a new version of the launcher: over the home screen only, and once for each version. */
    private void tellAboutUpdate() {
        if (resumed && library.isLoaded() && layers.isHome() && !home.isMoving() && updater.tellOnce()) layers.open(new UpdateNotice(this, true));
    }
}
