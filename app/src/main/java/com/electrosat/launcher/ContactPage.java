package com.electrosat.launcher;

import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The shop's WhatsApp. A TV has no keyboard to type a number, so a phone opens the chat from a code. */
final class ContactPage extends Page {
    private static final String NUMBER = "+216 21 073 516"; // Also in drawable-nodpi/contact_qr.png.

    ContactPage(ElectroSatActivity host) { super(host, R.string.contact, R.string.contact_info); }

    @Override void fill() {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.u(20), 0, 0);
        row.setFocusable(true);
        row.setDefaultFocusHighlightEnabled(false);
        ImageView code = new ImageView(host);
        code.setImageResource(R.drawable.contact_qr);
        code.setBackground(Ui.shape(0xFFFFFFFF, 16));
        Ui.round(code, 16);
        code.setContentDescription(host.getString(R.string.contact_scan));
        row.addView(code, new LinearLayout.LayoutParams(Ui.u(250), Ui.u(250)));
        LinearLayout copy = new LinearLayout(host);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(Ui.text(host, host.getString(R.string.contact_scan), 26, Ui.CREAM, true));
        TextView how = Ui.text(host, host.getString(R.string.contact_text), 16, Ui.SOFT, false);
        how.setLineSpacing(0f, 1.25f);
        how.setPadding(0, Ui.u(12), 0, Ui.u(26));
        copy.addView(how);
        TextView number = Ui.text(host, NUMBER, 30, Ui.SIGNAL, true);
        number.setTextDirection(View.TEXT_DIRECTION_LTR);
        copy.addView(number);
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, -2, 1f);
        copyParams.setMarginStart(Ui.u(44));
        copyParams.setMarginEnd(Ui.u(80));
        row.addView(copy, copyParams);
        body.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }
}
