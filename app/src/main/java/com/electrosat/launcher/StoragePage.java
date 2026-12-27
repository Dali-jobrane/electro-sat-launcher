package com.electrosat.launcher;

import android.content.Intent;
import android.net.Uri;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The free space, and under it the apps that can be removed. Android asks before it removes one. */
final class StoragePage extends Page {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<View> rows = new ArrayList<>();
    private List<Storage.App> apps;
    private boolean closed;

    StoragePage(ElectroSatActivity host) { super(host, R.string.storage, R.string.storage_info); }

    @Override View build() {
        View built = super.build();
        load();
        return built;
    }

    /** Also after coming back from Android's question, when an app may be gone. */
    @Override void onResume() { load(); }

    @Override void onAppsChanged() { load(); }

    @Override void onClosed() {
        closed = true;
        worker.shutdownNow();
    }

    private void load() {
        if (closed) return;
        worker.execute(() -> {
            List<Storage.App> found = Storage.removable(host);
            handler.post(() -> {
                if (closed) return;
                apps = found;
                fill();
            });
        });
    }

    @Override void fill() {
        View focused = body.findFocus();
        int place = focused == null ? -1 : rows.indexOf(focused);
        String pkg = focused == null ? null : (String) focused.getTag();
        int y = scroll.getScrollY();
        body.removeAllViews();
        rows.clear();
        body.addView(gauge());
        if (apps == null || apps.isEmpty()) {
            message(host.getString(apps == null ? R.string.loading : R.string.storage_empty));
            if (focused != null) focus();
            return;
        }
        for (Storage.App app : apps) {
            View row = row(app, rows.isEmpty());
            rows.add(row);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Ui.u(60));
            params.bottomMargin = Ui.u(9);
            body.addView(row, params);
        }
        // The same app keeps the focus; after a removal, the one that took its place gets it.
        if (view == null || focused == null && view.findFocus() == null) return;
        View again = pkg == null ? null : body.findViewWithTag(pkg);
        if (again == null) again = rows.get(Math.max(0, Math.min(place, rows.size() - 1)));
        again.requestFocus();
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    @Override void focus() {
        View first = rows.isEmpty() ? body.getChildAt(1) : rows.get(0);
        if (first == null || !first.requestFocus()) view.requestFocus();
    }

    private View gauge() {
        Storage.Space space = Storage.space();
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.u(20), Ui.u(14), Ui.u(20), Ui.u(16));
        box.setBackground(Ui.shape(Ui.SURFACE, 14));
        LinearLayout line = new LinearLayout(host);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(Ui.line(host, host.getString(R.string.storage_of, Storage.size(host, space.free), Storage.size(host, space.total)), 17, Ui.CREAM, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        if (space.isLow()) line.addView(Ui.line(host, host.getString(R.string.storage_low), 14, Ui.ALERT, true));
        box.addView(line);
        FrameLayout track = new FrameLayout(host);
        track.setBackground(Ui.shape(Ui.RAISED, 6));
        Ui.round(track, 6);
        LinearLayout parts = new LinearLayout(host);
        View used = new View(host);
        used.setBackgroundColor(space.isLow() ? 0xFFE0584C : Ui.SIGNAL);
        parts.addView(used, new LinearLayout.LayoutParams(0, -1, space.usedPercent()));
        parts.addView(new View(host), new LinearLayout.LayoutParams(0, -1, 100 - space.usedPercent()));
        track.addView(parts, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(-1, Ui.u(12));
        trackParams.topMargin = Ui.u(12);
        box.addView(track, trackParams);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = Ui.u(12);
        box.setLayoutParams(params);
        return box;
    }

    private View row(Storage.App app, boolean top) {
        LinearLayout row = new LinearLayout(host);
        row.setTag(app.pkg);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.u(16), 0, Ui.u(16), 0);
        row.setBackground(Ui.shape(Ui.SURFACE, 14));
        row.setFocusable(true);
        row.setClickable(true);
        ImageView icon = new ImageView(host);
        icon.setImageDrawable(app.icon);
        row.addView(icon, new LinearLayout.LayoutParams(Ui.u(42), Ui.u(42)));
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.setMarginStart(Ui.u(16));
        row.addView(Ui.line(host, app.name, 17, Ui.CREAM, true), nameParams);
        String size = Storage.size(host, app.size);
        LinearLayout.LayoutParams sizeParams = new LinearLayout.LayoutParams(-2, -2);
        sizeParams.setMarginStart(Ui.u(16));
        sizeParams.setMarginEnd(Ui.u(18));
        row.addView(Ui.line(host, size, 15, Ui.SOFT, false), sizeParams);

        LinearLayout button = new LinearLayout(host);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setPadding(Ui.u(14), 0, Ui.u(16), 0);
        button.setBackground(Ui.shape(Ui.RAISED, 18));
        ImageView bin = Ui.icon(host, R.drawable.ic_delete, Ui.ALERT);
        button.addView(bin, new LinearLayout.LayoutParams(Ui.u(18), Ui.u(18)));
        TextView label = Ui.line(host, host.getString(R.string.delete), 14, Ui.CREAM, true);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-2, -2);
        labelParams.setMarginStart(Ui.u(7));
        button.addView(label, labelParams);
        row.addView(button, new LinearLayout.LayoutParams(-2, Ui.u(36)));

        row.setOnFocusChangeListener((v, focused) -> {
            Ui.focus(v, focused, 14, 1.012f);
            button.setBackground(Ui.shape(focused ? 0xFF7D2F2A : Ui.RAISED, 18));
            bin.setColorFilter(focused ? Ui.CREAM : Ui.ALERT);
            if (focused && top) scroll.post(() -> scroll.smoothScrollTo(0, 0)); // with the free space above it
        });
        row.setOnClickListener(v -> host.start(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.pkg))));
        row.setContentDescription(app.name + ", " + size + ", " + host.getString(R.string.delete));
        return row;
    }
}
