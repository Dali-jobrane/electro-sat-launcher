package com.electrosat.launcher;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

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

        Item(String label, String message, int accent) {
            this.label = label;
            this.message = message;
            this.accent = accent;
        }

        String key() { return label + '\u0000' + message + '\u0000' + accent; }
    }

    final List<Item> items = new ArrayList<>();
    int barHeightDp = 24;
    int textSizeSp = 13;
    int speedDpPerSecond = 70;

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
        }
        if (!json.optBoolean("active", false)) return feed;
        for (int i = 0; i < list.length() && feed.items.size() < MAX_ITEMS; i++) {
            JSONObject item = list.optJSONObject(i);
            if (item != null && item.optBoolean("enabled", false)) feed.add(item);
        }
        return feed;
    }

    private void add(JSONObject source) {
        String message = clip(source.optString("message", ""), MAX_MESSAGE);
        if (message.isEmpty()) return;
        String label = clip(source.optString("label", ""), MAX_LABEL);
        items.add(new Item(label.isEmpty() ? "OFFERS" : label, message, accent(source.optString("color"))));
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
