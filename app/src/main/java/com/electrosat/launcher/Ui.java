package com.electrosat.launcher;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * Colours, type and focus treatment. All sizes are in units of a 960 x 540 screen and scale with the
 * real one, because TV boxes report very different densities for the same picture.
 */
final class Ui {
    static final int NIGHT = 0xFF0B1220;
    static final int SURFACE = 0xFF162033;
    static final int RAISED = 0xFF22304A;
    static final int CREAM = 0xFFF6F3EA;
    static final int SOFT = 0xFFAAB5C8;
    static final int SIGNAL = 0xFFFFBC0D;
    static final int ON_SIGNAL = 0xFF1C1500;
    static final int ALERT = 0xFFFF9D92;
    static final int MARGIN = 48;

    private static float unit = 1f;
    static Typeface regular = Typeface.DEFAULT;
    static Typeface bold = Typeface.DEFAULT_BOLD;

    private Ui() { }

    @SuppressWarnings("deprecation")
    static void prepare(Context context) {
        DisplayMetrics screen = new DisplayMetrics();
        context.getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(screen);
        unit = Math.min(Math.max(screen.widthPixels, screen.heightPixels) / 960f, Math.min(screen.widthPixels, screen.heightPixels) / 540f);
        try {
            regular = context.getResources().getFont(R.font.readex_regular);
            bold = context.getResources().getFont(R.font.readex_bold);
        } catch (Resources.NotFoundException e) { // The system font still works.
            regular = Typeface.DEFAULT;
            bold = Typeface.DEFAULT_BOLD;
        }
    }

    static int u(float value) { return Math.round(value * unit); }

    static TextView text(Context context, CharSequence value, float size, int color, boolean strong) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * unit);
        view.setTypeface(strong ? bold : regular);
        view.setIncludeFontPadding(false);
        view.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        return view;
    }

    static TextView line(Context context, CharSequence value, float size, int color, boolean strong) {
        TextView view = text(context, value, size, color, strong);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    static ImageView icon(Context context, int drawable, int color) {
        ImageView view = new ImageView(context);
        view.setImageResource(drawable);
        view.setColorFilter(color);
        return view;
    }

    /** A small yellow number. */
    static TextView count(Context context, int value) {
        TextView view = line(context, String.valueOf(value), 13, ON_SIGNAL, true);
        view.setGravity(Gravity.CENTER);
        view.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
        view.setMinWidth(u(22));
        view.setPadding(u(6), 0, u(6), 0);
        view.setBackground(shape(SIGNAL, 11));
        return view;
    }

    static GradientDrawable shape(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(u(radius));
        return shape;
    }

    static void round(View view, float radius) {
        view.setClipToOutline(true);
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline outline) { outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), u(radius)); }
        });
    }

    /** The one focus treatment used everywhere: a signal-yellow ring and a slight lift. */
    static void focus(View view, boolean focused, float radius, float scale) {
        if (focused) {
            GradientDrawable ring = new GradientDrawable();
            ring.setCornerRadius(u(radius));
            ring.setStroke(u(2.5f), SIGNAL);
            view.setForeground(ring);
        } else {
            view.setForeground(null);
        }
        view.animate().scaleX(focused ? scale : 1f).scaleY(focused ? scale : 1f).setDuration(140).start();
        view.setTranslationZ(focused ? u(6) : 0f);
    }

    static boolean rtl(View view) { return view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL; }
}
