package com.newera.launcher;

import static org.junit.Assert.assertArrayEquals;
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
import com.newera.launcher.core.CardGrid;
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
        setDialer(component("Phone").getPackageName());
        display = ShadowDisplayManager.addDisplay(SCREEN);
        show(controller(), null);
    }

    private static void setDialer(String app) {
        org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication().getSystemService(android.telecom.TelecomManager.class)).setDefaultDialerPackage(app);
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
        assertEquals("Behind the others", List.of("Phone", "Chrome", "Radio"), names());
        menu = hold(tile("Radio"));
        assertTrue("It has a card already", texts(menu).contains("Remove from Home"));
        touch(menu.rows().get(0), 80, 0);
        assertEquals(List.of("Phone", "Chrome"), names());
    }

    @Test public void onAFullHomeTheDriverSaysWhichAppGoes() {
        prefs.setCard(HomePage.MAP, key("Maps"));
        prefs.setCard(HomePage.PHONE, key("Phone"));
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
        prefs.setCard(HomePage.PHONE, key("Phone"));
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

    /** Without any choice the card of the phone is the phone app that Android uses, and it opens like every other app. */
    @Test public void thePhoneCardOpensThePhoneAppOfAndroid() {
        assertEquals("The only app stands on the first place", key("Phone"), prefs.card(CardGrid.at(0)));
        assertEquals(List.of("Phone"), names());
        launcher.home();
        settle();
        assertOpens("Phone", cards().get(0));
    }

    /** A tablet may have none. Its place is free like any other. */
    @Test public void withoutAPhoneAppThePlaceOfThePhoneIsFree() {
        controller.pause().stop().destroy();
        prefs.raw().edit().clear().commit();
        setDialer(null);
        show(controller(), null);
        assertEquals(List.of(), names());
        assertEquals(List.of(), bar());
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

    /** The date goes first. Only on a very narrow bar the time goes too. */
    @Test public void theTimeStaysLongerThanTheDate() {
        for (String app : List.of("Chrome", "Files", "Gallery")) { assertOpens(app, tile(app)); touch(start(), 80, 0); settle(); }
        View decor = launcher.getWindow().getDecorView();
        float density = launcher.getResources().getDisplayMetrics().density;
        // On a day with a short name the date may be narrower than the time. Then both go together.
        shown(DockBar.class).get(0).setClock("12:50", "Wed, 30 Sep");
        List<Integer> lines = new ArrayList<>();
        for (int dp = 900; dp >= 440; dp -= 10) {
            int width = Math.round(dp * density);
            decor.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY));
            decor.layout(0, 0, width, 1280);
            int now = (int) find(shown(DockBar.class).get(0), android.widget.TextView.class).stream().filter(View::isShown).count();
            if (lines.isEmpty() || lines.get(lines.size() - 1) != now) lines.add(now);
        }
        assertEquals(List.of(2, 1, 0), lines);
    }

    /** A new button under a finger that is down would swallow its tap. */
    @Test public void anOpenAppKeepsItsButtonWhenAnotherOneComesOrGoes() {
        assertOpens("Chrome", tile("Chrome")); touch(start(), 80, 0); settle();
        View chrome = appRow().getChildAt(0);
        assertOpens("Files", tile("Files")); touch(start(), 80, 0); settle();
        assertEquals(List.of("Chrome", "Files"), bar());
        assertSame(chrome, appRow().getChildAt(0));
        View files = appRow().getChildAt(1);
        touch(chrome, 900, 0);
        settle();
        assertEquals(List.of("Files"), bar());
        assertSame(files, appRow().getChildAt(0));
        assertEquals(1f, files.getAlpha(), 0);
    }

    /** A message that nobody takes away would cover the cards for the whole drive. */
    @Test public void whatWentWrongIsSaidForAMomentAndThenGone() {
        String said = launcher.getString(R.string.nl_status_rejected);
        prefs.addToHome(key("Files"));
        appsPage();
        // The short message about this comes first. Its end must not take the next one with it.
        hold(tile("Radio")).rows().get(0).performClick();
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        host.refuses = true;
        touch(tile("Chrome"), 80, 0);
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        assertEquals(1, told(said));
        ShadowLooper.idleMainLooper(4, TimeUnit.SECONDS);
        assertEquals("There is time to read it", 1, told(said));
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);
        assertEquals("It covers the cards no longer", 0, told(said));
    }

    private long told(String text) {
        return shown(android.widget.TextView.class).stream().filter(view -> text.contentEquals(view.getText())).count();
    }

    private ViewGroup appRow() { return (ViewGroup) find(shown(DockBar.class).get(0), HorizontalScrollView.class).get(0).getChildAt(0); }

    /** NewEra sends the size that the person chooses on the phone or in the sheet of the car screen. */
    @Test public void theBarTakesItsNewSizeAtOnceAndKeepsEveryButton() {
        settle();
        DockBar bar = shown(DockBar.class).get(0);
        int height = bar.getHeight(), button = start().getWidth(), screen = launcher.getWindow().getDecorView().getHeight();
        List<String> buttons = buttonsOfTheBar();
        for (int percent : new int[]{130, 80, 100}) {
            RuntimeEnvironment.getApplication().sendBroadcast(new Intent(LauncherActivity.ACTION_BAR)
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

    /** However many apps stand on Home, a card has the same size and stays where it is. Nothing else stands there. */
    @Test public void cardsNeverMoveOrChangeTheirSize() {
        String[] free = {"Chrome", "Files", "Gallery", "Clock", "Music", "Calendar", "Camera"};
        prefs.setCard(HomePage.MAP, key("Maps"));
        prefs.setCard(HomePage.PHONE, key("Phone"));
        settle();
        AppCard map = cards().get(0);
        int width = map.getWidth(), height = map.getHeight();
        for (int more = 0; more <= free.length; more++) {
            if (more > 0) prefs.setCard(HomePage.FIRST_FREE + more - 1, key(free[more - 1]));
            settle();
            List<View> places = new ArrayList<>(cards());
            assertEquals(2 + more, places.size());
            assertEquals("A free place is empty ground", List.of(), shown(FreePlace.class));
            for (View place : places) {
                assertEquals(width, place.getWidth());
                assertEquals(height, place.getHeight());
            }
            ViewGroup home = (ViewGroup) map.getParent();
            assertTrue("Nine of them fill the screen but for the gaps", 9f * width * height >= home.getWidth() * home.getHeight() * .84f);
            assertSame(map, cards().get(0));
        }
    }

    /** A page without anything on it says how an app gets there, and is silent from the first one on. */
    @Test public void anEmptyHomeSaysHowItIsFilled() {
        String words = "Hold an app in the list of apps to put it here";
        assertFalse(words(words));
        for (int card = 0; card < 9; card++) prefs.setCard(card, null);
        settle();
        assertEquals(List.of(), cards());
        assertTrue(words(words));
        put("Chrome");
        settle();
        assertFalse(words(words));
    }

    private boolean words(String text) {
        return shown(android.widget.TextView.class).stream().anyMatch(view -> text.contentEquals(view.getText()));
    }

    /** The only way to put an app on Home, and no button there has to offer it. */
    @Test public void holdingAnAppInTheListPutsItOnHome() {
        int before = cards().size();
        launcher.apps();
        settle();
        Sheet menu = hold(listed("Radio"));
        assertTrue(texts(menu).containsAll(List.of("Radio", "Add to Home")));
        touch(menu.rows().get(0), 80, 0);
        assertEquals("It is not opened", List.of(), host.opened);
        launcher.home();
        settle();
        assertEquals(before + 1, cards().size());
        assertOpens("Radio", card("Radio"));
    }

    @Test public void aCardMovesToTheFreePlaceThatIsTapped() {
        put("Chrome");
        settle();
        touch(hold(card("Chrome")).rows().get(0), 80, 0);
        List<FreePlace> places = shown(FreePlace.class);
        assertEquals("Each free place shows now", 9 - cards().size(), places.size());
        View place = places.get(places.size() - 1);
        int left = place.getLeft(), top = place.getTop();
        touch(place, 80, 0);
        assertEquals("And none afterwards", List.of(), shown(FreePlace.class));
        assertEquals(left, card("Chrome").getLeft());
        assertEquals(top, card("Chrome").getTop());
        assertOpens("Chrome", card("Chrome"));
    }

    @Test public void twoCardsChangePlaces() {
        put("Chrome", "Files");
        settle();
        int chromeLeft = card("Chrome").getLeft(), filesLeft = card("Files").getLeft();
        touch(hold(card("Chrome")).rows().get(0), 80, 0);
        touch(card("Files"), 80, 0);
        assertEquals("The tap chose a place and opened nothing", List.of(), host.opened);
        assertEquals(filesLeft, card("Chrome").getLeft());
        assertEquals(chromeLeft, card("Files").getLeft());
    }

    /** As on Android: hold, move the finger, let go. */
    @Test public void aCardIsCarriedToAnotherPlace() {
        put("Chrome", "Files");
        settle();
        View chrome = card("Chrome"), files = card("Files");
        int[] to = {files.getLeft(), files.getTop()}, from = {chrome.getLeft(), chrome.getTop()};
        carry(chrome, centre(files), () -> {
            assertEquals("It leaves its place", 9 - cards().size() + 1, shown(FreePlace.class).size());
            assertEquals("And follows the finger", 1, cards().stream().filter(card -> "Chrome".contentEquals(card.getContentDescription())).count());
        });
        assertEquals("Neither a menu nor an app opens", List.of(), host.opened);
        assertNull(ShadowDialog.getLatestDialog());
        assertEquals(List.of(), shown(FreePlace.class));
        assertArrayEquals(to, new int[]{card("Chrome").getLeft(), card("Chrome").getTop()});
        assertArrayEquals(from, new int[]{card("Files").getLeft(), card("Files").getTop()});
        // The last place of the page, beside free ones.
        ViewGroup home = shown(HomePage.class).get(0);
        carry(card("Chrome"), new float[]{home.getWidth() - 20, home.getHeight() - 20}, () -> {});
        assertEquals(key("Chrome"), prefs.card(8));
        assertOpens("Chrome", card("Chrome"));
    }

    @Test public void anAppOfTheListIsCarriedToHome() {
        launcher.apps();
        settle();
        int before = cards().size();
        View radio = listed("Radio");
        float[] end = {launcher.getWindow().getDecorView().getWidth() - 40, 40};
        carry(radio, end, () -> assertEquals("Home comes into sight", 1, shown(HomePage.class).size()));
        assertEquals(key("Radio"), prefs.card(CardGrid.at(2)));
        assertOpens("Radio", card("Radio"));
    }

    /** The bar is no place for a card. */
    @Test public void whoeverLetsGoBesideHomeHasChangedNothing() {
        put("Chrome");
        settle();
        List<String> before = names();
        launcher.home();
        settle();
        View bar = shown(DockBar.class).get(0);
        carry(card("Chrome"), centre(bar), () -> {});
        assertEquals(before, names());
    }

    @Test public void appsCloseUpWhenOneLeaves() {
        for (int card = 0; card < 9; card++) prefs.setCard(card, null);
        for (String app : List.of("Maps", "Chrome", "Files", "Gallery")) prefs.addToHome(key(app));
        settle();
        int left = card("Chrome").getLeft();
        touch(hold(card("Chrome")).rows().get(1), 80, 0);
        assertEquals(List.of("Maps", "Files", "Gallery"), cards().stream().map(card -> String.valueOf(card.getContentDescription())).toList());
        assertEquals(left, card("Files").getLeft());
    }

    private static float[] centre(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return new float[]{at[0] + view.getWidth() / 2f, at[1] + view.getHeight() / 2f};
    }

    private void carry(View what, float[] to, Runnable underWay) {
        View decor = launcher.getWindow().getDecorView();
        float[] from = centre(what);
        long down = SystemClock.uptimeMillis();
        send(decor, down, MotionEvent.ACTION_DOWN, from);
        ShadowLooper.idleMainLooper(900, TimeUnit.MILLISECONDS);
        for (int step = 1; step <= 4; step++) {
            send(decor, down, MotionEvent.ACTION_MOVE, new float[]{from[0] + (to[0] - from[0]) * step / 4, from[1] + (to[1] - from[1]) * step / 4});
            settle();
        }
        underWay.run();
        send(decor, down, MotionEvent.ACTION_UP, to);
        settle();
    }

    private static void send(View decor, long down, int action, float[] at) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at[0], at[1], 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        decor.dispatchTouchEvent(event);
        event.recycle();
    }

    /** Whoever taps the card itself, or goes back, has moved nothing, and the next tap opens an app as always. */
    @Test public void aMoveCanBeLeft() {
        put("Chrome");
        settle();
        int left = card("Chrome").getLeft();
        touch(hold(card("Chrome")).rows().get(0), 80, 0);
        touch(card("Chrome"), 80, 0);
        assertEquals(List.of(), host.opened);
        touch(hold(card("Chrome")).rows().get(0), 80, 0);
        launcher.onBackPressed();
        settle();
        assertEquals(List.of(), shown(FreePlace.class));
        assertEquals(left, card("Chrome").getLeft());
        assertOpens("Chrome", card("Chrome"));
    }

    private AppCard card(String name) {
        return cards().stream().filter(card -> name.contentEquals(card.getContentDescription())).findFirst().orElseThrow();
    }

    @Test public void holdingACardOffersToRemoveIt() {
        put("Chrome");
        settle();
        int before = cards().size();
        Sheet menu = hold(card("Chrome"));
        assertEquals("Holding does not open the app", List.of(), host.opened);
        assertTrue(texts(menu).containsAll(List.of("Chrome", "Move to another place", "Remove from Home")));
        touch(menu.rows().get(1), 80, 0);
        assertNull(prefs.card(HomePage.FIRST_FREE));
        assertEquals(before - 1, cards().size());
        assertEquals("Nothing stands in its place", List.of(), shown(FreePlace.class));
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

    /** As in every app: a tap on the field asks for the voice, and the keyboard comes only if nobody listens. */
    @Test public void aTapOnTheSearchSpeaksInsteadOfTyping() {
        host.more |= ProfileContract.CAP_VOICE_SEARCH;
        controller.newIntent(intent().putExtra(LauncherActivity.EXTRA_SPEAK, true));
        settle();
        answer(new Intent(LauncherActivity.ACTION_VOICE).putExtra(LauncherActivity.EXTRA_WORDS, "chrom"));
        EditText field = shown(EditText.class).get(0);
        touch(field, 80, 0);
        assertEquals(List.of(ProfileContract.DASH_VOICE_SEARCH), host.actions);
        assertFalse("No keyboard", field.hasFocus());

        answer(new Intent(LauncherActivity.ACTION_VOICE).putExtra(LauncherActivity.EXTRA_DO, "TYPE"));
        assertTrue("The driver has chosen the keyboard", field.hasFocus());
        touch(field, 80, 0);
        assertEquals("Somebody who types goes on typing", 1, host.actions.size());

        answer(new Intent(LauncherActivity.ACTION_BAR).putExtra(LauncherActivity.EXTRA_SPEAK, false));
        answer(new Intent(LauncherActivity.ACTION_VOICE).putExtra(LauncherActivity.EXTRA_WORDS, "chrom"));
        touch(field, 80, 0);
        assertEquals("Switched off", 1, host.actions.size());
        assertTrue("One tap is enough", field.hasFocus());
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

    /** "Go back", "home screen", "show apps" and "close the app", said to NewEra. */
    @Test public void theVoiceMovesThroughThePages() {
        answer(new Intent(LauncherActivity.ACTION_VOICE).putExtra(LauncherActivity.EXTRA_DO, "APPS"));
        assertTrue(grid().isShown());
        answer(new Intent(LauncherActivity.ACTION_VOICE).putExtra(LauncherActivity.EXTRA_DO, "BACK"));
        assertEquals(List.of(), shown(com.newera.launcher.ui.AppDrawer.class));
        answer(new Intent(LauncherActivity.ACTION_VOICE).putExtra(LauncherActivity.EXTRA_DO, "APPS"));
        answer(new Intent(LauncherActivity.ACTION_VOICE).putExtra(LauncherActivity.EXTRA_DO, "HOME"));
        assertEquals(1, shown(HomePage.class).size());
    }

    private void answer(Intent words) {
        RuntimeEnvironment.getApplication().sendBroadcast(words.setPackage(launcher.getPackageName()));
        settle();
    }

    // ---------------------------------------------------------------- the bar

    /** NewEra answers with a page of its own: the whole screen for the app in front, and the sizes. */
    /** The app in front belongs to the cross. Holding its icon must not take it off the bar while it is still seen. */
    @Test public void holdingTheAppInFrontLeavesItWhereItIs() {
        assertOpens("Chrome", tile("Chrome"));
        assertOpens("Files", tile("Files"));
        assertTrue(inBar("Files").performLongClick());
        settle();
        assertEquals(List.of("Chrome", "Files"), bar());
        assertTrue(inBar("Files").isSelected());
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
        assertOpens("Chrome", card("Chrome"));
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

    @Test public void homeOffersTheAppsAndNothingBesides() {
        assertEquals("Sizes are chosen on the phone", List.of("Apps"), buttonsOfTheBar());
    }

    /** The bell says how many there are, on Home and above an app, and a tap asks NewEra to show them. */
    @Test public void theBellCountsTheNotificationsAndOpensThem() {
        notifications(3, true);
        assertEquals(List.of("Apps", "New notifications, 3"), buttonsOfTheBar());
        host.actions.clear();
        touch(bell(), 50, 0);
        assertEquals(List.of(ProfileContract.DASH_NOTIFICATIONS), host.actions);
        say(2, false);
        assertEquals("Notifications, 2", String.valueOf(bell().getContentDescription()));
        assertOpens("Chrome", tile("Chrome"));
        controller.pause();
        say(5, true);
        assertEquals("An app in front does not take the bell away", "New notifications, 5", String.valueOf(bell().getContentDescription()));
        assertTrue(bell().isShown());
        controller.resume();
        say(0, false);
        assertEquals("Without any it stays at its place", "Notifications", String.valueOf(bell().getContentDescription()));
        assertTrue(bell().isShown());
    }

    @Test public void thereIsNoBellWhereNotificationsAreSwitchedOff() {
        notifications(3, true);
        host.notices = new Bundle();
        settle(); settle();
        assertFalse(bell().isShown());
    }

    /** Every button of a full bar still has room for a finger. */
    @Test public void theBellHasRoomBesideManyOpenApps() {
        notifications(12, true);
        for (String app : List.of("Chrome", "Files", "Radio", "Maps")) assertOpens(app, tile(app));
        assertTrue(bell().isShown());
        assertTrue("A finger needs 48 dp", bell().getWidth() >= 48 * launcher.getResources().getDisplayMetrics().density);
        assertTrue(bell().getRight() <= shown(DockBar.class).get(0).getWidth());
    }

    private void notifications(int count, boolean fresh) {
        host.more = ProfileContract.CAP_CLOSE_APP | ProfileContract.CAP_NOTIFICATIONS;
        controller.newIntent(intent());
        say(count, fresh);
    }

    private void say(int count, boolean fresh) {
        Bundle status = new Bundle();
        status.putBoolean("enabled", true);
        status.putBoolean("fresh", fresh);
        status.putInt("count", count);
        host.notices = status;
        settle(); settle();
    }

    private View bell() { return find(shown(DockBar.class).get(0), com.newera.launcher.ui.BellButton.class).get(0); }

    /** The phone is an app like every other: in the bar while it is open, and nowhere before. */
    @Test public void thePhoneIsInTheBarOnlyWhileItIsOpen() {
        assertEquals(List.of(), bar());
        assertOpens("Phone", tile("Phone"));
        launcher.home();
        settle();
        assertEquals(List.of("Phone"), bar());
        touch(inBar("Phone"), 900, 0);
        assertEquals(List.of(), bar());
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
        volatile boolean refuses;
        @Override public boolean requestLaunch(String packageName, String activityName) {
            if (refuses) return false;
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
        volatile Bundle notices;
        @Override public Bundle getNotificationStatus(boolean visible) { return notices; }
        @Override public boolean setSplitLayout(boolean enabled, int divider, int dock) { return false; }
        @Override public boolean requestLaunchInPane(int pane, String packageName, String activityName) { return false; }
        @Override public Bundle getSplitStatus() { return null; }
        @Override public boolean requestWorkspace(int a, int b, boolean c, boolean d, int e, long f) { return false; }
        @Override public Bundle getWorkspaceStatus() { return null; }
        @Override public boolean requestCatalogWorkspace(int a, int b, int c, boolean d, long e) { return false; }
    }
}
