package com.newera.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;

import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.core.CardGrid;
import com.newera.launcher.settings.FirstChoices;
import com.newera.launcher.settings.Prefs;
import com.newera.launcher.ui.HomePage;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** The nine cards as they are stored, and what an update from 0.0.42 keeps and removes. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = android.app.Application.class)
public class PrefsTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final Prefs prefs = new Prefs(context);

    @Test public void anAppHasOneOfTheNineCards() {
        prefs.setCard(HomePage.MAP, "map/M");
        prefs.setCard(8, "map/M");
        assertNull("It moved", prefs.card(HomePage.MAP));
        assertTrue("An empty card is a choice: no app is put there again", prefs.navigationChosen());
        prefs.setCard(HomePage.PHONE, "map/M");
        assertNull(prefs.card(8));
        assertEquals("map/M", prefs.card(HomePage.PHONE));
    }

    @Test public void theAppsOfTheOldDockBecomeCards() {
        prefs.raw().edit().putString("favorites", "map/M\nradio/R\nchat/C").putString("navigation_app", "map/M")
                .putBoolean("music_visible", true).putString("home_widget_layout", "v7").putBoolean("clock_24h", true).commit();
        context.getSharedPreferences("launcher_usage", Context.MODE_PRIVATE).edit().putString("recent_apps", "a/A").commit();
        prefs.tidy();
        assertEquals("map/M", prefs.card(HomePage.MAP));
        assertEquals("radio/R", prefs.card(HomePage.FIRST_FREE));
        assertEquals("chat/C", prefs.card(HomePage.FIRST_FREE + 1));
        assertEquals("Nothing is left of the parts that are gone", Set.of("home_cards", "navigation_app", "clock_24h"), prefs.raw().getAll().keySet());
        assertFalse(context.getSharedPreferences("launcher_usage", Context.MODE_PRIVATE).contains("recent_apps"));
    }

    /** Nothing opens on its own when the car connects, so the settings for it go. */
    @Test public void theSettingsForOpeningAnAppOnConnectionAreRemoved() {
        prefs.setCard(3, "a/A");
        prefs.raw().edit().putBoolean("auto_map", true).putString("resume_first", "a/A").putString("resume_second", "b/B")
                .putInt("resume_ratio", 500).putLong("resume_observed_at", 5).commit();
        prefs.tidy();
        assertEquals(Set.of("home_cards"), prefs.raw().getAll().keySet());
        assertEquals("a/A", prefs.card(3));
    }

    @Test public void tidyingAgainChangesNothing() {
        prefs.tidy();
        prefs.setCard(3, "a/A");
        prefs.tidy();
        assertEquals("a/A", prefs.card(3));
        assertNull(prefs.card(2));
    }

    /** Useful apps of the phone get a card, but only once and only where nobody has chosen anything yet. */
    @Test public void aNewLauncherStartsWithAFewApps() {
        prefs.tidy();
        List<AppEntry> apps = new ArrayList<>();
        for (String app : new String[]{"com.whatsapp", "com.spotify.music", "com.anghami", "com.google.android.youtube", "some.game"})
            apps.add(new AppEntry(new ComponentName(app, app + ".Main"), app));
        FirstChoices.apply(context, prefs, List.of());
        FirstChoices.apply(context, prefs, apps);
        List<String> cards = new ArrayList<>();
        for (int place = 0; place < CardGrid.CARDS; place++) cards.add(String.valueOf(prefs.card(CardGrid.at(place))).split("/")[0]);
        assertEquals("Side by side", List.of("com.spotify.music", "com.whatsapp", "com.google.android.youtube", "null", "null", "null", "null", "null", "null"), cards);
        prefs.takeFromHome(prefs.card(CardGrid.at(0)));
        FirstChoices.apply(context, prefs, apps);
        for (int card = 0; card < CardGrid.CARDS; card++)
            assertFalse("Taken off, it does not come back", String.valueOf(prefs.card(card)).startsWith("com.spotify.music"));
    }

    @Test public void whoHasCardsAlreadyGetsNoOthers() {
        prefs.raw().edit().putString("home_cards", "a/A\n\nb/B\n").commit();
        prefs.tidy();
        FirstChoices.apply(context, prefs, List.of(new AppEntry(new ComponentName("com.spotify.music", "Main"), "Spotify")));
        assertEquals("Only these two, and no hole between them", "ab.......", home());
    }

    private String home() {
        StringBuilder out = new StringBuilder();
        for (int place = 0; place < CardGrid.CARDS; place++) {
            String app = prefs.card(CardGrid.at(place));
            out.append(app == null ? "." : app.substring(0, 1));
        }
        return out.toString();
    }

    /** Nobody wants a hole between two apps, unless they have made it. */
    @Test public void appsCloseUpUntilTheDriverArrangesThem() {
        for (String app : new String[]{"a/A", "b/B", "c/C", "d/D"}) assertTrue(prefs.addToHome(app));
        assertEquals("abcd.....", home());
        prefs.takeFromHome("b/B");
        assertEquals("acd......", home());
        prefs.dropOnHome("a/A", CardGrid.at(8));
        assertEquals(".cd.....a", home());
        prefs.closeGaps();
        assertEquals("As they put it", ".cd.....a", home());
        prefs.takeFromHome("c/C");
        assertEquals("Their arrangement stays", "..d.....a", home());
        prefs.addToHome("e/E");
        prefs.addToHome("f/F");
        prefs.dropOnHome("a/A", CardGrid.at(3));
        assertEquals("No hole is left", "efda.....", home());
        prefs.takeFromHome("f/F");
        assertEquals("So they close up again", "eda......", home());
    }

    @Test public void holesOfAnEarlierVersionClose() {
        prefs.setCard(HomePage.PHONE, "phone/P");
        prefs.setCard(HomePage.FIRST_FREE + 3, "x/X");
        assertEquals("...p.x...", home());
        prefs.closeGaps();
        assertEquals("px.......", home());
    }

    @Test public void thePhoneChoosesAnAppForAPlace() {
        for (String app : new String[]{"a/A", "b/B", "c/C"}) prefs.addToHome(app);
        prefs.chooseForHome("x/X", CardGrid.at(1));
        assertEquals("axc......", home());
        prefs.chooseForHome(null, CardGrid.at(0));
        assertEquals("xc.......", home());
        prefs.chooseForHome("y/Y", CardGrid.at(4));
        assertEquals("xc..y....", home());
    }
}
