package com.electrosat.launcher;

import android.view.View;

/** Something shown over the home screen: a full page or a side sheet. */
abstract class Layer {
    final ElectroSatActivity host;
    View view;
    View returnFocus;

    Layer(ElectroSatActivity host) { this.host = host; }

    /** Pages hide what is under them; a sheet leaves it visible. */
    boolean covers() { return true; }

    abstract View build();

    /** Gives the focus to the layer's first choice. */
    abstract void focus();

    void onResume() { }

    void onPause() { }

    void onAppsChanged() { }

    void onClosed() { }
}
