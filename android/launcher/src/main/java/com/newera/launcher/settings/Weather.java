package com.newera.launcher.settings;

import com.newera.launcher.core.WeatherCodes;
import com.newera.launcher.core.WeatherPlace;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

/** Current weather from Open-Meteo, without an account or key. Every call blocks: use a worker thread. */
public final class Weather {
    private Weather() {}

    /** The line for the car screen, or null when there is none to show. */
    public static String fetch(WeatherPlace place) {
        if (place == null) return null;
        try {
            JSONObject current = new JSONObject(get(place.forecastUrl())).getJSONObject("current");
            return WeatherCodes.line(current.getDouble("temperature_2m"), current.optInt("weather_code", -1));
        } catch (IOException | JSONException | RuntimeException failed) {
            return null;
        }
    }

    /** Towns with this name. Null means that the service did not answer. */
    public static List<WeatherPlace> search(String town) {
        try {
            return WeatherPlace.parse(get(WeatherPlace.searchUrl(town)));
        } catch (IOException | JSONException | RuntimeException failed) {
            return null;
        }
    }

    private static String get(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            if (connection.getResponseCode() != 200) throw new IOException("Weather service: " + connection.getResponseCode());
            return read(connection.getInputStream());
        } finally {
            connection.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int n; (n = stream.read(buffer)) > 0; ) {
                if (out.size() + n > 64 * 1024) throw new IOException("Response too large");
                out.write(buffer, 0, n);
            }
            return out.toString("UTF-8");
        }
    }
}
