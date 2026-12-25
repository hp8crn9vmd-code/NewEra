package com.newera.launcher.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.Test;

public class FavoritesTest {
    @Test public void roundTripKeepsOrder() {
        Favorites f = new Favorites();
        assertTrue(f.add("a.b/.Main"));
        assertTrue(f.add("c.d/c.d.Home"));
        assertEquals(List.of("a.b/.Main", "c.d/c.d.Home"), Favorites.decode(f.encode()).items());
    }

    @Test public void rejectsDuplicatesInvalidAndOverflow() {
        Favorites f = new Favorites();
        assertFalse(f.add("no-slash"));
        assertFalse(f.add("/x"));
        assertFalse(f.add("x/"));
        assertFalse(f.add("a/b/c"));
        assertFalse(f.add("a b/c"));
        for (int i = 0; i < Favorites.MAX; i++) assertTrue(f.add("p" + i + "/C"));
        assertTrue(f.isFull());
        assertFalse(f.add("extra/C"));
        assertFalse(f.add("p0/C"));
    }

    @Test public void decodeDropsGarbageAndDuplicates() {
        Favorites f = Favorites.decode("a/A\n\nbad\na/A\n b/B \n");
        assertEquals(List.of("a/A", "b/B"), f.items());
        assertEquals(0, Favorites.decode(null).size());
    }

    @Test public void moveClampsAtEdges() {
        Favorites f = Favorites.decode("a/A\nb/B\nc/C");
        assertTrue(f.move("c/C", -5));
        assertEquals(List.of("c/C", "a/A", "b/B"), f.items());
        assertFalse(f.move("c/C", -1));
        assertTrue(f.move("a/A", 1));
        assertEquals(List.of("c/C", "b/B", "a/A"), f.items());
        assertFalse(f.move("missing/X", 1));
    }

    @Test public void extremeMovesClampWithoutOverflow() {
        Favorites f = Favorites.decode("a/A\nb/B\nc/C");
        assertTrue(f.move("b/B", Integer.MAX_VALUE));
        assertEquals(List.of("a/A", "c/C", "b/B"), f.items());
        assertTrue(f.move("b/B", Integer.MIN_VALUE));
        assertEquals(List.of("b/B", "a/A", "c/C"), f.items());
        assertFalse(f.move("b/B", Integer.MIN_VALUE));
        assertEquals(f.items(), Favorites.decode(f.encode()).items());
    }

    @Test public void rejectsInvisibleSeparatorsAndControlCharacters() {
        Favorites f = new Favorites();
        assertFalse(f.add("a\u00a0b/C"));
        assertFalse(f.add("a/b\u2007c"));
        assertFalse(f.add("a/b\u0000c"));
        assertFalse(f.add("a/b\u007fc"));
        assertEquals(List.of("a/A"), Favorites.decode("a/A\nb\u00a0b/C\nb/b\u0000c").items());
    }

    @Test public void retainInstalledRemovesUninstalled() {
        Favorites f = Favorites.decode("a/A\nb/B");
        assertTrue(f.retainInstalled(Set.of("b/B")));
        assertEquals(List.of("b/B"), f.items());
        assertFalse(f.retainInstalled(Set.of("b/B")));
    }
    @Test public void membershipSnapshotIsIndependentOfLaterEdits() {
        Favorites f = Favorites.decode("a/A\nb/B");
        Set<String> before = f.membershipSnapshot();
        assertTrue(f.remove("a/A"));
        assertTrue(f.add("c/C"));
        assertEquals(Set.of("a/A", "b/B"), before);
        assertEquals(Set.of("b/B", "c/C"), f.membershipSnapshot());
        try {
            before.add("d/D");
            org.junit.Assert.fail("Membership snapshot must be immutable");
        } catch (UnsupportedOperationException expected) {
            assertFalse(f.contains("d/D"));
        }
    }
}
