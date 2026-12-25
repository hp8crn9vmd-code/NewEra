package com.newera.launcher.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Locale;
import org.json.JSONException;
import org.junit.Test;

public class WeatherPlaceTest {
    private static final String ANSWER = "{\"results\":["
            + "{\"name\":\"Springfield\",\"latitude\":39.80172,\"longitude\":-89.64371,\"admin1\":\"Illinois\",\"country\":\"United States\"},"
            + "{\"name\":\"Springfield\",\"latitude\":37.21533,\"longitude\":-93.29824,\"admin1\":\"Missouri\",\"country\":\"United States\"},"
            + "{\"name\":\"\",\"latitude\":1,\"longitude\":1},"
            + "{\"name\":\"Nowhere\",\"latitude\":91,\"longitude\":0},"
            + "{\"name\":\"Singapore\",\"latitude\":1.28967,\"longitude\":103.85007,\"country\":\"Singapore\"}]}";

    @Test public void townsWithTheSameNameCanBeToldApart() throws Exception {
        var places = WeatherPlace.parse(ANSWER);
        assertEquals(3, places.size());
        assertEquals("Springfield, Illinois, United States", places.get(0).name());
        assertEquals("Springfield, Missouri, United States", places.get(1).name());
        assertEquals("Singapore", places.get(2).name());
    }

    @Test public void noMatchIsAnEmptyListAndNonsenseIsAnError() throws Exception {
        assertTrue(WeatherPlace.parse("{\"generationtime_ms\":0.5}").isEmpty());
        assertThrows(JSONException.class, () -> WeatherPlace.parse("<html>"));
    }

    /** The numbers must reach the service with a point and Latin digits whatever the language of the phone. */
    @Test public void requestsDoNotDependOnThePhoneLanguage() {
        Locale before = Locale.getDefault();
        try {
            for (String tag : new String[] {"en-US", "de-DE", "ar-EG-u-nu-arab"}) {
                Locale.setDefault(Locale.forLanguageTag(tag));
                var place = new WeatherPlace("Amman, Jordan", 31.95522, 35.94503);
                assertEquals("https://api.open-meteo.com/v1/forecast?latitude=31.96&longitude=35.95&current=temperature_2m,weather_code",
                        place.forecastUrl());
                assertEquals("31.9552|35.9450|Amman, Jordan", place.encode());
            }
        } finally {
            Locale.setDefault(before);
        }
    }

    @Test public void aTypedNameCannotChangeTheRequest() {
        String url = WeatherPlace.searchUrl("  Aix & Co?x=1#y ");
        assertTrue(url, url.endsWith("&name=Aix+%26+Co%3Fx%3D1%23y"));
        assertFalse(url.contains(" "));
    }

    @Test public void storedPlaceComesBackAndDamageIsIgnored() {
        var place = new WeatherPlace("A | B", -12.5, 170.25);
        assertEquals(place, WeatherPlace.decode(place.encode()));
        for (String damaged : new String[] {null, "", "1|2", "x|2|Town", "91|2|Town", "NaN|2|Town", "1|2| "})
            assertNull(damaged, WeatherPlace.decode(damaged));
    }
}
