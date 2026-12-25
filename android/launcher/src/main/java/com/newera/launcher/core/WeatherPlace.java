package com.newera.launcher.core;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The town the weather line is for. The user names it on the phone, so the app needs no location permission,
 * and the weather service learns a town rather than where the phone is.
 */
public record WeatherPlace(String name, double latitude, double longitude) {
    private static final String SEARCH = "https://geocoding-api.open-meteo.com/v1/search?count=8&language=en&format=json&name=";
    private static final String FORECAST =
            "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&current=temperature_2m,weather_code";

    public WeatherPlace {
        if (name == null || name.isBlank() || !(Math.abs(latitude) <= 90) || !(Math.abs(longitude) <= 180))
            throw new IllegalArgumentException("Not a place");
    }

    public static String searchUrl(String town) {
        return SEARCH + URLEncoder.encode(town.trim(), StandardCharsets.UTF_8);
    }

    public String forecastUrl() { return String.format(Locale.ROOT, FORECAST, latitude, longitude); }

    /** Places in the order of the service, each named so that towns with the same name can be told apart. */
    public static List<WeatherPlace> parse(String answer) throws JSONException {
        JSONArray results = new JSONObject(answer).optJSONArray("results");
        List<WeatherPlace> places = new ArrayList<>();
        for (int i = 0; results != null && i < results.length(); i++) {
            JSONObject item = results.getJSONObject(i);
            String name = item.optString("name").trim();
            for (String part : new String[] {item.optString("admin1").trim(), item.optString("country").trim()})
                if (!part.isEmpty() && !name.endsWith(part)) name += ", " + part;
            try {
                places.add(new WeatherPlace(name, item.getDouble("latitude"), item.getDouble("longitude")));
            } catch (IllegalArgumentException unusable) {
                // Skip an entry without a name or with impossible coordinates.
            }
        }
        return places;
    }

    public String encode() { return String.format(Locale.ROOT, "%.4f|%.4f|%s", latitude, longitude, name); }

    /** Null when nothing usable is stored. */
    public static WeatherPlace decode(String stored) {
        String[] parts = stored == null ? new String[0] : stored.split("\\|", 3);
        if (parts.length != 3) return null;
        try {
            return new WeatherPlace(parts[2], Double.parseDouble(parts[0]), Double.parseDouble(parts[1]));
        } catch (IllegalArgumentException damaged) {
            return null;
        }
    }
}
