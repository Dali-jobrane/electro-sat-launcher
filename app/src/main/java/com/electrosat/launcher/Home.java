package com.electrosat.launcher;

import android.annotation.SuppressLint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.List;

/**
 * The home screen. The upper part always describes whatever has the focus; under it are the TV button
 * with the favourites, then the four places to go, then the announcements.
 */
@SuppressLint("ViewConstructor")
final class Home extends FrameLayout {
    private static final String TV = "tv";
    private static final String ADD = "add";
    private static final int TILE_HEIGHT = 92;

    private final ElectroSatActivity host;
    private final AppLibrary library;
    private final Stage stage;
    private final LinearLayout column;
    private final TextView eyebrow;
    private final TextView title;
    private final TextView hint;
    private final FrameLayout art;
    private final ImageView artwork;
    private final HorizontalScrollView dockScroll;
    private final LinearLayout dock;
    private final LinearLayout places;
    private final LinearLayout status;
    final AnnouncementBar ticker;
    private View tvSettings;
    private View updatePlace;
    private View contactPlace;
    private LinearLayout storePlace;
    private TextView storeCount;
    private String storeNews;
    private View homePlace;
    private boolean updateShown;
    private boolean homeWanted;
    private AppInfo moving;
    private String focusedKey = TV;

    Home(ElectroSatActivity host, AppLibrary library) {
        super(host);
        this.host = host;
        this.library = library;
        stage = new Stage(host);
        addView(stage, new LayoutParams(-1, -1));

        column = new LinearLayout(host);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);
        column.setPadding(0, Ui.u(22), 0, Ui.u(20));
        addView(column, new LayoutParams(-1, -1));

        status = new LinearLayout(host);
        column.addView(topBar(), wide(50));

        FrameLayout middle = new FrameLayout(host);
        middle.setClipChildren(false);
        LinearLayout copy = new LinearLayout(host);
        copy.setOrientation(LinearLayout.VERTICAL);
        eyebrow = Ui.line(host, "", 15, Ui.SIGNAL, true);
        title = Ui.text(host, "", 42, Ui.CREAM, true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setLineSpacing(0f, .98f);
        hint = Ui.text(host, "", 15, Ui.SOFT, false);
        hint.setMaxLines(2);
        copy.addView(eyebrow);
        copy.addView(title, spaced(8));
        copy.addView(hint, spaced(12));
        middle.addView(copy, new LayoutParams(Ui.u(500), -2, Gravity.CENTER_VERTICAL | Gravity.START));
        art = new FrameLayout(host);
        artwork = new ImageView(host);
        art.addView(artwork, new LayoutParams(-1, -1));
        LayoutParams artParams = new LayoutParams(Ui.u(232), Ui.u(132), Gravity.CENTER_VERTICAL | Gravity.END);
        artParams.setMarginEnd(Ui.u(26));
        middle.addView(art, artParams);
        art.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> aim());
        column.addView(middle, wide(0));
        ((LinearLayout.LayoutParams) middle.getLayoutParams()).weight = 1f;

