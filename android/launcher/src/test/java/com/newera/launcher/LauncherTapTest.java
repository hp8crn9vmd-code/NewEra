package com.newera.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.HorizontalScrollView;

import com.headswap.desk.component.api.IDesktopPanelSession;
import com.headswap.desk.component.api.ProfileContract;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.settings.Prefs;
import com.newera.launcher.ui.AppCard;
import com.newera.launcher.ui.AppTile;
import com.newera.launcher.ui.DockBar;
import com.newera.launcher.ui.FreePlace;
import com.newera.launcher.ui.HomePage;
import com.newera.launcher.ui.Sheet;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowDisplayManager;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPackageManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** A finger, or the knob, on every place that shows an app. The host must be asked for exactly that app. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, application = android.app.Application.class)
public class LauncherTapTest {
    /** The most common head unit, 1280 × 720, with the size that NewEra chooses for it. */
    private static final String SCREEN = "w1600dp-h900dp-land-128dpi";
    private static final String[] APPS = {"Maps", "Phone", "Music", "Calendar", "Camera", "Chrome", "Clock", "Files", "Gallery", "Radio"};

    private final Host host = new Host();
    private ActivityController<LauncherActivity> controller;
    private LauncherActivity launcher;
    private Prefs prefs;
    private int display;

    @Before public void open() {
        RuntimeEnvironment.setQualifiers("en-rUS-" + SCREEN);
        ShadowPackageManager packages = Shadow.extract(RuntimeEnvironment.getApplication().getPackageManager());
        for (String name : APPS) {
            ComponentName app = component(name);
            packages.addActivityIfNotPresent(app);
            IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
            filter.addCategory(Intent.CATEGORY_LAUNCHER);
            packages.addIntentFilterForActivity(app, filter);
            var info = packages.getInternalMutablePackageInfo(app.getPackageName());
            info.applicationInfo.nonLocalizedLabel = name;
            info.activities[0].nonLocalizedLabel = name;
            info.activities[0].exported = true;
        }
        display = ShadowDisplayManager.addDisplay(SCREEN);
        show(controller(), null);
    }

    private ActivityController<LauncherActivity> controller() {
        return Robolectric.buildActivity(LauncherActivity.class, intent(), ActivityOptions.makeBasic().setLaunchDisplayId(display).toBundle());
    }

    private void show(ActivityController<LauncherActivity> next, Bundle state) {
        controller = next;
        launcher = next.get();
        next.create(state).start().postCreate(state).resume().visible().topActivityResumed(true);
        next.windowFocusChanged(true);
        prefs = new Prefs(launcher);
        settle();
    }

    private Intent intent() {
        Bundle session = new Bundle();
        session.putInt(ProfileContract.API_KEY, ProfileContract.API_MAJOR);
        session.putInt(ProfileContract.CAPABILITIES_KEY, ProfileContract.CAP_LAUNCH_APP | ProfileContract.CAP_OPEN_CATALOG
                | ProfileContract.CAP_PROFILE_CHROME | ProfileContract.CAP_APP_STATUS | host.more);
        session.putBinder(ProfileContract.BINDER_KEY, host);
        return new Intent("com.headswap.desk.action.DESKTOP_COMPONENT")
                .setClass(RuntimeEnvironment.getApplication(), LauncherActivity.class)
                .putExtra(ProfileContract.EXTRA_SESSION, session);
    }

    @After public void close() { controller.pause().stop().destroy(); }

    @Test public void everyAppOfTheAppsPageOpens() {
        int apps = appsPage().getChildCount();
        assertTrue("The page shows apps", apps > 5);
        for (int i = 0; i < apps; i++) {
            AppTile tile = (AppTile) appsPage().getChildAt(i);
            assertOpens(tile.entry.label, tile);
            launcher.home();
            settle();
        }
    }

    /** An app whose icon is known from the home page is drawn at once, before the page has its final size. */
    @Test public void everyAppStandsInItsOwnPlace() {
        put("Chrome", "Files", "Radio");
        launcher.home();
        settle();
        GridView grid = appsPage();
        for (int i = 0; i < grid.getChildCount(); i++) {
            View tile = grid.getChildAt(i);
            assertEquals(((AppTile) tile).entry.label, grid.getColumnWidth(), tile.getWidth());
        }
    }

