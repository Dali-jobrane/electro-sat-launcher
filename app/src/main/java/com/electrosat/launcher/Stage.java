package com.electrosat.launcher;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * The background. The focused app's artwork sits at the centre of a set of signal rings, which take
 * the colour of the app and send out one pulse each time the focus lands on something new.
 */
final class Stage extends View {
    private static final int RINGS = 7;

    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArgbEvaluator blend = new ArgbEvaluator();
    private ValueAnimator change;
    private float centreX = -1f;
    private float centreY;
    private int color = 0xFF3A4B6B;
    private float pulse = 1f;

    Stage(Context context) {
        super(context);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.u(1.2f));
    }

    void aim(float x, float y) {
        if (x == centreX && y == centreY) return;
        centreX = x;
        centreY = y;
        invalidate();
    }

    void tune(int next) {
        if (change != null) change.cancel();
        final int from = color;
        change = ValueAnimator.ofFloat(0f, 1f);
        change.setDuration(620);
        change.setInterpolator(new DecelerateInterpolator(1.6f));
        change.addUpdateListener(animation -> {
            pulse = (float) animation.getAnimatedValue();
            color = (int) blend.evaluate(Math.min(1f, pulse * 1.6f), from, next);
            invalidate();
        });
        change.start();
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(Ui.NIGHT);
        if (centreX < 0f) return;
        float reach = getWidth() * .62f;
        glow.setShader(new RadialGradient(centreX, centreY, reach,
                new int[]{alpha(color, 0xC0), alpha(color, 0x55), alpha(color, 0)}, new float[]{0f, .42f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, getWidth(), getHeight(), glow);
        float step = Ui.u(58);
        float first = Ui.u(118);
        for (int i = 0; i < RINGS; i++) {
            // The pulse travels outwards through the rings and fades with distance.
            float near = 1f - Math.min(1f, Math.abs(pulse * (RINGS + 2) - i - 1f));
            float strength = (1f - i / (float) RINGS) * (.16f + .5f * near * (pulse < 1f ? 1f : 0f));
            ring.setColor(alpha(Ui.CREAM, Math.round(strength * 255)));
            canvas.drawCircle(centreX, centreY, first + i * step, ring);
        }
    }

    private static int alpha(int color, int alpha) { return (color & 0x00FFFFFF) | (alpha << 24); }
}
