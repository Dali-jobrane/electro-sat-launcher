package com.electrosat.launcher;

import android.annotation.SuppressLint;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/** The home screen and what is open over it. Only the top one can take the focus. */
@SuppressLint("ViewConstructor")
final class Layers extends FrameLayout {
    private final List<Layer> stack = new ArrayList<>();
    private final ViewGroup home;
    private final Runnable focusHome;
    private View homeFocus;

    Layers(ElectroSatActivity host, ViewGroup home, Runnable focusHome) {
        super(host);
        this.home = home;
        this.focusHome = focusHome;
        addView(home, new LayoutParams(-1, -1));
    }

    boolean isHome() { return stack.isEmpty(); }

    Layer top() { return stack.isEmpty() ? null : stack.get(stack.size() - 1); }

    List<Layer> all() { return new ArrayList<>(stack); }

    void open(Layer layer) {
        View focused = findFocus();
        if (stack.isEmpty()) homeFocus = focused; else top().returnFocus = focused;
        layer.view = layer.build();
        stack.add(layer);
        addView(layer.view, new LayoutParams(-1, -1));
        // Focused before the one underneath is blocked, so the focus never drops to nothing.
        layer.focus();
        settle();
        if (layer.covers()) {
            layer.view.setAlpha(0f);
            layer.view.animate().alpha(1f).setDuration(160).start();
        }
    }

    boolean back() {
        if (stack.isEmpty()) return false;
        if (top().onBack()) return true;
        Layer closed = stack.remove(stack.size() - 1);
        settle();
        if (stack.isEmpty()) {
            if (homeFocus == null || !homeFocus.isAttachedToWindow() || !homeFocus.requestFocus()) focusHome.run();
        } else {
            Layer next = top();
            if (next.returnFocus == null || !next.returnFocus.isAttachedToWindow() || !next.returnFocus.requestFocus()) next.focus();
        }
        removeView(closed.view);
        closed.onClosed();
        return true;
    }

    void closeAll() { while (back()) { /* each layer cleans up after itself */ } }

    private void settle() {
        boolean visible = true;
        for (int i = stack.size() - 1; i >= 0; i--) {
            Layer layer = stack.get(i);
            place(layer.view, i == stack.size() - 1, visible);
            visible &= !layer.covers();
        }
        place(home, stack.isEmpty(), visible);
    }

    private static void place(View view, boolean active, boolean visible) {
        ((ViewGroup) view).setDescendantFocusability(active ? FOCUS_AFTER_DESCENDANTS : FOCUS_BLOCK_DESCENDANTS);
        view.setVisibility(visible ? VISIBLE : INVISIBLE);
        view.setImportantForAccessibility(active ? IMPORTANT_FOR_ACCESSIBILITY_YES : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }
}
