package com.newera.launcher.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NativeWidgetsTest {
    private static final String CLOCK = "com.clock/.Widget";

    @Test public void roundTripsBoundWidgets() {
        NativeWidgets widgets = new NativeWidgets();
        assertTrue(widgets.add(7, CLOCK));
        assertTrue(widgets.add(9, "com.notes/.Widget"));
        assertEquals(widgets, NativeWidgets.decode(widgets.encode()));
    }

    @Test public void rejectsInvalidDuplicateAndExcessEntries() {
        NativeWidgets widgets = new NativeWidgets();
        assertFalse(widgets.add(0, CLOCK));
        assertFalse(widgets.add(-3, CLOCK));
        assertFalse(widgets.add(5, "not a component"));
        assertTrue(widgets.add(5, CLOCK));
        assertFalse(widgets.add(5, "com.other/.W"));
        for (int i = 10; i < 20; i++) widgets.add(i, CLOCK);
        assertEquals(NativeWidgets.MAX, widgets.entries().size());
        assertTrue(widgets.isFull());
        assertTrue(widgets.remove(5));
        assertFalse(widgets.remove(5));
    }

    @Test public void corruptStorageDecodesToTheValidSubset() {
        assertTrue(NativeWidgets.decode(null).entries().isEmpty());
        assertTrue(NativeWidgets.decode("v2\n1\t" + CLOCK).entries().isEmpty());
        String stored = "v1\n1\t" + CLOCK + "\nx\t" + CLOCK + "\n1\tcom.dup/.W\n2\tbad\n3\n\n4\t" + CLOCK + "\textra";
        NativeWidgets decoded = NativeWidgets.decode(stored);
        assertEquals(1, decoded.entries().size());
        assertEquals(1, decoded.entries().get(0).id());
        assertTrue(NativeWidgets.decode("v1\n1\t" + "x".repeat(5000)).entries().isEmpty());
    }

    @Test public void heightIsBoundedToTheProviderMinimum() {
        assertEquals(72, NativeWidgets.heightDp(0));
        assertEquals(110, NativeWidgets.heightDp(110));
        assertEquals(240, NativeWidgets.heightDp(900));
    }
}
