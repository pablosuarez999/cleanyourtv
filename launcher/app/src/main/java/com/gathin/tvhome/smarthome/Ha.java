package com.gathin.tvhome.smarthome;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Pure model for configured Home Assistant entities. No entity discovery or Android dependencies. */
final class Ha {
    static final int MAX_ENTITIES = 16;
    static final long COVER_OPEN = 1, COVER_CLOSE = 2, COVER_SET_POSITION = 4, COVER_STOP = 8;
    static final long MEDIA_TURN_ON = 128, MEDIA_TURN_OFF = 256;

    static final class RemoteCommand {
        final String command;
        final String label;
        final boolean confirmation;

        RemoteCommand(String command, String label) {
            this(command, label, false);
        }

        RemoteCommand(String command, String label, boolean confirmation) {
            this.command = command;
            this.label = label;
            this.confirmation = confirmation;
        }
    }

    static final class Condition {
        final String entityId;
        final String expectedState;
        final boolean negated;

        Condition(String entityId, String expectedState, boolean negated) {
            this.entityId = entityId;
            this.expectedState = expectedState;
            this.negated = negated;
        }
    }

    static final class ConfigItem {
        final String id;
        final String name;
        final boolean confirmOff;
        final boolean toggleOnly;
        final boolean effectsEnabled;
        final String icon;
        final String device;
        final String defaultCommand;
        final List<RemoteCommand> commands;
        final List<Condition> visibleWhen;

        ConfigItem(String id, String name, boolean confirmOff) {
            this(id, name, confirmOff, false);
        }

        ConfigItem(String id, String name, boolean confirmOff, boolean toggleOnly) {
            this(id, name, confirmOff, toggleOnly, "", "", Collections.emptyList());
        }

        ConfigItem(String id, String name, boolean confirmOff, boolean toggleOnly, String device,
                String defaultCommand, List<RemoteCommand> commands) {
            this(id, name, confirmOff, toggleOnly, device, defaultCommand, commands, Collections.emptyList());
        }

        ConfigItem(String id, String name, boolean confirmOff, boolean toggleOnly, String device,
                String defaultCommand, List<RemoteCommand> commands, List<Condition> visibleWhen) {
            this(id, name, confirmOff, toggleOnly, device, defaultCommand, commands, visibleWhen, true);
        }

        ConfigItem(String id, String name, boolean confirmOff, boolean toggleOnly, String device,
                String defaultCommand, List<RemoteCommand> commands, List<Condition> visibleWhen, boolean effectsEnabled) {
            this(id, name, confirmOff, toggleOnly, device, defaultCommand, commands, visibleWhen, effectsEnabled, "auto");
        }

        ConfigItem(String id, String name, boolean confirmOff, boolean toggleOnly, String device,
                String defaultCommand, List<RemoteCommand> commands, List<Condition> visibleWhen, boolean effectsEnabled,
                String icon) {
            this.id = id;
            this.name = name;
            this.confirmOff = confirmOff;
            this.toggleOnly = toggleOnly;
            this.effectsEnabled = effectsEnabled;
            this.icon = icon;
            this.device = device;
            this.defaultCommand = defaultCommand;
            this.commands = Collections.unmodifiableList(new ArrayList<>(commands));
            this.visibleWhen = Collections.unmodifiableList(new ArrayList<>(visibleWhen));
        }
    }

    static final class Entity {
        final ConfigItem config;
        final String id;
        final String name;
        final String state;
        final int brightness;
        final int position;
        final long features;
        final boolean dimmable;
        final boolean supportsRgb;
        final boolean supportsTemperature;
        final int colorTempKelvin;
        final int minKelvin;
        final int maxKelvin;
        /** Current RGB channels, or null when the state does not report a valid RGB colour. */
        final int[] rgb;
        final List<String> effects;
        final String effect;

        Entity(ConfigItem config, String state, int brightness, int position, long features, boolean dimmable) {
            this(config, state, brightness, position, features, dimmable, false, false, -1, 2600, 6500, null);
        }

