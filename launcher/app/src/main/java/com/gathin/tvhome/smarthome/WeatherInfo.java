package com.gathin.tvhome.smarthome;

import org.json.JSONObject;

/** Small current-weather projection; no forecast download or location discovery. */
final class WeatherInfo {
    enum Kind { SUN, MOON, PARTLY, PARTLY_NIGHT, CLOUD, RAIN, POURING, THUNDER,
        THUNDER_RAIN, SNOW, SLEET, FOG, WIND, HAIL, EXCEPTIONAL }
    final Kind kind;
    final String description;
    final int color;

    private WeatherInfo(Kind kind, String description, int color) {
        this.kind = kind;
        this.description = description;
        this.color = color;
    }

    static WeatherInfo parse(String entityId, String weatherJson, boolean night) {
        try {
            JSONObject o = new JSONObject(weatherJson);
            if (!entityId.equals(o.optString("entity_id"))) return null;
            String state = o.optString("state", "");
            int blue = 0xFFA8D6F1, purple = 0xFFCABAF2, gray = 0xFFC7D5E1, gold = 0xFFFFD595;
            switch (state) {
                case "sunny": return new WeatherInfo(night ? Kind.MOON : Kind.SUN,
                        night ? "Clear night" : "Sunny", night ? purple : gold);
                case "clear-night": return new WeatherInfo(Kind.MOON, "Clear night", purple);
                case "partlycloudy": return new WeatherInfo(night ? Kind.PARTLY_NIGHT : Kind.PARTLY,
                        "Partly cloudy", night ? purple : gold);
                case "cloudy": return new WeatherInfo(Kind.CLOUD, "Cloudy", gray);
                case "rainy": return new WeatherInfo(Kind.RAIN, "Rain", blue);
                case "pouring": return new WeatherInfo(Kind.POURING, "Heavy rain", blue);
                case "lightning": return new WeatherInfo(Kind.THUNDER, "Thunderstorm", purple);
                case "lightning-rainy": return new WeatherInfo(Kind.THUNDER_RAIN, "Thunderstorm with rain", purple);
                case "snowy": return new WeatherInfo(Kind.SNOW, "Snow", blue);
                case "snowy-rainy": return new WeatherInfo(Kind.SLEET, "Sleet", blue);
                case "fog": return new WeatherInfo(Kind.FOG, "Fog", gray);
                case "windy":
                case "windy-variant": return new WeatherInfo(Kind.WIND, "Windy", gray);
                case "hail": return new WeatherInfo(Kind.HAIL, "Hail", blue);
                case "exceptional": return new WeatherInfo(Kind.EXCEPTIONAL, "Exceptional weather", gold);
                default: return null;
            }
        } catch (Exception ignored) { return null; }
    }

    static boolean night(String json) {
        try {
            JSONObject o = new JSONObject(json);
            return "sun.sun".equals(o.optString("entity_id")) && "below_horizon".equals(o.optString("state"));
        } catch (Exception ignored) { return false; }
    }
}
