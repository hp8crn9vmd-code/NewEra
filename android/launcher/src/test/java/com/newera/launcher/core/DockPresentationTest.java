package com.newera.launcher.core;

import static com.newera.launcher.core.DockPresentation.Control.*;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.EnumSet;

public class DockPresentationTest {
    @Test public void homeHasNothingToGoBackToOrToClose() { assertEquals(EnumSet.noneOf(DockPresentation.Control.class), DockPresentation.controls(false, true, false, false, false)); }

    @Test public void theAppListLeadsBackAndCanBeSearched() { assertEquals(EnumSet.of(BACK, SEARCH), DockPresentation.controls(false, true, true, false, false)); }

    @Test public void anOpenAppAlwaysHasAWayBack() {
        assertEquals(EnumSet.of(BACK), DockPresentation.controls(true, false, false, false, false));
        assertEquals("The search is behind the app", EnumSet.of(BACK), DockPresentation.controls(true, false, true, false, false));
    }

    @Test public void theCrossWorksOnlyOverAnAppThatTheHostCanClose() {
        assertEquals(EnumSet.of(BACK, CLOSE), DockPresentation.controls(true, true, false, false, false));
        assertEquals("Behind an app, the list is not in sight", EnumSet.of(BACK, CLOSE), DockPresentation.controls(true, true, true, false, false));
    }

    @Test public void windowLayoutsAppearOnlyWhereTheHostOffersThem() {
        assertEquals(EnumSet.of(SPLIT), DockPresentation.controls(false, false, false, true, false));
        assertEquals(EnumSet.of(BACK, SPLIT, MORE), DockPresentation.controls(true, false, false, true, true));
    }
}
