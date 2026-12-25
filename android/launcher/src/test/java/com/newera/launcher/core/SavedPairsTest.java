package com.newera.launcher.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Set;
import org.junit.Test;

public class SavedPairsTest {
    private static final String NAV = "com.nav/.Main", MUSIC = "com.music/.Player", CHAT = "com.chat/.Home";

    @Test public void roundTripsInMostRecentFirstOrder() {
        SavedPairs saved = new SavedPairs();
        assertTrue(saved.save(NAV, MUSIC, 500));
        assertTrue(saved.save(NAV, CHAT, 667));
        SavedPairs decoded = SavedPairs.decode(saved.encode());
        assertEquals(2, decoded.size());
        assertTrue(decoded.pairs().get(0).sameApps(NAV, CHAT));
        assertEquals(667, decoded.pairs().get(0).ratio);
        assertTrue(decoded.pairs().get(1).sameApps(NAV, MUSIC));
        assertEquals(saved.encode(), decoded.encode());
    }

    @Test public void resavingMovesToFrontAndUpdatesRatio() {
        SavedPairs saved = new SavedPairs();
        saved.save(NAV, MUSIC, 500);
        saved.save(NAV, CHAT, 500);
        saved.save(NAV, MUSIC, 333);
        assertEquals(2, saved.size());
        assertTrue(saved.pairs().get(0).sameApps(NAV, MUSIC));
        assertEquals(333, saved.pairs().get(0).ratio);
    }

    @Test public void orderIsPartOfThePair() {
        SavedPairs saved = new SavedPairs();
        saved.save(NAV, MUSIC, 500);
        saved.save(MUSIC, NAV, 500);
        assertEquals(2, saved.size());
    }

    @Test public void rejectsInvalidPairs() {
        SavedPairs saved = new SavedPairs();
        assertFalse(saved.save(NAV, "com.nav/.Other", 500));
        assertFalse(saved.save(NAV, MUSIC, 249));
        assertFalse(saved.save(NAV, MUSIC, 751));
        assertFalse(saved.save(null, MUSIC, 500));
        assertFalse(saved.save("not a component", MUSIC, 500));
        assertTrue(saved.save(NAV, MUSIC, 250));
        assertTrue(saved.save(NAV, CHAT, 750));
        assertEquals(2, saved.size());
    }

    @Test public void boundedListEvictsTheOldest() {
        SavedPairs saved = new SavedPairs();
        for (int i = 0; i < SavedPairs.MAX + 3; i++) assertTrue(saved.save(NAV, "com.app" + i + "/.A", 500));
        assertEquals(SavedPairs.MAX, saved.size());
        assertTrue(saved.pairs().get(0).sameApps(NAV, "com.app" + (SavedPairs.MAX + 2) + "/.A"));
        assertTrue(saved.pairs().get(SavedPairs.MAX - 1).sameApps(NAV, "com.app3/.A"));
    }

    @Test public void corruptOrUnknownStorageDecodesSafely() {
        assertEquals(0, SavedPairs.decode(null).size());
        assertEquals(0, SavedPairs.decode("").size());
        assertEquals(0, SavedPairs.decode("v2\n" + NAV + "\t" + MUSIC + "\t500").size());
        assertEquals(0, SavedPairs.decode(NAV + "\t" + MUSIC + "\t500").size());
        String mixed = "v1\n" + NAV + "\t" + MUSIC + "\tx\n" + NAV + "\t" + MUSIC + "\n" + NAV + "\tcom.nav/.B\t500\n"
                + NAV + "\t" + MUSIC + "\t900\n\n" + NAV + "\t" + CHAT + "\t333\n" + NAV + "\t" + CHAT + "\t500\n"
                + NAV + "\t" + MUSIC + "\t500\textra";
        SavedPairs decoded = SavedPairs.decode(mixed);
        assertEquals(1, decoded.size());
        assertEquals(333, decoded.pairs().get(0).ratio);
    }

    @Test public void decodeIsBoundedEvenWhenStorageIsLong() {
        StringBuilder stored = new StringBuilder("v1");
        for (int i = 0; i < 100; i++) stored.append('\n').append(NAV).append('\t').append("com.app").append(i).append("/.A\t500");
        assertEquals(SavedPairs.MAX, SavedPairs.decode(stored.toString()).size());
    }

    @Test public void removeAndAvailability() {
        SavedPairs saved = new SavedPairs();
        saved.save(NAV, MUSIC, 500);
        saved.save(NAV, CHAT, 500);
        assertEquals(1, saved.available(Set.of(NAV, MUSIC)).size());
        assertEquals(0, saved.available(Set.of(MUSIC, CHAT)).size());
        assertEquals(2, saved.size());
        assertTrue(saved.remove(NAV, CHAT));
        assertFalse(saved.remove(NAV, CHAT));
        assertEquals(1, saved.size());
    }
}
