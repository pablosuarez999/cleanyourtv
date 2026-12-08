package com.gathin.tvhome.smarthome;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.util.List;
import java.util.HashMap;
import java.util.Map;

public class HaTest {
    private static Ha.ConfigItem config(String id, boolean confirm) {
        return new Ha.ConfigItem(id, "Device", confirm);
    }

    private static Ha.Entity entity(String id, String state, String attributes, boolean confirm) throws Exception {
        return Ha.parseEntity(config(id, confirm), "{\"entity_id\":\"" + id + "\",\"state\":\"" + state
                + "\",\"attributes\":" + attributes + "}");
    }

    private static void rejected(String items) {
        try {
            Ha.parseItems(new JSONArray(items));
            fail("The list should be rejected");
        } catch (JSONException expected) { }
    }

    @Test public void whitelistPreservesConfiguredOrderNamesAndConfirmation() throws Exception {
        List<Ha.ConfigItem> items = Ha.parseItems(new JSONArray("["
                + "{\"id\":\"light.ceiling\",\"name\":\"Ceiling\"},"
                + "{\"id\":\"switch.device\",\"name\":\"PC\",\"confirm_off\":true}]"));
        assertEquals(2, items.size());
        assertEquals("light.ceiling", items.get(0).id);
        assertEquals("Ceiling", items.get(0).name);
        assertFalse(items.get(0).confirmOff);
        assertTrue(items.get(1).confirmOff);
        assertEquals("/api/states/light.ceiling", Ha.statePath(items.get(0)));
        try { items.clear(); fail("Mutable list"); } catch (UnsupportedOperationException expected) { }
    }

    @Test public void rejectsUnsupportedDuplicateOrInjectedEntityIds() {
        for (String id : new String[]{"lock.door", "script.stop", "light.a/b", "light.a?x=1", "LIGHT.a", "light.", "light.a\""}) {
            rejected("[{\"id\":" + JSONObject.quote(id) + ",\"name\":\"Luz\"}]");
        }
        rejected("[{\"id\":\"light.a\",\"name\":\"A\"},{\"id\":\"light.a\",\"name\":\"B\"}]");
        rejected("[{\"id\":\"light.a\",\"name\":\"\"}]");
        rejected("[{\"id\":\"light.a\",\"name\":\"A\",\"confirm_off\":\"true\"}]");
        rejected("[{\"id\":12,\"name\":\"A\"}]");
    }

    @Test public void rejectsOversizedWhitelistRatherThanSilentlyDroppingDevices() throws Exception {
        JSONArray items = new JSONArray();
        for (int i = 0; i < Ha.MAX_ENTITIES; i++) items.put(new JSONObject().put("id", "light.a" + i).put("name", "Luz"));
        assertEquals(Ha.MAX_ENTITIES, Ha.parseItems(items).size());
        items.put(new JSONObject().put("id", "light.extra").put("name", "Extra"));
        rejected(items.toString());
    }

    @Test(expected = JSONException.class) public void rejectsResponseForDifferentDevice() throws Exception {
        Ha.parseEntity(config("light.ceiling", false), "{\"entity_id\":\"light.other\",\"state\":\"on\"}");
    }

    @Test public void configuredNameIsAuthoritativeAndValuesAreEnglish() throws Exception {
        Ha.Entity light = entity("light.a", "on", "{\"friendly_name\":\"Otro nombre\",\"brightness\":153}", false);
        assertEquals("Device", light.name);
        assertEquals("On · 60 %", light.value());
        assertEquals("Opening · 30 %", entity("cover.a", "opening", "{\"current_position\":30}", false).value());
        assertEquals("Standby", entity("media_player.player_b", "standby", "{}", false).value());
        assertEquals("Playing", entity("media_player.player_b", "playing", "{}", false).value());
        assertEquals("Paused", entity("media_player.player_b", "paused", "{}", false).value());
        assertEquals("On", entity("media_player.player_b", "idle", "{}", false).value());
    }

    @Test public void lightsToggleExplicitTargetAndDimOnlyWithBrightnessCapability() throws Exception {
        Ha.Entity on = entity("light.a", "on", "{\"brightness\":128}", false);
        assertEquals("/api/services/light/turn_off", Ha.action(on, "toggle").path);
        assertEquals("/api/services/light/turn_on", Ha.action(entity("light.a", "off", "{}", false), "toggle").path);
        Ha.Call dim = Ha.action(on, "dim");
        assertEquals("/api/services/light/turn_on", dim.path);
        JSONObject body = new JSONObject(dim.body);
        assertEquals("light.a", body.getString("entity_id"));
        assertEquals(-10, body.getInt("brightness_step_pct"));
        assertEquals(10, new JSONObject(Ha.action(on, "bright").body).getInt("brightness_step_pct"));
        assertNull(Ha.action(entity("light.a", "off", "{\"supported_color_modes\":[\"onoff\"]}", false), "dim"));
        assertNotNull(Ha.action(entity("light.a", "off", "{\"supported_color_modes\":[\"rgb\"],\"brightness\":null}", false), "bright"));
        assertNull(Ha.action(on, "close"));
    }

