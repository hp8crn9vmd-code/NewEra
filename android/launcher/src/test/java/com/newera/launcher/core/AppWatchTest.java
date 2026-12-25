package com.newera.launcher.core;

import static org.junit.Assert.*;
import org.junit.Test;

public class AppWatchTest {
    @Test public void oneEmptyAnswerMayBeOlderThanTheTap() {
        var watch = new AppWatch();
        assertFalse(watch.closed(0));
        assertFalse(watch.closed(1));
        assertFalse(watch.closed(2));
        assertFalse(watch.closed(0));
        assertTrue(watch.closed(0));
    }

    @Test public void anUnknownAnswerKeepsTheApp() {
        var watch = new AppWatch();
        for (int i = 0; i < 5; i++) assertFalse(watch.closed(-1));
        assertFalse(watch.closed(0));
        assertFalse(watch.closed(-1));
        assertFalse(watch.closed(0));
    }

    @Test public void aNewAppStartsANewWatch() {
        var watch = new AppWatch();
        assertFalse(watch.closed(0));
        watch.restart();
        assertFalse(watch.closed(0));
        assertTrue(watch.closed(0));
    }
}
