package com.gathin.tvhome.smarthome;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Current local weather beside the clock; requests stop when the launcher is not visible. */
public final class WeatherIndicator {
    private static final long INTERVAL = 300_000;
    private final Context context;
    private final ImageView icon;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable refresh = this::load;
    private final SharedPreferences preferences;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener;
    private boolean active, busy, closed;
    private int generation;
    private HaClient current;

    public WeatherIndicator(Context context, ImageView icon) {
        this.context = context.getApplicationContext();
        this.icon = icon;
        preferences = this.context.getSharedPreferences(Config.PREFS, Context.MODE_PRIVATE);
        listener = (p, key) -> main.post(() -> { if (active && !closed) resume(); });
        preferences.registerOnSharedPreferenceChangeListener(listener);
    }

    public void resume() {
        if (closed || icon == null) return;
        active = true;
        generation++;
        main.removeCallbacks(refresh);
        if (current != null) current.cancel();
        if (!busy) main.post(refresh);
    }

    public void pause() {
        active = false;
        generation++;
        main.removeCallbacks(refresh);
        if (current != null) current.cancel();
    }

    public void close() {
        pause();
        closed = true;
        preferences.unregisterOnSharedPreferenceChangeListener(listener);
        main.removeCallbacksAndMessages(null);
        worker.shutdownNow();
    }

    private void load() {
        if (!active || closed || busy) return;
        Config config = Config.load(context);
        String entity = config.weatherEntity;
        if (!config.connected() || entity.isEmpty()) {
            icon.setVisibility(View.GONE);
            return;
        }
        final String weatherEntity = entity;
        final int session = generation;
        final HaClient client = new HaClient(config.url, config.token);
        busy = true;
        current = client;
        worker.execute(() -> {
            WeatherInfo result = null;
            HaClient.Reply weather = client.get("/api/states/" + weatherEntity);
            if (weather.ok() && !client.cancelled()) {
                HaClient.Reply sun = client.get("/api/states/sun.sun");
                result = WeatherInfo.parse(weatherEntity, weather.body, sun.ok() && WeatherInfo.night(sun.body));
            }
            final WeatherInfo found = result;
            main.post(() -> {
                busy = false;
                current = null;
                if (!active || closed) return;
                if (session == generation && !client.cancelled()) render(found);
                main.removeCallbacks(refresh);
                main.postDelayed(refresh, session == generation ? INTERVAL : 0);
            });
        });
    }

    private void render(WeatherInfo value) {
        if (value == null) {
            icon.setVisibility(View.GONE);
            icon.setContentDescription(null);
            return;
        }
        icon.clearColorFilter();
        icon.setImageDrawable(new WeatherArtwork(value.kind));
        icon.setContentDescription("Weather: " + value.description);
        icon.setVisibility(View.VISIBLE);
    }
}
