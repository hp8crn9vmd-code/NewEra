package com.newera.launcher.core;

import static org.junit.Assert.*;
import static com.newera.launcher.core.WidgetLayout.Kind.*;
import org.junit.Test;

public class WidgetEditHistoryTest {
    @Test public void draftAndUndoPreserveOriginalLayout() {
        var original = WidgetLayout.defaults();
        var history = new WidgetEditHistory(original);
        assertTrue(history.apply(original.change(WEATHER, true, 3)));
        assertEquals(original.widgets(), WidgetLayout.defaults().widgets());
        assertTrue(history.undo());
        assertEquals(original.widgets(), history.current().widgets());
        assertFalse(history.undo());
    }

    @Test public void noOpDoesNotConsumeUndoOrRevision() {
        var history = new WidgetEditHistory(WidgetLayout.defaults());
        assertFalse(history.apply(WidgetLayout.defaults()));
        assertFalse(history.canUndo());
        assertEquals(0L, history.revision());
    }

    @Test public void staleDropAfterAnEditOrUndoIsRejected() {
        var history = new WidgetEditHistory(WidgetLayout.defaults());
        long start = history.revision();
        assertTrue(history.apply(history.current().change(WEATHER, true, 2)));
        assertFalse(history.drop(start, NAVIGATION, WEATHER, true));
        assertTrue(history.undo());
        assertFalse(history.drop(start, NAVIGATION, WEATHER, true));
        assertTrue(history.drop(history.revision(), NAVIGATION, WEATHER, true));
        assertEquals(NAVIGATION, history.current().widgets().get(3).kind());
    }

    @Test public void undoHistoryIsBounded() {
        var history = new WidgetEditHistory(WidgetLayout.defaults());
        for (int i = 0; i < 25; i++) {
            assertTrue(history.apply(history.current().change(PHONE, true, i % 2 + 2)));
        }
        int count = 0;
        while (history.undo()) count++;
        assertEquals(20, count);
    }
}
