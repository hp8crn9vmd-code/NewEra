package com.newera.launcher.core;

import org.junit.Test;

import static org.junit.Assert.*;

public class TileGridTest {
    private static final int GAP = 10, REST = 80, SMALL = 60, LARGE = 88;

    private static TileGrid measure(int width, int height) { return TileGrid.measure(width, height, GAP, 136, REST, SMALL, LARGE); }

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

    @Test public void scrollingEndsOnAWholeRow() {
        assertEquals(0, TileGrid.rowSnap(0, 100, GAP));
        assertEquals(-30, TileGrid.rowSnap(-30, 100, GAP));
        assertEquals(20, TileGrid.rowSnap(-90, 100, GAP));
    }
}
