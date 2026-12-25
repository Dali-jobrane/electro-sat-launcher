package com.electrosat.launcher;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONException;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Feeds the ticker from the dashboard, and from the last copy when there is no internet. */
final class Announcements {
    private static final String PREF = "announcements_json";

    private final SharedPreferences prefs;
    private final LiveRepo repo;
    private final AnnouncementBar bar;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable fetch = this::fetch;
    private AnnouncementFeed feed;
    private String shown;
    private boolean active;

    Announcements(SharedPreferences prefs, LiveRepo repo, AnnouncementBar bar) {
        this.prefs = prefs;
        this.repo = repo;
        this.bar = bar;
        String saved = prefs.getString(PREF, null);
        if (saved != null) try {
            feed = AnnouncementFeed.parse(saved);
            shown = saved;
        } catch (JSONException e) { prefs.edit().remove(PREF).apply(); }
    }

    void onResume() {
        active = true;
        if (feed != null) bar.show(feed);
        fetch();
    }

    void onPause() {
        active = false;
        bar.stop();
        handler.removeCallbacks(fetch);
    }

    void close() { worker.shutdownNow(); }

    private void fetch() {
        handler.removeCallbacks(fetch);
        if (!active || worker.isShutdown()) return;
        worker.execute(() -> {
            String body = null;
            AnnouncementFeed received = null;
            try {
                body = repo.read("announcements.json");
                received = AnnouncementFeed.parse(body);
            } catch (IOException | JSONException | RuntimeException ignored) { }
            final String json = body;
            final AnnouncementFeed result = received;
            handler.post(() -> {
                if (result != null && !json.equals(shown)) {
                    feed = result;
                    shown = json;
                    prefs.edit().putString(PREF, json).apply();
                    if (active) bar.show(feed);
                }
                handler.removeCallbacks(fetch);
                if (active) handler.postDelayed(fetch, LiveRepo.REFRESH_MS);
            });
        });
    }
}