    @Test public void coverActionsRespectIndividualCapabilityFlags() throws Exception {
        String[] actions = {"open", "close", "stop"};
        String[] services = {"open_cover", "close_cover", "stop_cover"};
        int[] bits = {1, 2, 8};
        for (int i = 0; i < actions.length; i++) {
            Ha.Entity cover = entity("cover.shade", "open", "{\"supported_features\":" + bits[i] + "}", false);
            Ha.Call call = Ha.action(cover, actions[i]);
            assertEquals("/api/services/cover/" + services[i], call.path);
            assertEquals("cover.shade", new JSONObject(call.body).getString("entity_id"));
            assertFalse(call.confirmation);
            for (int j = 0; j < actions.length; j++) if (i != j) assertNull(Ha.action(cover, actions[j]));
            if (bits[i] != 2) assertNull(Ha.action(cover, "toggle"));
            assertNull(Ha.action(cover, "off"));
        }
        assertNull(Ha.action(entity("cover.shade", "open", "{}", false), "open"));
    }

    @Test public void switchOffRequiresConfirmationOnlyWhenConfigured() throws Exception {
        Ha.Entity device = entity("switch.device", "on", "{}", true);
        assertTrue(Ha.action(device, "off").confirmation);
        assertTrue(Ha.action(device, "toggle").confirmation);
        assertFalse(Ha.action(device, "on").confirmation);
        assertEquals("/api/services/switch/turn_off", Ha.action(device, "off").path);
        assertNull(Ha.action(device, "bright"));
    }

    @Test public void mediaPowerUsesCapabilityBitsAndConfirmsShutdown() throws Exception {
        Ha.Entity onOnly = entity("media_player.player_a", "off", "{\"supported_features\":128}", false);
        assertNotNull(Ha.action(onOnly, "on"));
        assertNull(Ha.action(onOnly, "off"));
        Ha.Entity offOnly = entity("media_player.player_b", "playing", "{\"supported_features\":256}", false);
        assertNull(Ha.action(offOnly, "on"));
        Ha.Call stop = Ha.action(offOnly, "off");
        assertEquals("/api/services/media_player/turn_off", stop.path);
        assertTrue(stop.confirmation);
        assertNull(Ha.action(offOnly, "toggle"));
        Ha.Entity neither = entity("media_player.player_b", "idle", "{\"supported_features\":4}", false);
        assertNull(Ha.action(neither, "on"));
        assertNull(Ha.action(neither, "off"));
    }

    @Test public void unavailableAndUnknownEntitiesCannotSendAnyCommand() throws Exception {
        for (String domain : new String[]{"light", "switch", "cover", "media_player"}) {
            for (String state : new String[]{"unavailable", "unknown", ""}) {
                Ha.Entity e = entity(domain + ".a", state, "{\"brightness\":255,\"supported_features\":511}", false);
                assertFalse(e.available());
                assertEquals("Unavailable", e.value());
                for (String action : new String[]{"toggle", "dim", "bright", "open", "close", "stop", "on", "off"}) {
                    assertNull(domain + " " + state + " " + action, Ha.action(e, action));
                }
            }
        }
        assertFalse(Ha.unavailable(config("light.a", false)).available());
    }

    @Test public void addressesExcludeCredentialsQueriesAndUnsupportedSchemes() {
        assertEquals("http://192.168.1.10:8123", Ha.normalizeUrl(" 192.168.1.10:8123/ "));
        assertTrue(Ha.validUrl("https://ha.example.com/base"));
        assertTrue(Ha.validUrl("http://192.168.1.10:8123"));
        for (String url : new String[]{"http://", "http://a b", "ftp://ha.local", "http://user:pass@ha.local", "http://ha.local?token=x", "http://ha.local/#x", "http://ha.local:65536"}) {
            assertFalse(url, Ha.validUrl(url));
        }
    }

    @Test public void parsesColorCapabilitiesAndCurrentColorWithoutInventingCapabilities() throws Exception {
        Ha.Entity rgb = entity("light.strip_a", "on", "{\"supported_color_modes\":[\"rgb\"],\"rgb_color\":[12,34,255]}", false);
        assertTrue(rgb.supportsRgb);
        assertFalse(rgb.supportsTemperature);
        assertArrayEquals(new int[]{12,34,255}, rgb.rgb);
        assertTrue(rgb.dimmable);
        Ha.Entity white = entity("light.a", "on", "{\"supported_color_modes\":[\"white\"],\"rgb_color\":[255,255,255]}", false);
        assertFalse(white.supportsRgb);
        assertFalse(white.supportsTemperature);
        assertNull(Ha.color(white, 255, 255, 255));
        for (String mode : new String[]{"hs", "xy", "rgbw", "rgbww"}) {
            assertTrue(entity("light.a", "on", "{\"supported_color_modes\":[\"" + mode + "\"]}", false).supportsRgb);
        }
        assertNull(entity("light.a", "on", "{\"rgb_color\":[255,300,0]}", false).rgb);
    }

    @Test public void brightnessUsesAbsolutePercentageAndRejectsOffAndOutOfBounds() throws Exception {
        Ha.Entity light = entity("light.a", "on", "{\"supported_color_modes\":[\"brightness\"]}", false);
        for (int percent : new int[]{1, 45, 100}) {
            Ha.Call call = Ha.brightness(light, percent);
            assertEquals("/api/services/light/turn_on", call.path);
            JSONObject body = new JSONObject(call.body);
            assertEquals("light.a", body.getString("entity_id"));
            assertEquals(percent, body.getInt("brightness_pct"));
            assertFalse(call.confirmation);
        }
        for (int percent : new int[]{-1, 0, 101, Integer.MAX_VALUE}) assertNull(Ha.brightness(light, percent));
        assertNull(Ha.brightness(entity("light.a", "on", "{\"supported_color_modes\":[\"onoff\"]}", false), 50));
        assertNull(Ha.brightness(entity("switch.a", "on", "{\"brightness\":255}", false), 50));
    }

