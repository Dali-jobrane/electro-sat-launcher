package com.electrosat.launcher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Reads the dashboard's files within seconds of a change. GitHub's file server keeps a branch's files
 * for about five minutes, so the newest commit is asked for first, the way git does, and the file is
 * then read from that commit, whose address is new and so never out of date.
 */
final class LiveRepo {
    static final long REFRESH_MS = 10000L;
    private static final long SHARE_MS = 8000L;       // the bar and the App store share one answer
    private static final long RETRY_MS = 60000L;      // after a refusal, GitHub is left alone for a while
    private static final long STALE_MS = 6 * 60000L;  // then the slower address is used instead
    private static final int MAX_BYTES = 512 * 1024;

    private final String repoUrl;
    private final String rawUrl;
    private final Map<String, String> commits = new HashMap<>();
    private final Map<String, String> bodies = new HashMap<>();
    private String head;
    private long nextCheck;
    private long firstFailure;

    LiveRepo(String repo) { this("https://github.com/" + repo + ".git", "https://raw.githubusercontent.com/" + repo + "/"); }

    LiveRepo(String repoUrl, String rawUrl) {
        this.repoUrl = repoUrl;
        this.rawUrl = rawUrl;
    }

    /** Called from background threads only. */
    synchronized String read(String file) throws IOException {
        long now = System.nanoTime() / 1_000_000L;
        checkHead(now);
        String known = bodies.get(file);
        boolean stale = firstFailure != 0L && now - firstFailure > STALE_MS;
        if (head == null || stale) {
            return get(rawUrl + "main/" + file + "?time=" + System.currentTimeMillis());
        }
        if (known != null && head.equals(commits.get(file))) return known;
        String body = get(rawUrl + head + "/" + file);
        bodies.put(file, body);
        commits.put(file, head);
        return body;
    }

    private void checkHead(long now) {
        if (nextCheck != 0L && now < nextCheck) return;
        try {
            String found = parseHead(get(repoUrl + "/info/refs?service=git-upload-pack"));
            if (found == null) throw new IOException("No main branch");
            head = found;
            firstFailure = 0L;
            nextCheck = now + SHARE_MS;
        } catch (IOException e) {
            if (firstFailure == 0L) firstFailure = now;
            nextCheck = now + RETRY_MS;
        }
    }

    /** Each line is a length, a commit and a branch name. */
    static String parseHead(String refs) {
        for (String line : refs.split("\n")) {
            if (!line.endsWith(" refs/heads/main")) continue;
            String commit = line.substring(0, line.length() - " refs/heads/main".length());
            commit = commit.substring(Math.max(0, commit.length() - 40));
            if (commit.matches("[0-9a-f]{40}")) return commit;
        }
        return null;
    }

    private static String get(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setUseCaches(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                    if (out.size() > MAX_BYTES) throw new IOException("Too large");
                }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally { connection.disconnect(); }
    }
}
