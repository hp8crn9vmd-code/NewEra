package com.newera.launcher.core;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class WeatherCodesTest {
    @Test public void formatsLine() {
        assertEquals("23° Clear", WeatherCodes.line(22.6, 0));
        assertEquals("0° Snow", WeatherCodes.line(-0.4, 71));
        assertEquals("-3° Fog", WeatherCodes.line(-2.6, 45));
        assertEquals("12°", WeatherCodes.line(12.2, 1234));
    }
}
