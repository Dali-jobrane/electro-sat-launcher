package com.electrosat.launcher;

import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** The message about a new version of the launcher: what it brings, then its download. */
final class UpdateNotice extends Layer {
    private static final int WIDTH = 540;
    private static final int PADDING = 32;
    /** A key pressed as the message appears was meant for what was there before. */
    private static final long GUARD_MS = 700L;

    private final boolean uninvited;
    private long openedAt;
    private LinearLayout news;
    private List<String> shownNotes;
    private LinearLayout progress;
    private TextView percent;
    private View done;
    private TextView failed;
    private TextView yes;
    private TextView no;

    UpdateNotice(ElectroSatActivity host, boolean uninvited) {
        super(host);
        this.uninvited = uninvited;
    }

    @Override boolean covers() { return false; }

    @Override View build() {
        Updater updater = host.updater();
        openedAt = SystemClock.elapsedRealtime();
        FrameLayout screen = new FrameLayout(host);
        screen.setBackgroundColor(0xC8050912);
        screen.setClickable(true); // a mouse must not reach what is behind
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.u(PADDING), Ui.u(26), Ui.u(PADDING), Ui.u(28));
        box.setBackground(Ui.shape(Ui.SURFACE, 22));
        box.setClipChildren(false);
        box.setClipToPadding(false);

