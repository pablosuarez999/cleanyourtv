package com.gathin.tvhome.smarthome;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Private-file import boundaries; no Android storage, network, or real credentials. */
public class ConfigTest {
    private String config() {
        return "{\"url\":\"https://homeassistant.example\",\"token\":\"test-only\","
                + "\"entities\":[{\"id\":\"light.desk\",\"name\":\"Desk\"}]}";
    }

    @Test public void acceptsOptInControlsAndDisabledSavedConfiguration() throws Exception {
        Config enabled = Config.parse(config());
        assertTrue(enabled.configured());
        assertTrue(enabled.connected());
        assertTrue(enabled.complete());
        Config disabled = Config.parse(config().replace("\"entities\":", "\"enabled\":false,\"entities\":"));
        assertTrue(disabled.configured());
        assertFalse(disabled.connected());
        assertFalse(disabled.complete());
        assertEquals(1, disabled.items.size());
    }

    @Test public void weatherCanBeConfiguredWithoutAControlRow() throws Exception {
        Config c = Config.parse("{\"url\":\"https://homeassistant.example\",\"token\":\"test-only\","
                + "\"weather_entity\":\"weather.home\",\"entities\":[]}");
        assertTrue(c.connected());
        assertFalse(c.complete());
        assertEquals("weather.home", c.weatherEntity);
    }

    @Test public void refusesInvalidFieldTypesAndUnsupportedDestinations() {
        for (String invalid : new String[]{
                config().replace("\"https://homeassistant.example\"", "true"),
                config().replace("https://homeassistant.example", "http://public.example"),
                config().replace("\"test-only\"", "42"),
                config().replace("test-only", "invalid\\nheader"),
                config().replace("\"entities\":", "\"enabled\":\"false\",\"entities\":"),
                config().replace("\"entities\":", "\"weather_entity\":\"sensor.temperature\",\"entities\":"),
                config() + "{}",
                "[]"}) {
            try { Config.parse(invalid); fail("Invalid configuration accepted"); }
            catch (Exception expected) { }
        }
    }

    @Test public void rejectsOversizeInputBeforeAcceptingAConfiguration() throws Exception {
        byte[] atLimit = new byte[Config.MAX_BYTES];
        java.util.Arrays.fill(atLimit, (byte) ' ');
        assertEquals(Config.MAX_BYTES, Config.read(new ByteArrayInputStream(atLimit)).length());
        try {
            Config.read(new ByteArrayInputStream(new byte[Config.MAX_BYTES + 1]));
            fail("Oversize stream accepted");
        } catch (IOException expected) { }
        String huge = config() + " ".repeat(Config.MAX_BYTES);
        try { Config.parse(huge); fail("Oversize JSON accepted"); }
        catch (Exception expected) { }
    }

    @Test public void validatesUtf8RatherThanReplacingBrokenCharacters() throws Exception {
        String valid = "Lámpara 🏠";
        assertEquals(valid, Config.read(new ByteArrayInputStream(valid.getBytes(StandardCharsets.UTF_8))));
        try {
            Config.read(new ByteArrayInputStream(new byte[]{(byte) 0xC3, 0x28}));
            fail("Malformed UTF-8 accepted");
        } catch (IOException expected) { }
    }
}
