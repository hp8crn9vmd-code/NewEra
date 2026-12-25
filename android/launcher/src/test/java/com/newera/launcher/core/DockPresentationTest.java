package com.newera.launcher.core;

import static com.newera.launcher.core.DockPresentation.Control.*;
import static org.junit.Assert.*;

import java.util.EnumSet;
import org.junit.Test;

public class DockPresentationTest {
    private static EnumSet<DockPresentation.Control> page(boolean appList) {
        return DockPresentation.controls(false, appList, true, true, false, false);
    }

    @Test public void homeOffersOnlyTheSettings() { assertEquals(EnumSet.of(SETTINGS), page(false)); }

    @Test public void theAppListAddsTheSearch() { assertEquals(EnumSet.of(SEARCH, SETTINGS), page(true)); }

    @Test public void anOpenAppAlwaysHasAWayBack() {
        assertEquals(EnumSet.of(MAP, MUSIC, BACK), DockPresentation.controls(true, false, true, true, false, false));
        assertEquals(EnumSet.of(BACK), DockPresentation.controls(true, false, false, false, false, false));
    }

    @Test public void theMapIsNotOfferedTwice() {
        assertFalse(DockPresentation.controls(true, false, false, true, false, false).contains(MAP));
        assertFalse("Home has a card for the map", page(false).contains(MAP));
    }

    @Test public void musicNeedsRoomBesideTheApp() {
        assertFalse(DockPresentation.controls(true, false, true, false, false, false).contains(MUSIC));
        assertFalse("Home has a card for the music", page(false).contains(MUSIC));
    }

    @Test public void windowLayoutsAppearOnlyWhereTheHostOffersThem() {
        for (boolean open : new boolean[]{false, true}) for (boolean list : new boolean[]{false, true}) {
            var plain = DockPresentation.controls(open, list, true, true, false, false);
            assertFalse(plain.contains(SPLIT));
            assertFalse(plain.contains(MORE));
            assertTrue(DockPresentation.controls(open, list, true, true, true, true).containsAll(EnumSet.of(SPLIT, MORE)));
        }
    }

    @Test public void theDockStaysShort() {
        for (int bits = 0; bits < 16; bits++)
            assertTrue(DockPresentation.controls((bits & 1) != 0, (bits & 2) != 0, (bits & 4) != 0, (bits & 8) != 0, false, false).size() <= 3);
    }
}
