package com.gathin.tvhome.smarthome;

import static org.junit.Assert.*;
import org.junit.Test;

/** Only absolute settings may replace an outstanding setting for the same target. */
public class SmartHomeConnectionTest {
    @Test public void effectsPreserveTheFinalSelectionForOneLight() {
        Ha.Call first = new Ha.Call("/api/services/light/turn_on", "{\"entity_id\":\"light.desk\",\"effect\":\"Akemi\"}", false);
        Ha.Call last = new Ha.Call("/api/services/light/turn_on", "{\"entity_id\":\"light.desk\",\"effect\":\"Solid\"}", false);
        assertEquals("light.desk:effect", SmartHomeConnection.adjustmentKey(first));
        assertEquals(SmartHomeConnection.adjustmentKey(first), SmartHomeConnection.adjustmentKey(last));
    }

    @Test public void anotherLightDoesNotReplaceThePendingTarget() {
        Ha.Call desk = new Ha.Call("/api/services/light/turn_on", "{\"entity_id\":\"light.desk\",\"effect\":\"Solid\"}", false);
        Ha.Call wardrobe = new Ha.Call("/api/services/light/turn_on", "{\"entity_id\":\"light.shelf\",\"effect\":\"Solid\"}", false);
        assertNotEquals(SmartHomeConnection.adjustmentKey(desk), SmartHomeConnection.adjustmentKey(wardrobe));
    }

    @Test public void powerAndRemotePulsesAreNeverCoalesced() {
        Ha.Call power = new Ha.Call("/api/services/light/turn_on", "{\"entity_id\":\"light.desk\"}", false);
        Ha.Call remote = new Ha.Call("/api/services/remote/send_command", "{\"entity_id\":\"remote.living_room\",\"device\":\"Speaker\",\"command\":\"standby\",\"num_repeats\":1}", false);
        assertEquals("", SmartHomeConnection.adjustmentKey(power));
        assertEquals("", SmartHomeConnection.adjustmentKey(remote));
    }
}
