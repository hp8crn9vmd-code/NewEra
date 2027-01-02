package com.newera.launcher.apps;

import static org.junit.Assert.*;

import com.newera.launcher.apps.UniformIcon.Shape;

import org.junit.Test;

public class UniformIconTest {
    private interface Filled { boolean at(int x, int y); }
    private static Shape shape(Filled filled) { return Shape.measure(100, (x, y) -> filled.at(x, y) ? 255 : 0); }

    @Test public void squareAndRoundIconsAreCompleteEvenWithAMargin() {
        assertTrue(shape((x, y) -> true).complete());
        Shape square = shape((x, y) -> x >= 10 && x < 90 && y >= 10 && y < 90);
        assertEquals(new Shape(10, 10, 90, 90, 6_400), square);
        assertTrue(square.complete());
        assertTrue(shape((x, y) -> (x - 50) * (x - 50) + (y - 50) * (y - 50) <= 45 * 45).complete());
    }

    /** A round icon ends inside the rounded corners, so the same cut serves it and a full square. */
    @Test public void theCutTouchesNoRoundIcon() {
        double corner = UniformIcon.CORNER * (1 - Math.sqrt(.5)), circle = .5 * (1 - Math.sqrt(.5));
        assertTrue(corner < circle);
    }

    @Test public void bareSymbolsGetAPlate() {
        assertFalse(shape((x, y) -> x >= 45 && x <= 55 || y >= 45 && y <= 55).complete());
        assertFalse(shape((x, y) -> x >= 5 && x < 95 && y >= 40 && y < 60).complete());
        assertFalse(shape((x, y) -> y >= x).complete());
        assertFalse(shape((x, y) -> false).complete());
    }

    /** A black icon gets a line around it, because the bar behind it is black too. */
    @Test public void onlyAnIconThatIsBlackUpToItsEdgeGetsALine() {
        int black = 0xff000000, white = 0xffffffff;
        assertTrue(UniformIcon.darkRim(100, (x, y) -> x > 30 && x < 70 && y > 30 && y < 70 ? white : black));
        assertTrue("and so does the plate behind a bare symbol", UniformIcon.darkRim(100, (x, y) -> UniformIcon.PLATE));
        assertTrue("a symbol may reach the edge", UniformIcon.darkRim(100, (x, y) -> y > 90 && x > 30 && x < 70 ? white : black));
        assertFalse(UniformIcon.darkRim(100, (x, y) -> white));
        assertFalse("a dark color is still a color", UniformIcon.darkRim(100, (x, y) -> 0xff7a1020));
        assertFalse("half of it stands out anyway", UniformIcon.darkRim(100, (x, y) -> x < 50 ? white : black));
        assertFalse("a round icon would get a square around it", UniformIcon.darkRim(100, (x, y) -> (x - 50) * (x - 50) + (y - 50) * (y - 50) <= 50 * 50 ? black : 0));
        for (int size : new int[]{8, 24, 48, 300}) assertTrue("" + size, UniformIcon.darkRim(size, (x, y) -> {
            assertTrue(x >= 0 && y >= 0 && x < size && y < size);
            return black;
        }));
    }
}
