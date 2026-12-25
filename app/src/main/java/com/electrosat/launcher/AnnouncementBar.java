package com.electrosat.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * News-style ticker at the bottom of the home screen. The messages follow one another in an endless
 * strip that repeats without a gap, so the bar never empties until it is turned off on the dashboard.
 * The strip runs in the reading direction of its first message.
 */
final class AnnouncementBar extends View {
    interface HeightListener { void onHeightChanged(int heightPx); }

    /** One message with its coloured title and the separator that follows it. */
    private static final class Segment {
        Layout label;
        Layout message;
        boolean rtl;
        int content;
        int width;
    }

    private final HeightListener heightListener;
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Segment> segments = new ArrayList<>();
    private final int labelGap = dp(10);
    private final int separatorGap = dp(26);
    private String shownKey = "";
    private boolean running;
    private boolean stripRtl;
    private float stripWidth;
    private float speed;
    private float offset;
    private long lastFrame;

    AnnouncementBar(Context context, HeightListener heightListener) {
        super(context);
        this.heightListener = heightListener;
        setBackgroundColor(0xF21C1C1E);
        setElevation(dp(8));
        setFocusable(false);
        dot.setColor(0xFFE9B858);
        setVisibility(GONE);
    }

    /** Applies a feed. The strip keeps its place when nothing visible has changed. */
    void show(AnnouncementFeed feed) {
        StringBuilder key = new StringBuilder().append(feed.barHeightDp).append('|').append(feed.speedDpPerSecond);
        for (AnnouncementFeed.Item item : feed.items) key.append('\u0001').append(item.key());
        if (!key.toString().equals(shownKey)) {
            shownKey = key.toString();
            build(feed);
        }
        if (!running) {
            running = true;
            lastFrame = 0L;
        }
        invalidate();
    }

    /** Stops all movement, for when the launcher is not on screen. */
    void stop() { running = false; }

    private void build(AnnouncementFeed feed) {
        segments.clear();
        stripWidth = 0f;
        offset = 0f;
        lastFrame = 0L;
        speed = dp(feed.speedDpPerSecond);
        for (AnnouncementFeed.Item item : feed.items) {
            Segment segment = new Segment();
            segment.label = line(item.label, feed.textSizeSp, item.accent, Typeface.BOLD);
            segment.message = line(item.message, feed.textSizeSp, 0xFFFFFFFF, Typeface.NORMAL);
            segment.rtl = startsRightToLeft(item.message);
            segment.content = segment.label.getWidth() + labelGap + segment.message.getWidth();
            segment.width = segment.content + separatorGap * 2;
            segments.add(segment);
            stripWidth += segment.width;
        }
        boolean visible = !segments.isEmpty();
        stripRtl = visible && segments.get(0).rtl;
        int height = visible ? dp(feed.barHeightDp) : 0;
        if (visible && getLayoutParams() != null) {
            getLayoutParams().height = height;
            requestLayout();
        }
        setContentDescription(description(feed));
        setVisibility(visible ? VISIBLE : GONE);
        heightListener.onHeightChanged(height);
    }

    // Moved by elapsed time, not an Animator, so a TV with animations turned off still scrolls.
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (segments.isEmpty()) return;
        long now = System.nanoTime();
        if (running && lastFrame != 0L) {
            // A long pause between frames must not make the text jump.
            float seconds = Math.min(0.1f, (now - lastFrame) / 1_000_000_000f);
            offset = (offset + seconds * speed) % stripWidth;
        }
        lastFrame = now;

        // edge is where the next segment starts: the left side going right, or the right side going left.
        float edge = stripRtl ? getWidth() + offset : -offset;
        for (int i = 0; stripRtl ? edge > 0 : edge < getWidth(); i = (i + 1) % segments.size()) {
            Segment segment = segments.get(i);
            float left = stripRtl ? edge - segment.width : edge;
            if (left < getWidth() && left + segment.width > 0) drawSegment(canvas, segment, left);
            edge = stripRtl ? left : edge + segment.width;
        }
        if (running) postInvalidateOnAnimation();
    }

    private void drawSegment(Canvas canvas, Segment segment, float left) {
        float content = stripRtl ? left + separatorGap * 2 : left;
        float label = segment.rtl ? content + segment.message.getWidth() + labelGap : content;
        float message = segment.rtl ? content : content + segment.label.getWidth() + labelGap;
        drawLine(canvas, segment.label, label);
        drawLine(canvas, segment.message, message);
        float centre = stripRtl ? left + separatorGap : left + segment.content + separatorGap;
        canvas.drawCircle(centre, getHeight() / 2f, dp(3), dot);
    }

    private void drawLine(Canvas canvas, Layout line, float x) {
        canvas.save();
        canvas.translate(x, (getHeight() - line.getHeight()) / 2f);
        line.draw(canvas);
        canvas.restore();
    }

    private Layout line(String value, int sizeSp, int color, int style) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(Typeface.create("sans-serif", style));
        paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sizeSp, getResources().getDisplayMetrics()));
        paint.setColor(color);
        int width = (int) Math.ceil(Layout.getDesiredWidth(value, paint)) + 1;
        return StaticLayout.Builder.obtain(value, 0, value.length(), paint, width)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .setIncludePad(false)
                .build();
    }

    private static String description(AnnouncementFeed feed) {
        StringBuilder text = new StringBuilder();
        for (AnnouncementFeed.Item item : feed.items) text.append(item.label).append(": ").append(item.message).append(". ");
        return text.toString();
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

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}