    @Test public void rgbCommandsIncludeExactChannelsAndWhitePreset() throws Exception {
        Ha.Entity rgb = entity("light.strip_a", "on", "{\"supported_color_modes\":[\"rgb\"]}", false);
        Ha.Call color = Ha.color(rgb, 10, 125, 255);
        assertEquals("/api/services/light/turn_on", color.path);
        JSONObject body = new JSONObject(color.body);
        assertEquals("light.strip_a", body.getString("entity_id"));
        assertEquals("[10,125,255]", body.getJSONArray("rgb_color").toString());
        assertEquals("[255,255,255]", new JSONObject(Ha.color(rgb, 255, 255, 255).body).getJSONArray("rgb_color").toString());
        assertNull(Ha.color(rgb, -1, 0, 0));
        assertNull(Ha.color(rgb, 0, 256, 0));
        assertNull(Ha.color(rgb, 0, 0, 256));
        assertNull(Ha.color(entity("light.ceiling", "on", "{\"supported_color_modes\":[\"color_temp\"]}", false), 255, 0, 0));
    }

    @Test public void temperatureUsesDeviceBoundsForWarmNeutralAndCold() throws Exception {
        Ha.Entity ap = entity("light.ceiling", "on", "{\"supported_color_modes\":[\"color_temp\"],"
                + "\"min_color_temp_kelvin\":2700,\"max_color_temp_kelvin\":6000,\"color_temp_kelvin\":4000}", false);
        assertTrue(ap.supportsTemperature);
        assertFalse(ap.supportsRgb);
        assertEquals(2700, ap.minKelvin);
        assertEquals(6000, ap.maxKelvin);
        assertEquals(4000, ap.colorTempKelvin);
        for (int kelvin : new int[]{2700, 4000, 6000}) {
            Ha.Call call = Ha.temperature(ap, kelvin);
            assertEquals("/api/services/light/turn_on", call.path);
            assertEquals(kelvin, new JSONObject(call.body).getInt("color_temp_kelvin"));
        }
        assertNull(Ha.temperature(ap, 2699));
        assertNull(Ha.temperature(ap, 6001));
        Ha.Entity defaults = entity("light.a", "off", "{\"supported_color_modes\":[\"color_temp\"]}", false);
        assertEquals(2600, defaults.minKelvin);
        assertEquals(6500, defaults.maxKelvin);
        assertNotNull(Ha.temperature(defaults, 2600));
        assertNotNull(Ha.temperature(defaults, 6500));
        Ha.Entity broken = entity("light.a", "on", "{\"supported_color_modes\":[\"color_temp\"],\"min_color_temp_kelvin\":6500,\"max_color_temp_kelvin\":2700}", false);
        assertFalse(broken.supportsTemperature);
        assertNull(Ha.temperature(broken, 4000));
    }

    @Test public void coverPositionRequiresSetPositionCapabilityAndPercentageBounds() throws Exception {
        Ha.Entity cover = entity("cover.shade", "open", "{\"supported_features\":4}", false);
        for (int position : new int[]{0, 50, 100}) {
            Ha.Call call = Ha.position(cover, position);
            assertEquals("/api/services/cover/set_cover_position", call.path);
            JSONObject body = new JSONObject(call.body);
            assertEquals("cover.shade", body.getString("entity_id"));
            assertEquals(position, body.getInt("position"));
        }
        assertNull(Ha.position(cover, -1));
        assertNull(Ha.position(cover, 101));
        assertNull(Ha.position(entity("cover.shade", "open", "{\"supported_features\":11}", false), 50));
        assertNull(Ha.position(entity("light.a", "on", "{\"supported_features\":4}", false), 50));
    }

    @Test public void closedCoverToggleOpensOnlyWithOpenCapability() throws Exception {
        assertEquals("/api/services/cover/open_cover",
                Ha.action(entity("cover.shade", "closed", "{\"supported_features\":1}", false), "toggle").path);
        assertNull(Ha.action(entity("cover.shade", "closed", "{\"supported_features\":10}", false), "toggle"));
    }

    @Test public void openCoverToggleClosesOnlyWithCloseCapability() throws Exception {
        assertEquals("/api/services/cover/close_cover",
                Ha.action(entity("cover.shade", "open", "{\"supported_features\":2}", false), "toggle").path);
        assertNull(Ha.action(entity("cover.shade", "open", "{\"supported_features\":9}", false), "toggle"));
    }

    @Test public void openingCoverToggleStopsOnlyWithStopCapability() throws Exception {
        assertEquals("/api/services/cover/stop_cover",
                Ha.action(entity("cover.shade", "opening", "{\"supported_features\":8}", false), "toggle").path);
        assertNull(Ha.action(entity("cover.shade", "opening", "{\"supported_features\":3}", false), "toggle"));
    }

    @Test public void closingCoverToggleStopsOnlyWithStopCapability() throws Exception {
        assertEquals("/api/services/cover/stop_cover",
                Ha.action(entity("cover.shade", "closing", "{\"supported_features\":8}", false), "toggle").path);
        assertNull(Ha.action(entity("cover.shade", "closing", "{\"supported_features\":3}", false), "toggle"));
    }

    @Test public void colorBrightnessTemperatureAndPositionRejectUnavailableEntities() throws Exception {
        for (String state : new String[]{"unknown", "unavailable"}) {
            Ha.Entity light = entity("light.a", state, "{\"supported_color_modes\":[\"rgb\",\"color_temp\"]}", false);
            assertNull(Ha.brightness(light, 50));
            assertNull(Ha.color(light, 255, 0, 0));
            assertNull(Ha.temperature(light, 4000));
            assertNull(Ha.position(entity("cover.a", state, "{\"supported_features\":4}", false), 50));
        }
        assertNull(Ha.brightness(null, 50));
        assertNull(Ha.color(null, 255, 0, 0));
        assertNull(Ha.temperature(null, 4000));
        assertNull(Ha.position(null, 50));
    }

