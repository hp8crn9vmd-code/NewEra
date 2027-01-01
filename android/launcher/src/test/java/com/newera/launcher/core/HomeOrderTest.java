package com.newera.launcher.core;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class HomeOrderTest {
    private static HomeOrder home(String places) {
        List<String> apps = new ArrayList<>();
        for (char app : places.toCharArray()) apps.add(app == '.' ? null : String.valueOf(app));
        return new HomeOrder(apps);
    }

    private static String shown(HomeOrder home) {
        StringBuilder out = new StringBuilder();
        for (int place = 0; place < 9; place++) out.append(home.at(place) == null ? "." : home.at(place));
        return out.toString();
    }

    private static String drop(String places, String app, int place) {
        HomeOrder home = home(places);
        home.drop(app, place);
        return shown(home);
    }

    @Test public void anAppStandsWhereTheDriverLetsItGo() {
        assertEquals("Onto a free place", ".bcd...a.", drop("abcd.....", "a", 7));
        assertEquals("Two change places", "cbad.....", drop("abcd.....", "a", 2));
        assertEquals("Where it was", "abcd.....", drop("abcd.....", "b", 1));
        assertEquals("From the list, to a free place", "abcd....x", drop("abcd.....", "x", 8));
        assertEquals("From the list, onto another app, which goes on", "axcdb....", drop("abcd.....", "x", 1));
        assertEquals("No place is left", "axcdefghi", drop("abcdefghi", "x", 1));
        assertEquals("On Home already", "a.c.b....", drop("abc......", "b", 4));
    }

    @Test public void appsMoveUpInTheirOrder() {
        HomeOrder home = home("a..b.cd..");
        assertTrue(home.gaps());
        home.closeGaps();
        assertEquals("abcd.....", shown(home));
        assertFalse(home.gaps());
        assertFalse(home(".........").gaps());
        assertFalse(home("abcdefghi").gaps());
        assertTrue(home("........i").gaps());
    }

    @Test public void aNewAppTakesTheFirstFreePlaceAndStandsThereOnce() {
        HomeOrder home = home("ab.d.....");
        assertTrue(home.add("x"));
        assertTrue(home.add("x"));
        assertEquals("abxd.....", shown(home));
        assertFalse(home("abcdefghi").add("x"));
        home.set(0, "d");
        assertEquals("It left its old place", "dbx......", shown(home));
        home.remove("unknown");
        home.set(1, null);
        assertEquals("d.x......", shown(home));
    }

    @Test public void theFingerFindsTheNearestPlace() {
        for (int[] size : new int[][]{{1000, 480}, {720, 1100}}) {
            CardGrid grid = CardGrid.measure(size[0], size[1], 16, 12);
            for (int card = 0; card < CardGrid.CARDS; card++) {
                assertEquals(card, grid.near(grid.x(card) + 2, grid.y(card) + 2));
                assertEquals(card, grid.near(grid.x(card) + grid.cardWidth() - 2, grid.y(card) + grid.cardHeight() - 2));
                assertEquals(card, CardGrid.at(CardGrid.place(card)));
            }
            assertEquals("Over the edge", CardGrid.at(0), grid.near(-50, -50));
            assertEquals(CardGrid.at(8), grid.near(size[0] + 50, size[1] + 50));
        }
    }
}
