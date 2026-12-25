package com.newera.launcher.core;

import static org.junit.Assert.*;

import java.util.List;
import java.util.Set;
import org.junit.Test;

public class HomeAppsTest {
    private static final Set<String> INSTALLED = Set.of("maps", "phone", "radio", "music", "mail", "browser");

    @Test public void theLatestAppComesFirst() {
        assertEquals(List.of("radio", "mail", "browser"),
                HomeApps.pick(List.of("radio", "mail"), List.of("mail", "browser"), List.of(), INSTALLED));
    }

    @Test public void appsShownElsewhereAreNotRepeated() {
        assertEquals(List.of("mail"),
                HomeApps.pick(List.of("maps", "radio", "mail"), List.of("phone", "music"), List.of("maps", "phone", "radio", "music"), INSTALLED));
    }

    @Test public void removedAppsDisappear() {
        assertEquals(List.of("mail"), HomeApps.pick(List.of("gone", "mail"), List.of("also gone"), List.of(), INSTALLED));
        assertTrue(HomeApps.pick(List.of(), List.of(), List.of(), INSTALLED).isEmpty());
    }

    @Test public void theCardAndTheHistoryAreBounded() {
        List<String> recent = List.of();
        for (int i = 0; i < 40; i++) recent = HomeApps.opened(recent, "app" + i);
        assertEquals(HomeApps.REMEMBERED, recent.size());
        assertEquals("app39", recent.get(0));
        assertEquals(HomeApps.SHOWN, HomeApps.pick(recent, List.of(), List.of(), Set.copyOf(recent)).size());
    }

    @Test public void openingAnAppAgainMovesItToTheFront() {
        assertEquals(List.of("b", "a", "c"), HomeApps.opened(List.of("a", "b", "c"), "b"));
    }
}
