package com.electrosat.launcher;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** One way to reach the shop, from contact.json. The owner chooses them on the dashboard. */
final class Contact {
    static final int MAX = 12;
    /** Shown until the file has been read once. */
    static final List<Contact> FIRST = Collections.singletonList(new Contact("whatsapp", "", "+216 21 073 516"));
    private static final List<String> TYPES = Arrays.asList("whatsapp", "phone", "facebook", "instagram", "tiktok", "youtube", "telegram", "website", "email");

    final String type;
    private final String label;
    private final String value;

    private Contact(String type, String label, String value) {
        this.type = type;
        this.label = label;
        this.value = value;
    }

    /** Only what is switched on, in the dashboard's order. An empty list hides the Contact button. */
    static List<Contact> parse(String body) throws JSONException {
        JSONArray list = new JSONObject(body).getJSONArray("links");
        List<Contact> contacts = new ArrayList<>();
        for (int i = 0; i < list.length() && contacts.size() < MAX; i++) {
            JSONObject link = list.optJSONObject(i);
            if (link == null || !link.optBoolean("enabled", false)) continue;
            Contact contact = new Contact(link.optString("type"), clean(link.optString("label")), clean(link.optString("value")));
            if (contact.isValid()) contacts.add(contact);
        }
        return contacts;
    }

    private static String clean(String text) { return text.replaceAll("\\s+", " ").trim(); }

    private boolean isValid() {
        if (!TYPES.contains(type) || label.length() > 40 || target().length() > QrCode.MAX_BYTES) return false;
        if (isNumber()) return value.matches("\\+?[0-9 ]{6,24}");
        if (type.equals("email")) return value.matches("[^\\s@/?&]+@[^\\s@/?&]+");
        return value.startsWith("https://");
    }

    boolean isNumber() { return type.equals("whatsapp") || type.equals("phone"); }

    /** What a phone opens after reading the code. */
    String target() {
        if (type.equals("whatsapp")) return "https://wa.me/" + value.replaceAll("[^0-9]", "");
        if (type.equals("phone")) return "tel:" + value.replace(" ", "");
        return type.equals("email") ? "mailto:" + value : value;
    }

    /** What a person reads on the TV. */
    String shown() { return value.startsWith("https://") ? value.replaceFirst("^https://(www\\.)?", "").replaceFirst("/$", "") : value; }

    String name(Context context) {
        if (!label.isEmpty()) return label;
        switch (type) {
            case "whatsapp": return "WhatsApp";
            case "facebook": return "Facebook";
            case "instagram": return "Instagram";
            case "tiktok": return "TikTok";
            case "youtube": return "YouTube";
            case "telegram": return "Telegram";
            case "phone": return context.getString(R.string.contact_phone);
            case "email": return context.getString(R.string.contact_email);
            default: return context.getString(R.string.contact_website);
        }
    }

    int icon() {
        switch (type) {
            case "whatsapp": return R.drawable.ic_contact;
            case "phone": return R.drawable.ic_phone;
            case "facebook": return R.drawable.ic_people;
            case "instagram": return R.drawable.ic_camera;
            case "tiktok": return R.drawable.ic_music;
            case "youtube": return R.drawable.ic_play;
            case "telegram": return R.drawable.ic_send;
            case "email": return R.drawable.ic_email;
            default: return R.drawable.ic_language;
        }
    }
}
