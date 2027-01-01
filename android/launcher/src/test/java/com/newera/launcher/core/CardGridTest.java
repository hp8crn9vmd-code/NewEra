package com.newera.launcher.core;

import org.junit.Test;

import static org.junit.Assert.*;

public class CardGridTest {
    private static final int[][] SCREENS = {{1280, 648}, {1281, 649}, {800, 416}, {1920, 648}, {1920, 1008}, {1024, 528}, {720, 1208}, {1079, 1847}, {800, 800}};
    private static final int MARGIN = 14, GAP = 12;

    /** No hole, no overlap, nothing outside: the cards and the gaps are the whole screen. */
    @Test public void nineCardsOfOneSizeFillEveryScreen() {
        for (int[] screen : SCREENS) {
            String at = screen[0] + "x" + screen[1];
            CardGrid grid = CardGrid.measure(screen[0], screen[1], MARGIN, GAP);
            int width = grid.cardWidth(), height = grid.cardHeight(), right = 0, bottom = 0;
            for (int a = 0; a < CardGrid.CARDS; a++) {
                assertTrue(at, grid.x(a) >= MARGIN && grid.y(a) >= MARGIN);
                right = Math.max(right, grid.x(a) + width);
                bottom = Math.max(bottom, grid.y(a) + height);
                for (int b = a + 1; b < CardGrid.CARDS; b++) assertTrue(at + ": " + a + " and " + b,
                        Math.abs(grid.x(a) - grid.x(b)) >= width + GAP || Math.abs(grid.y(a) - grid.y(b)) >= height + GAP);
            }
            assertTrue(at, screen[0] - right >= MARGIN && screen[0] - right - grid.left() <= 1);
            assertTrue(at, screen[1] - bottom >= MARGIN && screen[1] - bottom - grid.top() <= 1);
        }
    }

    /** The phone is below the map. The six cards of 0.0.66 and before are where they were. */
    @Test public void everyCardHasItsPlace() {
        int[] places = new int[CardGrid.CARDS];
        for (int card = 0; card < places.length; card++) places[card] = CardGrid.place(card);
        assertArrayEquals(new int[]{0, 3, 1, 2, 4, 5, 6, 7, 8}, places);
    }

    @Test public void aScreenWithoutASizeIsNoError() {
        CardGrid grid = CardGrid.measure(0, 0, MARGIN, GAP);
        assertEquals(0, grid.cardWidth());
        assertEquals(0, grid.cardHeight());
    }
}
