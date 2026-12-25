package com.newera.launcher.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

public class WidgetPreviewTextTest {
    @Test public void blankValuesMeanNothingToShow() {
        assertNull(WidgetPreviewText.clip(null));
        assertNull(WidgetPreviewText.clip("  \n "));
        assertEquals("12:05", WidgetPreviewText.clip(" 12:05\n"));
    }

    @Test public void longValuesAreBounded() {
        String clipped = WidgetPreviewText.clip("x".repeat(200));
        assertTrue(clipped.length() <= WidgetPreviewText.MAX_CHARS);
        assertTrue(clipped.endsWith("…"));
    }

    @Test public void favoritesShowTheFirstLabelsAndACount() {
        assertEquals("Maps, Music +3", WidgetPreviewText.favorites(List.of("Maps", "Music", "A", "B", "C"), 2));
        assertEquals("Maps", WidgetPreviewText.favorites(List.of("Maps"), 2));
        assertNull(WidgetPreviewText.favorites(List.of(), 2));
        assertNull(WidgetPreviewText.favorites(null, 2));
    }

    @Test public void joinSkipsMissingParts() {
        assertEquals("Song · Artist", WidgetPreviewText.join("Song", "Artist"));
        assertEquals("Song", WidgetPreviewText.join("Song", ""));
        assertEquals("Artist", WidgetPreviewText.join(null, "Artist"));
        assertNull(WidgetPreviewText.join(" ", null));
    }
}
