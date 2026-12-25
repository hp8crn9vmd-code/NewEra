package com.newera.launcher.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class AppSearchTest {
    @Test public void emptyQueryMatchesEverything() {
        assertTrue(AppSearch.matches("Maps", "com.google.android.apps.maps", "  "));
    }

    @Test public void matchesLabelOrPackageIgnoringCaseAndAccents() {
        assertTrue(AppSearch.matches("Música", "com.example.player", "musica"));
        assertTrue(AppSearch.matches("Maps", "com.google.android.apps.maps", "GOOGLE"));
        assertTrue(AppSearch.matches("Google Maps", "com.google.android.apps.maps", "maps google"));
    }

    @Test public void everyTokenMustMatch() {
        assertFalse(AppSearch.matches("Google Maps", "com.google.android.apps.maps", "maps spotify"));
    }
    @Test public void compiledQueryCanBeReusedAcrossCatalogEntries() {
        var query = AppSearch.compile("  GOOGLE   maps ");
        assertTrue(query.matchesIndexed(AppSearch.index("Maps", "com.google.android.apps.maps")));
        assertFalse(query.matchesIndexed(AppSearch.index("YouTube", "com.google.android.youtube")));
        assertFalse(query.matchesIndexed(AppSearch.index("Maps", "org.example.maps")));
    }

    @Test public void onlyWordsMakeASearch() {
        for (String query : new String[]{null, "", "  "}) assertTrue(AppSearch.compile(query).isEmpty());
        assertFalse(AppSearch.compile(" m ").isEmpty());
    }

    @Test public void preparedIndexPreservesMatchingBehavior() {
        for (String label : new String[]{"Maps", "Música", null}) {
            for (String query : new String[]{null, "", "  ", "music", "MÚSICA", "google maps", "unknown"}) {
                assertEquals(AppSearch.matches(label, "com.google.android.apps.maps", query),
                    AppSearch.compile(query).matchesIndexed(AppSearch.index(label, "com.google.android.apps.maps")));
            }
        }
        assertTrue(AppSearch.compile("MUSICA").matchesIndexed(AppSearch.index("Música", "com.example.player")));
    }
}
