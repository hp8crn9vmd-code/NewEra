package com.newera.launcher.core;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DecimalStyle;
import java.util.Locale;

/** Clock and short English date for the dock, independent of the phone's display language. */
public final class ClockText {
    private ClockText() {}

    private static final DateTimeFormatter TWELVE = formatter("h:mm");
    private static final DateTimeFormatter TWENTY_FOUR = formatter("HH:mm");
    private static final DateTimeFormatter DATE = formatter("EEE, d MMM");

    public record Value(String time, String date) {}

    private static DateTimeFormatter formatter(String pattern) {
        return DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH)
                .withDecimalStyle(DecimalStyle.STANDARD);
    }

    public static Value format(Instant instant, ZoneId zone, boolean twentyFourHour) {
        ZonedDateTime local = instant.atZone(zone);
        return new Value((twentyFourHour ? TWENTY_FOUR : TWELVE).format(local), DATE.format(local));
    }
}