    @Test public void toggleOnlyFlagParsesStrictlyAndDefaultsToFalse() throws Exception {
        List<Ha.ConfigItem> items = Ha.parseItems(new JSONArray("["
                + "{\"id\":\"light.accent\",\"name\":\"Accent\",\"toggle_only\":true},"
                + "{\"id\":\"light.ceiling\",\"name\":\"Ceiling\"},"
                + "{\"id\":\"light.strip_a\",\"name\":\"Mesa\",\"toggle_only\":false}]"));
        assertTrue(items.get(0).toggleOnly);
        assertEquals("light.accent", items.get(0).id);
        assertFalse(items.get(1).toggleOnly);
        assertFalse(items.get(2).toggleOnly);
        assertFalse(new Ha.ConfigItem("light.a", "A", false).toggleOnly);
        assertTrue(new Ha.ConfigItem("light.a", "A", false, true).toggleOnly);
        for (String invalid : new String[]{"\"true\"", "1", "null", "{}"}) {
            rejected("[{\"id\":\"light.accent\",\"name\":\"Accent\",\"toggle_only\":" + invalid + "}]");
        }
    }

    @Test public void toggleOnlyHidesAndRejectsAdvancedLightControlsButPreservesPower() throws Exception {
        Ha.ConfigItem config = Ha.parseItems(new JSONArray("["
                + "{\"id\":\"light.accent\",\"name\":\"Accent\",\"toggle_only\":true}]")).get(0);
        Ha.Entity light = Ha.parseEntity(config, "{\"entity_id\":\"light.accent\",\"state\":\"on\","
                + "\"attributes\":{\"brightness\":255,\"supported_color_modes\":[\"rgb\",\"color_temp\"]}}");
        assertFalse(light.dimmable);
        assertFalse(light.supportsRgb);
        assertFalse(light.supportsTemperature);
        assertEquals("On", light.value());
        assertFalse(light.value().contains("%"));
        assertNull(Ha.brightness(light, 50));
        assertNull(Ha.color(light, 255, 0, 0));
        assertNull(Ha.temperature(light, 4000));
        assertNull(Ha.action(light, "dim"));
        assertNull(Ha.action(light, "bright"));
        assertEquals("/api/services/light/turn_off", Ha.action(light, "toggle").path);
        assertEquals("/api/services/light/turn_on", Ha.action(light, "on").path);
        assertEquals("/api/services/light/turn_off", Ha.action(light, "off").path);
        Ha.Entity off = Ha.parseEntity(config, "{\"entity_id\":\"light.accent\",\"state\":\"off\",\"attributes\":{}}");
        assertEquals("Off", off.value());
        assertEquals("/api/services/light/turn_on", Ha.action(off, "toggle").path);
    }

    private static JSONObject remoteConfig() throws Exception {
        return new JSONObject("{\"id\":\"remote.smarthome\",\"name\":\"Barra de sonido\","
                + "\"device\":\"barra_sonido\",\"default_command\":\"standby\",\"commands\":["
                + "{\"command\":\"standby\",\"label\":\"Standby\"},"
                + "{\"command\":\"volumen_mas\",\"label\":\"Volumen +\"}]}");
    }

    private static Ha.Entity remote(String state) throws Exception {
        Ha.ConfigItem item = Ha.parseItems(new JSONArray().put(remoteConfig())).get(0);
        return Ha.parseEntity(item, "{\"entity_id\":\"remote.smarthome\",\"state\":\"" + state + "\",\"attributes\":{}}");
    }

    private static void rejectedRemote(JSONObject config) {
        rejected(new JSONArray().put(config).toString());
    }

    @Test public void remoteConfigurationPreservesDeviceDefaultAndOrderedCommandInventory() throws Exception {
        Ha.ConfigItem item = remote("on").config;
        assertEquals("barra_sonido", item.device);
        assertEquals("standby", item.defaultCommand);
        assertEquals(2, item.commands.size());
        assertEquals("standby", item.commands.get(0).command);
        assertEquals("Volumen +", item.commands.get(1).label);
        assertEquals("/api/states/remote.smarthome", Ha.statePath(item));
        try { item.commands.clear(); fail("Inventario mutable"); } catch (UnsupportedOperationException expected) { }
        Ha.ConfigItem oldConstructor = new Ha.ConfigItem("light.a", "A", false);
        assertEquals("", oldConstructor.device);
        assertEquals("", oldConstructor.defaultCommand);
        assertTrue(oldConstructor.commands.isEmpty());
    }

    @Test public void remoteCommandMapsExactlyOnePulseAndDefaultStandby() throws Exception {
        Ha.Entity remote = remote("on");
        Ha.Call call = Ha.remoteCommand(remote, "volumen_mas");
        assertEquals("/api/services/remote/send_command", call.path);
        JSONObject body = new JSONObject(call.body);
        assertEquals(4, body.length());
        assertEquals("remote.smarthome", body.getString("entity_id"));
        assertEquals("barra_sonido", body.getString("device"));
        assertEquals("volumen_mas", body.getString("command"));
        assertEquals(1, body.getInt("num_repeats"));
        assertFalse(call.confirmation);
        JSONObject standby = new JSONObject(Ha.action(remote, "standby").body);
        assertEquals("standby", standby.getString("command"));
        assertEquals(1, standby.getInt("num_repeats"));
    }