        Entity(ConfigItem config, String state, int brightness, int position, long features, boolean dimmable,
                boolean supportsRgb, boolean supportsTemperature, int colorTempKelvin, int minKelvin, int maxKelvin,
                int[] rgb) {
            this(config, state, brightness, position, features, dimmable, supportsRgb, supportsTemperature,
                    colorTempKelvin, minKelvin, maxKelvin, rgb, Collections.emptyList(), "");
        }

        Entity(ConfigItem config, String state, int brightness, int position, long features, boolean dimmable,
                boolean supportsRgb, boolean supportsTemperature, int colorTempKelvin, int minKelvin, int maxKelvin,
                int[] rgb, List<String> effects, String effect) {
            this.config = config;
            this.id = config.id;
            this.name = config.name;
            this.state = state;
            this.brightness = brightness;
            this.position = position;
            this.features = features;
            this.dimmable = dimmable && !config.toggleOnly;
            this.supportsRgb = supportsRgb && !config.toggleOnly;
            this.supportsTemperature = supportsTemperature && !config.toggleOnly;
            this.colorTempKelvin = colorTempKelvin;
            this.minKelvin = minKelvin;
            this.maxKelvin = maxKelvin;
            this.rgb = rgb == null ? null : rgb.clone();
            this.effects = config.toggleOnly || !config.effectsEnabled ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(effects));
            this.effect = effect;
        }

        String domain() { return id.substring(0, id.indexOf('.')); }

        boolean available() {
            return !state.isEmpty() && !"unavailable".equals(state) && !"unknown".equals(state);
        }

