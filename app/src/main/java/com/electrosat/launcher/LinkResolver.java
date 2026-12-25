package com.electrosat.launcher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.CookieManager;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the APK behind a link that does not end in .apk: a redirect, a file with no extension, or a
 * page that starts the download by itself. The file is recognised by its first bytes, not its name.
 */
final class LinkResolver {
    static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 11; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";
    private static final int MAX_REQUESTS = 12;
    private static final int MAX_PAGE_BYTES = 512 * 1024;
    private static final int FLAGS = Pattern.CASE_INSENSITIVE;
    private static final Pattern REFRESH = Pattern.compile("<meta[^>]+http-equiv\\s*=\\s*[\"']?refresh[^>]*?url\\s*=\\s*['\"]?([^\"'>]+)", FLAGS);
    private static final Pattern APK = Pattern.compile("[\"'=(]\\s*([^\"'<>()\\r\\n]+?\\.apk(?:[?#][^\"'<>()\\s]*)?)\\s*(?=[\"'>)\\s])", FLAGS);
    private static final Pattern SCRIPT = Pattern.compile("(?:location(?:\\.href)?\\s*=|location\\.(?:assign|replace)\\s*\\(|window\\.open\\s*\\()\\s*[\"']([^\"']+)[\"']", FLAGS);
    private static final Pattern FRAME = Pattern.compile("<iframe[^>]+src\\s*=\\s*[\"']?([^\"'\\s>]+)", FLAGS);
    private static final Pattern DOWNLOAD = Pattern.compile("<a\\b(?=[^>]*\\sdownload\\b)[^>]*?\\shref\\s*=\\s*[\"']?([^\"'\\s>]+)", FLAGS);

    static final class Result {
        final String url;
        final String referer;
        final String cookies;

        Result(String url, String referer, String cookies) {
            this.url = url;
            this.referer = referer;
            this.cookies = cookies;
        }
    }

    private static final class Step {
        final URL url;
        final String referer;

        Step(URL url, String referer) {
            this.url = url;
            this.referer = referer;
        }
    }

    private final boolean httpsOnly;
    private final CookieManager cookies = new CookieManager();

    LinkResolver(boolean httpsOnly) { this.httpsOnly = httpsOnly; }

    /** Returns the file's address, or null when the page needs a browser to reveal it. */
    Result resolve(String address) throws IOException {
        Deque<Step> queue = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        queue.add(new Step(new URL(address), null));
        IOException failure = null;
        boolean answered = false;
        for (int requests = 0; requests < MAX_REQUESTS && !queue.isEmpty(); ) {
            Step step = queue.poll();
            String scheme = step.url.getProtocol();
            if (!(scheme.equals("https") || (!httpsOnly && scheme.equals("http"))) || !seen.add(step.url.toString())) continue;
            requests++;
            try {
                List<Step> next = new ArrayList<>();
                if (visit(step, next)) return new Result(step.url.toString(), step.referer, cookieHeader(step.url));
                answered = true;
                // The best guess of this page is tried before anything found earlier.
                Collections.reverse(next);
                for (Step found : next) queue.addFirst(found);
            } catch (IOException e) { failure = e; }
        }
        if (!answered && failure != null) throw failure;
        return null;
    }

    private boolean visit(Step step, List<Step> next) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) step.url.openConnection();
        try {
            connection.setInstanceFollowRedirects(false); // Followed here, so cookies and https are kept.
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", "*/*");
            if (step.referer != null) connection.setRequestProperty("Referer", step.referer);
            String cookie = cookieHeader(step.url);
            if (cookie != null) connection.setRequestProperty("Cookie", cookie);
            int code = connection.getResponseCode();
            storeCookies(step.url, connection.getHeaderFields());
            if (code >= 300 && code < 400) {
                String location = connection.getHeaderField("Location");
                if (location != null) add(next, step.url, location, step.referer);
                return false;
            }
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while (body.size() < MAX_PAGE_BYTES && (count = in.read(buffer)) != -1) {
                    body.write(buffer, 0, count);
                    if (body.size() >= 4 && isZip(body.toByteArray())) return true;
                }
            }
            String self = step.url.toString();
            for (String link : links(new String(body.toByteArray(), StandardCharsets.UTF_8))) add(next, step.url, link, self);
            return false;
        } finally { connection.disconnect(); }
    }

    /** Links on a page that may lead to the file, the most likely first. */
    static List<String> links(String page) {
        List<String> found = new ArrayList<>();
        for (Pattern pattern : new Pattern[]{APK, DOWNLOAD, REFRESH, SCRIPT, FRAME}) {
            Matcher matcher = pattern.matcher(page);
            while (matcher.find() && found.size() < 20) {
                String link = matcher.group(1).trim().replace("&amp;", "&").replace("\\/", "/");
                int target = link.toLowerCase().indexOf("url=");
                if (pattern == APK && target >= 0 && !link.startsWith("http")) link = link.substring(target + 4);
                if (!found.contains(link)) found.add(link);
            }
        }
        return found;
    }

    private static boolean isZip(byte[] data) { return data[0] == 'P' && data[1] == 'K' && data[2] == 3 && data[3] == 4; }

    private static void add(List<Step> next, URL base, String link, String referer) {
        try { next.add(new Step(new URL(base, link.trim().replace(" ", "%20")), referer)); }
        catch (IOException ignored) { }
    }

    private void storeCookies(URL url, Map<String, List<String>> headers) {
        try { cookies.put(url.toURI(), headers); } catch (Exception ignored) { }
    }

    private String cookieHeader(URL url) {
        try {
            URI uri = url.toURI();
            List<String> values = cookies.get(uri, Collections.emptyMap()).get("Cookie");
            return values == null || values.isEmpty() ? null : String.join("; ", values);
        } catch (Exception e) { return null; }
    }
}
