package com.electrosat.launcher;

import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/** Every installed app, to open one or to choose one for the home screen. */
final class AppsPage extends Page {
    enum Purpose { OPEN, TV, FAVORITE }

    private static final int COLUMNS = 5;
    private static final int GAP = 14;

    private final Purpose purpose;
    private String filter = "";

    AppsPage(ElectroSatActivity host, Purpose purpose) {
        super(host, purpose == Purpose.OPEN ? R.string.all_apps : purpose == Purpose.TV ? R.string.pick_tv : R.string.pick_favorite,
                purpose == Purpose.OPEN ? R.string.apps_hint : R.string.hint_ok);
        this.purpose = purpose;
    }

    @Override View build() {
        View built = super.build();
        EditText search = new EditText(host);
        search.setHint(R.string.search);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setTypeface(Ui.regular);
        search.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.u(15));
        search.setTextColor(Ui.CREAM);
        search.setHintTextColor(Ui.SOFT);
        search.setBackground(Ui.shape(Ui.RAISED, 20));
        search.setPadding(Ui.u(18), 0, Ui.u(18), 0);
        search.setOnFocusChangeListener((v, focused) -> Ui.focus(v, focused, 20, 1.02f));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                filter = s.toString().trim().toLowerCase();
                fill();
            }
        });
        corner.addView(search, new LinearLayout.LayoutParams(Ui.u(220), Ui.u(40)));
        return built;
    }

    @Override void fill() {
        View focused = body.findFocus();
        Object key = focused == null ? null : focused.getTag();
        body.removeAllViews();
        if (!host.library().isLoaded()) { message(host.getString(R.string.loading)); return; }
        List<AppInfo> shown = new ArrayList<>();
        for (AppInfo app : host.library().all()) {
            if (purpose == Purpose.FAVORITE && host.library().isFavorite(app)) continue;
            if (app.name.toLowerCase().contains(filter)) shown.add(app);
        }
        if (shown.isEmpty()) { message(host.getString(R.string.no_match)); return; }
        LinearLayout row = null;
        for (int i = 0; i < shown.size(); i++) {
            if (i % COLUMNS == 0) {
                row = new LinearLayout(host);
                row.setClipChildren(false);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Ui.u(92));
                params.bottomMargin = Ui.u(GAP);
                body.addView(row, params);
            }
            AppInfo app = shown.get(i);
            Tile tile = Tile.app(host, app);
            tile.setTag(app.pkg);
            tile.setOnClickListener(v -> choose(app));
            if (purpose == Purpose.OPEN) tile.setOnLongClickListener(v -> { host.openOptions(app, false); return true; });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1f);
            if (i % COLUMNS != 0) params.setMarginStart(Ui.u(GAP));
            row.addView(tile, params);
        }
        for (int i = shown.size() % COLUMNS; i != 0 && i < COLUMNS; i++) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1f);
            params.setMarginStart(Ui.u(GAP));
            row.addView(new View(host), params);
        }
        if (key != null) {
            View again = body.findViewWithTag(key);
            if (again != null) again.requestFocus(); else focus();
        }
    }

    private void choose(AppInfo app) {
        if (purpose == Purpose.OPEN) { host.launch(app); return; }
        host.back();
        if (purpose == Purpose.TV) host.library().setTvApp(app);
        else if (!host.library().addFavorite(app)) host.say(host.getString(R.string.home_full, AppLibrary.MAX_FAVORITES));
    }

    @Override void onAppsChanged() { fill(); }
}
