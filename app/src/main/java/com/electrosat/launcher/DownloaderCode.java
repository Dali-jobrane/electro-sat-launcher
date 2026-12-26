package com.electrosat.launcher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a code of the Downloader app into the address it stands for. The codes belong to the AFTVnews
 * URL Shortener, whose public information page (the code with a "+") names each code's destination.
 */
final class DownloaderCode {
    static final int MAX_DIGITS = 12;
    private static final String SERVICE = "https://go.aftvnews.com/";
    private static final int MAX_PAGE_BYTES = 256 * 1024;
    private static final Pattern DESTINATION = Pattern.compile("id=\"copy_url\"[^>]*>\\s*([^<]+?)\\s*<");
    private static final Pattern ENTITY = Pattern.compile("&(amp|quot|lt|gt|#0*39|#x27);");

    private DownloaderCode() { }

    /** Returns null when no such code exists. */
    static String destination(String code) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(SERVICE + code + "+").openConnection();
        try {
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("User-Agent", "Electro-Sat-Launcher (Android TV)");
            int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_NOT_FOUND) return null;
            if (status != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + status);
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while (body.size() < MAX_PAGE_BYTES && (count = in.read(buffer)) != -1) body.write(buffer, 0, count);
            }
            return read(new String(body.toByteArray(), StandardCharsets.UTF_8));
        } finally { connection.disconnect(); }
    }

    static String read(String page) throws IOException {
        Matcher found = DESTINATION.matcher(page);
        if (found.find()) return plain(found.group(1));
        if (page.contains("does not exist")) return null;
        throw new IOException("The page has changed");
    }

    private static String plain(String html) {
        Matcher entity = ENTITY.matcher(html);
        StringBuffer out = new StringBuffer();
        while (entity.find()) {
            String name = entity.group(1);
            entity.appendReplacement(out, name.equals("amp") ? "&" : name.equals("quot") ? "\"" : name.equals("lt") ? "<" : name.equals("gt") ? ">" : "'");
        }
        return entity.appendTail(out).toString();
    }
}
