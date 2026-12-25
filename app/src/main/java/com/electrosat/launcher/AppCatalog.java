package com.electrosat.launcher;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Parsed catalog.json: the apps offered in the launcher's App store. */
final class AppCatalog {
    static final int MAX_APPS = 100;

    static final class Entry {
        final String name;
        final String version;
        final String description;
        final String apkUrl;
        final String iconUrl;

        Entry(String name, String version, String description, String apkUrl, String iconUrl) {
            this.name = name;
            this.version = version;
            this.description = description;
            this.apkUrl = apkUrl;
            this.iconUrl = iconUrl;
        }
    }

    private AppCatalog() { }

    static List<Entry> parse(String body) throws JSONException {
        JSONArray list = new JSONObject(body).getJSONArray("apps");
        List<Entry> entries = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (int i = 0; i < list.length() && entries.size() < MAX_APPS; i++) {
            JSONObject app = list.optJSONObject(i);
            if (app == null) continue;
            String name = clean(app, "name", 80);
            String apk = clean(app, "apkUrl", 2000);
            String icon = clean(app, "iconUrl", 2000);
            if (name.isEmpty() || !apk.startsWith("https://") || !names.add(name)) continue;
            entries.add(new Entry(name, clean(app, "version", 32), clean(app, "description", 160), apk,
                    icon.startsWith("https://") ? icon : ""));
        }
        return entries;
    }

    private static String clean(JSONObject source, String key, int max) {
        String value = source.isNull(key) ? "" : source.optString(key, "").replaceAll("\\s+", " ").trim();
        return value.length() > max ? value.substring(0, max) : value;
    }
}
