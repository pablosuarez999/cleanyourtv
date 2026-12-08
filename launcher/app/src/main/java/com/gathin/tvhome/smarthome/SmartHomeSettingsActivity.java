package com.gathin.tvhome.smarthome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.gathin.tvhome.R;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Remote-friendly setup. Imports a user-selected file; never renders or logs its credentials. */
public final class SmartHomeSettingsActivity extends Activity {
    private static final int IMPORT_CONFIG = 1;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile InputStream reading;
    private volatile boolean destroyed;
    private boolean busy;
    private TextView status, result;
    private Button importButton, enableButton, removeButton;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xFF101419);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(72), dp(34), dp(72), dp(34));
        scroll.addView(page);
        text(page, getString(R.string.smarthome_title), 32, 0xFFFFFFFF, 0);
        status = text(page, "", 20, 0xFFB5D9EA, 16);
        text(page, getString(R.string.smarthome_setup_help), 16, 0xFFB9C1CA, 14);
        importButton = button(page, getString(R.string.smarthome_import), this::chooseFile);
        enableButton = button(page, "", () -> {
            Config config = Config.load(this);
            showResult(Config.setEnabled(this, !config.enabled) ? R.string.smarthome_saved : R.string.smarthome_save_failed);
            refresh();
        });
        removeButton = button(page, getString(R.string.smarthome_remove), this::confirmRemove);
        button(page, getString(R.string.smarthome_done), this::finish);
        result = text(page, "", 16, 0xFFE0E7EE, 16);
        setContentView(scroll);
        refresh();
        importButton.requestFocus();
    }

    private void refresh() {
        Config config = Config.load(this);
        status.setText(!config.configured() ? getString(R.string.smarthome_not_configured)
                : getString(config.enabled ? R.string.smarthome_enabled_status : R.string.smarthome_disabled_status,
                        config.items.size(), config.weatherEntity.isEmpty() ? getString(R.string.smarthome_weather_off)
                                : getString(R.string.smarthome_weather_on)));
        importButton.setEnabled(!busy);
        enableButton.setEnabled(!busy && config.configured());
        enableButton.setText(config.enabled ? R.string.smarthome_disable : R.string.smarthome_enable);
        removeButton.setEnabled(!busy && config.configured());
    }

    private void chooseFile() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,
                        new String[]{"application/json", "text/plain", "application/octet-stream"});
        try { startActivityForResult(pick, IMPORT_CONFIG); }
        catch (ActivityNotFoundException | SecurityException ignored) { showResult(R.string.smarthome_no_picker); }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != IMPORT_CONFIG || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme()) || busy) { showResult(R.string.smarthome_import_failed); return; }
        busy = true;
        showResult(R.string.smarthome_importing);
        refresh();
        worker.execute(() -> {
            boolean success = false;
            try (InputStream input = getContentResolver().openInputStream(uri)) {
                reading = input;
                String json = Config.read(input);
                if (!destroyed && !Thread.currentThread().isInterrupted()) success = Config.save(this, json);
            } catch (Exception ignored) {
                // A provider exception may contain a private URI or file name. Never display it.
            } finally { reading = null; }
            final boolean imported = success;
            main.post(() -> {
                if (destroyed) return;
                busy = false;
                showResult(imported ? R.string.smarthome_imported : R.string.smarthome_import_failed);
                refresh();
                importButton.requestFocus();
            });
        });
    }

    private void confirmRemove() {
        AlertDialog confirm = new AlertDialog.Builder(this).setTitle(R.string.smarthome_remove)
                .setMessage(R.string.smarthome_remove_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.smarthome_remove, (dialog, which) -> {
                    showResult(Config.clear(this) ? R.string.smarthome_removed : R.string.smarthome_save_failed);
                    refresh();
                    importButton.requestFocus();
                }).create();
        confirm.setOnShowListener(dialog -> confirm.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus());
        confirm.show();
    }

    private void showResult(int message) { result.setText(message); }

    private TextView text(LinearLayout parent, String value, int size, int color, int margin) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(margin);
        parent.addView(view, lp);
        return view;
    }

    private Button button(LinearLayout parent, String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(17);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        button.setPadding(dp(18), 0, dp(18), 0);
        button.setMinHeight(dp(48));
        button.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_focused}, {}},
                new int[]{0xFF737C86, 0xFF122631, Color.WHITE}));
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused}, shape(0xFFE1EFF6));
        background.addState(new int[]{}, shape(0xFF26313C));
        button.setBackground(background);
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        lp.topMargin = dp(12);
        parent.addView(button, lp);
        return button;
    }

    private GradientDrawable shape(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(12));
        return shape;
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override protected void onDestroy() {
        destroyed = true;
        InputStream input = reading;
        if (input != null) try { input.close(); } catch (Exception ignored) { }
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
