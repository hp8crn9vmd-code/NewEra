package com.newera.launcher.core;

import static com.newera.launcher.core.DockPresentation.Control.*;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.EnumSet;

public class DockPresentationTest {
    @Test public void homeNeedsNothingMore() { assertEquals(EnumSet.noneOf(DockPresentation.Control.class), DockPresentation.controls(false, false, true, false, false, false)); }
    @Test public void theAppListAddsTheSearch() { assertEquals(EnumSet.of(SEARCH), DockPresentation.controls(false, false, true, true, false, false)); }

    @Test public void anOpenAppAlwaysHasAWayBack() {
        assertEquals(EnumSet.of(BACK), DockPresentation.controls(true, false, false, false, false, false));
        assertEquals("The search is behind the app", EnumSet.of(BACK), DockPresentation.controls(true, false, false, true, false, false));
    }

    @Test public void theCrossStandsOnlyBesideAnOpenAppThatTheHostCanClose() {
        assertEquals(EnumSet.of(CLOSE, BACK), DockPresentation.controls(true, false, true, false, false, false));
        assertEquals("Behind an app, the list is not in sight", EnumSet.of(CLOSE, BACK), DockPresentation.controls(true, false, true, true, false, false));
    }

    @Test public void backLeadsToTheAppThatWasLeftOpen() {
        assertEquals(EnumSet.of(BACK), DockPresentation.controls(false, true, true, false, false, false));
        assertEquals("Nothing in sight to close", EnumSet.of(BACK, SEARCH), DockPresentation.controls(false, true, true, true, false, false));
    }

    @Test public void windowLayoutsAppearOnlyWhereTheHostOffersThem() {
        assertEquals(EnumSet.of(SPLIT), DockPresentation.controls(false, false, false, false, true, false));
        assertEquals(EnumSet.of(BACK, SPLIT, MORE), DockPresentation.controls(true, false, false, false, true, true));
    }
}