        String value() {
            if (!available()) return "Unavailable";
            // The remote entity's availability does not represent a target device's power state.
            if ("remote".equals(domain())) return "Remote";
            if ("cover".equals(domain())) {
                String label;
                switch (state) {
                    case "open": label = "Open"; break;
                    case "closed": label = "Closed"; break;
                    case "opening": label = "Opening"; break;
                    case "closing": label = "Closing"; break;
                    default: label = "Stopped";
                }
                return position < 0 ? label : label + " · " + position + " %";
            }
            switch (state) {
                case "on": return "light".equals(domain()) && brightness >= 0 && !config.toggleOnly
                        ? "On · " + brightness + " %" : "On";
                case "off": return "Off";
                case "standby": return "Standby";
                case "idle": return "On";
                case "playing": return "Playing";
                case "paused": return "Paused";
                case "buffering": return "Buffering";
                default: return "Available";
            }
        }
    }

    static final class Call {
        final String path;
        final String body;
        final boolean confirmation;

        Call(String path, String body, boolean confirmation) {
            this.path = path;
            this.body = body;
            this.confirmation = confirmation;
        }
    }

    private Ha() { }

    /** Includes control policies as well as appearance so an import cannot reuse stale tile metadata. */
    static String configurationSignature(List<ConfigItem> items) {
        JSONArray result = new JSONArray();
        for (ConfigItem item : items) {
            JSONArray commands = new JSONArray();
            for (RemoteCommand command : item.commands) {
                commands.put(new JSONArray().put(command.command).put(command.label).put(command.confirmation));
            }
            JSONArray conditions = new JSONArray();
            for (Condition condition : item.visibleWhen) {
                conditions.put(new JSONArray().put(condition.entityId).put(condition.expectedState).put(condition.negated));
            }
            result.put(new JSONArray().put(item.id).put(item.name).put(item.confirmOff).put(item.toggleOnly)
                    .put(item.effectsEnabled).put(item.icon).put(item.device).put(item.defaultCommand)
                    .put(commands).put(conditions));
        }
        return result.toString();
    }

    static List<ConfigItem> parseItems(JSONArray items) throws JSONException {
        if (items == null || items.length() > MAX_ENTITIES) {
            throw new JSONException("The list supports up to " + MAX_ENTITIES + " entities.");
        }
        List<ConfigItem> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.getJSONObject(i);
            Object rawId = o.get("id"), rawName = o.get("name");
            if (!(rawId instanceof String) || !(rawName instanceof String)) {
                throw new JSONException("Each entity requires string id and name fields.");
            }
            String id = (String) rawId;
            String name = ((String) rawName).trim();
            if (!validEntityId(id) || !seen.add(id)) {
                throw new JSONException("Unsupported or duplicate entity: " + id);
            }
            if (name.isEmpty() || name.length() > 40 || hasControlCharacter(name)) {
                throw new JSONException("The name must contain 1 to 40 characters.");
            }
            if (o.has("confirm_off") && !(o.get("confirm_off") instanceof Boolean)) {
                throw new JSONException("confirm_off must be true or false.");
            }
            if (o.has("toggle_only") && !(o.get("toggle_only") instanceof Boolean)) {
                throw new JSONException("toggle_only must be true or false.");
            }
            if (id.startsWith("media_player.") && o.optBoolean("toggle_only", false)) {
                throw new JSONException("Media players use explicit power controls; omit toggle_only for this entity.");
            }
            if (o.has("effects_enabled") && !(o.get("effects_enabled") instanceof Boolean)) {
                throw new JSONException("effects_enabled must be true or false.");
            }
            String icon = o.has("icon") ? requiredText(o, "icon", 64) : "auto";
            if (!validIcon(icon)) throw new JSONException("Unsupported icon: " + icon);
            List<Condition> visibleWhen = parseConditions(o);
            if (id.startsWith("remote.")) {
                String device = requiredText(o, "device", 128);
                String defaultCommand = requiredText(o, "default_command", 128);
                JSONArray configured = o.getJSONArray("commands");
                if (configured.length() < 1 || configured.length() > 64) {
                    throw new JSONException("A remote requires 1 to 64 saved commands.");
                }
                List<RemoteCommand> commands = new ArrayList<>();
                Set<String> commandKeys = new HashSet<>();
                for (int j = 0; j < configured.length(); j++) {
                    JSONObject entry = configured.getJSONObject(j);
                    String command = requiredText(entry, "command", 128);
                    if (!savedCommandName(command) || !commandKeys.add(command)) {
                        throw new JSONException("Remote commands must be unique saved command names.");
                    }
                    if (entry.has("confirm") && !(entry.get("confirm") instanceof Boolean)) {
                        throw new JSONException("Command confirm must be true or false.");
                    }
                    commands.add(new RemoteCommand(command, requiredText(entry, "label", 40), entry.optBoolean("confirm", false)));
                }
                if (!commandKeys.contains(defaultCommand)) {
                    throw new JSONException("default_command must be included in commands.");
                }
                result.add(new ConfigItem(id, name, o.optBoolean("confirm_off", false),
                        o.optBoolean("toggle_only", false), device, defaultCommand, commands, visibleWhen,
                        o.optBoolean("effects_enabled", true), icon));
            } else {
                result.add(new ConfigItem(id, name, o.optBoolean("confirm_off", false), o.optBoolean("toggle_only", false),
                        "", "", Collections.emptyList(), visibleWhen, o.optBoolean("effects_enabled", true), icon));
            }
        }
        Map<String, ConfigItem> byId = new LinkedHashMap<>();
        for (ConfigItem item : result) byId.put(item.id, item);
        for (ConfigItem item : result) {
            for (Condition condition : item.visibleWhen) {
                ConfigItem source = byId.get(condition.entityId);
                if (source == null || source.id.equals(item.id) || !source.visibleWhen.isEmpty()) {
                    throw new JSONException("visible_when may only reference another configured unconditional entity.");
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    private static List<Condition> parseConditions(JSONObject item) throws JSONException {
        if (!item.has("visible_when")) return Collections.emptyList();
        JSONArray configured = item.getJSONArray("visible_when");
        if (configured.length() < 1 || configured.length() > 8) {
            throw new JSONException("visible_when requires 1 to 8 conditions.");
        }
        List<Condition> conditions = new ArrayList<>();
        for (int i = 0; i < configured.length(); i++) {
            JSONObject condition = configured.getJSONObject(i);
            String entityId = requiredText(condition, "entity_id", 160);
            if (!validEntityId(entityId) || condition.has("state") == condition.has("state_not")) {
                throw new JSONException("Each condition needs a valid entity and exactly one of state or state_not.");
            }
            boolean negated = condition.has("state_not");
            String expectedState = requiredText(condition, negated ? "state_not" : "state", 64);
            conditions.add(new Condition(entityId, expectedState, negated));
        }
        return conditions;
    }

    /** Match HA's literal state/state_not semantics. Missing records never satisfy a condition. */
    static boolean visible(ConfigItem item, Map<String, Entity> states) {
        for (Condition condition : item.visibleWhen) {
            Entity current = states == null ? null : states.get(condition.entityId);
            if (current == null) return false;
            boolean equal = condition.expectedState.equals(current.state);
            if (condition.negated ? equal : !equal) return false;
        }
        return true;
    }

    /** Every matching item keeps its configured position; conditions are not mutually exclusive. */
    static List<ConfigItem> visibleItems(List<ConfigItem> items, Map<String, Entity> states) {
        List<ConfigItem> result = new ArrayList<>();
        for (ConfigItem item : items) if (visible(item, states)) result.add(item);
        return Collections.unmodifiableList(result);
    }

    static boolean validIcon(String icon) {
        return icon != null && ("auto".equals(icon) || icon.matches("mdi:(power|light-recessed|outdoor-lamp|led-strip-variant|lightbulb-group|blinds|window-shutter|desktop-tower-monitor|television-ambient-light|soundbar)"));
    }

    /** A local icon is chosen from the domain unless configuration explicitly overrides it. */
    static String resolvedIcon(ConfigItem item) {
        if (!"auto".equals(item.icon) && validIcon(item.icon)) return item.icon;
        String domain = item.id.substring(0, item.id.indexOf('.'));
        switch (domain) {
            case "light": return "mdi:light-recessed";
            case "cover": return "mdi:window-shutter";
            case "media_player": return "mdi:television-ambient-light";
            default: return "mdi:power";
        }
    }

    private static boolean validEntityId(String id) {
        return id != null && id.length() <= 160
                && id.matches("(light|switch|cover|media_player|remote)\\.[a-z0-9_]+");
    }

    private static String requiredText(JSONObject object, String key, int maxLength) throws JSONException {
        Object raw = object.get(key);
        if (!(raw instanceof String) || !validText((String) raw, maxLength)) {
            throw new JSONException(key + " must contain 1 to " + maxLength + " text characters without control characters.");
        }
        return (String) raw;
    }

    private static boolean validText(String value, int maxLength) {
        return value != null && !value.trim().isEmpty() && value.length() <= maxLength && !hasControlCharacter(value);
    }

    private static boolean savedCommandName(String command) {
        if (!validText(command, 128)) return false;
        String trimmed = command.trim();
        if (trimmed.regionMatches(true, 0, "b64:", 0, 4)) return false;
        // Raw IR/RF packets are not a command inventory. Reject unprefixed encoded blobs too.
        return !(trimmed.length() >= 40 && trimmed.matches("[A-Za-z0-9+/]+={0,2}"));
    }

    private static boolean hasControlCharacter(String text) {
        for (int i = 0; i < text.length(); i++) if (Character.isISOControl(text.charAt(i))) return true;
        return false;
    }

    /** A single whitelisted state URL; the all-entities endpoint is never used. */
    static String statePath(ConfigItem config) {
        if (config == null || !validEntityId(config.id)) throw new IllegalArgumentException("Unsupported entity");
        return "/api/states/" + config.id;
    }

    static Entity parseEntity(ConfigItem config, String json) throws JSONException {
        statePath(config);
        JSONObject o = new JSONObject(json);
        if (!config.id.equals(o.optString("entity_id", ""))) {
            throw new JSONException("The response does not match the requested entity.");
        }
        Object rawState = o.get("state");
        if (!(rawState instanceof String)) throw new JSONException("Invalid entity state.");
        String state = (String) rawState;
        JSONObject a = o.optJSONObject("attributes");
        if (a == null) a = new JSONObject();
        double rawBrightness = a.optDouble("brightness", Double.NaN);
        int brightness = Double.isNaN(rawBrightness) || Double.isInfinite(rawBrightness) ? -1
                : bounded((int) Math.round(rawBrightness * 100 / 255));
        double rawPosition = a.optDouble("current_position", Double.NaN);
        int position = Double.isNaN(rawPosition) || Double.isInfinite(rawPosition) ? -1
                : bounded((int) Math.round(rawPosition));
        boolean dimmable = brightness >= 0;
        boolean rgbSupported = false;
        boolean temperatureSupported = false;
        JSONArray modes = a.optJSONArray("supported_color_modes");
        if (modes != null) {
            for (int i = 0; i < modes.length(); i++) {
                String mode = modes.optString(i, "");
                if (mode.matches("brightness|color_temp|hs|xy|rgb|rgbw|rgbww|white")) dimmable = true;
                if (mode.matches("hs|xy|rgb|rgbw|rgbww")) rgbSupported = true;
                if ("color_temp".equals(mode)) temperatureSupported = true;
            }
        }
        int minKelvin = a.optInt("min_color_temp_kelvin", 2600);
        int maxKelvin = a.optInt("max_color_temp_kelvin", 6500);
        // Broken capability bounds must not produce an out-of-range colour-temperature command.
        if (minKelvin <= 0 || maxKelvin < minKelvin) {
            minKelvin = 2600;
            maxKelvin = 6500;
            temperatureSupported = false;
        }
        int currentKelvin = a.optInt("color_temp_kelvin", -1);
        if (currentKelvin <= 0) currentKelvin = -1;
        int[] rgb = null;
        JSONArray color = a.optJSONArray("rgb_color");
        if (color != null && color.length() == 3) {
            int r = color.optInt(0, -1), g = color.optInt(1, -1), b = color.optInt(2, -1);
            if (channel(r) && channel(g) && channel(b)) rgb = new int[]{r, g, b};
        }
        List<String> effects = new ArrayList<>();
        Set<String> seenEffects = new HashSet<>();
        JSONArray configuredEffects = a.optJSONArray("effect_list");
        if (config.effectsEnabled && !config.toggleOnly && configuredEffects != null) {
            for (int i = 0; i < Math.min(512, configuredEffects.length()); i++) {
                Object rawEffect = configuredEffects.opt(i);
                if (rawEffect instanceof String && validText((String) rawEffect, 128)
                        && seenEffects.add((String) rawEffect)) effects.add((String) rawEffect);
            }
        }
        Object rawEffect = a.opt("effect");
        String effect = rawEffect instanceof String && validText((String) rawEffect, 128) ? (String) rawEffect : "";
        return new Entity(config, state, brightness, position, Math.max(0, a.optLong("supported_features", 0)), dimmable,
                rgbSupported, temperatureSupported, currentKelvin, minKelvin, maxKelvin, rgb, effects, effect);
    }

    static Entity unavailable(ConfigItem config) {
        return new Entity(config, "unavailable", -1, -1, 0, false);
    }

    /** Absolute slider brightness. Zero is intentionally excluded; use the explicit off action. */
    static Call brightness(Entity entity, int percent) {
        if (!lightAvailable(entity) || !entity.dimmable || percent < 1 || percent > 100) return null;
        return call(entity, "turn_on", "\"brightness_pct\":" + percent, false);
    }

    static Call color(Entity entity, int r, int g, int b) {
        if (!lightAvailable(entity) || !entity.supportsRgb || !channel(r) || !channel(g) || !channel(b)) return null;
        return call(entity, "turn_on", "\"rgb_color\":[" + r + "," + g + "," + b + "]", false);
    }

    static Call temperature(Entity entity, int kelvin) {
        if (!lightAvailable(entity) || !entity.supportsTemperature || kelvin < entity.minKelvin
                || kelvin > entity.maxKelvin) return null;
        return call(entity, "turn_on", "\"color_temp_kelvin\":" + kelvin, false);
    }

    static Call effect(Entity entity, String effect) {
        if (!lightAvailable(entity) || entity.config.toggleOnly || !entity.config.effectsEnabled
                || effect == null || !entity.effects.contains(effect)) return null;
        return call(entity, "turn_on", "\"effect\":" + JSONObject.quote(effect), false);
    }

    static Call position(Entity entity, int percent) {
        if (entity == null || !validEntityId(entity.id) || !entity.available() || !"cover".equals(entity.domain())
                || (entity.features & COVER_SET_POSITION) == 0 || percent < 0 || percent > 100) return null;
        return call(entity, "set_cover_position", "\"position\":" + percent, false);
    }

    /** Exactly one pulse of an explicitly configured, already learned remote command. */
    static Call remoteCommand(Entity entity, String command) {
        if (entity == null || !validEntityId(entity.id) || !entity.available() || !"remote".equals(entity.domain())
                || !validText(entity.config.device, 128) || !savedCommandName(command)) return null;
        for (RemoteCommand configured : entity.config.commands) {
            if (configured.command.equals(command)) {
                String extra = "\"device\":" + JSONObject.quote(entity.config.device)
                        + ",\"command\":" + JSONObject.quote(command) + ",\"num_repeats\":1";
                return call(entity, "send_command", extra, configured.confirmation);
            }
        }
        return null;
    }

    private static boolean lightAvailable(Entity entity) {
        return entity != null && validEntityId(entity.id) && entity.available() && "light".equals(entity.domain());
    }

    private static boolean channel(int value) { return value >= 0 && value <= 255; }

    /** Null for an unavailable entity, unsupported capability or unrelated action. */
    static Call action(Entity e, String action) {
        if (e == null || action == null || !validEntityId(e.id) || !e.available()) return null;
        String domain = e.domain();
        if ("remote".equals(domain)) {
            return "default".equals(action) || "standby".equals(action) ? remoteCommand(e, e.config.defaultCommand) : null;
        }
        if ("cover".equals(domain)) {
            if ("toggle".equals(action)) {
                switch (e.state) {
                    case "closed": action = "open"; break;
                    case "open": action = "close"; break;
                    case "opening":
                    case "closing": action = "stop"; break;
                    default: return null;
                }
            }
            if ("open".equals(action) && (e.features & COVER_OPEN) != 0) return call(e, "open_cover", null, false);
            if ("stop".equals(action) && (e.features & COVER_STOP) != 0) return call(e, "stop_cover", null, false);
            if ("close".equals(action) && (e.features & COVER_CLOSE) != 0) return call(e, "close_cover", null, false);
            return null;
        }
        if ("light".equals(domain) && e.dimmable) {
            if ("dim".equals(action)) return call(e, "turn_on", "\"brightness_step_pct\":-10", false);
            if ("bright".equals(action)) return call(e, "turn_on", "\"brightness_step_pct\":10", false);
        }
        if ("toggle".equals(action) && ("light".equals(domain) || "switch".equals(domain))) {
            // An explicit target avoids reversing the intent if a request is retried.
            if (!"on".equals(e.state) && !"off".equals(e.state)) return null;
            action = "on".equals(e.state) ? "off" : "on";
        }
        if (!"on".equals(action) && !"off".equals(action)) return null;
        boolean off = "off".equals(action);
        if ("media_player".equals(domain)) {
            long capability = off ? MEDIA_TURN_OFF : MEDIA_TURN_ON;
            if ((e.features & capability) == 0) return null;
        } else if (!"light".equals(domain) && !"switch".equals(domain)) {
            return null;
        }
        return call(e, off ? "turn_off" : "turn_on", null,
                off && (e.config.confirmOff || "media_player".equals(domain)));
    }

    private static Call call(Entity entity, String service, String extra, boolean confirmation) {
        String body = "{\"entity_id\":" + JSONObject.quote(entity.id) + (extra == null ? "" : "," + extra) + "}";
        return new Call("/api/services/" + entity.domain() + "/" + service, body, confirmation);
    }

    private static int bounded(int percent) { return Math.max(0, Math.min(100, percent)); }

    static String normalizeUrl(String typed) {
        if (typed == null) return "";
        String u = typed.trim();
        if (u.isEmpty()) return "";
        if (!u.contains("://")) u = "http://" + u;
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    static boolean validUrl(String url) {
        try {
            URI u = new URI(url);
            return ("http".equals(u.getScheme()) || "https".equals(u.getScheme()))
                    && u.getHost() != null && u.getUserInfo() == null && u.getQuery() == null
                    && u.getFragment() == null && u.getPort() <= 65535 && u.getPort() >= -1;
        } catch (Exception e) {
            return false;
        }
    }

    static String problem(int code) {
        if (code == 401 || code == 403) return "Home Assistant rejected the access token.";
        if (code == 404) return "The entity was not found in Home Assistant.";
        if (code <= 0) return "Cannot connect to Home Assistant.";
        return "Home Assistant returned error " + code + ".";
    }
}