        LinearLayout head = new LinearLayout(host);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(host);
        logo.setImageResource(R.drawable.logo);
        head.addView(logo, new LinearLayout.LayoutParams(Ui.u(96), Ui.u(48)));
        LinearLayout copy = new LinearLayout(host);
        copy.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.text(host, host.getString(R.string.notice_title), 21, Ui.CREAM, true);
        copy.addView(title);
        TextView versions = Ui.line(host, host.getString(R.string.version_change, host.plain(updater.installedVersion()), host.plain(String.valueOf(updater.available()))), 15, Ui.SOFT, false);
        versions.setPadding(0, Ui.u(7), 0, 0);
        copy.addView(versions);
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, -2, 1f);
        copyParams.setMarginStart(Ui.u(20));
        head.addView(copy, copyParams);
        box.addView(head);

        news = section(box);
        progress = section(box);
        percent = Ui.line(host, "", 16, Ui.CREAM, true);
        progress.addView(percent);
        FrameLayout track = new FrameLayout(host);
        track.setBackground(Ui.shape(Ui.RAISED, 6));
        Ui.round(track, 6);
        done = new View(host);
        done.setBackgroundColor(Ui.SIGNAL);
        track.addView(done, new FrameLayout.LayoutParams(0, -1, Gravity.START));
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(-1, Ui.u(12));
        trackParams.topMargin = Ui.u(12);
        progress.addView(track, trackParams);
        TextView confirm = Ui.text(host, host.getString(R.string.notice_confirm), 14, Ui.SOFT, false);
        confirm.setLineSpacing(0f, 1.15f);
        confirm.setPadding(0, Ui.u(14), 0, 0);
        progress.addView(confirm);

        failed = Ui.text(host, host.getString(R.string.notice_failed), 15, Ui.SIGNAL, false);
        failed.setPadding(0, Ui.u(20), 0, 0);
        box.addView(failed);

        LinearLayout buttons = new LinearLayout(host);
        buttons.setClipChildren(false);
        yes = button(true);
        yes.setOnClickListener(v -> host.updater().act());
        no = button(false);
        no.setOnClickListener(v -> host.back());
        buttons.addView(yes, new LinearLayout.LayoutParams(-2, Ui.u(46)));
        LinearLayout.LayoutParams noParams = new LinearLayout.LayoutParams(-2, Ui.u(46));
        noParams.setMarginStart(Ui.u(14));
        buttons.addView(no, noParams);
        LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(-1, -2);
        buttonsParams.topMargin = Ui.u(24);
        box.addView(buttons, buttonsParams);

        screen.addView(box, new FrameLayout.LayoutParams(Ui.u(WIDTH), -2, Gravity.CENTER));
        screen.setAlpha(0f);
        screen.animate().alpha(1f).setDuration(180).start();
        refresh();
        return screen;
    }

    /** They may arrive a moment after the version itself. */
    private void showNotes() {
        List<String> notes = host.updater().notes();
        if (notes.equals(shownNotes)) return;
        shownNotes = notes;
        news.removeAllViews();
        if (!notes.isEmpty()) news.addView(Ui.line(host, host.getString(R.string.notice_new), 16, Ui.CREAM, true));
        for (String note : notes) {
            LinearLayout line = new LinearLayout(host);
            line.addView(Ui.text(host, "•", 15, Ui.SIGNAL, true), new LinearLayout.LayoutParams(Ui.u(18), -2));
            TextView words = Ui.text(host, note, 15, Ui.SOFT, false);
            words.setLineSpacing(0f, 1.15f);
            line.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
            line.setPadding(0, Ui.u(9), 0, 0);
            news.addView(line);
        }
    }

    private LinearLayout section(LinearLayout box) {
        LinearLayout section = new LinearLayout(host);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(0, Ui.u(20), 0, 0);
        box.addView(section);
        return section;
    }

    private TextView button(boolean strong) {
        TextView button = Ui.line(host, "", 16, strong ? Ui.ON_SIGNAL : Ui.CREAM, true);
        button.setGravity(Gravity.CENTER);
        button.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
        button.setEllipsize(null); // a focusable line that can scroll draws its ring in the wrong place
        button.setPadding(Ui.u(26), 0, Ui.u(26), 0);
        button.setBackground(face(strong, false));
        button.setFocusable(true);
        button.setClickable(true);
        button.setDefaultFocusHighlightEnabled(false);
        button.setOnFocusChangeListener((v, focused) -> v.setBackground(face(strong, focused)));
        return button;
    }

    /** The ring is part of the background: cream, because yellow would not show on the yellow button. */
    private static GradientDrawable face(boolean strong, boolean focused) {
        GradientDrawable face = Ui.shape(strong ? Ui.SIGNAL : Ui.RAISED, 23);
        if (focused) face.setStroke(Ui.u(3), Ui.CREAM);
        return face;
    }

    void refresh() {
        if (yes == null) return;
        Updater updater = host.updater();
        Updater.Status status = updater.status();
        boolean loading = status == Updater.Status.DOWNLOADING;
        showNotes();
        news.setVisibility(!loading && news.getChildCount() > 0 ? View.VISIBLE : View.GONE);
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        failed.setVisibility(status == Updater.Status.FAILED ? View.VISIBLE : View.GONE);
        if (loading) {
            percent.setText(host.getString(R.string.downloading, updater.percent()));
            int width = Ui.u(WIDTH - 2 * PADDING) * updater.percent() / 100;
            if (done.getLayoutParams().width != width) {
                done.getLayoutParams().width = width;
                done.requestLayout();
            }
        }
        yes.setText(status == Updater.Status.READY ? R.string.install_update : status == Updater.Status.FAILED ? R.string.notice_again : R.string.notice_go);
        no.setText(loading ? R.string.notice_background : R.string.notice_later);
        // The focus moves before its button goes, so that it never falls behind the message.
        boolean shown = yes.getVisibility() == View.VISIBLE;
        if (loading == !shown) return;
        if (loading) {
            if (yes.isFocused()) no.requestFocus();
            yes.setVisibility(View.GONE);
        } else {
            yes.setVisibility(View.VISIBLE);
            if (no.isFocused()) yes.requestFocus();
        }
        ((LinearLayout.LayoutParams) no.getLayoutParams()).setMarginStart(loading ? 0 : Ui.u(14));
        no.requestLayout();
    }

    @Override boolean onKey(int key) {
        return uninvited && SystemClock.elapsedRealtime() - openedAt < GUARD_MS
                && (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_NUMPAD_ENTER || key == KeyEvent.KEYCODE_BUTTON_A);
    }

    @Override void focus() { if (yes.getVisibility() == View.VISIBLE) yes.requestFocus(); else no.requestFocus(); }
}
