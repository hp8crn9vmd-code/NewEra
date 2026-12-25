package com.newera.launcher.core;

import static org.junit.Assert.*;
import org.junit.Test;

public class WaitingTapTest {
    @Test public void theLastTapOpensOnceWhenTheScreenIsReady() {
        var tap = new WaitingTap<String>();
        tap.keep("maps", 1_000);
        tap.keep("music", 1_500);
        assertEquals("music", tap.take(2_000));
        assertNull(tap.take(2_000));
    }

    @Test public void anOldTapDoesNotSurpriseTheDriver() {
        var tap = new WaitingTap<String>();
        tap.keep("maps", 1_000);
        assertNull(tap.take(1_001 + WaitingTap.FRESH_MS));
        assertNull(tap.take(1_100));
    }

    @Test public void goingHomeForgetsTheTap() {
        var tap = new WaitingTap<String>();
        tap.keep("maps", 1_000);
        tap.clear();
        assertNull(tap.take(1_100));
    }
}
