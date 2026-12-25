package com.electrosat.launcher;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * The ways to reach the shop. A TV has no keyboard to type a number or a link, so the code beside the
 * list opens whichever one has the focus on a phone.
 */
final class ContactPage extends Page {
    private static final int CODE = 250;

    private ImageView code;

    ContactPage(ElectroSatActivity host) { super(host, R.string.contact, R.string.contact_info); }

    @Override void fill() {
        View focused = body.findFocus();
        Object key = focused == null ? null : focused.getTag();
        body.removeAllViews();
        List<Contact> contacts = host.contacts();
        if (contacts.isEmpty()) {
            message(host.getString(R.string.contact_none));
        } else {
            LinearLayout row = new LinearLayout(host);
            row.setClipChildren(false);
            row.setClipToPadding(false);
            row.setPadding(0, Ui.u(12), 0, 0);
            code = new ImageView(host);
            code.setScaleType(ImageView.ScaleType.CENTER);
            code.setBackground(Ui.shape(Color.WHITE, 16));
            row.addView(code, new LinearLayout.LayoutParams(Ui.u(CODE), Ui.u(CODE)));
            LinearLayout list = new LinearLayout(host);
            list.setOrientation(LinearLayout.VERTICAL);
            list.setClipChildren(false);
            list.addView(Ui.text(host, host.getString(R.string.contact_scan), 24, Ui.CREAM, true));
            TextView how = Ui.text(host, host.getString(R.string.contact_text), 15, Ui.SOFT, false);
            how.setPadding(0, Ui.u(8), 0, Ui.u(18));
            list.addView(how);
            for (Contact contact : contacts) list.addView(line(contact), lineParams());
            LinearLayout.LayoutParams listParams = new LinearLayout.LayoutParams(0, -2, 1f);
            listParams.setMarginStart(Ui.u(40));
            row.addView(list, listParams);
            body.addView(row, new LinearLayout.LayoutParams(-1, -2));
            show(contacts.get(0));
            // The code stays in view while a long list moves beside it.
            ImageView current = code;
            current.setTranslationY(scroll.getScrollY());
            scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> current.setTranslationY(y));
        }
        if (focused != null) {
            View again = key == null ? null : body.findViewWithTag(key);
            if (again != null) again.requestFocus(); else focus();
        }
    }

    private static LinearLayout.LayoutParams lineParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Ui.u(68));
        params.bottomMargin = Ui.u(10);
        return params;
    }

    private View line(Contact contact) {
        LinearLayout line = new LinearLayout(host);
        line.setTag(contact.target());
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(Ui.u(20), 0, Ui.u(20), 0);
        line.setBackground(Ui.shape(Ui.SURFACE, 14));
        line.setFocusable(true);
        line.setClickable(true);
        line.setOnClickListener(v -> show(contact));
        line.setOnFocusChangeListener((v, focused) -> {
            Ui.focus(v, focused, 14, 1.012f);
            if (focused) show(contact);
        });
        line.addView(Ui.icon(host, contact.icon(), Ui.SIGNAL), new LinearLayout.LayoutParams(Ui.u(28), Ui.u(28)));
        LinearLayout copy = new LinearLayout(host);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(Ui.line(host, contact.name(host), 13, Ui.SOFT, false));
        TextView value = Ui.line(host, contact.shown(), 19, Ui.CREAM, true);
        // Numbers and links read left to right in Arabic too, but start on the page's own side.
        value.setTextDirection(View.TEXT_DIRECTION_LTR);
        value.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
        value.setGravity(Gravity.START);
        value.setPadding(0, Ui.u(4), 0, 0);
        copy.addView(value, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, -2, 1f);
        copyParams.setMarginStart(Ui.u(18));
        line.addView(copy, copyParams);
        return line;
    }

    private void show(Contact contact) {
        boolean[][] dark = QrCode.of(contact.target());
        if (dark == null) return;
        int square = Math.max(1, Ui.u(CODE) / (dark.length + 6)); // white margin for the camera
        int size = square * dark.length;
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) pixels[y * size + x] = dark[y / square][x / square] ? Color.BLACK : Color.WHITE;
        BitmapDrawable picture = new BitmapDrawable(host.getResources(), Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888));
        picture.setTargetDensity(picture.getBitmap().getDensity()); // drawn as it is, so every edge stays sharp
        code.setImageDrawable(picture);
        code.setContentDescription(host.getString(R.string.contact_scan) + ", " + contact.name(host));
    }
}
