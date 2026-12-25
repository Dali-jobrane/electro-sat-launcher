package com.electrosat.launcher;

import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A panel at the side of the screen with a short list of choices. */
final class Sheet extends Layer {
    private final Drawable image;
    private final String title;
    private final LinearLayout rows;
    private View first;
    private String note;

    Sheet(ElectroSatActivity host, String title, Drawable image) {
        super(host);
        this.title = title;
        this.image = image;
        rows = new LinearLayout(host);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(Ui.u(20), Ui.u(6), Ui.u(20), Ui.u(24));
        rows.setClipToPadding(false);
    }

    /** A few words between the title and the choices. */
    Sheet explain(String text) {
        note = text;
        return this;
    }

    Sheet add(int icon, String label, boolean selected, Runnable action) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.u(16), 0, Ui.u(16), 0);
        row.setBackground(Ui.shape(selected ? 0x33FFBC0D : Ui.RAISED, 12));
        row.setFocusable(true);
        row.setClickable(true);
        row.addView(Ui.icon(host, icon, selected ? Ui.SIGNAL : Ui.CREAM), new LinearLayout.LayoutParams(Ui.u(22), Ui.u(22)));
        TextView text = Ui.line(host, label, 16, Ui.CREAM, true);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1f);
        textParams.setMarginStart(Ui.u(14));
        row.addView(text, textParams);
        row.setOnFocusChangeListener((v, focused) -> Ui.focus(v, focused, 12, 1.03f));
        row.setOnClickListener(v -> {
            host.back();
            action.run();
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Ui.u(52));
        params.topMargin = Ui.u(10);
        rows.addView(row, params);
        if (first == null || selected) first = row;
        return this;
    }

    @Override boolean covers() { return false; }

    @Override View build() {
        FrameLayout screen = new FrameLayout(host);
        screen.setBackgroundColor(0x99060A12);
        LinearLayout panel = new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Ui.SURFACE);
        LinearLayout head = new LinearLayout(host);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.u(24), Ui.u(44), Ui.u(24), Ui.u(14));
        if (image != null) {
            ImageView picture = new ImageView(host);
            picture.setImageDrawable(image);
            LinearLayout.LayoutParams pictureParams = new LinearLayout.LayoutParams(Ui.u(44), Ui.u(44));
            pictureParams.setMarginEnd(Ui.u(14));
            head.addView(picture, pictureParams);
        }
        TextView name = Ui.text(host, title, 21, Ui.CREAM, true);
        name.setMaxLines(2);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        panel.addView(head);
        if (note != null) {
            TextView about = Ui.text(host, note, 15, Ui.SOFT, false);
            about.setLineSpacing(0f, 1.25f);
            about.setPadding(Ui.u(24), 0, Ui.u(24), Ui.u(10));
            panel.addView(about);
        }
        ScrollView scroll = new ScrollView(host);
        scroll.setFocusable(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(rows);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        screen.addView(panel, new FrameLayout.LayoutParams(Ui.u(340), -1, Gravity.END));
        panel.setTranslationX(Ui.rtl(host.root()) ? -Ui.u(60) : Ui.u(60));
        panel.animate().translationX(0f).setDuration(180).start();
        return screen;
    }

    @Override void focus() { if (first != null) first.requestFocus(); }
}
