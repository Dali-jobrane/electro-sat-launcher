package com.electrosat.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** An installed app, with the colour its artwork gives to the screen. */
final class AppInfo {
    final String pkg;
    final String activity;
    final String name;
    final Drawable icon;
    final Drawable banner;
    final int color;

    AppInfo(String pkg, String activity, String name, Drawable icon, Drawable banner) {
        this.pkg = pkg;
        this.activity = activity;
        this.name = name;
        this.icon = icon;
        this.banner = banner;
        color = tone(banner != null ? banner : icon);
    }

    /** The strongest hue in the artwork, brought to a brightness that works behind white text. */
    static int tone(Drawable art) {
        if (art == null) return Ui.RAISED;
        int size = 24;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Rect bounds = art.copyBounds();
        art.setBounds(0, 0, size, size);
        art.draw(new Canvas(bitmap));
        art.setBounds(bounds);
        int[] pixels = new int[size * size];
        bitmap.getPixels(pixels, 0, size, 0, 0, size, size);
        bitmap.recycle();
        float[] weight = new float[24];
        float[] hsv = new float[3];
        for (int pixel : pixels) {
            if (Color.alpha(pixel) < 128) continue;
            Color.colorToHSV(pixel, hsv);
            weight[(int) (hsv[0] / 15f) % 24] += hsv[1] * hsv[2];
        }
        int best = 0;
        for (int i = 1; i < 24; i++) if (weight[i] > weight[best]) best = i;
        if (weight[best] < size * size * .02f) return 0xFF3A4B6B; // black and white artwork
        return Color.HSVToColor(new float[]{best * 15f + 7.5f, .78f, .62f});
    }
}
