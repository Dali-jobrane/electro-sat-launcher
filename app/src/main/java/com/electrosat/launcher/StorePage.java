package com.electrosat.launcher;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The apps chosen on the dashboard, two to a row. */
final class StorePage extends Page implements StoreEngine.Listener {
    private static final long POLL_MS = 600L;

    private static final class Card {
        AppCatalog.Entry entry;
        FrameLayout view;
        View bar;
        ImageView icon;
        TextView letter;
        TextView detail;
        TextView button;
    }

    private final StoreEngine store;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::onProgress;
    private final List<Card> cards = new ArrayList<>();
    private List<AppCatalog.Entry> updates = new ArrayList<>();

    StorePage(ElectroSatActivity host, StoreEngine store) {
        super(host, R.string.store, R.string.store_info);
        this.store = store;
    }

    @Override View build() {
        View built = super.build();
        corner.addView(codeButton(), new LinearLayout.LayoutParams(-2, Ui.u(36)));
        store.attach(this);
        return built;
    }

    /** For people who were given a code of the Downloader app; its name is on the button so that they know it. */
    private View codeButton() {
        LinearLayout button = new LinearLayout(host);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setPadding(Ui.u(14), 0, Ui.u(16), 0);
        button.setBackground(Ui.shape(Ui.RAISED, 18));
        button.setFocusable(true);
        button.setClickable(true);
        button.setDefaultFocusHighlightEnabled(false);
        button.addView(Ui.icon(host, R.drawable.ic_code, Ui.SIGNAL), new LinearLayout.LayoutParams(Ui.u(17), Ui.u(17)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginStart(Ui.u(8));
        button.addView(Ui.line(host, host.getString(R.string.code_button), 13.5f, Ui.CREAM, true), params);
        button.setOnFocusChangeListener((v, focused) -> Ui.focus(v, focused, 18, 1f));
        button.setOnClickListener(v -> host.openCode(this));
        return button;
    }

    @Override void onClosed() {
        handler.removeCallbacks(poll);
        store.attach(null);
    }

    @Override void onPause() { handler.removeCallbacks(poll); }

    @Override void onAppsChanged() { if (store.updates().equals(updates)) onProgress(); else fill(); }

    /** The first app, and not the button beside the title. */
    @Override void focus() { if (cards.isEmpty() || !cards.get(0).view.requestFocus()) super.focus(); }

    @Override void fill() {
        View focused = body.findFocus();
        Object key = focused == null ? null : focused.getTag();
        body.removeAllViews();
        cards.clear();
        List<AppCatalog.Entry> entries = store.entries();
        if (entries.isEmpty()) {
            message(host.getString(store.isLoaded() ? R.string.store_empty : store.isUnreachable() ? R.string.store_offline : R.string.loading));
        } else {
            updates = store.updates();
            List<AppCatalog.Entry> others = new ArrayList<>(entries);
            others.removeAll(updates);
            if (!updates.isEmpty()) {
                section(R.string.store_updates, updates.size());
                rows(updates);
                if (!others.isEmpty()) section(R.string.all_apps, 0);
            }
            rows(others);
            onProgress();
        }
        if (focused != null) {
            View again = key == null ? null : body.findViewWithTag(key);
            if (again != null) again.requestFocus(); else focus();
        }
    }

    private void section(int title, int count) {
        LinearLayout line = new LinearLayout(host);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(Ui.line(host, host.getString(title), 16, Ui.CREAM, true));
        if (count > 0) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, Ui.u(22));
            params.setMarginStart(Ui.u(10));
            line.addView(Ui.count(host, count), params);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Ui.u(24));
        params.topMargin = Ui.u(cards.isEmpty() ? 0 : 8);
        params.bottomMargin = Ui.u(10);
        body.addView(line, params);
    }

