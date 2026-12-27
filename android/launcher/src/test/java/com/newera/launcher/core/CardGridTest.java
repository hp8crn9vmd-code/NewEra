package com.newera.launcher.core;

import org.junit.Test;

import static org.junit.Assert.*;

public class CardGridTest {
    private static final int[][] SCREENS = {{1280, 648}, {1281, 649}, {800, 416}, {1920, 648}, {1920, 1008}, {1024, 528}, {720, 1208}, {1079, 1847}, {800, 800}};
    private static final int MARGIN = 14, GAP = 12;

    private static CardGrid grid(int[] screen, int cards) { return CardGrid.measure(screen[0], screen[1], MARGIN, GAP, cards); }

    /** No hole, no overlap, nothing outside: the cards and the gaps are the whole screen. */
    @Test public void anyNumberOfCardsFillsTheScreen() {
        for (int[] screen : SCREENS) for (int cards = 1; cards <= CardGrid.CARDS; cards++) {
            String at = cards + " on " + screen[0] + "x" + screen[1];
            CardGrid grid = grid(screen, cards);
            long area = 0;
            int right = 0, bottom = 0;
            for (int a = 0; a < cards; a++) {
                assertTrue(at, grid.x(a) >= MARGIN && grid.y(a) >= MARGIN);
                right = Math.max(right, grid.x(a) + grid.width(a));
                bottom = Math.max(bottom, grid.y(a) + grid.height(a));
                area += (long) (grid.width(a) + GAP) * (grid.height(a) + GAP);
                for (int b = a + 1; b < cards; b++) assertTrue(at + ": " + a + " and " + b,
                        grid.x(b) >= grid.x(a) + grid.width(a) + GAP || grid.x(a) >= grid.x(b) + grid.width(b) + GAP
                                || grid.y(b) >= grid.y(a) + grid.height(a) + GAP || grid.y(a) >= grid.y(b) + grid.height(b) + GAP);
            }
            assertTrue(at, screen[0] - right >= MARGIN && screen[0] - right - grid.left() <= 1);
            assertTrue(at, screen[1] - bottom >= MARGIN && screen[1] - bottom - grid.top() <= 1);
            assertEquals(at, (long) (right - grid.left() + GAP) * (bottom - grid.top() + GAP), area);
        }
    }

    @Test public void theCardsFollowInReadingOrder() {
        int[] wide = {1280, 648}, high = {720, 1208};
        assertEquals("0,0", places(wide, 1));
        assertEquals("0,0 1,0", places(wide, 2));
        assertEquals("0,0 1,0 1,1", places(wide, 3));
        assertEquals("0,0 0,1 1,0 1,1", places(wide, 4));
        assertEquals("0,0 1,0 2,0 1,1 2,1", places(wide, 5));
        assertEquals("0,0 0,1 1,0 2,0 1,1 2,1", places(wide, 6));
        assertEquals("0,0 0,1", places(high, 2));
        assertEquals("0,0 0,1 1,1", places(high, 3));
        assertEquals("0,0 0,1 1,0 1,1 0,2 1,2", places(high, 6));
    }

    @Test public void onlyTheFirstOfAnOddNumberIsLarger() {
        for (int[] screen : SCREENS) for (int cards = 1; cards <= CardGrid.CARDS; cards++) {
            CardGrid grid = grid(screen, cards);
            for (int card = 1; card < cards; card++) {
                assertEquals(grid.cardWidth(), grid.width(card));
                assertEquals(grid.cardHeight(), grid.height(card));
            }
            boolean larger = grid.width(0) > grid.cardWidth() || grid.height(0) > grid.cardHeight();
            assertEquals(cards > 1 && cards % 2 == 1, larger);
        }
    }

    private static String places(int[] screen, int cards) {
        CardGrid grid = grid(screen, cards);
        StringBuilder out = new StringBuilder();
        for (int card = 0; card < cards; card++) out.append(card == 0 ? "" : " ")
                .append(grid.place(card) % grid.columns()).append(',').append(grid.place(card) / grid.columns());
        return out.toString();
    }
}
