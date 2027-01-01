package com.newera.launcher.core;

import org.junit.Test;

import static org.junit.Assert.*;

public class TileGridTest {
    private static final int GAP = 10, REST = 80, SMALL = 60, LARGE = 88;

    private static TileGrid measure(int width, int height) { return TileGrid.measure(width, height, GAP, 136, 18, REST, SMALL, LARGE); }

    @Test public void wholeRowsFillThePage() {
        for (int height = 200; height < 1400; height += 7) {
            TileGrid grid = measure(1248, height);
            assertTrue(grid.icon() >= SMALL && grid.icon() <= LARGE);
            assertTrue(grid.tileHeight() >= grid.icon() + REST);
            int left = (height + GAP) % (grid.tileHeight() + GAP);
            assertTrue("no part of a row at " + height + ": " + left, left < 12);
        }
    }

    @Test public void tilesAreNeverNarrowerThanAFingerNeeds() {
        assertEquals(1, measure(100, 600).columns());
        assertEquals(8, measure(1248, 600).columns());
        assertEquals(TileGrid.MAX_COLUMNS, measure(4000, 600).columns());
    }

    @Test public void aPageLowerThanATileScrolls() { assertEquals(SMALL + REST, measure(800, 90).tileHeight()); }

    @Test public void namesGrowOnlyIntoRoomThatNothingElseNeeds() {
        boolean large = false, small = false;
        for (int height = 90; height < 1400; height += 7) {
            TileGrid plain = measure(1248, height);
            TileGrid grid = TileGrid.measure(1248, height, GAP, 136, new int[] {18, 20, 22}, name -> REST + 3 * (name - 18), SMALL, LARGE);
            assertEquals("no row less at " + height, plain.tileHeight(), grid.tileHeight());
            assertEquals("no smaller icon at " + height, plain.icon(), grid.icon());
            assertTrue(grid.tileHeight() >= grid.icon() + REST + 3 * (grid.name() - 18));
            large |= grid.name() == 22; small |= grid.name() == 18;
        }
        assertTrue(large && small);
    }

    @Test public void scrollingEndsOnAWholeRow() {
        assertEquals(0, TileGrid.rowSnap(0, 100, GAP));
        assertEquals(-30, TileGrid.rowSnap(-30, 100, GAP));
        assertEquals(20, TileGrid.rowSnap(-90, 100, GAP));
    }
}