    private void rows(List<AppCatalog.Entry> entries) {
        LinearLayout row = null;
        for (int i = 0; i < entries.size(); i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(host);
                row.setClipChildren(false);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, Ui.u(84));
                rowParams.bottomMargin = Ui.u(14);
                body.addView(row, rowParams);
            }
            Card card = card(entries.get(i), cards.size() < 2);
            cards.add(card);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1f);
            if (i % 2 == 1) params.setMarginStart(Ui.u(14));
            row.addView(card.view, params);
        }
        if (entries.size() % 2 == 1) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1f);
            params.setMarginStart(Ui.u(14));
            row.addView(new View(host), params);
        }
    }

    private Card card(AppCatalog.Entry entry, boolean top) {
        Card card = new Card();
        card.entry = entry;
        card.view = new FrameLayout(host);
        card.view.setTag(entry.name);
        card.view.setFocusable(true);
        card.view.setClickable(true);
        card.view.setBackground(Ui.shape(Ui.SURFACE, 14));
        Ui.round(card.view, 14);
        card.view.setOnFocusChangeListener((v, focused) -> {
            Ui.focus(v, focused, 14, 1.025f);
            if (focused && top) scroll.post(() -> scroll.smoothScrollTo(0, 0)); // with the words above it
        });
        card.view.setOnClickListener(v -> store.act(entry));
        card.view.setOnLongClickListener(v -> store.cancel(entry));
        // The card itself fills up while the app downloads.
        card.bar = new View(host);
        card.bar.setBackgroundColor(0x40FFBC0D);
        card.view.addView(card.bar, new FrameLayout.LayoutParams(0, -1, Gravity.START));

        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.u(16), 0, Ui.u(16), 0);
        FrameLayout art = new FrameLayout(host);
        art.setBackground(Ui.shape(Ui.RAISED, 12));
        Ui.round(art, 12);
        card.letter = Ui.text(host, entry.name.substring(0, entry.name.offsetByCodePoints(0, 1)).toUpperCase(), 22, Ui.SIGNAL, true);
        card.letter.setGravity(Gravity.CENTER);
        card.letter.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
        art.addView(card.letter, new FrameLayout.LayoutParams(-1, -1));
        card.icon = new ImageView(host);
        art.addView(card.icon, new FrameLayout.LayoutParams(-1, -1));
        row.addView(art, new LinearLayout.LayoutParams(Ui.u(52), Ui.u(52)));
        LinearLayout copy = new LinearLayout(host);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(Ui.line(host, entry.name, 17, Ui.CREAM, true));
        card.detail = Ui.text(host, "", 13, Ui.SOFT, false);
        card.detail.setMaxLines(2);
        card.detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.detail.setPadding(0, Ui.u(5), 0, 0);
        copy.addView(card.detail);
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, -2, 1f);
        copyParams.setMarginStart(Ui.u(14));
        copyParams.setMarginEnd(Ui.u(12));
        row.addView(copy, copyParams);
        card.button = Ui.line(host, "", 14, Ui.ON_SIGNAL, true);
        card.button.setGravity(Gravity.CENTER);
        card.button.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
        card.button.setPadding(Ui.u(14), 0, Ui.u(14), 0);
        card.button.setMinWidth(Ui.u(84));
        row.addView(card.button, new LinearLayout.LayoutParams(-2, Ui.u(36)));
        card.view.addView(row, new FrameLayout.LayoutParams(-1, -1));
        return card;
    }

    @Override public void onListChanged() { fill(); }

    @Override public void onProgress() {
        handler.removeCallbacks(poll);
        boolean busy = false;
        for (Card card : cards) busy |= bind(card);
        if (busy) handler.postDelayed(poll, POLL_MS);
    }

    private boolean bind(Card card) {
        StoreEngine.State state = store.state(card.entry);
        AppCatalog.Entry entry = card.entry;
        String version = entry.version.isEmpty() ? "" : host.getString(R.string.version, host.plain(entry.version));
        String about = entry.description.isEmpty() ? version : entry.description;
        String detail = about;
        int button = R.string.install;
        String percent = null;
        switch (state.status) {
            case INSTALLED:
                button = R.string.open;
                if (about.isEmpty()) detail = host.getString(R.string.installed);
                break;
            case UPDATE:
                button = R.string.update;
                detail = host.getString(R.string.version_change, host.plain(state.installed.versionName), host.plain(entry.version));
                break;
            case FINDING:
                percent = "…";
                detail = host.getString(R.string.finding) + "\n" + host.getString(R.string.hold_cancel);
                break;
            case DOWNLOADING:
            case WAITING:
                percent = state.percent + "%";
                detail = state.status == StoreEngine.Status.WAITING ? host.getString(R.string.waiting_network) : host.getString(R.string.hold_cancel);
                break;
            case CHECKING:
                percent = "…";
                detail = host.getString(R.string.checking_file);
                break;
            case READY:
                detail = host.getString(R.string.ready);
                break;
            default:
                break;
        }
        if (state.error != 0) detail = host.getString(state.error == 1 ? R.string.err_storage : state.error == 3 ? R.string.err_link : state.error == 4 ? R.string.err_app : R.string.err_download);
        set(card.detail, detail);
        card.detail.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
        card.detail.setTextColor(state.error != 0 ? Ui.SIGNAL : Ui.SOFT);
        set(card.button, percent != null ? percent : host.getString(button));
        boolean strong = percent == null && state.status != StoreEngine.Status.INSTALLED;
        card.button.setTextColor(strong ? Ui.ON_SIGNAL : Ui.CREAM);
        card.button.setBackground(Ui.shape(strong ? Ui.SIGNAL : Ui.RAISED, 18));
        int width = state.percent < 0 ? 0 : card.view.getWidth() * state.percent / 100;
        if (card.bar.getLayoutParams().width != width) {
            card.bar.getLayoutParams().width = width;
            card.bar.requestLayout();
        }
        if (card.icon.getDrawable() == null) {
            Bitmap picture = store.icon(entry);
            if (picture != null) card.icon.setImageBitmap(picture);
            else if (state.installed != null && state.installed.applicationInfo != null) {
                card.icon.setImageDrawable(state.installed.applicationInfo.loadIcon(host.getPackageManager()));
            }
            card.letter.setVisibility(card.icon.getDrawable() == null ? View.VISIBLE : View.GONE);
        }
        card.view.setContentDescription(entry.name + ", " + card.button.getText() + ", " + detail);
        return state.busy();
    }

    private static void set(TextView view, String value) { if (!value.contentEquals(view.getText())) view.setText(value); }
}
