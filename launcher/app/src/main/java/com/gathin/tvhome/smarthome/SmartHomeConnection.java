package com.gathin.tvhome.smarthome;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Activity-scoped connection. All public-facing methods and listener calls use the main thread. */
final class SmartHomeConnection {
    interface Listener {
        void onStates(List<Ha.Entity> entities, String message);
        void onStatus(String message);
    }

    private static final long REFRESH_MS = 10_000;
    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final Runnable refresh = this::load;
    private Config config;
    private volatile boolean active;
    private volatile int generation;
    private boolean closed;
    private boolean busy;
    private boolean sending;
    private HaClient current;
    private Ha.Call pending;

    SmartHomeConnection(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        config = Config.load(this.context);
    }

    List<Ha.ConfigItem> items() { return config.items; }
    boolean ready() { return config.complete(); }

    void resume() {
        if (closed) return;
        active = true;
        generation++;
        pending = null;
        main.removeCallbacks(refresh);
        if (current != null) current.cancel();
        Config.importPushed(context);
        config = Config.load(context);
        if (ready()) main.post(refresh);
        else listener.onStatus("Not connected");
    }

    void pause() {
        active = false;
        generation++;
        pending = null;
        main.removeCallbacks(refresh);
        if (current != null) current.cancel();
    }

    void close() {
        if (closed) return;
        pause();
        closed = true;
        net.shutdownNow();
    }

    private void load() {
        if (!active || closed || !ready() || busy) return;
        busy = true;
        sending = false;
        int session = generation;
        Config cfg = config;
        HaClient client = new HaClient(cfg.url, cfg.token);
        current = client;
        net.execute(() -> {
            List<Ha.Entity> found = new ArrayList<>();
            String problem = null;
            boolean stop = false;
            try {
                for (Ha.ConfigItem item : cfg.items) {
                    if (client.cancelled() || !active || generation != session) break;
                    Ha.Entity entity = Ha.unavailable(item);
                    if (!stop) {
                        HaClient.Reply reply = client.get(Ha.statePath(item));
                        if (reply.ok()) {
                            try { entity = Ha.parseEntity(item, reply.body); }
                            catch (Exception ignored) { problem = "Invalid response"; }
                        } else {
                            problem = Ha.problem(reply.code);
                            stop = reply.code <= 0 || reply.code == 401 || reply.code == 403;
                        }
                    }
                    found.add(entity);
                }
            } catch (RuntimeException ignored) {
                problem = "Cannot update Home Assistant controls";
            }
            String message = problem == null ? "Updated" : problem;
            main.post(() -> {
                try {
                    if (active && !closed && generation == session && !client.cancelled()) {
                        listener.onStates(found, message);
                    }
                } finally { finish(session, false); }
            });
        });
    }

    /** One pending command interrupts a read. Commands never overlap, retry, or survive pause(). */
    void send(Ha.Call call) {
        if (!active || closed || !allowed(call)) return;
        if (sending || pending != null) {
            // A held slider sends absolute targets. Preserve its final value in one bounded slot;
            // never enqueue/replay a power command and never cancel a command already in flight.
            String next = adjustmentKey(call);
            if (!next.isEmpty() && (pending == null || next.equals(adjustmentKey(pending)))) {
                pending = call;
                listener.onStatus("Sending…");
            }
            return;
        }
        main.removeCallbacks(refresh);
        listener.onStatus("Sending…");
        if (busy) {
            pending = call;
            if (current != null) current.cancel();
        } else execute(call);
    }

    private boolean allowed(Ha.Call call) {
        if (call == null || !ready()) return false;
        try {
            JSONObject body = new JSONObject(call.body);
            String id = body.getString("entity_id");
            for (Ha.ConfigItem item : config.items) {
                if (item.id.equals(id)) {
                    String domain = id.substring(0, id.indexOf('.'));
                    if ("remote".equals(domain)) {
                        if (!"/api/services/remote/send_command".equals(call.path)
                                || !item.device.equals(body.optString("device"))
                                || body.optInt("num_repeats", -1) != 1) return false;
                        for (Ha.RemoteCommand command : item.commands) {
                            if (command.command.equals(body.optString("command"))) return true;
                        }
                        return false;
                    }
                    return call.path.startsWith("/api/services/" + domain + "/");
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    static String adjustmentKey(Ha.Call call) {
        if (call == null) return "";
        try {
            JSONObject body = new JSONObject(call.body);
            String id = body.getString("entity_id");
            if (body.has("brightness_pct")) return id + ":brightness";
            if (body.has("rgb_color") || body.has("color_temp_kelvin")) return id + ":color";
            if (body.has("effect")) return id + ":effect";
            if (body.has("position")) return id + ":position";
        } catch (Exception ignored) { }
        return "";
    }

    private void execute(Ha.Call call) {
        if (!active || closed || !allowed(call)) return;
        busy = true;
        sending = true;
        int session = generation;
        HaClient client = new HaClient(config.url, config.token);
        current = client;
        net.execute(() -> {
            HaClient.Reply reply = client.post(call.path, call.body);
            main.post(() -> {
                try {
                    if (active && !closed && generation == session && !client.cancelled()) {
                        listener.onStatus(reply.ok() ? "Command sent" : Ha.problem(reply.code));
                    }
                } finally { finish(session, true); }
            });
        });
    }

    private void finish(int session, boolean command) {
        busy = false;
        sending = false;
        current = null;
        if (!active || closed) return;
        if (pending != null) {
            Ha.Call call = pending;
            pending = null;
            execute(call);
        } else {
            main.removeCallbacks(refresh);
            main.postDelayed(refresh, generation != session ? 0 : command ? 600 : REFRESH_MS);
        }
    }
}
