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

    /** True when the layer went back a step by itself and stays open. */
    boolean onBack() { return false; }

    /** A key of the remote before anything else sees it; true when it was used. */
    boolean onKey(int key) { return false; }

    void onResume() { }

    void onPause() { }

    void onAppsChanged() { }

    void onClosed() { }
}
