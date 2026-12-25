package com.electrosat.launcher;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Bottom announcement bar. Short messages stay still, long ones scroll once from end to end,
 * and several messages take turns. Arabic messages are laid out and scrolled right to left.
 */
final class AnnouncementBar extends LinearLayout {
    interface HeightListener { void onHeightChanged(int heightPx); }

    private final TextView label;
    private final TextView message;
    private final FrameLayout track;
    private final HeightListener heightListener;
    private final Runnable advance = this::showNext;
    private final Choreographer.FrameCallback frame = this::onFrame;

    private List<AnnouncementFeed.Item> active = new ArrayList<>();
    private AnnouncementFeed feed;
    private String shownKey = "";
    private int index;
    private boolean running;
    private long scrollStartNanos;
    private float scrollFrom;
    private float scrollTo;

    AnnouncementBar(Context context, HeightListener heightListener) {
        super(context);
        this.heightListener = heightListener;
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundColor(0xF21C1C1E);
        setPadding(dp(18), 0, dp(18), 0);
        setElevation(dp(8));
        setFocusable(false);
        setClickable(false);
        label = line(Typeface.BOLD);
        label.setPadding(dp(9), dp(1), dp(9), dp(1));
        addView(label, new LayoutParams(-2, -2));
        track = new FrameLayout(context);
        track.setClipChildren(true);
        LayoutParams trackParams = new LayoutParams(0, -1, 1f);
        trackParams.setMarginStart(dp(14));
        addView(track, trackParams);
        message = line(Typeface.NORMAL);
        message.setTextColor(0xFFFFFFFF);
        message.setGravity(Gravity.CENTER_VERTICAL);
        track.addView(message, new FrameLayout.LayoutParams(-2, -1, Gravity.LEFT));
        setVisibility(GONE);
    }

    /** Applies a feed. Keeps the current message moving when nothing visible has changed. */
    void show(AnnouncementFeed next, long now) {
        List<AnnouncementFeed.Item> items = next.activeAt(now);
        StringBuilder key = new StringBuilder().append(next.barHeightDp).append('|')
                .append(next.speedDpPerSecond).append('|').append(next.holdMs);
        for (AnnouncementFeed.Item item : items) key.append('\u0001').append(item.key());
        if (running && key.toString().equals(shownKey)) return;
        halt();
        shownKey = key.toString();
        feed = next;
        active = items;
        running = true;
        if (active.isEmpty()) {
            setVisibility(GONE);
            heightListener.onHeightChanged(0);
            return;
        }
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, feed.textSizeSp - 2);
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, feed.textSizeSp);
        int height = dp(feed.barHeightDp);
        if (getLayoutParams() != null) {
            getLayoutParams().height = height;
            requestLayout();
        }
        setVisibility(VISIBLE);
        heightListener.onHeightChanged(height);
        index = -1;
        showNext();
    }

    /** Stops all movement, for when the launcher is not on screen. */
    void stop() {
        halt();
        running = false;
    }

    private void halt() {
        removeCallbacks(advance);
        Choreographer.getInstance().removeFrameCallback(frame);
        message.animate().cancel();
        message.setAlpha(1f);
    }

    private void showNext() {
        if (!running || active.isEmpty()) return;
        index = (index + 1) % active.size();
        AnnouncementFeed.Item item = active.get(index);
        boolean rtl = startsRightToLeft(item.message);

        setLayoutDirection(rtl ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
        label.setText(item.label);
        label.setTextColor(item.accent);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(7));
        pill.setColor((item.accent & 0x00FFFFFF) | 0x26000000);
        label.setBackground(pill);
        message.setTextDirection(rtl ? TEXT_DIRECTION_RTL : TEXT_DIRECTION_LTR);
        message.setText(item.message);

        // Measured directly so the text is never cut to the width of the screen.
        label.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int room = getResources().getDisplayMetrics().widthPixels - getPaddingLeft() - getPaddingRight()
                - label.getMeasuredWidth() - dp(14);
        int width = (int) Math.ceil(message.getPaint().measureText(item.message)) + dp(4);
        message.getLayoutParams().width = width;
        message.requestLayout();

        if (width <= room) {
            message.setTranslationX(rtl ? room - width : 0);
            if (active.size() > 1) {
                message.setAlpha(0f);
                message.animate().alpha(1f).setDuration(350).start();
                postDelayed(advance, feed.holdMs);
            }
            return;
        }
        scrollFrom = rtl ? -width : room;
        scrollTo = rtl ? room : -width;
        message.setTranslationX(scrollFrom);
        scrollStartNanos = 0L;
        Choreographer.getInstance().postFrameCallback(frame);
    }

    // Driven by frame time, not an Animator, so a TV with animations turned off still scrolls.
    private void onFrame(long nanos) {
        if (!running) return;
        if (scrollStartNanos == 0L) scrollStartNanos = nanos;
        float moved = (nanos - scrollStartNanos) / 1_000_000_000f * dp(feed.speedDpPerSecond);
        if (moved >= Math.abs(scrollTo - scrollFrom)) {
            showNext();
            return;
        }
        message.setTranslationX(scrollFrom + (scrollTo > scrollFrom ? moved : -moved));
        Choreographer.getInstance().postFrameCallback(frame);
    }

    static boolean startsRightToLeft(String value) {
        for (int i = 0; i < value.length(); i += Character.charCount(value.codePointAt(i))) {
            byte direction = Character.getDirectionality(value.codePointAt(i));
            if (direction == Character.DIRECTIONALITY_LEFT_TO_RIGHT) return false;
            if (direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT
                    || direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC) return true;
        }
        return false;
    }

    private TextView line(int style) {
        TextView view = new TextView(getContext());
        view.setSingleLine(true);
        view.setTypeface(Typeface.create("sans-serif", style));
        return view;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}