    @Test public void aFingerThatTremblesStillOpensTheApp() {
        AppTile tile = (AppTile) appsPage().getChildAt(1);
        touch(tile, 80, 4);
        assertEquals(List.of(tile.entry.component.getPackageName()), host.opened);
    }

    @Test public void theFoundAppOpens() {
        appsPage();
        launcher.searchApps();
        settle();
        EditText search = shown(EditText.class).get(0);
        search.setText("none of these apps");
        settle();
        assertEquals(0, grid().getCount());
        search.setText("chrom");
        settle();
        assertEquals(1, grid().getCount());
        assertOpens("Chrome", grid().getChildAt(0));
    }

    @Test public void backClosesSearchBeforeLeavingTheCatalog() {
        int allApps = appsPage().getCount();
        launcher.searchApps();
        settle();
        shown(EditText.class).get(0).setText("chrom");
        settle();
        assertEquals(1, grid().getCount());

        launcher.back();
        settle();
        assertTrue(shown(EditText.class).isEmpty());
        assertEquals(allApps, grid().getCount());

        launcher.back();
        settle();
        assertFalse(cards().isEmpty());
    }

    @Test public void holdingAnAppOffersAPlaceOnHome() {
        put("Chrome");
        Sheet menu = hold(tile("Radio"));
        assertEquals("Holding does not open the app", List.of(), host.opened);
        assertEquals("One question, one answer", 1, menu.rows().size());
        assertTrue(texts(menu).containsAll(List.of("Radio", "Add to Home")));
        touch(menu.rows().get(0), 80, 0);
        assertFalse(menu.isShowing());
        assertEquals(List.of("Chrome", "Radio", "Phone"), names());
        menu = hold(tile("Radio"));
        assertTrue("It has a card already", texts(menu).contains("Remove from Home"));
        touch(menu.rows().get(0), 80, 0);
        assertEquals(List.of("Chrome", "Phone"), names());
    }

    @Test public void onAFullHomeTheDriverSaysWhichAppGoes() {
        prefs.setCard(HomePage.MAP, key("Maps"));
        put("Chrome", "Files", "Gallery", "Clock", "Music", "Calendar", "Camera");
        Sheet menu = hold(tile("Radio"));
        touch(menu.rows().get(0), 80, 0);
        Sheet question = (Sheet) ShadowDialog.getLatestDialog();
        assertEquals(9, question.rows().size());
        touch(question.rows().get(3), 80, 0);
        assertFalse("The choice closes the question", question.isShowing());
        assertEquals(List.of("Maps", "Chrome", "Radio", "Phone", "Gallery", "Clock", "Music", "Calendar", "Camera"), names());
    }

    /** Every place is free for any app, also the one of the map. */
    @Test public void theLastAppTakesThePlaceOfTheMissingMap() {
        prefs.setCard(HomePage.MAP, null);
        put("Chrome", "Files", "Gallery", "Clock", "Music", "Calendar", "Camera");
        touch(hold(tile("Radio")).rows().get(0), 80, 0);
        assertEquals(List.of("Radio", "Chrome", "Files", "Phone", "Gallery", "Clock", "Music", "Calendar", "Camera"), names());
    }

    @Test public void theKnobOpensTheAppThatItChose() {
        GridView grid = appsPage();
        // The driver turned the knob: the screen is no longer used by touch.
        grid.requestFocusFromTouch();
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        AppEntry chosen = (AppEntry) grid.getSelectedItem();
        assertNotNull("The knob chooses an app", chosen);
        key(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(List.of(chosen.component.getPackageName()), host.opened);
    }

    // ---------------------------------------------------------------- Home

    @Test public void everyCardOpensItsApp() {
        prefs.setCard(HomePage.MAP, key("Maps"));
        prefs.setCard(HomePage.PHONE, key("Phone"));
        put("Chrome", "Files", "Gallery", "Clock", "Music", "Calendar", "Camera");
        String[] expected = {"Maps", "Chrome", "Files", "Phone", "Gallery", "Clock", "Music", "Calendar", "Camera"};
        for (int i = 0; i < expected.length; i++) {
            launcher.home();
            settle();
            assertOpens(expected[i], cards().get(i));
        }
    }

    @Test public void defaultPhoneCardRequestsTheProjectedPhone() {
        var application = org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication());
        touch(cards().get(0), 80, 0);
        settle();
        assertTrue(application.getBroadcastIntents().stream().anyMatch(intent ->
                LauncherActivity.ACTION_OPEN_PHONE.equals(intent.getAction())
                        && launcher.getPackageName().equals(intent.getPackage())));
        assertTrue(host.opened.isEmpty());
    }

