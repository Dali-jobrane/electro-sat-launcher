package com.electrosat.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

/**
 * Opens a download page in a hidden browser and reports the file it starts to download. Used only
 * when LinkResolver finds nothing, for pages whose address is worked out by a script.
 */
final class PageDownload {
    interface Listener { void onResult(LinkResolver.Result result, String userAgent); }

    private static final long TIMEOUT_MS = 30000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> finish(null, null);
    private final Listener listener;
    private WebView web;

    @SuppressLint("SetJavaScriptEnabled")
    PageDownload(Activity activity, String address, Listener listener) {
        this.listener = listener;
        try {
            web = new WebView(activity);
            WebSettings settings = web.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setAllowFileAccess(false);
            settings.setAllowContentAccess(false);
            settings.setMediaPlaybackRequiresUserGesture(true);
            web.setFocusable(false);
            web.setAlpha(0f);
            web.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            web.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    // Pages may move on, but only over https, never into another app.
                    return !"https".equalsIgnoreCase(request.getUrl().getScheme());
                }
            });
            web.setDownloadListener((url, userAgent, disposition, mimeType, length) -> {
                if (!url.startsWith("https://")) { finish(null, null); return; }
                finish(new LinkResolver.Result(url, address, CookieManager.getInstance().getCookie(url)), userAgent);
            });
            ((ViewGroup) activity.getWindow().getDecorView()).addView(web, new FrameLayout.LayoutParams(1, 1));
            web.loadUrl(address);
            handler.postDelayed(timeout, TIMEOUT_MS);
        } catch (RuntimeException e) { // Some TV boxes ship without a WebView.
            handler.post(timeout);
        }
    }

    void cancel() {
        handler.removeCallbacks(timeout);
        WebView view = web;
        web = null;
        if (view == null) return;
        view.setDownloadListener(null);
        view.stopLoading();
        if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
        view.destroy();
    }

    private void finish(LinkResolver.Result result, String userAgent) {
        // Left until after the browser's own callback has returned, because it is destroyed here.
        handler.post(() -> {
            if (done) return;
            done = true;
            cancel();
            listener.onResult(result, userAgent);
        });
    }

    private boolean done;
}
