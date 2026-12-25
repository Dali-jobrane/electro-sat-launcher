package com.electrosat.launcher;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * Parsed announcements.json. Understands both the original format (enabled/label/message)
 * and version 2 (active/style/items), which the dashboard writes.
 */
final class AnnouncementFeed {
    static final int MAX_ITEMS = 10;
    private static final int MAX_LABEL = 16;
    private static final int MAX_MESSAGE = 500;

    static final class Item {
        final String label;
        final String message;
        final int accent;
        final long startMs;
        final long endMs;

        Item(String label, String message, int accent, long startMs, long endMs) {
            this.label = label;
            this.message = message;
            this.accent = accent;
            this.startMs = startMs;
            this.endMs = endMs;
        }

        String key() { return label + '\u0000' + message + '\u0000' + accent; }
    }

    final List<Item> items = new ArrayList<>();
    int barHeightDp = 24;
    int textSizeSp = 13;
    int speedDpPerSecond = 70;
    long holdMs = 10000L;

    static AnnouncementFeed parse(String body) throws JSONException {
        JSONObject json = new JSONObject(body);
        AnnouncementFeed feed = new AnnouncementFeed();
        JSONArray list = json.optJSONArray("items");
        if (list == null) {
            if (json.optBoolean("enabled", false)) feed.add(json);
            return feed;
        }
        JSONObject style = json.optJSONObject("style");
        if (style != null) {
            String size = style.optString("size");
            if (size.equals("medium")) { feed.barHeightDp = 32; feed.textSizeSp = 16; }
            else if (size.equals("large")) { feed.barHeightDp = 42; feed.textSizeSp = 20; }
            String speed = style.optString("speed");
            if (speed.equals("slow")) feed.speedDpPerSecond = 45;
            else if (speed.equals("fast")) feed.speedDpPerSecond = 110;
            feed.holdMs = Math.max(4, Math.min(60, style.optInt("holdSeconds", 10))) * 1000L;
        }
        if (!json.optBoolean("active", false)) return feed;
        for (int i = 0; i < list.length() && feed.items.size() < MAX_ITEMS; i++) {
            JSONObject item = list.optJSONObject(i);
            if (item != null && item.optBoolean("enabled", false)) feed.add(item);
        }
        return feed;
    }

    /** Items whose schedule includes the given time, in the order set on the dashboard. */
    List<Item> activeAt(long now) {
        List<Item> active = new ArrayList<>();
        for (Item item : items) if (now >= item.startMs && now < item.endMs) active.add(item);
        return active;
    }

    private void add(JSONObject source) {
        String message = clip(source.optString("message", ""), MAX_MESSAGE);
        if (message.isEmpty()) return;
        String label = clip(source.optString("label", ""), MAX_LABEL);
        long start;
        long end;
        try {
            start = time(source, "start", Long.MIN_VALUE);
            end = time(source, "end", Long.MAX_VALUE);
        } catch (DateTimeParseException e) {
            return; // A broken schedule must not leave an offer on screen forever.
        }
        items.add(new Item(label.isEmpty() ? "OFFERS" : label, message, accent(source.optString("color")), start, end));
    }

    private static long time(JSONObject source, String name, long fallback) {
        if (source.isNull(name)) return fallback;
        String value = source.optString(name, "").trim();
        return value.isEmpty() ? fallback : Instant.parse(value).toEpochMilli();
    }

    private static String clip(String value, int max) {
        String line = value.replaceAll("\\s+", " ").trim();
        if (line.length() <= max) return line;
        int end = Character.isHighSurrogate(line.charAt(max - 1)) ? max - 1 : max;
        return line.substring(0, end);
    }

    private static int accent(String color) {
        switch (color) {
            case "red": return 0xFFFF7A6B;
            case "green": return 0xFF6FDC97;
            case "blue": return 0xFF7DBBFF;
            default: return 0xFFFFC45A;
        }
    }
}
