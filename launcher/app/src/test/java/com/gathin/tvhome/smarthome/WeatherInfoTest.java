package com.gathin.tvhome.smarthome;

import org.junit.Test;
import static org.junit.Assert.*;

public class WeatherInfoTest {
    private WeatherInfo weather(String state, boolean night) {
        return WeatherInfo.parse("weather.home", "{\"entity_id\":\"weather.home\",\"state\":\"" + state + "\"}", night);
    }
    @Test public void nighttimeDoesNotShowYellowSun() {
        assertEquals(WeatherInfo.Kind.MOON, weather("sunny", true).kind);
        assertEquals(WeatherInfo.Kind.PARTLY_NIGHT, weather("partlycloudy", true).kind);
        assertNotEquals(weather("sunny", false).color, weather("sunny", true).color);
        assertEquals(WeatherInfo.Kind.MOON, weather("clear-night", false).kind);
    }
    @Test public void unavailableAndUnexpectedStatesAreHidden() {
        for (String state : new String[]{"unknown", "unavailable", "", "unexpected"}) assertNull(weather(state, false));
        assertNull(WeatherInfo.parse("weather.other", "{\"entity_id\":\"weather.home\",\"state\":\"sunny\"}", false));
        assertNull(WeatherInfo.parse("weather.home", "not JSON", false));
    }
    @Test public void supportedConditionsHaveDescriptions() {
        for (String state : new String[]{"sunny", "clear-night", "partlycloudy", "cloudy", "rainy", "pouring",
                "lightning", "lightning-rainy", "snowy", "snowy-rainy", "fog", "windy", "windy-variant", "hail", "exceptional"}) {
            assertNotNull(state, weather(state, false));
            assertFalse(weather(state, false).description.isEmpty());
        }
    }
    @Test public void nightRequiresCorrectSunEntity() {
        assertTrue(WeatherInfo.night("{\"entity_id\":\"sun.sun\",\"state\":\"below_horizon\"}"));
        assertFalse(WeatherInfo.night("{\"entity_id\":\"sun.sun\",\"state\":\"above_horizon\"}"));
        assertFalse(WeatherInfo.night("{\"entity_id\":\"sun.other\",\"state\":\"below_horizon\"}"));
    }
}
