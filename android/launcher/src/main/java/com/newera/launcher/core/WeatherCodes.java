package com.newera.launcher.core;

/** WMO weather interpretation codes as returned by Open-Meteo, in short English words. */
public final class WeatherCodes {
    private WeatherCodes() {}

    public static String describe(int code) {
        switch (code) {
            case 0: return "Clear";
            case 1: return "Mostly clear";
            case 2: return "Partly cloudy";
            case 3: return "Overcast";
            case 45: case 48: return "Fog";
            case 51: case 53: case 55: return "Drizzle";
            case 56: case 57: return "Freezing drizzle";
            case 61: case 63: case 65: return "Rain";
            case 66: case 67: return "Freezing rain";
            case 71: case 73: case 75: case 77: return "Snow";
            case 80: case 81: case 82: return "Showers";
            case 85: case 86: return "Snow showers";
            case 95: return "Thunderstorm";
            case 96: case 99: return "Thunderstorm, hail";
            default: return "";
        }
    }

    /** "23° Clear" style line; rounds half away from zero and avoids "-0°". */
    public static String line(double celsius, int code) {
        long rounded = Math.round(celsius);
        if (rounded == 0) rounded = 0; // normalises -0
        String text = describe(code);
        return text.isEmpty() ? rounded + "°" : rounded + "° " + text;
    }
}
