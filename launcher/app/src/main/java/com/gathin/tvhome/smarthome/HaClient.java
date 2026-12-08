package com.gathin.tvhome.smarthome;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** One cancellable sequence of small requests. No redirects, retries, or global state downloads. */
final class HaClient {
    static final class Reply {
        final int code;
        final String body;
        Reply(int code, String body) { this.code = code; this.body = body; }
        boolean ok() { return code >= 200 && code < 300; }
    }

    private static final int TIMEOUT_MS = 4000;
    private static final int MAX_BODY = 128 * 1024;
    private final String base;
    private final String token;
    private volatile boolean cancelled;
    private HttpURLConnection connection;

    HaClient(String base, String token) { this.base = base; this.token = token; }

    /** Cleartext is confined to literal private/loopback IPv4; no DNS names can rebind to public hosts. */
    static boolean allowedBase(String base) {
        try {
            URI u = new URI(base);
            if (u.getHost() == null || u.getUserInfo() != null || u.getQuery() != null || u.getFragment() != null
                    || u.getPort() < -1 || u.getPort() > 65535) return false;
            if ("https".equals(u.getScheme())) return true;
            if (!"http".equals(u.getScheme())) return false;
            String[] octets = u.getHost().split("\\.", -1);
            if (octets.length != 4) return false;
            int[] address = new int[4];
            for (int i = 0; i < 4; i++) {
                if (!octets[i].matches("0|[1-9][0-9]{0,2}")) return false;
                address[i] = Integer.parseInt(octets[i]);
                if (address[i] > 255) return false;
            }
            return address[0] == 10 || address[0] == 127
                    || address[0] == 192 && address[1] == 168
                    || address[0] == 172 && address[1] >= 16 && address[1] <= 31;
        } catch (Exception e) { return false; }
    }

    synchronized void cancel() {
        cancelled = true;
        if (connection != null) connection.disconnect();
    }

    boolean cancelled() { return cancelled || Thread.currentThread().isInterrupted(); }

    Reply get(String path) {
        if (!path.matches("/api/states/(light|switch|cover|media_player|remote|weather|sun)\\.[a-z0-9_]+")) return new Reply(0, "");
        return request("GET", path, null);
    }

    Reply post(String path, String body) {
        if ("/api/services/remote/send_command".equals(path)) {
            if (!singleRemotePulse(body)) return new Reply(0, "");
            return request("POST", path, body);
        }
        if (!path.matches("/api/services/(light|switch|cover|media_player)/(toggle|turn_on|turn_off|open_cover|stop_cover|close_cover|set_cover_position)")) {
            return new Reply(0, "");
        }
        return request("POST", path, body);
    }

    private static boolean singleRemotePulse(String body) {
        try {
            JSONObject o = new JSONObject(body);
            return o.length() == 4 && o.get("entity_id") instanceof String
                    && o.getString("entity_id").matches("remote\\.[a-z0-9_]+")
                    && o.get("device") instanceof String && !o.getString("device").isEmpty()
                    && o.get("command") instanceof String && !o.getString("command").isEmpty()
                    && !o.getString("command").regionMatches(true, 0, "b64:", 0, 4)
                    && o.get("num_repeats") instanceof Number && o.getDouble("num_repeats") == 1;
        } catch (Exception ignored) { return false; }
    }

    private Reply request(String method, String path, String body) {
        HttpURLConnection c = null;
        try {
            synchronized (this) {
                if (cancelled() || !allowedBase(base)) return new Reply(0, "");
                c = (HttpURLConnection) new URL(base + path).openConnection();
                connection = c;
            }
            c.setRequestMethod(method);
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("Accept", "application/json");
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(b.length);
                if (cancelled()) return new Reply(0, "");
                try (OutputStream out = c.getOutputStream()) { out.write(b); }
            }
            if (cancelled()) return new Reply(0, "");
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            return new Reply(code, in == null ? "" : read(in));
        } catch (IOException | RuntimeException e) {
            return new Reply(0, ""); // Never expose URLs, headers, or credentials through exceptions.
        } finally {
            if (c != null) c.disconnect();
            synchronized (this) { if (connection == c) connection = null; }
        }
    }

    private String read(InputStream in) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; !cancelled() && (n = s.read(buf)) > 0; ) {
                if (out.size() + n > MAX_BODY) throw new IOException("Response limit");
                out.write(buf, 0, n);
            }
            if (cancelled()) throw new IOException("Cancelled");
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }
}
