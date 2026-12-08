package com.gathin.tvhome.smarthome;

import android.content.Context;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.io.File;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;

/** Private, opt-in connection. Invalid imports leave the previous configuration untouched. */
final class Config {
    static final int MAX_BYTES = 32768;
    static final String PUSHED = "config.json";
    static final String STAGED = "smarthome-config.json";
    static final String PREFS = "smarthome_connection";
    final String url;
    final String token;
    final String weatherEntity;
    final boolean enabled;
    final List<Ha.ConfigItem> items;

    private Config(String url, String token, List<Ha.ConfigItem> items, String weatherEntity, boolean enabled) {
        this.url = url;
        this.token = token;
        this.items = items;
        this.weatherEntity = weatherEntity;
        this.enabled = enabled;
    }

    boolean configured() { return !url.isEmpty() && !token.isEmpty(); }
    boolean connected() { return configured() && enabled; }
    boolean complete() { return connected() && !items.isEmpty(); }

    static Config parse(String json) throws Exception {
        if (json == null || json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw new IllegalArgumentException("Configuration size");
        JSONTokener input = new JSONTokener(json);
        Object value = input.nextValue();
        if (!(value instanceof JSONObject) || input.nextClean() != 0) throw new IllegalArgumentException("Configuration format");
        JSONObject o = (JSONObject) value;
        if (!(o.get("url") instanceof String) || !(o.get("token") instanceof String)
                || o.has("enabled") && !(o.get("enabled") instanceof Boolean)
                || o.has("weather_entity") && !(o.get("weather_entity") instanceof String)) {
            throw new IllegalArgumentException("Configuration fields");
        }
        String url = Ha.normalizeUrl(o.getString("url"));
        String token = o.getString("token").trim();
        if (!Ha.validUrl(url) || !HaClient.allowedBase(url) || token.isEmpty()
                || token.length() > 8192 || token.chars().anyMatch(ch -> ch <= 32 || ch >= 127)) {
            throw new IllegalArgumentException("Invalid connection");
        }
        String weather = o.optString("weather_entity", "");
        if (!weather.isEmpty() && !weather.matches("weather\\.[a-z0-9_]+")) throw new IllegalArgumentException("Weather entity");
        List<Ha.ConfigItem> items = Ha.parseItems(o.getJSONArray("entities"));
        if (items.isEmpty() && weather.isEmpty()) throw new IllegalArgumentException("No configured entities");
        return new Config(url, token, items, weather, o.optBoolean("enabled", true));
    }

    static Config load(Context c) {
        try {
            android.content.SharedPreferences prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            Config parsed = parse(prefs.getString("config", ""));
            return new Config(parsed.url, parsed.token, parsed.items, parsed.weatherEntity,
                    prefs.getBoolean("enabled", parsed.enabled));
        } catch (Exception e) {
            return new Config("", "", Collections.emptyList(), "", false);
        }
    }

    /** Bounded before decoding; shared by DocumentsUI and the shell-only provider. */
    static String read(InputStream input) throws IOException {
        if (input == null) throw new IOException("No configuration stream");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int n; (n = input.read(buffer)) != -1;) {
            if (Thread.currentThread().isInterrupted() || output.size() + n > MAX_BYTES) throw new IOException("Configuration size");
            output.write(buffer, 0, n);
        }
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(output.toByteArray())).toString();
    }

    static boolean save(Context c, String json) {
        try {
            Config parsed = parse(json);
            return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString("config", json).putBoolean("enabled", parsed.enabled).commit();
        } catch (Exception ignored) { return false; }
    }

    static boolean setEnabled(Context c, boolean enabled) {
        if (!load(c).configured()) return false;
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("enabled", enabled).commit();
    }

    static boolean clear(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit();
    }

    static boolean importPushed(Context c) {
        File f = new File(c.getFilesDir(), STAGED);
        if (!f.isFile()) return false;
        try {
            if (f.length() > MAX_BYTES) return false;
            try (InputStream input = Files.newInputStream(f.toPath())) { return save(c, read(input)); }
        } catch (Exception e) {
            return false;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }
}
