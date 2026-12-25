package com.newera.launcher.core;

import static org.junit.Assert.*;

import org.junit.Test;

public class RowHeightsTest {
    @Test public void rowsShareThePageByWeight() {
        assertArrayEquals(new int[]{300, 200}, RowHeights.share(new int[]{100, 100}, new int[]{3, 2}, 500));
    }

    /** 800x480: the first row needs its height for the buttons of the music card. */
    @Test public void noRowGetsLessThanItNeeds() {
        assertArrayEquals(new int[]{215, 169}, RowHeights.share(new int[]{215, 150}, new int[]{2, 3}, 384));
        assertArrayEquals(new int[]{180, 160, 60}, RowHeights.share(new int[]{180, 160, 10}, new int[]{1, 1, 1}, 400));
    }

    @Test public void withoutRoomThePageScrolls() {
        assertArrayEquals(new int[]{200, 200}, RowHeights.share(new int[]{200, 200}, new int[]{3, 2}, 300));
        assertArrayEquals(new int[0], RowHeights.share(new int[0], new int[0], 300));
    }

    @Test public void thePageIsAlwaysFilledExactly() {
        for (int page = 520; page < 1400; page += 7) for (int need = 10; need < 130; need += 9) {
            int[] heights = RowHeights.share(new int[]{need, 130, 2 * need}, new int[]{3, 2, 2}, page);
            assertEquals(page, heights[0] + heights[1] + heights[2]);
            assertTrue(heights[0] >= need && heights[1] >= 130 && heights[2] >= 2 * need);
        }
    }
}