    @Test public void remoteOnlySendsConfiguredNamesAndCannotUsePowerOrOtherDomainActions() throws Exception {
        Ha.Entity remote = remote("on");
        assertNull(Ha.remoteCommand(remote, "volume_down"));
        assertNull(Ha.remoteCommand(remote, "Standby"));
        assertNull(Ha.remoteCommand(remote, null));
        for (String action : new String[]{"toggle", "on", "off", "open", "stop", "close", "dim", "bright"}) {
            assertNull(action, Ha.action(remote, action));
        }
        assertNull(Ha.remoteCommand(entity("light.a", "on", "{}", false), "standby"));
        assertNull(Ha.remoteCommand(null, "standby"));
    }

    @Test public void remoteSchemaRejectsMissingDefaultDuplicateCommandsAndInvalidText() throws Exception {
        rejectedRemote(remoteConfig().put("default_command", "missing"));
        rejectedRemote(remoteConfig().put("default_command", ""));
        rejectedRemote(remoteConfig().put("default_command", 7));
        rejectedRemote(remoteConfig().put("device", " "));
        rejectedRemote(remoteConfig().put("device", "bad\ndevice"));
        rejectedRemote(remoteConfig().put("device", "a".repeat(129)));
        JSONObject duplicate = remoteConfig();
        duplicate.getJSONArray("commands").put(new JSONObject().put("command", "standby").put("label", "Otro"));
        rejectedRemote(duplicate);
        for (Object invalid : new Object[]{"", "bad\nname", "a".repeat(41), 3}) {
            JSONObject badLabel = remoteConfig();
            badLabel.getJSONArray("commands").getJSONObject(0).put("label", invalid);
            rejectedRemote(badLabel);
        }
        for (Object invalid : new Object[]{"", "bad\ncommand", "a".repeat(129), 3}) {
            JSONObject badCommand = remoteConfig();
            badCommand.getJSONArray("commands").getJSONObject(1).put("command", invalid);
            rejectedRemote(badCommand);
        }
        JSONObject missing = remoteConfig();
        missing.remove("device");
        rejectedRemote(missing);
    }

    @Test public void remoteInventoryRequiresBetweenOneAndSixtyFourCommands() throws Exception {
        rejectedRemote(remoteConfig().put("commands", new JSONArray()));
        JSONArray commands = new JSONArray();
        for (int i = 0; i < 64; i++) commands.put(new JSONObject().put("command", "key_" + i).put("label", "Tecla " + i));
        JSONObject config = remoteConfig().put("default_command", "key_0").put("commands", commands);
        assertEquals(64, Ha.parseItems(new JSONArray().put(config)).get(0).commands.size());
        commands.put(new JSONObject().put("command", "key_64").put("label", "Extra"));
        rejectedRemote(config);
    }

    @Test public void remoteRejectsRawBase64PacketsRatherThanTreatingThemAsSavedNames() throws Exception {
        for (String raw : new String[]{"b64:JgA0AABCD==", " B64:JgA0AABCD==", "JgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=="}) {
            JSONObject config = remoteConfig();
            config.getJSONArray("commands").getJSONObject(0).put("command", raw);
            config.put("default_command", raw);
            rejectedRemote(config);
            assertNull(Ha.remoteCommand(remote("on"), raw));
        }
    }

    @Test public void remoteStateIsNeutralAndUnavailableRemoteCannotSendAnything() throws Exception {
        for (String state : new String[]{"on", "off", "idle", "standby"}) {
            assertEquals("Remote", remote(state).value());
            assertNotNull(Ha.action(remote(state), "standby"));
        }
        for (String state : new String[]{"unknown", "unavailable", ""}) {
            assertEquals("Unavailable", remote(state).value());
            assertNull(Ha.action(remote(state), "standby"));
            assertNull(Ha.remoteCommand(remote(state), "volumen_mas"));
        }
    }

    private static JSONObject condition(String entityId, String key, String state) throws Exception {
        return new JSONObject().put("entity_id", entityId).put(key, state);
    }

    private static JSONObject simpleItem(String id) throws Exception {
        return new JSONObject().put("id", id).put("name", "Luz");
    }

    private static List<Ha.ConfigItem> conditionalGroups() throws Exception {
        JSONArray items = new JSONArray().put(simpleItem("light.ceiling")).put(simpleItem("light.strip_a"))
                .put(simpleItem("light.strip_b"));
        String[] groups = {"group_a", "group_b", "group_c", "group_d"};
        boolean[][] on = {{true, true, false}, {true, false, true}, {false, true, true}, {true, true, true}};
        String[] sources = {"light.ceiling", "light.strip_a", "light.strip_b"};
        for (int i = 0; i < groups.length; i++) {
            JSONArray conditions = new JSONArray();
            for (int j = 0; j < sources.length; j++) conditions.put(condition(sources[j], on[i][j] ? "state" : "state_not", "on"));
            items.put(simpleItem("light." + groups[i]).put("visible_when", conditions));
        }
        return Ha.parseItems(items);
    }

    @Test public void conditionalGroupsMatchAllEightCombinationsWithAndSemantics() throws Exception {
        List<Ha.ConfigItem> items = conditionalGroups();
        int[] visibleMasks = {3, 5, 6, 7};
        String[] sourceIds = {"light.ceiling", "light.strip_a", "light.strip_b"};
        for (int mask = 0; mask < 8; mask++) {
            Map<String, Ha.Entity> states = new HashMap<>();
            for (int bit = 0; bit < 3; bit++) {
                String state = (mask & (1 << bit)) == 0 ? "off" : "on";
                states.put(sourceIds[bit], entity(sourceIds[bit], state, "{}", false));
            }
            for (int group = 0; group < 4; group++) {
                assertEquals("mask " + mask + " group " + group, mask == visibleMasks[group], Ha.visible(items.get(group + 3), states));
            }
        }
        assertTrue(Ha.visible(items.get(0), null));
        assertTrue(new Ha.ConfigItem("light.a", "A", false).visibleWhen.isEmpty());
        try { items.get(3).visibleWhen.clear(); fail("Mutable conditions"); } catch (UnsupportedOperationException expected) { }
    }

