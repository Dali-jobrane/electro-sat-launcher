package com.electrosat.launcher;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** An app on the home row or in a grid: its TV banner, or its icon and name on its own colour. */
@SuppressLint("ViewConstructor")
final class Tile extends FrameLayout {
    static final float RADIUS = 12f;
    Runnable onFocused;

    private Tile(Context context) {
        super(context);
        setFocusable(true);
        setClickable(true);
    }

    static Tile app(Context context, AppInfo app) {
        Tile tile = new Tile(context);
        FrameLayout art = new FrameLayout(context);
        art.setBackground(tint(app.color));
        Ui.round(art, RADIUS);
        ImageView image = new ImageView(context);
        if (app.banner != null) {
            image.setImageDrawable(copy(app.banner));
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            art.addView(image, new LayoutParams(-1, -1));
        } else {
            LinearLayout stack = new LinearLayout(context);
            stack.setOrientation(LinearLayout.VERTICAL);
            stack.setGravity(Gravity.CENTER);
            image.setImageDrawable(copy(app.icon));
            stack.addView(image, new LinearLayout.LayoutParams(Ui.u(42), Ui.u(42)));
            TextView name = Ui.line(context, app.name, 12, Ui.CREAM, true);
            name.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            name.setPadding(Ui.u(8), Ui.u(7), Ui.u(8), 0);
            stack.addView(name, new LinearLayout.LayoutParams(-1, -2));
            art.addView(stack, new LayoutParams(-1, -1));
        }
        tile.addView(art, new LayoutParams(-1, -1));
        tile.setContentDescription(app.name);
        return tile;
    }

    /** A tile that is not an app: the TV button before an app is chosen, or "add". */
    static Tile action(Context context, int icon, String label, int background, int color) {
        Tile tile = new Tile(context);
        LinearLayout stack = new LinearLayout(context);
        stack.setOrientation(LinearLayout.VERTICAL);
        stack.setGravity(Gravity.CENTER);
        stack.setBackground(Ui.shape(background, RADIUS));
        stack.addView(Ui.icon(context, icon, color), new LinearLayout.LayoutParams(Ui.u(30), Ui.u(30)));
        TextView name = Ui.line(context, label, 12, color, true);
        name.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        name.setPadding(Ui.u(8), Ui.u(7), Ui.u(8), 0);
        stack.addView(name, new LinearLayout.LayoutParams(-1, -2));
        tile.addView(stack, new LayoutParams(-1, -1));
        tile.setContentDescription(label);
        return tile;
    }

    /** The wide TV button: always in the brand's yellow, so it is found without reading. */
    static Tile tv(Context context, String label) {
        Tile tile = new Tile(context);
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.u(18), 0, Ui.u(16), 0);
        row.setBackground(Ui.shape(Ui.SIGNAL, RADIUS));
        row.addView(Ui.icon(context, R.drawable.ic_tv, Ui.ON_SIGNAL), new LinearLayout.LayoutParams(Ui.u(44), Ui.u(44)));
        LinearLayout copy = new LinearLayout(context);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(Ui.line(context, context.getString(R.string.tv_eyebrow), 13, 0xCC1C1500, false));
        TextView name = Ui.text(context, label, 17, Ui.ON_SIGNAL, true);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setPadding(0, Ui.u(4), 0, 0);
        copy.addView(name);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
        params.setMarginStart(Ui.u(14));
        row.addView(copy, params);
        tile.addView(row, new LayoutParams(-1, -1));
        tile.setContentDescription(context.getString(R.string.tv_eyebrow) + ", " + name.getText());
        return tile;
    }

    @Override protected void onFocusChanged(boolean focused, int direction, android.graphics.Rect previous) {
        super.onFocusChanged(focused, direction, previous);
        Ui.focus(this, focused, RADIUS, 1.07f);
        if (focused && onFocused != null) onFocused.run();
    }

    /** One drawable cannot be shown at two sizes at once, and an app can be on several tiles. */
    static Drawable copy(Drawable art) {
        if (art == null || art.getConstantState() == null) return art;
        return art.getConstantState().newDrawable().mutate();
    }

    static GradientDrawable tint(int color) {
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{mix(color, .55f), mix(color, .24f)});
        shape.setCornerRadius(Ui.u(RADIUS));
        return shape;
    }

    private static int mix(int color, float amount) {
        int result = 0xFF000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int over = (color >> shift) & 0xFF;
            int under = (Ui.SURFACE >> shift) & 0xFF;
            result |= Math.round(under + (over - under) * amount) << shift;
        }
        return result;
    }
}