    /** An upright screen and a square one. The apps that are open must not vanish behind the clock. */
    @Test public void aNarrowBarShowsThreeOpenAppsInFull() {
        for (String app : List.of("Chrome", "Files", "Gallery")) { assertOpens(app, tile(app)); touch(start(), 80, 0); settle(); }
        View decor = launcher.getWindow().getDecorView();
        for (int width : new int[]{900, 720, 640}) {
            decor.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY));
            decor.layout(0, 0, width, 1280);
            HorizontalScrollView list = find(shown(DockBar.class).get(0), HorizontalScrollView.class).get(0);
            ViewGroup apps = (ViewGroup) list.getChildAt(0);
            assertEquals(3, apps.getChildCount());
            assertTrue(width + ": " + apps.getWidth() + " in " + list.getWidth(), apps.getWidth() <= list.getWidth());
            assertTrue(width + ": room for a finger", apps.getChildAt(0).getWidth() >= 48 * launcher.getResources().getDisplayMetrics().density);
        }
    }

    /** NewEra sends the size that the person chooses on the phone or in the sheet of the car screen. */
    @Test public void theBarTakesItsNewSizeAtOnceAndKeepsEveryButton() {
        settle();
        DockBar bar = shown(DockBar.class).get(0);
        int height = bar.getHeight(), button = start().getWidth(), screen = launcher.getWindow().getDecorView().getHeight();
        List<String> buttons = buttonsOfTheBar();
        for (int percent : new int[]{130, 80, 100}) {
            RuntimeEnvironment.getApplication().sendBroadcast(new Intent(LauncherActivity.ACTION_PHONE)
                    .putExtra(LauncherActivity.EXTRA_BAR, percent).setPackage(launcher.getPackageName()));
            settle();
            assertEquals(percent + " %", height * percent / 100f, bar.getHeight(), 2);
            assertEquals("Its buttons too", button * percent / 100f, start().getWidth(), 2);
            assertEquals(buttons, buttonsOfTheBar());
            int[] at = new int[2];
            bar.getLocationInWindow(at);
            assertEquals("At the edge of the screen", screen, at[1] + bar.getHeight());
            for (AppCard card : cards()) {
                int[] place = new int[2];
                card.getLocationInWindow(place);
                assertTrue("No card under the bar", place[1] + card.getHeight() <= at[1]);
            }
        }
    }

    /** However many apps stand on Home, a card has the same size and stays where it is. */
    @Test public void cardsNeverMoveOrChangeTheirSize() {
        String[] free = {"Chrome", "Files", "Gallery", "Clock", "Music", "Calendar", "Camera"};
        prefs.setCard(HomePage.MAP, key("Maps"));
        settle();
        AppCard map = cards().get(0);
        int width = map.getWidth(), height = map.getHeight();
        for (int more = 0; more <= free.length; more++) {
            if (more > 0) prefs.setCard(HomePage.FIRST_FREE + more - 1, key(free[more - 1]));
            settle();
            List<View> places = new ArrayList<>(cards());
            assertEquals(2 + more, places.size());
            places.addAll(shown(FreePlace.class));
            assertEquals("Every place is there", 9, places.size());
            float covered = 0;
            for (View place : places) {
                assertEquals(width, place.getWidth());
                assertEquals(height, place.getHeight());
                covered += place.getWidth() * (float) place.getHeight();
            }
            ViewGroup home = (ViewGroup) map.getParent();
            assertTrue("They fill the screen but for the gaps", covered >= home.getWidth() * home.getHeight() * .84f);
            assertSame(map, cards().get(0));
        }
    }

    @Test public void aFreePlaceTakesTheAppThatIsChosenForIt() {
        put("Chrome");
        settle();
        View place = shown(FreePlace.class).get(2);
        int left = place.getLeft(), top = place.getTop();
        touch(place, 80, 0);
        assertTrue(says("Choose an app for this place"));
        touch(listed("Radio"), 80, 0);
        assertEquals("It is not opened", List.of(), host.opened);
        AppCard radio = cards().stream().filter(card -> "Radio".contentEquals(card.getContentDescription())).findFirst().orElseThrow();
        assertEquals(left, radio.getLeft());
        assertEquals(top, radio.getTop());
        assertOpens("Radio", radio);
    }

    /** Whoever goes back has chosen nothing, and the next tap on the list opens an app as always. */
    @Test public void aChoiceCanBeLeft() {
        touch(shown(FreePlace.class).get(0), 80, 0);
        touch(back(), 80, 0);
        assertStart("Apps");
        assertOpens("Radio", tile("Radio"));
        assertFalse(says("Choose an app for this place"));
    }

    private boolean says(String text) {
        return shown(android.widget.TextView.class).stream().anyMatch(view -> text.contentEquals(view.getText()));
    }

    @Test public void holdingACardOffersToRemoveIt() {
        put("Chrome");
        settle();
        int places = shown(FreePlace.class).size();
        Sheet menu = hold(cards().get(0));
        assertEquals("Holding does not open the app", List.of(), host.opened);
        assertTrue(texts(menu).containsAll(List.of("Chrome", "Remove from Home")));
        touch(menu.rows().get(0), 80, 0);
        assertNull(prefs.card(HomePage.FIRST_FREE));
        assertEquals(1, cards().size());
        assertEquals("Its place is free", places + 1, shown(FreePlace.class).size());
    }

    // ---------------------------------------------------------------- the connection

    @Test public void connectingOpensNoApp() {
        prefs.setCard(HomePage.MAP, key("Maps"));
        prefs.raw().edit().putBoolean("auto_map", true).commit();
        host.opened.clear();
        controller.newIntent(intent());
        settle();
        controller.pause().stop().destroy();
        show(controller(), null);
        assertEquals(List.of(), host.opened);
        assertStart("Apps");
    }

    // ---------------------------------------------------------------- the voice

    @Test public void theVoiceButtonAsksTheHostWhichListens() {
        assertFalse("Not without a host that listens", shown(DockBar.class).get(0).voice.isShown());
        host.more |= ProfileContract.CAP_VOICE_SEARCH;
        controller.newIntent(intent());
        settle();
        View voice = shown(DockBar.class).get(0).voice;
        assertTrue(voice.isShown());
        touch(voice, 80, 0);
        assertEquals(List.of(ProfileContract.DASH_VOICE_SEARCH), host.actions);
    }

    @Test public void theSpokenAppOpensAndOtherWordsAreSearched() {
        answer(new Intent(LauncherActivity.ACTION_VOICE).putExtra(LauncherActivity.EXTRA_APP, key("Radio")));
        assertEquals(List.of(component("Radio").getPackageName()), host.opened);
        launcher.home();
        settle();
        answer(new Intent(LauncherActivity.ACTION_VOICE).putExtra(LauncherActivity.EXTRA_WORDS, "chrom"));
        assertEquals(1, grid().getCount());
        assertEquals("chrom", shown(EditText.class).get(0).getText().toString());
    }

    private void answer(Intent words) {
        RuntimeEnvironment.getApplication().sendBroadcast(words.setPackage(launcher.getPackageName()));
        settle();
    }

    // ---------------------------------------------------------------- the bar

    /** NewEra answers with a page of its own: the whole screen for the app in front, and the sizes. */
    @Test public void holdingTheAppInFrontAsksForTheScreenAndItsSize() {
        var application = org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication());
        assertOpens("Chrome", tile("Chrome"));
        assertOpens("Files", tile("Files"));
        assertTrue(inBar("Files").performLongClick());
        settle();
        assertEquals(1, application.getBroadcastIntents().stream().filter(intent -> LauncherActivity.ACTION_SCREEN.equals(intent.getAction())
                && launcher.getPackageName().equals(intent.getPackage())).count());
    }

    /** Phone, then another app, then the list of apps: the phone is one tap away. */
    @Test public void theBarLeadsBackToEveryOpenApp() {
        prefs.setCard(HomePage.PHONE, key("Phone"));
        settle();
        assertEquals("Nothing is open yet", List.of(), bar());
        assertOpens("Phone", cards().get(0));
        assertOpens("Chrome", tile("Chrome"));
        assertEquals(List.of("Phone", "Chrome"), bar());
        assertOpens("Phone", inBar("Phone"));
        assertEquals("The order stays", List.of("Phone", "Chrome"), bar());
        assertTrue("The app in front is marked", inBar("Phone").isSelected());
        assertFalse(inBar("Chrome").isSelected());
        assertOpens("Chrome", inBar("Chrome"));
        assertTrue(inBar("Chrome").isSelected());
    }

    /** An open app stays in the bar on every page, also where a card shows it, until it is closed. */
    @Test public void openAppsNeverVanishFromTheBar() {
        put("Chrome");
        settle();
        assertOpens("Chrome", cards().get(0));
        assertOpens("Radio", tile("Radio"));
        List<String> open = List.of("Chrome", "Radio");
        assertEquals(open, bar());
        launcher.home();
        settle();
        assertEquals("On Home", open, bar());
        launcher.apps();
        settle();
        assertEquals("On the page with all apps", open, bar());
        assertFalse("None of them is in front", inBar("Radio").isSelected());
        assertOpens("Chrome", inBar("Chrome"));
        assertEquals(open, bar());
    }

    @Test public void aClosedAppLeavesTheBar() {
        assertOpens("Phone", tile("Phone"));
        assertOpens("Chrome", tile("Chrome"));
        host.status = ProfileContract.APP_NONE;
        settle();
        settle();
        launcher.home();
        settle();
        assertEquals(List.of("Phone"), bar());
    }

    @Test public void holdingTakesAnAppOffTheBarButNotTheOneInFront() {
        assertOpens("Phone", tile("Phone"));
        assertOpens("Chrome", tile("Chrome"));
        touch(inBar("Phone"), 900, 0);
        touch(inBar("Chrome"), 900, 0);
        assertEquals(List.of("Chrome"), bar());
    }

    @Test public void theBarOutlivesARotationButNotTheConnection() {
        assertOpens("Phone", tile("Phone"));
        Bundle kept = new Bundle();
        controller.pause().stop().saveInstanceState(kept).destroy();
        show(controller(), kept);
        assertEquals(List.of("Phone"), bar());
        controller.newIntent(intent());
        settle();
        assertEquals(List.of(), bar());
    }

    @Test public void oneButtonLeadsToTheAppsAndHome() {
        assertStart("Apps");
        touch(start(), 80, 0);
        assertTrue("All apps are shown", grid().isShown());
        assertStart("Home");
        touch(start(), 80, 0);
        assertFalse(cards().isEmpty());
        assertStart("Apps");
        assertOpens("Chrome", tile("Chrome"));
        assertStart("Home");
        touch(start(), 900, 0);
        assertTrue("Held in an app, it leads to all apps", grid().isShown());
    }

    /** The picture changes under the finger, so the second tap of a trembling hand must not lead away again. */
    @Test public void aDoubleTapCountsOnce() {
        start().performClick();
        start().performClick();
        settle();
        assertStart("Home");
    }

    /** Back only goes back, however long it is held. The app ends with its own button. */
    @Test public void theCrossClosesTheAppAndBackDoesNot() {
        assertFalse("Nothing to go back to on Home", back().isEnabled());
        assertFalse("Nothing to close on Home", cross().isEnabled());
        assertOpens("Files", tile("Files"));
        assertOpens("Chrome", tile("Chrome"));
        touch(back(), 80, 0);
        touch(back(), 900, 0);
        assertEquals(0, host.closings);
        touch(cross(), 80, 0);
        assertEquals(1, host.closings);
        assertFalse("Home again", cards().isEmpty());
        assertFalse(cross().isEnabled());
        assertEquals("Only the closed app is gone", List.of("Files"), bar());
        assertStart("Apps");
    }

    /** Home, Back and the cross are where the driver sits, at the same places on every page. */
    @Test public void noButtonMoves() {
        host.more = ProfileContract.CAP_CLOSE_APP | ProfileContract.CAP_VOICE_SEARCH;
        controller.newIntent(intent());
        settle();
        List<Integer> places = places();
        assertEquals("Side by side", List.of(start().getRight(), back().getRight()), List.of(back().getLeft(), cross().getLeft()));
        assertTrue("Near the driver", cross().getRight() < launcher.getWindow().getDecorView().getWidth() / 3);
        launcher.apps();
        settle();
        assertEquals(places, places());
        assertOpens("Chrome", tile("Chrome"));
        assertEquals(places, places());
        assertTrue(back().isEnabled() && cross().isEnabled());
    }

    private List<Integer> places() {
        List<Integer> places = new ArrayList<>();
        for (View button : new View[]{start(), back(), cross(), shown(DockBar.class).get(0).voice}) {
            assertTrue(button.isShown());
            places.add(button.getLeft());
        }
        return places;
    }

    @Test public void backLeadsFromTheAppsToHomeAndNoFurther() {
        assertOpens("Chrome", tile("Chrome"));
        touch(start(), 80, 0);
        assertFalse(back().isEnabled());
        host.opened.clear();
        touch(start(), 80, 0);
        touch(back(), 80, 0);
        assertStart("Apps");
        launcher.onBackPressed();
        settle();
        assertStart("Apps");
        assertEquals("It opens nothing", List.of(), host.opened);
    }

    @Test public void homeLeavesTheAppOpen() {
        assertOpens("Phone", tile("Phone"));
        touch(start(), 80, 0);
        assertEquals(0, host.closings);
        assertEquals(List.of("Phone"), bar());
        launcher.apps();
        settle();
        assertFalse("The list covers nothing that could be closed", cross().isEnabled());
    }

    /** Back on the first page of an app can uncover the one opened before it. */
    @Test public void theAppThatReallyEndedLeavesTheBar() {
        assertOpens("Phone", tile("Phone"));
        assertOpens("Chrome", tile("Chrome"));
        host.inFront = component("Phone").getPackageName();
        touch(cross(), 80, 0);
        assertEquals(List.of("Chrome"), bar());
    }

    @Test public void anAppThatCouldNotBeClosedStaysInTheBar() {
        assertOpens("Phone", tile("Phone"));
        host.inFront = null;
        touch(cross(), 80, 0);
        assertEquals(List.of("Phone"), bar());
        assertTrue(find(launcher.getWindow().getDecorView(), android.widget.TextView.class).stream()
                .anyMatch(view -> view.isShown() && "Phone could not be closed".contentEquals(view.getText())));
    }

    @Test public void aHostThatCannotCloseAppsIsNotAsked() {
        host.more = 0;
        controller.newIntent(intent());
        settle();
        assertOpens("Phone", tile("Phone"));
        assertFalse(cross().isEnabled());
    }

    @Test public void homeOffersTheAppsAndMore() {
        assertEquals("Behind More are the sizes, on every host", List.of("Apps", "More"), buttonsOfTheBar());
    }

    /** The phone is in the bar like every other app: while it is open, in the order of opening, marked when it is in front. */
    @Test public void thePhoneIsInTheBarOnlyWhileItIsOpen() {
        assertOpens("Chrome", tile("Chrome"));
        launcher.home();
        phoneSays(true, true);
        assertEquals(List.of("Chrome", "Phone"), bar());
        assertTrue(inBar("Phone").isSelected());
        assertTrue("It can be closed like an app", cross().isEnabled());
        assertOpens("Radio", tile("Radio"));
        assertEquals("Another app covers it: it is left, not closed", "leave", lastPhoneStep());
        phoneSays(false, true);
        assertEquals(List.of("Chrome", "Phone", "Radio"), bar());
        assertFalse(inBar("Phone").isSelected());
        touch(inBar("Phone"), 80, 0);
        assertTrue(broadcasts(LauncherActivity.ACTION_OPEN_PHONE).size() == 1);
        phoneSays(true, true);
        touch(cross(), 80, 0);
        assertEquals("close", lastPhoneStep());
        assertEquals(List.of("Chrome", "Radio"), bar());
        phoneSays(false, false);
        assertEquals(List.of("Chrome", "Radio"), bar());
    }

    /** The page of a call that came by itself goes with the call. */
    @Test public void aCallLeavesNothingInTheBar() {
        phoneSays(true, false);
        assertEquals(List.of("Phone"), bar());
        phoneSays(false, false);
        assertEquals(List.of(), bar());
    }

    @Test public void holdingTakesThePhoneOffTheBar() {
        phoneSays(false, true);
        touch(inBar("Phone"), 900, 0);
        assertEquals("close", lastPhoneStep());
        assertEquals(List.of(), bar());
    }

    /** Nobody may be without a way to the phone: its card is taken and no phone app stands in the list. */
    @Test public void withoutACardAndAnAppThePhoneStaysInTheBar() {
        org.robolectric.Shadows.shadowOf(launcher.getSystemService(android.telecom.TelecomManager.class)).setDefaultDialerPackage("phone.without.an.icon");
        controller.pause().stop().destroy();
        show(controller(), null);
        assertEquals("The card leads to it", List.of(), bar());
        prefs.setCard(HomePage.PHONE, key("Chrome"));
        settle();
        assertEquals(List.of("Phone"), bar());
        phoneSays(true, true);
        touch(cross(), 80, 0);
        assertEquals(List.of("Phone"), bar());
    }

    private void phoneSays(boolean open, boolean stays) {
        RuntimeEnvironment.getApplication().sendBroadcast(new Intent(LauncherActivity.ACTION_PHONE).putExtra(LauncherActivity.EXTRA_OPEN, open)
                .putExtra(LauncherActivity.EXTRA_STAYS, stays).setPackage(launcher.getPackageName()));
        settle();
    }

    private static List<Intent> broadcasts(String action) {
        return org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication()).getBroadcastIntents().stream().filter(intent -> action.equals(intent.getAction())).toList();
    }

    /** Asking for the state moves nothing. */
    private static String lastPhoneStep() {
        List<String> steps = broadcasts(LauncherActivity.ACTION_PHONE_STEP).stream().map(intent -> intent.getStringExtra(LauncherActivity.EXTRA_STEP))
                .filter(step -> !LauncherActivity.PHONE_STATE.equals(step)).toList();
        return steps.isEmpty() ? null : steps.get(steps.size() - 1);
    }

    private List<String> buttonsOfTheBar() {
        return find(shown(DockBar.class).get(0), View.class).stream().filter(view -> view.isShown() && view.isClickable() && view.isEnabled())
                .map(view -> String.valueOf(view.getContentDescription())).toList();
    }

    private void assertStart(String description) { assertEquals(description, String.valueOf(start().getContentDescription())); }
    private View start() { return shown(DockBar.class).get(0).start; }
    private View cross() { return shown(DockBar.class).get(0).close; }
    private View back() { return shown(DockBar.class).get(0).back; }

    private List<String> bar() { return openApps().stream().map(view -> String.valueOf(view.getContentDescription())).toList(); }
    private View inBar(String name) {
        return openApps().stream().filter(view -> name.contentEquals(view.getContentDescription())).findFirst().orElseThrow();
    }
    private List<View> openApps() {
        HorizontalScrollView list = find(shown(DockBar.class).get(0), HorizontalScrollView.class).get(0);
        return find(list, View.class).stream().filter(view -> view != list && view.isClickable()).toList();
    }

    private void put(String... names) {
        for (int i = 0; i < names.length; i++) prefs.setCard(HomePage.FIRST_FREE + i, key(names[i]));
    }

    /** The cards, as the driver sees them. */
    private List<String> names() {
        launcher.home();
        settle();
        List<String> names = cards().stream().map(card -> String.valueOf(card.getContentDescription())).toList();
        launcher.apps();
        settle();
        return names;
    }

    private Sheet hold(View place) {
        touch(place, 900, 0);
        return (Sheet) ShadowDialog.getLatestDialog();
    }

    private static List<String> texts(Sheet sheet) {
        return find(sheet.getWindow().getDecorView(), android.widget.TextView.class).stream().map(text -> text.getText().toString()).toList();
    }

    private List<AppCard> cards() { return shown(AppCard.class); }
    private static String key(String name) { return component(name).flattenToString(); }

    private AppTile tile(String name) {
        appsPage();
        return listed(name);
    }

    private AppTile listed(String name) {
        GridView grid = grid();
        for (int i = 0; i < grid.getChildCount(); i++)
            if (((AppTile) grid.getChildAt(i)).entry.label.equals(name)) return (AppTile) grid.getChildAt(i);
        throw new AssertionError(name);
    }

    // ---------------------------------------------------------------- hands

    private void assertOpens(String name, View place) {
        host.opened.clear();
        touch(place, 80, 0);
        assertEquals(name, List.of(component(name).getPackageName()), host.opened);
    }

    private GridView appsPage() {
        launcher.apps();
        settle();
        host.opened.clear();
        return grid();
    }

    private GridView grid() { return shown(GridView.class).get(0); }

    /** Through the window, as a finger does: every parent has its say about the touch. */
    private void touch(View place, long holdMs, float slip) {
        int[] at = new int[2];
        place.getLocationInWindow(at);
        float x = at[0] + place.getWidth() / 2f, y = at[1] + place.getHeight() / 2f;
        View window = place.getRootView();
        long down = SystemClock.uptimeMillis();
        send(window, down, MotionEvent.ACTION_DOWN, x, y);
        ShadowLooper.idleMainLooper(holdMs, TimeUnit.MILLISECONDS);
        if (slip > 0) send(window, down, MotionEvent.ACTION_MOVE, x + slip, y + slip);
        send(window, down, MotionEvent.ACTION_UP, x + slip, y + slip);
        settle();
    }

    private static void send(View window, long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        window.dispatchTouchEvent(event);
        event.recycle();
    }

    private void key(int code) {
        View window = launcher.getWindow().getDecorView();
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        settle();
    }

    /** The launcher loads apps and asks the host on other threads. */
    private static void settle() {
        for (int i = 0; i < 12; i++) {
            try { Thread.sleep(10); } catch (InterruptedException stop) { throw new AssertionError(stop); }
            ShadowLooper.idleMainLooper(120, TimeUnit.MILLISECONDS);
        }
    }

    private static ComponentName component(String name) {
        String pkg = "app." + name.toLowerCase(java.util.Locale.ROOT);
        return new ComponentName(pkg, pkg + ".Main");
    }

    private <T extends View> List<T> shown(Class<T> type) {
        return find(launcher.getWindow().getDecorView(), type).stream().filter(View::isShown).toList();
    }

    private static <T extends View> List<T> find(View from, Class<T> type) {
        List<T> found = new ArrayList<>();
        if (type.isInstance(from)) found.add(type.cast(from));
        if (from instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) found.addAll(find(group.getChildAt(i), type));
        return found;
    }

    /** Accepts everything and writes down which apps it was asked for. */
    private static final class Host extends IDesktopPanelSession.Stub {
        final List<String> opened = Collections.synchronizedList(new ArrayList<>());
        volatile int status = ProfileContract.APP_NONE;
        /** What this host can do besides, and which app it finds in front when it is asked to close it. */
        int more = ProfileContract.CAP_CLOSE_APP;
        volatile String inFront;
        volatile int closings;
        final List<Integer> actions = Collections.synchronizedList(new ArrayList<>());
        @Override public boolean requestLaunch(String packageName, String activityName) {
            opened.add(packageName);
            status = ProfileContract.APP_OPEN;
            inFront = packageName;
            return true;
        }
        @Override public int getAppStatus() { return status; }
        @Override public String closeApp() {
            closings++;
            if (inFront != null) status = ProfileContract.APP_NONE;
            return inFront;
        }
        @Override public boolean requestCatalog() { return true; }
        @Override public Bundle getNowPlaying() { return null; }
        @Override public boolean sendMediaCommand(int command) { return true; }
        @Override public boolean setDashboardLayout(boolean music, boolean right, boolean target, int dock) { return true; }
        @Override public boolean sendDashboardAction(int action) { actions.add(action); return true; }
        @Override public Bundle getNotificationStatus(boolean visible) { return null; }
        @Override public boolean setSplitLayout(boolean enabled, int divider, int dock) { return false; }
        @Override public boolean requestLaunchInPane(int pane, String packageName, String activityName) { return false; }
        @Override public Bundle getSplitStatus() { return null; }
        @Override public boolean requestWorkspace(int a, int b, boolean c, boolean d, int e, long f) { return false; }
        @Override public Bundle getWorkspaceStatus() { return null; }
        @Override public boolean requestCatalogWorkspace(int a, int b, int c, boolean d, long e) { return false; }
    }
}
