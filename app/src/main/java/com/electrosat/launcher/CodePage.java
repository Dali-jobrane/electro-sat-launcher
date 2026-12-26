package com.electrosat.launcher;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.BidiFormatter;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Installs an app from a code of the Downloader app: first the number, then the app that is behind it. */
final class CodePage extends Page implements StoreEngine.Listener {
    private static final long POLL_MS = 500L;
    private static final int DELETE = 10;
    private static final int GO = 11;

    private final StoreEngine store;
    /** The store page underneath, which goes on following its own downloads. */
    private final StoreEngine.Listener below;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::onProgress;
    private final Runnable refocus = () -> { if (!isClosed() && view.findFocus() == null) focus(); };

    private String code = "";
    private TextView digits;
    private boolean asked;
    private boolean closed;
    /** The app behind the code, once the code is known. */
    private AppCatalog.Entry entry;
    /** Why the code led nowhere, as a text to show. */
    private int refused;

    private ImageView icon;
    private TextView name;
    private TextView detail;
    private FrameLayout track;
    private View bar;
    private TextView badge;
    private TextView advice;
    private LinearLayout buttons;
    private FrameLayout firstButton;
    private FrameLayout secondButton;
    private String shownButtons = "";

    CodePage(ElectroSatActivity host, StoreEngine store, StoreEngine.Listener below) {
        super(host, R.string.code_title, R.string.code_info);
        this.store = store;
        this.below = below;
    }

    @Override View build() {
        View built = super.build();
        scroll.setFillViewport(true);
        store.attach(this);
        return built;
    }

    @Override void onClosed() {
        closed = true;
        handler.removeCallbacksAndMessages(null);
        leaveApp();
        store.attach(below);
    }

    @Override void onPause() { handler.removeCallbacks(poll); }

    @Override void onAppsChanged() { onProgress(); }

    @Override public void onListChanged() { below.onListChanged(); }

    /** The remote's Back goes from the app to the number, and only then out of the page. */
    @Override boolean onBack() {
        if (!asked) return false;
        leaveApp();
        fill();
        return true;
    }

    /** The number keys that some remotes have. */
    @Override boolean onKey(int key) {
        if (asked) return false;
        if (key >= KeyEvent.KEYCODE_0 && key <= KeyEvent.KEYCODE_9) return type(key - KeyEvent.KEYCODE_0);
        if (key >= KeyEvent.KEYCODE_NUMPAD_0 && key <= KeyEvent.KEYCODE_NUMPAD_9) return type(key - KeyEvent.KEYCODE_NUMPAD_0);
        return key == KeyEvent.KEYCODE_DEL && type(DELETE);
    }

    private boolean isClosed() { return closed || view == null; }

    private void leaveApp() {
        asked = false;
        refused = 0;
        if (entry != null) store.drop(entry);
        entry = null;
    }

    @Override void fill() {
        body.removeAllViews();
        body.setGravity(Gravity.CENTER);
        if (asked) showApp(); else showKeys();
    }

    @Override void focus() {
        View first = asked ? firstButton : body.findViewWithTag(code.isEmpty() ? 5 : GO);
        if (first == null || !first.requestFocus()) view.requestFocus();
    }

    /* ---------- the number ---------- */

