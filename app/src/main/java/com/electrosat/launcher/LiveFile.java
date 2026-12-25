package com.electrosat.launcher;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONException;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Follows one of the dashboard's files while the launcher is on screen, and keeps its last copy for when there is no internet. */
final class LiveFile<T> {
    interface Parser<T> { T parse(String body) throws JSONException; }

    private final SharedPreferences prefs;
    private final String pref;
    private final LiveRepo repo;
    private final String file;
    private final Parser<T> parser;
    private final Consumer<T> show;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable fetch = this::fetch;
    private T value;
    private String shown;
    private boolean active;

    LiveFile(SharedPreferences prefs, String pref, LiveRepo repo, String file, Parser<T> parser, Consumer<T> show) {
        this.prefs = prefs;
        this.pref = pref;
        this.repo = repo;
        this.file = file;
        this.parser = parser;
        this.show = show;
        String saved = prefs.getString(pref, null);
        if (saved != null) try {
            value = parser.parse(saved);
            shown = saved;
        } catch (JSONException e) { prefs.edit().remove(pref).apply(); }
    }

    /** Null until the file has been read once. */
    T value() { return value; }

    void onResume() {
        active = true;
        if (value != null) show.accept(value);
        fetch();
    }

    void onPause() {
        active = false;
        handler.removeCallbacks(fetch);
    }

    void close() { worker.shutdownNow(); }

    private void fetch() {
        handler.removeCallbacks(fetch);
        if (!active || worker.isShutdown()) return;
        worker.execute(() -> {
            String body = null;
            T received = null;
            try {
                body = repo.read(file);
                received = parser.parse(body);
            } catch (IOException | JSONException | RuntimeException ignored) { }
            final String json = body;
            final T result = received;
            handler.post(() -> {
                if (result != null && !json.equals(shown)) {
                    value = result;
                    shown = json;
                    prefs.edit().putString(pref, json).apply();
                    if (active) show.accept(value);
                }
                handler.removeCallbacks(fetch);
                if (active) handler.postDelayed(fetch, LiveRepo.REFRESH_MS);
            });
        });
    }
}
