package com.newera.launcher.core;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class CardGridTest {
    @Test public void aWideScreenHasThreeColumnsAndAHighOneTwo() {
        assertEquals(3, CardGrid.measure(1280, 648, 14, 12).columns());
        assertEquals(2, CardGrid.measure(1280, 648, 14, 12).rows());
        assertEquals(2, CardGrid.measure(720, 1208, 14, 12).columns());
        assertEquals(3, CardGrid.measure(720, 1208, 14, 12).rows());
    }

    @Test public void thePhoneIsBelowTheMapOnEveryScreen() {
        for (int[] screen : SCREENS) {
            CardGrid grid = CardGrid.measure(screen[0], screen[1], 14, 12);
            assertEquals(grid.x(0), grid.x(1));
            assertEquals(grid.y(0) + grid.cardHeight() + grid.gap(), grid.y(1));
            for (int card = 1; card < CardGrid.CARDS; card++)
                assertTrue("The map is first", grid.x(card) >= grid.x(0) && grid.y(card) >= grid.y(0));
        }
    }

    @Test public void theFreeCardsFollowInReadingOrder() {
        CardGrid wide = CardGrid.measure(1280, 648, 14, 12);
        assertEquals("0,0 0,1 1,0 2,0 1,1 2,1", places(wide));
        assertEquals("0,0 0,1 1,0 1,1 0,2 1,2", places(CardGrid.measure(720, 1208, 14, 12)));
    }

    /** Equal to the pixel, with equal gaps, inside the screen, and in the middle of it. */
    @Test public void everyCardIsEqual() {
        for (int[] screen : SCREENS) {
            CardGrid grid = CardGrid.measure(screen[0], screen[1], 14, 12);
            String at = screen[0] + "x" + screen[1];
            Set<Integer> xs = new HashSet<>(), ys = new HashSet<>();
            for (int card = 0; card < CardGrid.CARDS; card++) { xs.add(grid.x(card)); ys.add(grid.y(card)); }
            assertEquals(at, grid.columns(), xs.size());
            assertEquals(at, grid.rows(), ys.size());
            int right = screen[0] - xs.stream().max(Integer::compare).get() - grid.cardWidth();
            int bottom = screen[1] - ys.stream().max(Integer::compare).get() - grid.cardHeight();
            assertTrue(at, grid.left() >= 14 && right - grid.left() >= 0 && right - grid.left() <= 1);
            assertTrue(at, grid.top() >= 14 && bottom - grid.top() >= 0 && bottom - grid.top() <= 1);
        }
    }

    private static final int[][] SCREENS = {{1280, 648}, {1281, 649}, {800, 416}, {1920, 648}, {1920, 1008}, {1024, 528}, {720, 1208}, {1079, 1847}, {800, 800}};

    private static String places(CardGrid grid) {
        StringBuilder out = new StringBuilder();
        for (int card = 0; card < CardGrid.CARDS; card++) out.append(card == 0 ? "" : " ").append(grid.column(card)).append(',').append(grid.row(card));
        return out.toString();
    }
}