    @Test public void negatedConditionsUseLiteralHaStateSemanticsButMissingRecordsNeverMatch() throws Exception {
        Ha.ConfigItem group = conditionalGroups().get(3);
        Map<String, Ha.Entity> states = new HashMap<>();
        states.put("light.ceiling", entity("light.ceiling", "on", "{}", false));
        states.put("light.strip_a", entity("light.strip_a", "on", "{}", false));
        assertFalse(Ha.visible(group, states));
        for (String notOn : new String[]{"off", "unavailable", "unknown", "ON"}) {
            states.put("light.strip_b", entity("light.strip_b", notOn, "{}", false));
            assertTrue(notOn, Ha.visible(group, states));
        }
        states.put("light.strip_b", entity("light.strip_b", "on", "{}", false));
        assertFalse(Ha.visible(group, states));
        states.put("light.strip_b", entity("light.strip_b", "off", "{}", false));
        states.put("light.strip_a", entity("light.strip_a", "unknown", "{}", false));
        assertFalse(Ha.visible(group, states));
        assertFalse(Ha.visible(group, null));
    }

    @Test public void conditionalReferencesRequireOtherConfiguredBaseEntitiesAndRejectCycles() throws Exception {
        JSONObject base = simpleItem("light.base");
        JSONObject group = simpleItem("light.group").put("visible_when", new JSONArray().put(condition("light.base", "state", "on")));
        assertEquals(2, Ha.parseItems(new JSONArray().put(group).put(base)).size());
        rejected(new JSONArray().put(group).toString());
        rejected(new JSONArray().put(simpleItem("light.self").put("visible_when",
                new JSONArray().put(condition("light.self", "state", "on")))).toString());
        JSONObject another = simpleItem("light.another").put("visible_when",
                new JSONArray().put(condition("light.group", "state", "on")));
        rejected(new JSONArray().put(base).put(group).put(another).toString());
        JSONObject cycleA = simpleItem("light.a").put("visible_when", new JSONArray().put(condition("light.b", "state", "on")));
        JSONObject cycleB = simpleItem("light.b").put("visible_when", new JSONArray().put(condition("light.a", "state", "on")));
        rejected(new JSONArray().put(cycleA).put(cycleB).toString());
    }

    @Test public void conditionSchemaRejectsEmptyOversizedAndNonExclusiveComparisons() throws Exception {
        JSONObject base = simpleItem("light.base");
        JSONArray badConditions = new JSONArray()
                .put(new JSONObject().put("entity_id", "light.base"))
                .put(condition("light.base", "state", "on").put("state_not", "off"))
                .put(condition("light.base", "state", ""))
                .put(condition("light.base", "state", "a".repeat(65)))
                .put(condition("light.base", "state", "bad\nstate"))
                .put(condition("light.base", "state", "on").put("state", JSONObject.NULL))
                .put(condition("light.base", "state", "on").put("state", 1))
                .put(condition("lock.door", "state", "on"));
        for (int i = 0; i < badConditions.length(); i++) {
            JSONObject group = simpleItem("light.group").put("visible_when", new JSONArray().put(badConditions.get(i)));
            rejected(new JSONArray().put(base).put(group).toString());
        }
        rejected(new JSONArray().put(base).put(simpleItem("light.group").put("visible_when", new JSONArray())).toString());
        JSONArray tooMany = new JSONArray();
        for (int i = 0; i < 9; i++) tooMany.put(condition("light.base", "state", "on"));
        rejected(new JSONArray().put(base).put(simpleItem("light.group").put("visible_when", tooMany)).toString());
    }

    @Test public void effectsPreserveValidOrderedNamesAndSendOnlyExactConfiguredEffect() throws Exception {
        Ha.Entity light = entity("light.strip_a", "on", "{\"effect_list\":[\"Solid\",\"Rainbow\",\"Solid\",42,null,\"\",\"bad\\nname\"],\"effect\":\"Unknown current\"}", false);
        assertEquals(2, light.effects.size());
        assertEquals("Solid", light.effects.get(0));
        assertEquals("Rainbow", light.effects.get(1));
        assertEquals("Unknown current", light.effect);
        Ha.Call call = Ha.effect(light, "Rainbow");
        assertEquals("/api/services/light/turn_on", call.path);
        JSONObject body = new JSONObject(call.body);
        assertEquals("light.strip_a", body.getString("entity_id"));
        assertEquals("Rainbow", body.getString("effect"));
        assertNull(Ha.effect(light, "rainbow"));
        assertNull(Ha.effect(light, "Unknown current"));
        assertNull(Ha.effect(light, null));
        try { light.effects.clear(); fail("Mutable effects"); } catch (UnsupportedOperationException expected) { }
    }

    @Test public void effectInventoryHasEntryAndNameBounds() throws Exception {
        JSONArray names = new JSONArray();
        names.put("a".repeat(129));
        for (int i = 1; i < 514; i++) names.put("Effect " + i);
        Ha.Entity light = entity("light.strip_a", "on", new JSONObject().put("effect_list", names).toString(), false);
        assertEquals(511, light.effects.size());
        assertEquals("Effect 511", light.effects.get(510));
        assertNull(Ha.effect(light, "Effect 512"));
        assertNull(Ha.effect(light, "a".repeat(129)));
    }

