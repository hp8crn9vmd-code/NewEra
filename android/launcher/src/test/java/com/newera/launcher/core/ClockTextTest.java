package com.newera.launcher.core;

import static org.junit.Assert.assertEquals;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;
import org.junit.Test;

public class ClockTextTest {
    private static final ZoneId UTC = ZoneId.of("UTC");

    @Test public void twelveHourClockHandlesMidnightAndNoon() {
        assertEquals(new ClockText.Value("12:05", "Friday, 11 December"),
                ClockText.format(Instant.parse("2026-12-11T00:05:00Z"), UTC, false));
        assertEquals("12:05",
                ClockText.format(Instant.parse("2026-12-11T12:05:00Z"), UTC, false).time());
        assertEquals("1:05",
                ClockText.format(Instant.parse("2026-12-11T13:05:00Z"), UTC, false).time());
    }

    @Test public void twentyFourHourClockUsesLeadingZero() {
        assertEquals("01:05",
                ClockText.format(Instant.parse("2026-12-11T01:05:00Z"), UTC, true).time());
        assertEquals("23:59",
                ClockText.format(Instant.parse("2026-12-11T23:59:00Z"), UTC, true).time());
    }

    @Test public void localZoneChangesBothDateAndTime() {
        assertEquals(new ClockText.Value("1:15", "Saturday, 12 December"),
                ClockText.format(Instant.parse("2026-12-11T22:15:00Z"), ZoneId.of("Asia/Amman"), false));
    }

    @Test public void phoneLocaleDoesNotChangeDigitsOrCalendar() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-JO-u-nu-arab"));
            assertEquals(new ClockText.Value("09:07", "Friday, 11 December"),
                    ClockText.format(Instant.parse("2026-12-11T09:07:00Z"), UTC, true));
        } finally {
            Locale.setDefault(previous);
        }
    }
}
