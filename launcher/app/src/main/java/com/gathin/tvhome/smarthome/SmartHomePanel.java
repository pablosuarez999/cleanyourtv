package com.gathin.tvhome.smarthome;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import com.gathin.tvhome.R;

/** Configurable native Home Assistant controls. No activity or background service. */
public final class SmartHomePanel implements SmartHomeConnection.Listener {
    private static final int WHITE = 0xFFF2F5F8, MUTED = 0xFFADB8C2, ACCENT = 0xFF8BE0D0;
    private final Activity activity;
    private final FrameLayout host;
    private final Runnable focusUp, focusDown;
    private final SmartHomeConnection connection;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Tile> tiles = new LinkedHashMap<>();
    private final Map<String, Ha.Entity> states = new LinkedHashMap<>();
    private final TextView status, hint;
    private final LinearLayout row;
    private final HorizontalScrollView scroller;
    private final SharedPreferences preferences;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener;
    private boolean active, shelfVisible = true;
    private int generation;
    private String itemSignature = "";
    private Controls controls;
    private AlertDialog confirmation;
    private AlertDialog effectsDialog;

    public SmartHomePanel(Activity activity, FrameLayout host, Runnable focusUp, Runnable focusDown) {
        this.activity = activity;
        this.host = host;
        this.focusUp = focusUp;
        this.focusDown = focusDown;
        LinearLayout page = column();
        row = horizontal();
        row.setClipChildren(false);
        row.setClipToPadding(false);
        scroller = new HorizontalScrollView(activity);
        scroller.setFillViewport(true);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setFocusable(false);
        scroller.setClipToPadding(false);
        scroller.addView(row, new HorizontalScrollView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(82)));
        scroller.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) updateRowSizing();
        });
        page.addView(scroller, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(82)));
        LinearLayout footer = horizontal();
        hint = text("", 11, MUTED);
        hint.setPadding(dp(3), 0, 0, 0);
        hint.setSingleLine(true);
        hint.setEllipsize(TextUtils.TruncateAt.END);
        footer.addView(hint, new LinearLayout.LayoutParams(0, dp(19), 1));
        status = text("", 11, MUTED);
        status.setMaxWidth(dp(260));
        status.setSingleLine(true);
        status.setEllipsize(TextUtils.TruncateAt.END);
        footer.addView(status);
        LinearLayout.LayoutParams footerLayout = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footerLayout.topMargin = dp(5);
        page.addView(footer, footerLayout);
        host.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        connection = new SmartHomeConnection(activity, this);
        preferences = activity.getSharedPreferences("smarthome_connection", Activity.MODE_PRIVATE);
        preferenceListener = (p, key) -> main.post(() -> { if (active) resume(); });
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener);
    }

    public void resume() {
        active = true;
        generation++;
        if (confirmation != null) confirmation.dismiss();
        if (effectsDialog != null) effectsDialog.dismiss();
        if (controls != null) controls.dialog.dismiss();
        // Even unchanged entity IDs may now belong to a different server or control policy.
        // Do not accept any command until the resumed connection supplies fresh states.
        states.clear();
        connection.resume();
        String signature = Ha.configurationSignature(connection.items());
        if (!signature.equals(itemSignature)) {
            itemSignature = signature;
            buildTiles(connection.items());
        } else {
            for (Tile tile : tiles.values()) tile.update(Ha.unavailable(tile.item));
            updateVisibility();
        }
        host.setVisibility(connection.ready() && shelfVisible ? View.VISIBLE : View.GONE);
    }

    public void pause() {
        active = false;
        generation++;
        connection.pause();
        if (confirmation != null) confirmation.dismiss();
        if (effectsDialog != null) effectsDialog.dismiss();
        if (controls != null) controls.dialog.dismiss();
    }

    public void close() {
        pause();
        preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        main.removeCallbacksAndMessages(null);
        connection.close();
    }

    public void setShelfVisible(boolean visible) {
        shelfVisible = visible;
        host.setVisibility(connection.ready() && visible ? View.VISIBLE : View.GONE);
    }

    public boolean focus(int index) {
        if (host.getVisibility() != View.VISIBLE || tiles.isEmpty()) return false;
        List<Tile> list = visibleTiles();
        if (list.isEmpty()) return false;
        return list.get(Math.max(0, Math.min(index, list.size() - 1))).requestFocus();
    }

    private void buildTiles(List<Ha.ConfigItem> items) {
        row.removeAllViews();
        tiles.clear();
        states.clear();
        for (Ha.ConfigItem item : items) {
            Tile tile = new Tile(item);
            tiles.put(item.id, tile);
            tile.setVisibility(item.visibleWhen.isEmpty() ? View.VISIBLE : View.GONE);
            row.addView(tile, new LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.MATCH_PARENT));
        }
        updateRowSizing();
    }

    private List<Tile> visibleTiles() {
        List<Tile> visible = new ArrayList<>();
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child instanceof Tile && child.getVisibility() == View.VISIBLE) visible.add((Tile) child);
        }
        return visible;
    }

    private void updateRowSizing() {
        List<Tile> visible = visibleTiles();
        if (visible.isEmpty()) return;
        int gap = dp(8);
        int minimum = 0;
        for (Tile tile : visible) minimum += dp(tile.conditional ? 120 : 96);
        minimum += gap * (visible.size() - 1);
        int extra = Math.max(0, scroller.getWidth() - minimum) / visible.size();
        for (int i = 0; i < visible.size(); i++) {
            Tile tile = visible.get(i);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) tile.getLayoutParams();
            int width = Math.min(dp(160), dp(tile.conditional ? 120 : 96) + extra);
            int margin = i == 0 ? 0 : gap;
            if (lp.width != width || lp.leftMargin != margin) {
                lp.width = width;
                lp.weight = 0;
                lp.leftMargin = margin;
                tile.setLayoutParams(lp);
            }
        }
    }

    @Override public void onStates(List<Ha.Entity> entities, String message) {
        for (Ha.Entity e : entities) {
            states.put(e.id, e);
            Tile tile = tiles.get(e.id);
            if (tile != null) tile.update(e);
        }
        updateVisibility();
        status.setText("Updated".equals(message) ? "" : message);
        if (controls != null) controls.update();
    }

    @Override public void onStatus(String message) { status.setText(message); }

    private void updateVisibility() {
        List<Tile> ordered = new ArrayList<>(tiles.values());
        List<Ha.ConfigItem> items = new ArrayList<>();
        int oldFocus = -1;
        for (int i = 0; i < ordered.size(); i++) {
            Tile tile = ordered.get(i);
            items.add(tile.item);
            if (tile.hasFocus()) oldFocus = i;
        }
        List<Ha.ConfigItem> visible = Ha.visibleItems(items, states);
        boolean focusDisappears = oldFocus >= 0 && !visible.contains(ordered.get(oldFocus).item);
        boolean changed = false;
        for (Tile tile : ordered) {
            int visibility = visible.contains(tile.item) ? View.VISIBLE : View.GONE;
            if (tile.getVisibility() != visibility) {
                tile.setVisibility(visibility);
                changed = true;
            }
        }
        if (changed) updateRowSizing();
        if (focusDisappears) {
            // Choose the next configured item, then the previous one, without rebuilding surviving views.
            for (int i = oldFocus + 1; i < ordered.size(); i++) {
                if (ordered.get(i).getVisibility() == View.VISIBLE) { ordered.get(i).requestFocus(); return; }
            }
            for (int i = oldFocus - 1; i >= 0; i--) {
                if (ordered.get(i).getVisibility() == View.VISIBLE) { ordered.get(i).requestFocus(); return; }
            }
            focusDown.run();
        }
    }

    private void activate(String id) {
        Ha.Entity e = states.get(id);
        if (e == null) return;
        if ("light".equals(e.domain()) || "cover".equals(e.domain())) emit(id, latest -> Ha.action(latest, "toggle"));
        else if ("remote".equals(e.domain())) emit(id, latest -> Ha.action(latest, "default"));
        else if ("switch".equals(e.domain())) emit(id, latest -> Ha.action(latest, "toggle"));
        else open(id);
    }

    private boolean openAdvanced(String id) {
        Ha.Entity e = states.get(id);
        if (e != null && !e.config.toggleOnly && (!"light".equals(e.domain()) || e.dimmable
                || e.supportsRgb || e.supportsTemperature || !e.effects.isEmpty())) open(id);
        return true;
    }

    private void emit(String id, Function<Ha.Entity, Ha.Call> make) {
        if (!active) return;
        Ha.Entity latest = states.get(id);
        Ha.Call call = latest == null ? null : make.apply(latest);
        if (call == null) return;
        if (call.confirmation) confirmAction(id, make);
        else connection.send(call);
    }

    private void open(String id) {
        if (!active) return;
        Ha.Entity entity = states.get(id);
        if (entity == null) return;
        if (entity.config.toggleOnly) return;
        if (!entity.available()) { status.setText("Device unavailable"); return; }
        if (controls != null) controls.dialog.dismiss();
        controls = new Controls(entity);
        controls.show();
    }

    private final class Tile extends LinearLayout {
        final String id;
        final Ha.ConfigItem item;
        final boolean conditional;
        final TextView label, value;
        final DeviceIcon icon;

        Tile(Ha.ConfigItem item) {
            super(activity);
            this.item = item;
            conditional = !item.visibleWhen.isEmpty();
            id = item.id;
            setId(View.generateViewId());
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setPadding(dp(3), dp(5), dp(3), dp(4));
            setFocusable(true);
            setClickable(true);
            setBackground(focusBackground(0x3319232D, 0x55495866, 14));
            icon = new DeviceIcon(item);
            addView(icon, new LinearLayout.LayoutParams(dp(conditional ? 24 : 28), dp(conditional ? 24 : 28)));
            label = text(item.name, 13, WHITE);
            label.setSingleLine(!conditional);
            label.setHorizontallyScrolling(false);
            if (conditional) {
                label.setMaxLines(2);
                label.setIncludeFontPadding(false);
            }
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setGravity(Gravity.CENTER);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setAutoSizeTextTypeUniformWithConfiguration(11, 13, 1, TypedValue.COMPLEX_UNIT_SP);
            addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(conditional ? 32 : 23)));
            value = text("Connecting…", 10, MUTED);
            value.setSingleLine(true);
            value.setGravity(Gravity.CENTER);
            value.setEllipsize(TextUtils.TruncateAt.END);
            if (conditional) value.setIncludeFontPadding(false);
            addView(value, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(conditional ? 13 : 17)));
            setOnClickListener(v -> activate(id));
            setOnLongClickListener(v -> openAdvanced(id));
            setOnFocusChangeListener((v, focused) -> {
                label.setTextColor(focused ? 0xFF122631 : WHITE);
                value.setTextColor(focused ? 0xFF36515F : MUTED);
                icon.focused = focused;
                icon.invalidate();
                if (focused) {
                    Ha.Entity e = states.get(id);
                    hint.setText(guide(e));
                } else if (!row.hasFocus()) hint.setText("");
            });
            setOnKeyListener((v, key, event) -> {
                if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (key == KeyEvent.KEYCODE_DPAD_UP) { focusUp.run(); return true; }
                if (key == KeyEvent.KEYCODE_DPAD_DOWN) { focusDown.run(); return true; }
                if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    List<Tile> visible = visibleTiles();
                    int current = visible.indexOf(this);
                    if (current >= 0) {
                        int target = Math.floorMod(current + (key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1), visible.size());
                        visible.get(target).requestFocus();
                    }
                    return true;
                }
                return false;
            });
        }

        void update(Ha.Entity e) {
            value.setText(e.value());
            setContentDescription(e.name + ", " + e.value() + ", OK to control");
            icon.color = e.available() && !"off".equals(e.state) && !"closed".equals(e.state)
                    ? e.rgb != null ? Color.rgb(e.rgb[0], e.rgb[1], e.rgb[2])
                    : "light".equals(e.domain()) ? 0xFFFFD89C : ACCENT : 0xFF8B99A6;
            if ("remote".equals(e.domain())) icon.color = MUTED;
            icon.on = !"remote".equals(e.domain()) && e.available() && !"off".equals(e.state);
            icon.invalidate();
            if (hasFocus()) hint.setText(guide(e));
        }
    }

    private String guide(Ha.Entity e) {
        if (e == null) return "Connecting…";
        if (!e.available()) return "Device unavailable";
        if ("remote".equals(e.domain())) {
            String label = "default command";
            for (Ha.RemoteCommand command : e.config.commands) {
                if (command.command.equals(e.config.defaultCommand)) label = command.label;
            }
            return "OK · " + label + (e.config.toggleOnly ? "" : "    ·    Hold OK · remote controls");
        }
        if ("cover".equals(e.domain())) return "OK · open/close or stop while moving"
                + (e.config.toggleOnly ? "" : "    ·    Hold OK · controls");
        if ("light".equals(e.domain())) {
            List<String> options = new ArrayList<>();
            if (e.dimmable) options.add("brightness");
            if (e.supportsRgb) options.add("color");
            if (e.supportsTemperature) options.add("white temperature");
            if (!e.effects.isEmpty()) options.add("effects");
            return "OK · on/off" + (options.isEmpty() ? "" : "    ·    Hold OK · " + TextUtils.join(", ", options));
        }
        if ("media_player".equals(e.domain())) return "OK · power controls";
        return "OK · on/off" + (e.config.confirmOff ? "    ·    Confirm before turning off" : "");
    }

    private final class Controls {
        final String id;
        final Dialog dialog;
        final LinearLayout body;
        final TextView state;
        TextView power, level, effectButton;
        SeekBar slider;

        Controls(Ha.Entity e) {
            id = e.id;
            dialog = new Dialog(activity);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            body = column();
            body.setPadding(dp(24), dp(16), dp(24), dp(20));
            LinearLayout head = horizontal();
            TextView title = text(e.name, 25, WHITE);
            head.addView(title, new LinearLayout.LayoutParams(0, dp(42), 1));
            TextView done = button("Close", () -> dialog.dismiss());
            head.addView(done, new LinearLayout.LayoutParams(dp(82), dp(38)));
            body.addView(head);
            state = text(e.value(), 14, MUTED);
            state.setPadding(0, 0, 0, dp(12));
            body.addView(state);
            if ("light".equals(e.domain())) light(e);
            else if ("cover".equals(e.domain())) cover(e);
            else if ("remote".equals(e.domain())) remote(e);
            else powerControls(e);
            TextView guide = text("Arrows to choose · OK to apply · Back to return", 12, MUTED);
            guide.setPadding(0, dp(14), 0, 0);
            body.addView(guide);
            ScrollView scroll = new ScrollView(activity);
            scroll.setFillViewport(false);
            scroll.addView(body);
            dialog.setContentView(scroll);
            dialog.setOnDismissListener(d -> { if (controls == this) controls = null; });
        }

        void show() {
            dialog.show();
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(shape(0xFF13202B, 0xFF465360, 20));
                body.measure(View.MeasureSpec.makeMeasureSpec(dp(570), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                int maxHeight = Math.min(dp(460), activity.getResources().getDisplayMetrics().heightPixels - dp(48));
                window.setLayout(dp(570), Math.min(body.getMeasuredHeight(), maxHeight));
                window.setDimAmount(.5f);
            }
            if (power != null) power.requestFocus();
            update();
        }

        private void light(Ha.Entity e) {
            power = button("on".equals(e.state) ? "Turn off light" : "Turn on light",
                    () -> emit(id, latest -> Ha.action(latest, "toggle")));
            fullButton(power);
            if (e.dimmable) {
                section("BRIGHTNESS");
                addSlider(e.brightness < 1 ? 50 : e.brightness, 1, "Brightness", p -> emit(id, latest -> Ha.brightness(latest, p)));
            }
            if (!e.effects.isEmpty() && !e.config.toggleOnly) {
                section("EFFECTS");
                effectButton = button("Effect · " + (e.effect.isEmpty() ? "Choose" : e.effect), () -> chooseEffect(id));
                effectButton.setSingleLine(true);
                effectButton.setEllipsize(TextUtils.TruncateAt.END);
                fullButton(effectButton);
            }
            if (e.supportsRgb) {
                section("COLORS");
                LinearLayout palette = horizontal();
                int[] colors = {0xFFFF5353, 0xFFFF9E3D, 0xFFFFDE4A, 0xFF50D979,
                        0xFF3FD8EA, 0xFF507EFF, 0xFFAD6AFF, 0xFFFF70BB};
                String[] names = {"Red", "Orange", "Yellow", "Green", "Cyan", "Blue", "Violet", "Pink"};
                for (int i = 0; i < colors.length; i++) {
                    int color = colors[i];
                    TextView b = button(names[i], () -> emit(id, latest ->
                            Ha.color(latest, Color.red(color), Color.green(color), Color.blue(color))));
                    b.setTextSize(10);
                    GradientDrawable swatch = shape(color, 0x66FFFFFF, 20);
                    swatch.setBounds(0, 0, dp(24), dp(24));
                    b.setCompoundDrawables(null, swatch, null, null);
                    b.setCompoundDrawablePadding(dp(3));
                    addWeighted(palette, b, 52);
                }
                body.addView(palette);
            }
            if (e.supportsTemperature || e.supportsRgb) {
                section(e.supportsTemperature ? "WHITE TEMPERATURE" : "WHITES");
                LinearLayout whites = horizontal();
                if (e.supportsTemperature) {
                    int[] kelvins = {Math.max(e.minKelvin, Math.min(e.maxKelvin, 2700)),
                            Math.max(e.minKelvin, Math.min(e.maxKelvin, 4000)), e.maxKelvin};
                    String[] labels = {"Warm", "Neutral", "Cool"};
                    for (int i = 0; i < kelvins.length; i++) {
                        int k = kelvins[i];
                        addWeighted(whites, button(labels[i] + " · " + k + " K",
                                () -> emit(id, latest -> Ha.temperature(latest, k))), 40);
                    }
                } else {
                    addWeighted(whites, button("Warm", () -> emit(id, latest -> Ha.color(latest, 255, 190, 125))), 40);
                    addWeighted(whites, button("White", () -> emit(id, latest -> Ha.color(latest, 255, 255, 255))), 40);
                    addWeighted(whites, button("Cool", () -> emit(id, latest -> Ha.color(latest, 205, 225, 255))), 40);
                }
                body.addView(whites);
            }
        }

        private void cover(Ha.Entity e) {
            LinearLayout actions = horizontal();
            if ((e.features & Ha.COVER_OPEN) != 0) addCoverAction(actions, "↑ Open", "open");
            if ((e.features & Ha.COVER_STOP) != 0) addCoverAction(actions, "■ Stop", "stop");
            if ((e.features & Ha.COVER_CLOSE) != 0) addCoverAction(actions, "↓ Close", "close");
            if (actions.getChildCount() > 0) body.addView(actions);
            if ((e.features & Ha.COVER_SET_POSITION) != 0) {
                section("POSITION");
                addSlider(e.position < 0 ? 50 : e.position, 0, "Open", p -> emit(id, latest -> Ha.position(latest, p)));
            }
        }

        private void addCoverAction(LinearLayout actions, String label, String action) {
            TextView control = button(label, () -> emit(id, latest -> Ha.action(latest, action)));
            if (power == null) power = control;
            addWeighted(actions, control, 44);
        }

        private void powerControls(Ha.Entity e) {
            if (Ha.action(e, "on") != null) {
                power = button("Turn on", () -> emit(id, latest -> Ha.action(latest, "on")));
                fullButton(power);
            }
            if (Ha.action(e, "off") != null) {
                TextView off = button("Turn off", () -> emit(id, latest -> Ha.action(latest, "off")));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
                if (power != null) lp.topMargin = dp(9);
                else power = off;
                body.addView(off, lp);
            }
            if (power == null) body.addView(text("This entity does not expose power controls.", 14, MUTED));
        }

        private void remote(Ha.Entity e) {
            TextView note = text("Remote availability does not indicate the controlled device's power state. Each press sends one command.", 12, MUTED);
            note.setPadding(0, 0, 0, dp(12));
            body.addView(note);
            LinearLayout commandsRow = null;
            for (int i = 0; i < e.config.commands.size(); i++) {
                Ha.RemoteCommand command = e.config.commands.get(i);
                if (i % 3 == 0) {
                    commandsRow = horizontal();
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
                    if (i > 0) lp.topMargin = dp(7);
                    body.addView(commandsRow, lp);
                }
                TextView button = button(command.label, () -> emit(id, latest -> Ha.remoteCommand(latest, command.command)));
                button.setTextSize(13);
                if (power == null) power = button;
                addWeighted(commandsRow, button, 42);
            }
        }

        private void section(String text) {
            TextView label = text(text, 11, MUTED);
            label.setLetterSpacing(.1f);
            label.setPadding(0, dp(15), 0, dp(7));
            body.addView(label);
        }

        private void fullButton(TextView button) {
            body.addView(button, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
        }

        private void addSlider(int progress, int min, String name, java.util.function.IntConsumer apply) {
            LinearLayout line = horizontal();
            level = text(name + " · " + progress + " %", 14, WHITE);
            line.addView(level, new LinearLayout.LayoutParams(0, dp(22), 1));
            TextView arrows = text("← → adjust", 12, MUTED);
            line.addView(arrows);
            body.addView(line);
            slider = new SeekBar(activity);
            slider.setMin(min);
            slider.setMax(100);
            slider.setProgress(progress);
            slider.setKeyProgressIncrement(5);
            slider.setProgressTintList(ColorStateList.valueOf(ACCENT));
            slider.setThumbTintList(ColorStateList.valueOf(ACCENT));
            slider.setContentDescription(name + ", use left and right");
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean user) { level.setText(name + " · " + p + " %"); }
                @Override public void onStartTrackingTouch(SeekBar s) { }
                @Override public void onStopTrackingTouch(SeekBar s) { apply.accept(s.getProgress()); }
            });
            slider.setOnKeyListener((v, key, event) -> {
                boolean arrow = key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
                boolean ok = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER;
                if ((arrow || ok) && event.getAction() == KeyEvent.ACTION_UP) apply.accept(slider.getProgress());
                return ok;
            });
            body.addView(slider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(35)));
        }

        void update() {
            Ha.Entity e = states.get(id);
            if (e == null) return;
            state.setText(e.value());
            if ("light".equals(e.domain()) && power != null) power.setText("on".equals(e.state) ? "Turn off light" : "Turn on light");
            if (effectButton != null) effectButton.setText("Effect · " + (e.effect.isEmpty() ? "Choose" : e.effect));
            if (slider != null && !slider.hasFocus()) {
                int value = "cover".equals(e.domain()) ? e.position : e.brightness;
                if (value >= slider.getMin()) slider.setProgress(value);
            }
            body.setAlpha(e.available() ? 1f : .65f);
        }
    }

    private void chooseEffect(String id) {
        Ha.Entity e = states.get(id);
        if (!active || e == null || !e.available() || e.config.toggleOnly || e.effects.isEmpty()) return;
        int session = generation;
        String[] names = e.effects.toArray(new String[0]);
        effectsDialog = new AlertDialog.Builder(activity)
                .setTitle("Effect · " + e.name)
                .setSingleChoiceItems(names, e.effects.indexOf(e.effect), (dialog, index) -> {
                    if (active && generation == session) emit(id, latest -> Ha.effect(latest, names[index]));
                    dialog.dismiss();
                })
                .setNegativeButton("Cancel", null)
                .create();
        effectsDialog.show();
        Window window = effectsDialog.getWindow();
        if (window != null) {
            int maxHeight = Math.min(dp(460), activity.getResources().getDisplayMetrics().heightPixels - dp(48));
            window.setLayout(dp(570), Math.min(maxHeight, dp(128 + 48 * Math.min(names.length, 7))));
        }
    }

    private void confirmAction(String id, Function<Ha.Entity, Ha.Call> make) {
        Ha.Entity e = states.get(id);
        Ha.Call expected = e == null ? null : make.apply(e);
        if (expected == null) return;
        int session = generation;
        if (confirmation != null) confirmation.dismiss();
        confirmation = new AlertDialog.Builder(activity)
                .setTitle("Confirm action")
                .setMessage(expected.path.endsWith("/turn_off") ? "Turn off " + e.name + "?" : "Send this command to " + e.name + "?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Confirm", (d, w) -> {
                    if (!active || generation != session) return;
                    Ha.Entity latest = states.get(id);
                    Ha.Call current = latest == null ? null : make.apply(latest);
                    // A state update must not turn a confirmed off into an unrequested on.
                    if (current != null && expected.path.equals(current.path) && expected.body.equals(current.body)) {
                        connection.send(current);
                    }
                })
                .create();
        confirmation.show();
        confirmation.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
    }

    private final class DeviceIcon extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Drawable glyph;
        int color = MUTED;
        boolean focused, on;

        DeviceIcon(Ha.ConfigItem item) {
            super(activity);
            int resource = iconFor(Ha.resolvedIcon(item));
            glyph = resource == 0 ? null : activity.getDrawable(resource).mutate();
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas canvas) {
            float scale = getWidth() / 32f;
            canvas.save();
            canvas.scale(scale, scale);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(focused ? 0xFF25424B : color);
            paint.setAlpha(focused ? 30 : on ? 40 : 20);
            canvas.drawCircle(16, 16, 15, paint);
            if (glyph != null) {
                glyph.setBounds(4, 4, 28, 28);
                glyph.setTint(focused ? 0xFF173844 : color);
                glyph.draw(canvas);
            } else {
                paint.setColor(focused ? 0xFF173844 : color);
                paint.setAlpha(255);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.4f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                canvas.drawArc(new RectF(8, 8, 24, 24), -50, 280, false, paint);
                canvas.drawLine(16, 5, 16, 15, paint);
            }
            canvas.restore();
        }
    }

    private int iconFor(String icon) {
        switch (icon) {
            case "mdi:outdoor-lamp": return R.drawable.mdi_outdoor_lamp;
            case "mdi:light-recessed": return R.drawable.mdi_light_recessed;
            case "mdi:led-strip-variant": return R.drawable.mdi_led_strip_variant;
            case "mdi:lightbulb-group": return R.drawable.mdi_lightbulb_group;
            case "mdi:blinds": return R.drawable.mdi_blinds;
            case "mdi:window-shutter": return R.drawable.mdi_window_shutter;
            case "mdi:television-ambient-light": return R.drawable.mdi_television_ambient_light;
            case "mdi:desktop-tower-monitor": return R.drawable.mdi_desktop_tower_monitor;
            case "mdi:soundbar": return R.drawable.mdi_soundbar;
            default: return 0;
        }
    }

    private LinearLayout column() { LinearLayout v = new LinearLayout(activity); v.setOrientation(LinearLayout.VERTICAL); return v; }
    private LinearLayout horizontal() { LinearLayout v = new LinearLayout(activity); v.setOrientation(LinearLayout.HORIZONTAL); v.setGravity(Gravity.CENTER_VERTICAL); return v; }
    private TextView text(String value, int size, int color) {
        TextView t = new TextView(activity); t.setText(value); t.setTextSize(size); t.setTextColor(color); return t;
    }
    private TextView button(String label, Runnable action) {
        TextView b = text(label, 15, WHITE);
        b.setGravity(Gravity.CENTER);
        b.setFocusable(true);
        b.setClickable(true);
        b.setPadding(dp(4), dp(3), dp(4), dp(3));
        b.setBackground(focusBackground(0xFF293A49, 0xFF475969, 9));
        b.setOnFocusChangeListener((v, focused) -> b.setTextColor(focused ? 0xFF142D38 : WHITE));
        b.setOnClickListener(v -> action.run());
        return b;
    }
    private void addWeighted(LinearLayout row, View view, int height) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(height), 1);
        if (row.getChildCount() > 0) lp.leftMargin = dp(6);
        row.addView(view, lp);
    }
    private GradientDrawable shape(int color, int border, int radius) {
        GradientDrawable s = new GradientDrawable(); s.setColor(color); s.setCornerRadius(dp(radius)); s.setStroke(dp(1), border); return s;
    }
    private StateListDrawable focusBackground(int idle, int border, int radius) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, shape(0xFFE6F4F4, 0xFFFFFFFF, radius));
        s.addState(new int[]{android.R.attr.state_pressed}, shape(ACCENT, 0xFFFFFFFF, radius));
        s.addState(new int[]{}, shape(idle, border, radius));
        return s;
    }
    private int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }
}