    @Test public void effectsRequireAvailableLightCapabilityAndAreHiddenForToggleOnly() throws Exception {
        String attributes = "{\"effect_list\":[\"Solid\"],\"effect\":\"Solid\"}";
        assertNull(Ha.effect(entity("light.a", "on", "{}", false), "Solid"));
        assertNull(Ha.effect(entity("switch.a", "on", attributes, false), "Solid"));
        assertNull(Ha.effect(entity("light.a", "unavailable", attributes, false), "Solid"));
        assertNull(Ha.effect(entity("light.a", "unknown", attributes, false), "Solid"));
        assertNull(Ha.effect(null, "Solid"));
        Ha.Entity toggle = Ha.parseEntity(new Ha.ConfigItem("light.accent", "Accent", false, true),
                "{\"entity_id\":\"light.accent\",\"state\":\"on\",\"attributes\":" + attributes + "}");
        assertTrue(toggle.effects.isEmpty());
        assertNull(Ha.effect(toggle, "Solid"));
        assertNotNull(Ha.action(toggle, "toggle"));
    }

    @Test public void disablingEffectsDoesNotDisableBrightnessColorOrTemperature() throws Exception {
        Ha.ConfigItem item = Ha.parseItems(new JSONArray("[{\"id\":\"light.example\",\"name\":\"Ejemplo\",\"effects_enabled\":false}]")).get(0);
        Ha.Entity light = Ha.parseEntity(item, "{\"entity_id\":\"light.example\",\"state\":\"on\",\"attributes\":{"
                + "\"brightness\":128,\"supported_color_modes\":[\"rgb\",\"color_temp\"],"
                + "\"effect_list\":[\"blink\",\"breathe\"],\"effect\":\"blink\"}}");
        assertFalse(item.effectsEnabled);
        assertTrue(light.effects.isEmpty());
        assertNull(Ha.effect(light, "blink"));
        assertNull(Ha.effect(light, "breathe"));
        assertTrue(light.dimmable);
        assertTrue(light.supportsRgb);
        assertTrue(light.supportsTemperature);
        assertNotNull(Ha.brightness(light, 60));
        assertNotNull(Ha.color(light, 255, 0, 0));
        assertNotNull(Ha.temperature(light, 4000));
        assertNotNull(Ha.action(light, "dim"));
        assertNotNull(Ha.action(light, "bright"));
        assertNotNull(Ha.action(light, "toggle"));
    }

    @Test public void effectsRemainEnabledByDefaultOrWhenExplicitlyEnabled() throws Exception {
        for (String flag : new String[]{"", ",\"effects_enabled\":true"}) {
            Ha.ConfigItem item = Ha.parseItems(new JSONArray("[{\"id\":\"light.example\",\"name\":\"Ejemplo\"" + flag + "}]")).get(0);
            Ha.Entity light = Ha.parseEntity(item, "{\"entity_id\":\"light.example\",\"state\":\"on\",\"attributes\":{"
                    + "\"supported_color_modes\":[\"rgb\"],\"effect_list\":[\"Solid\",\"Rainbow\"],\"effect\":\"Solid\"}}");
            assertTrue(item.effectsEnabled);
            assertEquals(2, light.effects.size());
            assertEquals("Solid", light.effects.get(0));
            assertEquals("Rainbow", light.effects.get(1));
            assertEquals("Rainbow", new JSONObject(Ha.effect(light, "Rainbow").body).getString("effect"));
            assertNull(Ha.effect(light, "rainbow"));
        }
        assertTrue(new Ha.ConfigItem("light.example", "Ejemplo", false).effectsEnabled);
        assertTrue(new Ha.ConfigItem("light.example", "Ejemplo", false, false).effectsEnabled);
    }

    @Test public void effectsEnabledFlagRejectsNonBooleanValues() {
        for (String invalid : new String[]{"\"false\"", "\"true\"", "0", "1", "null", "{}", "[]"}) {
            rejected("[{\"id\":\"light.example\",\"name\":\"Ejemplo\",\"effects_enabled\":" + invalid + "}]");
        }
    }

    @Test public void everyMatchingConditionalItemRetainsItsConfiguredPosition() throws Exception {
        JSONArray rule = new JSONArray().put(condition("light.base", "state", "on"));
        List<Ha.ConfigItem> items = Ha.parseItems(new JSONArray()
                .put(simpleItem("light.group_first").put("visible_when", rule))
                .put(simpleItem("light.base"))
                .put(simpleItem("light.group_second").put("visible_when", rule))
                .put(simpleItem("light.hidden").put("visible_when",
                        new JSONArray().put(condition("light.base", "state", "off")))));
        Map<String, Ha.Entity> states = new HashMap<>();
        states.put("light.base", entity("light.base", "on", "{}", false));
        List<Ha.ConfigItem> visible = Ha.visibleItems(items, states);
        assertEquals(3, visible.size());
        assertSame(items.get(0), visible.get(0));
        assertSame(items.get(1), visible.get(1));
        assertSame(items.get(2), visible.get(2));
        try { visible.clear(); fail("Mutable visible list"); } catch (UnsupportedOperationException expected) { }
        states.put("light.base", entity("light.base", "off", "{}", false));
        visible = Ha.visibleItems(items, states);
        assertEquals(2, visible.size());
        assertSame(items.get(1), visible.get(0));
        assertSame(items.get(3), visible.get(1));
    }

