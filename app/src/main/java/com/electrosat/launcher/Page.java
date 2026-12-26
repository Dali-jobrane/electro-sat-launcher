package com.electrosat.launcher;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A full-screen page: a large title, a line under it, and a list that scrolls. */
abstract class Page extends Layer {
    private final String title;
    private final String detail;
    /** Beside the title, for a control that belongs to the whole page. */
    LinearLayout corner;
    LinearLayout body;
    ScrollView scroll;

    Page(ElectroSatActivity host, int title, int detail) {
        super(host);
        this.title = host.getString(title);
        this.detail = host.getString(detail);
    }

    @Override View build() {
        FrameLayout screen = new FrameLayout(host);
        screen.setBackgroundColor(Ui.NIGHT);
        LinearLayout column = new LinearLayout(host);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(host);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipChildren(false); // the focus ring reaches a little over the edge of a control
        head.setClipToPadding(false);
        head.setPadding(Ui.u(Ui.MARGIN), Ui.u(26), Ui.u(Ui.MARGIN), Ui.u(6));
        LinearLayout copy = new LinearLayout(host);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(Ui.line(host, title, 30, Ui.CREAM, true));
        TextView under = Ui.line(host, detail, 14, Ui.SOFT, false);
        under.setPadding(0, Ui.u(7), 0, 0);
        copy.addView(under);
        head.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
        corner = new LinearLayout(host);
        corner.setGravity(Gravity.CENTER_VERTICAL);
        corner.setClipChildren(false);
        head.addView(corner, new LinearLayout.LayoutParams(-2, -2));
        column.addView(head);
        scroll = new ScrollView(host);
        scroll.setFocusable(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(Ui.u(26));
        body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(Ui.u(Ui.MARGIN), Ui.u(14), Ui.u(Ui.MARGIN), Ui.u(30));
        scroll.addView(body);
        column.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        screen.addView(column, new FrameLayout.LayoutParams(-1, -1));
        fill();
        return screen;
    }

    abstract void fill();

    void message(String text) {
        TextView view = Ui.text(host, text, 17, Ui.SOFT, false);
        view.setPadding(0, Ui.u(24), 0, 0);
        // Focusable, so the remote still has somewhere to be on an empty page.
        view.setFocusable(true);
        view.setDefaultFocusHighlightEnabled(false);
        body.addView(view);
    }

    @Override void focus() {
        View first = body.getChildCount() == 0 ? null : body.getChildAt(0);
        if (first == null || !first.requestFocus()) view.requestFocus();
    }
}
