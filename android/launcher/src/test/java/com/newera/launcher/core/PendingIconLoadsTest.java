package com.newera.launcher.core;

import static org.junit.Assert.*;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public class PendingIconLoadsTest {
    @Test public void duplicateRequestsShareOneWorkerAndOneTargetEntry() {
        var loads = new PendingIconLoads<Object>();
        Object first = new Object(), second = new Object();
        var ticket = loads.add("maps/Main", first);
        assertNotNull(ticket);
        assertNull(loads.add("maps/Main", first));
        assertNull(loads.add("maps/Main", second));
        assertEquals(Set.of(first, second), new HashSet<>(loads.complete("maps/Main", ticket)));
        assertNull(loads.complete("maps/Main", ticket));
    }

    @Test public void distinctKeysAreIndependentAndCompletedKeysCanRetry() {
        var loads = new PendingIconLoads<Object>();
        Object first = new Object(), second = new Object();
        var maps = loads.add("maps/Main", first);
        var music = loads.add("music/Main", second);
        assertNotNull(maps);
        assertNotNull(music);
        assertEquals(Set.of(first), new HashSet<>(loads.complete("maps/Main", maps)));
        assertNotNull(loads.add("maps/Main", first));
        assertEquals(Set.of(second), new HashSet<>(loads.complete("music/Main", music)));
    }

    @Test public void clearingDoesNotAllowOldCompletionToConsumeNewTargets() {
        var loads = new PendingIconLoads<Object>();
        Object old = new Object(), fresh = new Object();
        var stale = loads.add("maps/Main", old);
        loads.clear();
        var current = loads.add("maps/Main", fresh);
        assertNotSame(stale, current);
        assertNull(loads.complete("maps/Main", stale));
        assertEquals(Set.of(fresh), new HashSet<>(loads.complete("maps/Main", current)));
    }

    @Test public void packageUpdateInvalidatesEveryActivityButNotSimilarPackages() {
        var loads = new PendingIconLoads<Object>();
        Object first = new Object(), second = new Object(), other = new Object(), fresh = new Object();
        var a = loads.add("com.maps/Main", first);
        var b = loads.add("com.maps/Other", second);
        var c = loads.add("com.maps.extra/Main", other);
        var orphaned = loads.invalidatePackage("com.maps");
        assertEquals(Set.of("com.maps/Main", "com.maps/Other"), orphaned.keySet());
        assertEquals(java.util.List.of(first), orphaned.get("com.maps/Main"));
        assertEquals(java.util.List.of(second), orphaned.get("com.maps/Other"));
        var updated = loads.add("com.maps/Main", fresh);
        assertNotNull(updated);
        assertNull(loads.complete("com.maps/Main", a));
        assertNull(loads.complete("com.maps/Other", b));
        assertEquals(Set.of(other), new HashSet<>(loads.complete("com.maps.extra/Main", c)));
        assertEquals(Set.of(fresh), new HashSet<>(loads.complete("com.maps/Main", updated)));
    }

    @Test public void invalidationReturnsWaitingTargetsSoTheyCanBeRequestedAgain() {
        var loads = new PendingIconLoads<Object>();
        Object tile = new Object(), dock = new Object();
        var stale = loads.add("com.maps/Main", tile);
        assertNull(loads.add("com.maps/Main", dock));
        var orphaned = loads.invalidatePackage("com.maps");
        assertEquals(Set.of(tile, dock), new HashSet<>(orphaned.get("com.maps/Main")));
        // The caller re-requests both: one new ticket, and the stale result cannot consume it.
        var fresh = loads.add("com.maps/Main", tile);
        assertNotNull(fresh);
        assertNull(loads.add("com.maps/Main", dock));
        assertNull(loads.complete("com.maps/Main", stale));
        assertEquals(Set.of(tile, dock), new HashSet<>(loads.complete("com.maps/Main", fresh)));
        assertTrue(loads.invalidatePackage("com.maps").isEmpty());
        assertTrue(loads.invalidatePackage("").isEmpty());
        assertTrue(loads.invalidatePackage(null).isEmpty());
    }

    @Test public void duplicateCompletionCannotConsumeLaterRequest() {
        var loads = new PendingIconLoads<Object>();
        Object first = new Object(), second = new Object();
        var old = loads.add("maps/Main", first);
        assertEquals(Set.of(first), new HashSet<>(loads.complete("maps/Main", old)));
        var next = loads.add("maps/Main", second);
        assertNull(loads.complete("maps/Main", old));
        assertEquals(Set.of(second), new HashSet<>(loads.complete("maps/Main", next)));
    }
}