    @Test public void remoteConfirmationIsExplicitAndAppliesToDefaultAndNamedCommands() throws Exception {
        JSONObject config = remoteConfig();
        config.getJSONArray("commands").getJSONObject(0).put("confirm", true);
        config.getJSONArray("commands").put(new JSONObject()
                .put("command", "reset").put("label", "Reset").put("confirm", false));
        Ha.ConfigItem item = Ha.parseItems(new JSONArray().put(config)).get(0);
        Ha.Entity remote = Ha.parseEntity(item, "{\"entity_id\":\"remote.smarthome\",\"state\":\"on\"}");
        assertTrue(Ha.action(remote, "default").confirmation);
        assertTrue(Ha.remoteCommand(remote, "standby").confirmation);
        assertFalse(Ha.remoteCommand(remote, "volumen_mas").confirmation);
        // The text of a command never imposes hidden, device-specific behavior.
        assertFalse(Ha.remoteCommand(remote, "reset").confirmation);
        assertEquals(1, new JSONObject(Ha.action(remote, "default").body).getInt("num_repeats"));
    }

    @Test public void remoteConfirmationRejectsNonBooleanFlags() throws Exception {
        for (Object invalid : new Object[]{"true", "false", 1, 0, JSONObject.NULL, new JSONObject(), new JSONArray()}) {
            JSONObject config = remoteConfig();
            config.getJSONArray("commands").getJSONObject(0).put("confirm", invalid);
            rejectedRemote(config);
        }
    }

    @Test public void automaticIconsUseDomainsAndNeverDeviceNames() throws Exception {
        assertEquals("mdi:light-recessed", Ha.resolvedIcon(new Ha.ConfigItem("light.desk", "Computer", false)));
        assertEquals("mdi:window-shutter", Ha.resolvedIcon(new Ha.ConfigItem("cover.shade", "Lamp", false)));
        assertEquals("mdi:television-ambient-light", Ha.resolvedIcon(new Ha.ConfigItem("media_player.audio", "Curtain", false)));
        assertEquals("mdi:power", Ha.resolvedIcon(new Ha.ConfigItem("switch.lamp", "Television", false)));
        assertEquals("mdi:power", Ha.resolvedIcon(remote("on").config));
        for (String icon : new String[]{"mdi:power", "mdi:light-recessed", "mdi:outdoor-lamp",
                "mdi:led-strip-variant", "mdi:lightbulb-group", "mdi:blinds", "mdi:window-shutter",
                "mdi:desktop-tower-monitor", "mdi:television-ambient-light", "mdi:soundbar"}) {
            Ha.ConfigItem item = Ha.parseItems(new JSONArray().put(simpleItem("switch.example").put("icon", icon))).get(0);
            assertEquals(icon, Ha.resolvedIcon(item));
        }
    }

    @Test public void iconsAcceptOnlyBundledNamesOrAutomaticSelection() throws Exception {
        for (Object invalid : new Object[]{"mdi:unknown", "MDI:power", "https://example.com/icon.svg", "", 1, JSONObject.NULL}) {
            rejected(new JSONArray().put(simpleItem("light.base").put("icon", invalid)).toString());
        }
        Ha.ConfigItem automatic = Ha.parseItems(new JSONArray().put(simpleItem("light.base").put("icon", "auto"))).get(0);
        assertEquals("mdi:light-recessed", Ha.resolvedIcon(automatic));
    }

    @Test public void mediaPlayerCannotHideItsOnlyAvailablePowerDialog() throws Exception {
        JSONObject config = simpleItem("media_player.example").put("toggle_only", true);
        rejected(new JSONArray().put(config).toString());
        config.put("toggle_only", false);
        assertEquals(1, Ha.parseItems(new JSONArray().put(config)).size());
        config.remove("toggle_only");
        assertEquals(1, Ha.parseItems(new JSONArray().put(config)).size());
    }

    @Test public void configurationSignatureChangesWhenLightControlPolicyChanges() throws Exception {
        JSONObject config = simpleItem("light.example");
        String original = Ha.configurationSignature(Ha.parseItems(new JSONArray().put(config)));
        assertEquals(original, Ha.configurationSignature(Ha.parseItems(new JSONArray().put(config))));
        for (String flag : new String[]{"confirm_off", "toggle_only", "effects_enabled"}) {
            JSONObject changed = new JSONObject(config.toString()).put(flag, !"effects_enabled".equals(flag));
            assertNotEquals(flag, original, Ha.configurationSignature(Ha.parseItems(new JSONArray().put(changed))));
        }
    }

    @Test public void configurationSignatureChangesWhenRemoteCommandPolicyChanges() throws Exception {
        JSONObject config = remoteConfig();
        String original = Ha.configurationSignature(Ha.parseItems(new JSONArray().put(config)));
        JSONObject confirmed = new JSONObject(config.toString());
        confirmed.getJSONArray("commands").getJSONObject(0).put("confirm", true);
        assertNotEquals(original, Ha.configurationSignature(Ha.parseItems(new JSONArray().put(confirmed))));
        JSONObject renamed = new JSONObject(config.toString());
        renamed.getJSONArray("commands").getJSONObject(0).put("label", "Power; | confirm");
        assertNotEquals(original, Ha.configurationSignature(Ha.parseItems(new JSONArray().put(renamed))));
        JSONObject device = new JSONObject(config.toString()).put("device", "other_device");
        assertNotEquals(original, Ha.configurationSignature(Ha.parseItems(new JSONArray().put(device))));
        JSONObject defaultCommand = new JSONObject(config.toString()).put("default_command", "volumen_mas");
        assertNotEquals(original, Ha.configurationSignature(Ha.parseItems(new JSONArray().put(defaultCommand))));
    }
}
