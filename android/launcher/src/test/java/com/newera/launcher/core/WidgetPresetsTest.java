package com.newera.launcher.core;

import static com.newera.launcher.core.WidgetPresets.Preset.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WidgetPresetsTest {
    private static final WidgetLayout BASE = WidgetLayout.defaults();
    private static final WidgetLayout WEATHER = BASE.change(WidgetLayout.Kind.WEATHER, true, false);
    private static final WidgetLayout MUSIC = BASE.change(WidgetLayout.Kind.MUSIC, true, true);

    @Test public void aNewPresetStartsFromTheCurrentLayout() {
        WidgetPresets presets = new WidgetPresets();
        assertEquals(DAY, presets.active());
        assertEquals(WEATHER.encode(), presets.switchTo(NIGHT, WEATHER).encode());
        assertEquals(NIGHT, presets.active());
        assertTrue(presets.has(DAY));
        assertTrue(presets.has(NIGHT));
    }

    @Test public void switchingKeepsEachPresetsOwnLayout() {
        WidgetPresets presets = new WidgetPresets();
        presets.switchTo(NIGHT, WEATHER);
        presets.saveActive(MUSIC);
        assertEquals(WEATHER.encode(), presets.switchTo(DAY, MUSIC).encode());
        assertEquals(MUSIC.encode(), presets.switchTo(NIGHT, WEATHER).encode());
    }

    @Test public void roundTripsAndDropsCorruptLines() {
        WidgetPresets presets = new WidgetPresets();
        presets.switchTo(TRIP, MUSIC);
        WidgetPresets decoded = WidgetPresets.decode(presets.encode());
        assertEquals(TRIP, decoded.active());
        assertEquals(presets.encode(), decoded.encode());
        String corrupt = "v1\nactive\tTRIP\nTRIP\t" + MUSIC.encode() + "\nNOPE\t" + BASE.encode() + "\nDAY\tbroken\nNIGHT\n";
        WidgetPresets partial = WidgetPresets.decode(corrupt);
        assertEquals(TRIP, partial.active());
        assertTrue(partial.has(TRIP));
        assertFalse(partial.has(DAY));
        assertFalse(partial.has(NIGHT));
    }

    @Test public void unknownVersionsOrActiveNamesFallBackToDay() {
        assertEquals(DAY, WidgetPresets.decode("v9\nactive\tNIGHT").active());
        assertEquals(DAY, WidgetPresets.decode("v1\nactive\tNOPE").active());
        assertEquals(DAY, WidgetPresets.decode(null).active());
        assertEquals(DAY, WidgetPresets.decode("x".repeat(9000)).active());
    }
}