        dock = new LinearLayout(host);
        dock.setClipChildren(false);
        dock.setClipToPadding(false);
        dock.setPadding(Ui.u(Ui.MARGIN), Ui.u(12), Ui.u(Ui.MARGIN), Ui.u(12));
        dockScroll = new HorizontalScrollView(host) {
            // Keeps the screen's margin beside the focused tile, and so part of the next one in view.
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect tile) {
                return super.computeScrollDeltaToGetChildRectOnScreen(new Rect(tile.left - Ui.u(Ui.MARGIN), tile.top, tile.right + Ui.u(Ui.MARGIN), tile.bottom));
            }
        };
        dockScroll.setHorizontalScrollBarEnabled(false);
        dockScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        dockScroll.setFocusable(false);
        dockScroll.addView(dock, new ViewGroup.LayoutParams(-2, -1));
        LinearLayout.LayoutParams dockParams = new LinearLayout.LayoutParams(-1, Ui.u(TILE_HEIGHT + 24));
        column.addView(dockScroll, dockParams);

        places = new LinearLayout(host);
        places.setClipChildren(false);
        places.setClipToPadding(false);
        places.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams placesParams = wide(46);
        placesParams.topMargin = Ui.u(6);
        column.addView(places, placesParams);
        buildPlaces();

        ticker = new AnnouncementBar(host, height -> column.setPadding(0, Ui.u(22), 0, height == 0 ? Ui.u(20) : height + Ui.u(10)));
        addView(ticker, new LayoutParams(-1, Ui.u(24), Gravity.BOTTOM));
    }

    private LinearLayout.LayoutParams wide(int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Ui.u(height));
        params.setMarginStart(Ui.u(Ui.MARGIN));
        params.setMarginEnd(Ui.u(Ui.MARGIN));
        return params;
    }

    private LinearLayout.LayoutParams spaced(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = Ui.u(top);
        return params;
    }

    private View topBar() {
        LinearLayout bar = new LinearLayout(host);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(host);
        logo.setImageResource(R.drawable.logo);
        logo.setScaleType(ImageView.ScaleType.FIT_START);
        logo.setContentDescription(host.getString(R.string.app_name));
        bar.addView(logo, new LinearLayout.LayoutParams(Ui.u(140), Ui.u(48)));
        bar.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1f));
        status.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(status, new LinearLayout.LayoutParams(-2, -1));
        TextClock date = clock("EEEE d MMMM", "EEEE d MMMM", 14, Ui.SOFT, false);
        LinearLayout.LayoutParams dateParams = new LinearLayout.LayoutParams(-2, -2);
        dateParams.setMarginStart(Ui.u(14));
        bar.addView(date, dateParams);
        TextClock time = clock("HH:mm", "h:mm", 26, Ui.CREAM, true);
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(-2, -2);
        timeParams.setMarginStart(Ui.u(16));
        bar.addView(time, timeParams);
        tvSettings = tvSettingsButton();
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(Ui.u(44), Ui.u(44));
        buttonParams.setMarginStart(Ui.u(14));
        // On the right of the clock in every language, although Arabic mirrors the rest of the bar.
        bar.addView(tvSettings, host.getResources().getConfiguration().getLayoutDirection() == LAYOUT_DIRECTION_RTL ? bar.indexOfChild(time) : -1, buttonParams);
        return bar;
    }

    /** Opens the TV's own settings. The only thing in the top bar the remote can reach. */
    private View tvSettingsButton() {
        ImageView button = Ui.icon(host, R.drawable.ic_gear, Ui.CREAM);
        int inset = Ui.u(11);
        button.setPadding(inset, inset, inset, inset);
        button.setBackground(Ui.shape(0x1FFFFFFF, 22));
        button.setId(View.generateViewId());
        button.setContentDescription(host.getString(R.string.tv_settings));
        button.setFocusable(true);
        button.setClickable(true);
        button.setNextFocusLeftId(button.getId());
        button.setNextFocusRightId(button.getId());
        button.setNextFocusUpId(button.getId());
        button.setOnFocusChangeListener((v, focused) -> {
            Ui.focus(v, focused, 22, 1.08f);
            if (focused) describe(null, host.getString(R.string.tv_settings), host.getString(R.string.tv_settings_info), R.drawable.ic_gear, 0xFF3A4B6B);
        });
        button.setOnClickListener(v -> host.openTvSettings());
        // Down returns to the app the remote came from, not to whichever is nearest.
        button.setOnKeyListener((v, code, event) -> {
            if (code != KeyEvent.KEYCODE_DPAD_DOWN) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) focusFirst();
            return true;
        });
        return button;
    }

    private TextClock clock(String day, String half, float size, int color, boolean strong) {
        TextClock clock = new TextClock(host);
        clock.setFormat24Hour(day);
        clock.setFormat12Hour(half);
        clock.setTextColor(color);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.u(size));
        clock.setTypeface(strong ? Ui.bold : Ui.regular);
        clock.setIncludeFontPadding(false);
        return clock;
    }

    /* ---------- the four places ---------- */

    private void buildPlaces() {
        updatePlace = place(R.drawable.ic_update, "", R.string.update_ready_info, host::openUpdate);
        updatePlace.setVisibility(GONE);
        homePlace = place(R.drawable.ic_home, host.getString(R.string.home_ask), R.string.home_ask_text, host::becomeHome);
        homePlace.setBackground(Ui.shape(Ui.SIGNAL, 20));
        ((ImageView) ((ViewGroup) homePlace).getChildAt(0)).setColorFilter(Ui.ON_SIGNAL);
        ((TextView) ((ViewGroup) homePlace).getChildAt(1)).setTextColor(Ui.ON_SIGNAL);
        homePlace.setVisibility(GONE);
        place(R.drawable.ic_apps, host.getString(R.string.all_apps), R.string.all_apps_info, host::openApps);
        storePlace = place(R.drawable.ic_store, host.getString(R.string.store), R.string.store_info, host::openStore);
        storeCount = Ui.count(host, 0);
        storeCount.setVisibility(GONE);
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-2, Ui.u(22));
        countParams.setMarginStart(Ui.u(7));
        storePlace.addView(storeCount, countParams);
        storePlace.setOnFocusChangeListener((v, focused) -> {
            Ui.focus(v, focused, 20, 1.04f);
            if (!focused) return;
            focusedKey = null;
            describeStore();
        });
        place(R.drawable.ic_settings, host.getString(R.string.settings), R.string.settings_info, host::openSettings);
        contactPlace = place(R.drawable.ic_contact, host.getString(R.string.contact), R.string.contact_info, host::openContact);
    }

    /** The owner can hide every contact on the dashboard, and then the button has nothing to open. */
    void showContact(boolean shown) {
        if (!shown && contactPlace.hasFocus()) focusFirst();
        contactPlace.setVisibility(shown ? VISIBLE : GONE);
    }

    /** The number on the store's button, and the apps it stands for. */
    void showStoreUpdates(int count, String news) {
        boolean same = java.util.Objects.equals(storeNews, news);
        storeNews = count == 0 ? null : news;
        storeCount.setText(String.valueOf(count));
        storeCount.setVisibility(count == 0 ? GONE : VISIBLE);
        if (!same && storePlace.isFocused()) describeStore();
    }

    private void describeStore() {
        describe(storeNews == null ? null : host.getString(R.string.store_news), host.getString(R.string.store),
                storeNews == null ? host.getString(R.string.store_info) : storeNews, R.drawable.ic_store, 0xFF3A4B6B);
    }

    private LinearLayout place(int icon, String label, int info, Runnable open) {
        LinearLayout pill = new LinearLayout(host);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(Ui.u(14), 0, Ui.u(15), 0);
        pill.setBackground(Ui.shape(0x1FFFFFFF, 20));
        pill.setFocusable(true);
        pill.setClickable(true);
        ImageView mark = Ui.icon(host, icon, Ui.CREAM);
        pill.addView(mark, new LinearLayout.LayoutParams(Ui.u(20), Ui.u(20)));
        TextView name = Ui.line(host, label, 14, Ui.CREAM, true);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-2, -2);
        nameParams.setMarginStart(Ui.u(9));
        pill.addView(name, nameParams);
        pill.setOnFocusChangeListener((v, focused) -> {
            Ui.focus(v, focused, 20, 1.04f);
            if (!focused) return;
            focusedKey = null;
            describe(null, name.getText().toString(), host.getString(info), icon, 0xFF3A4B6B);
        });
        pill.setOnClickListener(v -> open.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, Ui.u(40));
        params.setMarginEnd(Ui.u(8)); // five buttons and a number must fit in French
        places.addView(pill, params);
        return pill;
    }

    void showUpdate(String version) {
        boolean shown = version != null;
        if (shown) ((TextView) ((ViewGroup) updatePlace).getChildAt(1)).setText(host.getString(R.string.update_ready, version));
        if (!shown && updatePlace.hasFocus()) focusFirst();
        updatePlace.setVisibility(shown ? VISIBLE : GONE);
        updateShown = shown;
        arrangeHomePlace();
    }

    /** Offered while another launcher opens with the TV. */
    void showBecomeHome(boolean wanted) {
        homeWanted = wanted;
        arrangeHomePlace();
    }

    private void arrangeHomePlace() {
        boolean shown = homeWanted && !updateShown; // The row has no room for both.
        if (!shown && homePlace.hasFocus()) focusFirst();
        homePlace.setVisibility(shown ? VISIBLE : GONE);
    }

    /* ---------- the row of apps ---------- */

    void render() {
        boolean restore = dock.hasFocus() || (host.isHomeShown() && findFocus() == null);
        String key = focusedKey;
        dock.removeAllViews();
        AppInfo tv = library.tvApp();
        // Until the apps are read, the button does not claim that no TV app was chosen.
        String unset = host.getString(library.isLoaded() ? R.string.tv_choose : R.string.loading);
        Tile first = Tile.tv(host, tv == null ? unset : tv.name);
        first.onFocused = () -> {
            focusedKey = TV;
            if (tv != null) describe(host.getString(R.string.tv_eyebrow), tv, R.string.hint_open);
            else describe(host.getString(R.string.tv_eyebrow), unset, library.isLoaded() ? host.getString(R.string.tv_choose_hint) : "", R.drawable.ic_tv, 0xFF8A6A12);
        };
        first.setOnClickListener(v -> {
            if (tv != null) host.launch(tv); else if (library.isLoaded()) host.pickTvApp();
        });
        first.setOnLongClickListener(v -> {
            if (tv == null) host.pickTvApp(); else host.openOptions(tv, true);
            return true;
        });
        // After a mouse or a touch, the first arrow key starts here and not at the top of the screen.
        first.setFocusedByDefault(true);
        addTile(first, 216, TV);
        List<AppInfo> favorites = library.favorites();
        for (AppInfo app : favorites) {
            Tile tile = Tile.app(host, app);
            tile.onFocused = () -> {
                focusedKey = app.pkg;
                describe(moving == app ? host.getString(R.string.move) : host.getString(R.string.favorite), app, moving == app ? R.string.move_hint : R.string.hint_open);
            };
            tile.setOnClickListener(v -> host.launch(app));
            tile.setOnLongClickListener(v -> { host.openOptions(app, false); return true; });
            addTile(tile, 154, app.pkg);
        }
        if (library.isLoaded() && favorites.size() < AppLibrary.MAX_FAVORITES) {
            Tile add = Tile.action(host, R.drawable.ic_add, host.getString(R.string.add_title), 0x1FFFFFFF, Ui.CREAM);
            add.onFocused = () -> {
                focusedKey = ADD;
                describe(null, host.getString(R.string.add_title), host.getString(R.string.add_hint), R.drawable.ic_add, 0xFF3A4B6B);
            };
            add.setOnClickListener(v -> host.pickFavorite());
            addTile(add, 154, ADD);
        }
        if (restore) focus(key);
    }

    private void addTile(Tile tile, int width, String key) {
        tile.setTag(key);
        tile.setNextFocusUpId(tvSettings.getId());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(Ui.u(width), Ui.u(TILE_HEIGHT));
        params.setMarginEnd(Ui.u(14));
        dock.addView(tile, params);
    }

    void focusFirst() { focus(focusedKey); }

    void focusTv() { focus(TV); }

    private void focus(String key) {
        View tile = key == null ? null : dock.findViewWithTag(key);
        if (tile == null) tile = dock.getChildAt(0);
        if (tile == null) return;
        tile.requestFocus();
        // With a mouse or a touch screen nothing takes the focus, and the stage still has to be filled.
        if (!tile.isFocused() && tile instanceof Tile && ((Tile) tile).onFocused != null) ((Tile) tile).onFocused.run();
    }

    /* ---------- moving an app along the row ---------- */

    void startMoving(AppInfo app) {
        moving = app;
        focus(app.pkg);
        describe(host.getString(R.string.move), app, R.string.move_hint);
    }

    void stopMoving() {
        AppInfo app = moving;
        moving = null;
        if (app != null) describe(host.getString(R.string.favorite), app, R.string.hint_open);
    }

    boolean isMoving() { return moving != null; }

    /** While an app is being moved, the remote does nothing else. */
    void movingKey(int code) {
        boolean left = code == KeyEvent.KEYCODE_DPAD_LEFT;
        if (left || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            int step = left == Ui.rtl(this) ? 1 : -1;
            AppInfo app = moving;
            if (!library.moveFavorite(app, step)) return;
            Tile tile = dock.findViewWithTag(app.pkg);
            int index = dock.indexOfChild(tile) + step;
            View other = dock.getChildAt(index);
            // The neighbour is the one that is moved, so the focused tile never leaves the row.
            dock.removeView(other);
            dock.addView(other, index - step);
            tile.post(() -> dockScroll.requestChildFocus(dock, tile));
        } else if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_BACK
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A) {
            stopMoving();
        }
    }

    /* ---------- the stage ---------- */

    private void describe(String above, AppInfo app, int hintText) {
        boolean wide = app.banner != null;
        artwork.setColorFilter(null);
        show(above, app.name, host.getString(hintText), Tile.copy(wide ? app.banner : app.icon), wide, app.color);
    }

    private void describe(String above, String name, String detail, int icon, int color) {
        artwork.setColorFilter(Ui.CREAM);
        show(above, name, detail, host.getDrawable(icon), false, color);
    }

    private void show(String above, String name, String detail, Drawable image, boolean wide, int color) {
        eyebrow.setText(above);
        eyebrow.setVisibility(above == null ? GONE : VISIBLE);
        title.setText(name);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.u(name.length() > 22 ? 32 : 42));
        hint.setText(detail);
        artwork.setImageDrawable(image);
        artwork.setScaleType(wide ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        int inset = wide ? 0 : Ui.u(12);
        artwork.setPadding(inset, inset, inset, inset);
        if (wide) Ui.round(artwork, 14); else artwork.setClipToOutline(false);
        art.setAlpha(.2f);
        art.setScaleX(.94f);
        art.setScaleY(.94f);
        art.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).start();
        stage.tune(color);
    }

    private void aim() {
        View middle = (View) art.getParent();
        stage.aim(middle.getLeft() + art.getLeft() + art.getWidth() / 2f, middle.getTop() + art.getTop() + art.getHeight() / 2f);
    }

    /* ---------- status ---------- */

    void showStatus(DeviceStatus.State state) {
        status.removeAllViews();
        if (state.usb) mark(R.drawable.status_usb, R.string.usb, Ui.SOFT);
        if (state.ethernet) mark(R.drawable.status_ethernet, R.string.ethernet, Ui.SOFT);
        else if (state.wifi) mark(R.drawable.status_wifi, R.string.wifi, Ui.SOFT);
        else if (!state.online) {
            mark(R.drawable.ic_offline, R.string.offline, Ui.SIGNAL);
            TextView words = Ui.line(host, host.getString(R.string.offline), 13, Ui.SIGNAL, true);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMarginStart(Ui.u(6));
            status.addView(words, params);
        }
    }

    private void mark(int icon, int label, int color) {
        ImageView view = Ui.icon(host, icon, color);
        view.setContentDescription(host.getString(label));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(Ui.u(19), Ui.u(19));
        params.setMarginStart(Ui.u(12));
        status.addView(view, params);
    }
}
