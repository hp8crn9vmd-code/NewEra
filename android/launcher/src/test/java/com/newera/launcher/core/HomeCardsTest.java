package com.newera.launcher.core;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class HomeCardsTest {
    private static final String A = "a/A", B = "b/B", C = "c/C";

    @Test public void aCardKeepsItsPlace() {
        HomeCards cards = new HomeCards();
        cards.set(1, A);
        cards.set(3, B);
        cards.set(1, null);
        assertNull(cards.get(1));
        assertEquals("Taking one away does not move the other", B, HomeCards.decode(cards.encode()).get(3));
        assertNull(HomeCards.decode(cards.encode()).get(0));
    }

    @Test public void anAppHasOneCard() {
        HomeCards cards = new HomeCards();
        cards.set(0, A);
        cards.set(2, A);
        assertNull(cards.get(0));
        assertEquals(A, cards.get(2));
        cards.set(2, A);
        assertEquals("Chosen again for its own card", A, cards.get(2));
    }

    @Test public void unreadableTextIsAnEmptyCard() {
        HomeCards cards = HomeCards.decode("bad\na/A\na/A\nb b/B\nc/C");
        assertNull(cards.get(0));
        assertFalse(cards.contains(C));
        assertTrue(cards.contains(A));
        assertNull(cards.get(3));
        assertEquals("\n\n\n", HomeCards.decode(null).encode());
        assertEquals("\n\n\n", HomeCards.decode("").encode());
    }

    /** The dock of 0.0.42 held up to six apps, perhaps also the map. */
    @Test public void theAppsOfTheOldDockMoveOver() {
        HomeCards cards = HomeCards.of(List.of("map/M", A, "", B, A, C, "d/D", "e/E"), List.of("map/M"));
        assertEquals("a/A\nb/B\nc/C\nd/D", cards.encode());
        assertEquals("\n\n\n", HomeCards.of(List.of(""), List.of()).encode());
    }
}