    private void showKeys() {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        LinearLayout side = new LinearLayout(host);
        side.setOrientation(LinearLayout.VERTICAL);
        digits = Ui.line(host, "", 46, Ui.SIGNAL, true);
        digits.setLetterSpacing(.12f);
        digits.setGravity(Gravity.CENTER);
        digits.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
        digits.setTextDirection(View.TEXT_DIRECTION_LTR);
        digits.setBackground(Ui.shape(Ui.SURFACE, 16));
        side.addView(digits, new LinearLayout.LayoutParams(-1, Ui.u(92)));
        TextView help = Ui.text(host, host.getString(R.string.code_help), 16, Ui.SOFT, false);
        help.setLineSpacing(0f, 1.35f);
        help.setPadding(0, Ui.u(20), 0, 0);
        side.addView(help);
        LinearLayout.LayoutParams sideParams = new LinearLayout.LayoutParams(0, -2, 1f);
        sideParams.setMarginEnd(Ui.u(56));
        row.addView(side, sideParams);

        LinearLayout pad = new LinearLayout(host);
        pad.setOrientation(LinearLayout.VERTICAL);
        pad.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); // Numbers are laid out the same way everywhere.
        pad.setClipChildren(false);
        int[] keys = {1, 2, 3, 4, 5, 6, 7, 8, 9, DELETE, 0, GO};
        LinearLayout line = null;
        for (int i = 0; i < keys.length; i++) {
            if (i % 3 == 0) {
                line = new LinearLayout(host);
                line.setClipChildren(false);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, Ui.u(72));
                if (i > 0) params.topMargin = Ui.u(11);
                pad.addView(line, params);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(Ui.u(108), -1);
            if (i % 3 > 0) params.leftMargin = Ui.u(11);
            line.addView(key(keys[i]), params);
        }
        row.addView(pad, new LinearLayout.LayoutParams(-2, -2));
        body.addView(row, new LinearLayout.LayoutParams(-1, -2));
        showDigits();
        if (view != null) { focus(); keepFocus(); }
    }

    private View key(int value) {
        FrameLayout key = new FrameLayout(host);
        key.setTag(value);
        key.setFocusable(true);
        key.setClickable(true);
        key.setDefaultFocusHighlightEnabled(false);
        key.setBackground(Ui.shape(value == GO ? Ui.SIGNAL : Ui.RAISED, 14));
        key.setOnFocusChangeListener((v, focused) -> press(v, focused, value == GO, 14));
        if (value == DELETE) {
            key.addView(Ui.icon(host, R.drawable.ic_backspace, Ui.CREAM), new FrameLayout.LayoutParams(Ui.u(30), Ui.u(30), Gravity.CENTER));
            key.setContentDescription(host.getString(R.string.code_delete));
            key.setOnLongClickListener(v -> { code = ""; showDigits(); return true; });
        } else {
            TextView label = Ui.line(host, value == GO ? host.getString(R.string.code_go) : String.valueOf(value), value == GO ? 19 : 28, value == GO ? Ui.ON_SIGNAL : Ui.CREAM, true);
            key.addView(label, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        }
        key.setOnClickListener(v -> { if (value == GO) look(); else type(value); });
        return key;
    }

    private boolean type(int value) {
        if (value == DELETE) code = code.isEmpty() ? code : code.substring(0, code.length() - 1);
        else if (code.length() < DownloaderCode.MAX_DIGITS) code += value;
        showDigits();
        return true;
    }

    private void showDigits() {
        digits.setText(code.isEmpty() ? "–" : code);
        digits.setTextColor(code.isEmpty() ? Ui.SOFT : Ui.SIGNAL);
    }

    /* ---------- the app behind it ---------- */

    private void look() {
        if (code.isEmpty()) return;
        leaveApp();
        asked = true;
        fill();
        final String wanted = code;
        store.lookUp(wanted, (found, problem) -> {
            if (closed || !asked || entry != null || !wanted.equals(code)) return;
            entry = found;
            refused = found != null ? 0 : problem == 5 ? R.string.code_unknown : problem == 3 ? R.string.code_offline : R.string.code_failed;
            if (found != null) store.act(found);
            onProgress();
        });
    }

    private void showApp() {
        LinearLayout column = new LinearLayout(host);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setClipChildren(false);
        FrameLayout art = new FrameLayout(host);
        art.setBackground(Ui.shape(Ui.SURFACE, 22));
        Ui.round(art, 22);
        icon = new ImageView(host);
        art.addView(icon, new FrameLayout.LayoutParams(-1, -1));
        column.addView(art, new LinearLayout.LayoutParams(Ui.u(104), Ui.u(104)));
        name = middle("", 31, Ui.CREAM, true, 14);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        column.addView(name);
        detail = middle("", 16, Ui.SOFT, false, 9);
        column.addView(detail);
        track = new FrameLayout(host);
        track.setBackground(Ui.shape(Ui.RAISED, 4));
        Ui.round(track, 4);
        bar = new View(host);
        bar.setBackgroundColor(Ui.SIGNAL);
        track.addView(bar, new FrameLayout.LayoutParams(0, -1, Gravity.START));
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(Ui.u(380), Ui.u(8));
        trackParams.topMargin = Ui.u(18);
        column.addView(track, trackParams);
        badge = middle(host.getString(R.string.code_outside), 16, 0xFFFFC9C2, true, 16);
        badge.setBackground(Ui.shape(0xFF5B2523, 12));
        badge.setPadding(Ui.u(20), Ui.u(10), Ui.u(20), Ui.u(10));
        column.addView(badge);
        advice = middle(host.getString(R.string.code_trust), 15, Ui.CREAM, false, 9);
        column.addView(advice);
        buttons = new LinearLayout(host);
        buttons.setClipChildren(false);
        LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(-2, Ui.u(52));
        buttonsParams.topMargin = Ui.u(20);
        firstButton = button();
        secondButton = button();
        secondButton.setVisibility(View.GONE);
        column.addView(buttons, buttonsParams);
        body.addView(column, new LinearLayout.LayoutParams(-1, -2));
        shownButtons = "";
        onProgress();
    }

    private TextView middle(String text, float size, int color, boolean strong, int top) {
        TextView line = Ui.text(host, text, size, color, strong);
        line.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.topMargin = Ui.u(top);
        line.setLayoutParams(params);
        return line;
    }

    @Override public void onProgress() {
        handler.removeCallbacks(poll);
        if (closed) return;
        below.onProgress();
        if (!asked || firstButton == null) return;
        StoreEngine.State state = entry == null ? null : store.state(entry);
        if (state != null && state.error != 0 && !state.busy()) {
            refused(state.error == 1 ? R.string.err_storage : state.error == 3 ? R.string.code_offline : state.error == 4 ? R.string.code_no_app : R.string.code_failed);
        } else if (refused != 0) {
            refused(refused);
        } else if (state != null && (state.status == StoreEngine.Status.READY || state.status == StoreEngine.Status.INSTALLED)) {
            ready(state);
        } else {
            waiting(state);
        }
        if (state != null && state.busy()) handler.postDelayed(poll, POLL_MS);
    }

    private void waiting(StoreEngine.State state) {
        picture(null, R.drawable.ic_store);
        boolean loading = state != null && state.percent >= 0;
        put(name, host.getString(R.string.code_named, code));
        String text = host.getString(state == null ? R.string.code_searching : state.status == StoreEngine.Status.WAITING ? R.string.waiting_network
                : state.status == StoreEngine.Status.CHECKING ? R.string.checking_file : loading ? R.string.code_loading : R.string.finding);
        put(detail, loading ? text + " " + state.percent + "%" : text);
        detail.setTextColor(Ui.SOFT);
        track.setVisibility(loading ? View.VISIBLE : View.INVISIBLE);
        if (loading) {
            bar.getLayoutParams().width = Ui.u(380) * state.percent / 100;
            bar.requestLayout();
        }
        warn(false);
        buttons("wait", R.string.code_cancel, this::toNumber, 0, null);
    }

    private void ready(StoreEngine.State state) {
        StoreEngine.Found found = store.found(entry);
        Drawable art = found == null ? null : found.icon;
        String label = found == null ? "" : found.label;
        String version = found == null ? "" : found.version;
        boolean installed = state.status == StoreEngine.Status.INSTALLED;
        if (state.installed != null && state.installed.applicationInfo != null) {
            if (art == null) art = state.installed.applicationInfo.loadIcon(host.getPackageManager());
            if (label.isEmpty()) label = state.installed.applicationInfo.loadLabel(host.getPackageManager()).toString();
        }
        picture(art, R.drawable.ic_store);
        put(name, label.isEmpty() ? host.getString(R.string.code_named, code) : label);
        // The site is shown because it is the only thing that says where the app comes from.
        BidiFormatter bidi = BidiFormatter.getInstance(Ui.rtl(host.root()));
        String from = host.getString(R.string.code_from, bidi.unicodeWrap(entry.description));
        put(detail, installed ? host.getString(R.string.installed) : version.isEmpty() ? from : host.getString(R.string.version, bidi.unicodeWrap(version)) + "  ·  " + from);
        detail.setTextColor(Ui.SOFT);
        track.setVisibility(View.GONE);
        warn(!installed);
        if (installed) buttons("open", R.string.open, () -> store.act(entry), R.string.code_other, this::toNumber);
        // "Back" comes first, so that a press too many installs nothing.
        else buttons("install", R.string.code_back, this::toNumber, R.string.install, () -> store.act(entry));
    }

    private void refused(int why) {
        picture(null, R.drawable.ic_info);
        put(name, host.getString(R.string.code_named, code));
        put(detail, host.getString(why));
        detail.setTextColor(Ui.SIGNAL);
        track.setVisibility(View.GONE);
        warn(false);
        buttons("refused", R.string.code_change, this::toNumber, why == R.string.code_unknown ? 0 : R.string.code_again, this::look);
    }

    private void toNumber() { onBack(); }

    private void warn(boolean shown) {
        badge.setVisibility(shown ? View.VISIBLE : View.GONE);
        advice.setVisibility(shown ? View.VISIBLE : View.GONE);
    }

    private void picture(Drawable art, int otherwise) {
        Object key = art == null ? (Object) otherwise : art;
        if (key.equals(icon.getTag())) return;
        icon.setTag(key);
        int space = art == null ? Ui.u(28) : 0;
        icon.setPadding(space, space, space, space);
        if (art == null) { icon.setImageResource(otherwise); icon.setColorFilter(Ui.SIGNAL); }
        else { icon.clearColorFilter(); icon.setImageDrawable(art); }
    }

    /** The same two buttons all the time: only their words change, so that the focus is never lost with one of them. */
    private void buttons(String kind, int first, Runnable onFirst, int second, Runnable onSecond) {
        if (kind.equals(shownButtons)) return;
        shownButtons = kind;
        boolean strong = kind.equals("open");
        set(firstButton, first, onFirst, strong);
        if (second != 0) set(secondButton, second, onSecond, !strong);
        if (view != null) firstButton.requestFocus();
        secondButton.setVisibility(second == 0 ? View.GONE : View.VISIBLE);
        keepFocus();
    }

    private void set(FrameLayout button, int text, Runnable action, boolean strong) {
        TextView label = (TextView) button.getChildAt(0);
        label.setText(text);
        label.setTextColor(strong ? Ui.ON_SIGNAL : Ui.CREAM);
        button.setContentDescription(label.getText());
        button.setTag(strong);
        button.setBackground(Ui.shape(strong ? Ui.SIGNAL : Ui.RAISED, 26));
        button.setOnClickListener(v -> action.run());
        press(button, button.isFocused(), strong, 26);
    }

    /** A frame around the words, because a one-line TextView draws the focus ring out of sight. */
    private FrameLayout button() {
        FrameLayout button = new FrameLayout(host);
        button.setPadding(Ui.u(28), 0, Ui.u(28), 0);
        button.setMinimumWidth(Ui.u(150));
        button.setFocusable(true);
        button.setClickable(true);
        button.setDefaultFocusHighlightEnabled(false);
        button.setOnFocusChangeListener((v, focused) -> press(v, focused, Boolean.TRUE.equals(v.getTag()), 26));
        button.addView(Ui.line(host, "", 17, Ui.CREAM, true), new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -1);
        params.setMarginStart(Ui.u(8));
        params.setMarginEnd(Ui.u(8));
        buttons.addView(button, params);
        return button;
    }

    /** Android may drop the focus while it lays out what has just been put on the screen. */
    private void keepFocus() {
        handler.removeCallbacks(refocus);
        handler.postDelayed(refocus, 80L);
        handler.postDelayed(refocus, 400L);
    }

    /** The usual ring, in cream on a yellow button, where yellow would not be seen. */
    private static void press(View view, boolean focused, boolean strong, float radius) {
        Ui.focus(view, focused, radius, 1.05f);
        if (focused && strong) {
            GradientDrawable ring = new GradientDrawable();
            ring.setCornerRadius(Ui.u(radius));
            ring.setStroke(Ui.u(3.5f), Ui.CREAM);
            view.setForeground(ring);
        }
    }

    private static void put(TextView view, String value) { if (!value.contentEquals(view.getText())) view.setText(value); }
}
