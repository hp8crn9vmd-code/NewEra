package com.newera.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
    private static final String SCREEN = "w1280dp-h720dp-land-160dpi";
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
        assertEquals(6, cards().size());
    }

    @Test public void holdingAnAppPutsItOnTheFirstEmptyCard() {
        put("Chrome");
        AppTile tile = tile("Radio");
        touch(tile, 900, 0);
        assertEquals(List.of("Chrome", "Radio"), names());
        assertEquals("Holding does not open the app", List.of(), host.opened);
        touch(tile, 900, 0);
        assertEquals("It has a card already", List.of("Chrome", "Radio"), names());
    }

    @Test public void onAFullHomeTheDriverSaysWhichAppGoes() {
        put("Chrome", "Files", "Gallery", "Clock");
        touch(tile("Radio"), 900, 0);
        Sheet dialog = (Sheet) ShadowDialog.getLatestDialog();
        assertEquals(4, dialog.rows().size());
        touch(dialog.rows().get(1), 80, 0);
        assertFalse("The choice closes the question", dialog.isShowing());
        settle();
        assertEquals(List.of("Chrome", "Radio", "Gallery", "Clock"), names());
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
        put("Chrome", "Files", "Gallery", "Clock");
        String[] expected = {"Maps", "Phone", "Chrome", "Files", "Gallery", "Clock"};
        for (int i = 0; i < expected.length; i++) {
            launcher.home();
            settle();
            assertOpens(expected[i], cards().get(i));
        }
    }

    @Test public void defaultPhoneCardRequestsTheProjectedPhone() {
        var application = org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication());
        touch(cards().get(HomePage.PHONE), 80, 0);
        settle();
        assertTrue(application.getBroadcastIntents().stream().anyMatch(intent ->
                LauncherActivity.ACTION_OPEN_PHONE.equals(intent.getAction())
                        && launcher.getPackageName().equals(intent.getPackage())));
        assertTrue(host.opened.isEmpty());
    }

    @Test public void homeIsSixEqualCardsAndNothingElse() {
        List<AppCard> cards = cards();
        assertEquals(6, cards.size());
        View home = (View) cards.get(0).getParent();
        assertEquals(6, ((ViewGroup) home).getChildCount());
        for (AppCard card : cards) {
            assertEquals(cards.get(0).getWidth(), card.getWidth());
            assertEquals(cards.get(0).getHeight(), card.getHeight());
        }
        assertEquals("The phone is below the map", cards.get(0).getLeft(), cards.get(1).getLeft());
        assertTrue(cards.get(1).getTop() >= cards.get(0).getBottom());
        assertTrue("They fill the screen but for the gaps between them", cards.get(0).getWidth() * 3 >= home.getWidth() * .93f
                && cards.get(0).getHeight() * 2 >= home.getHeight() * .9f);
    }

    @Test public void anEmptyCardAsksForItsApp() {
        touch(cards().get(4), 80, 0);
        Sheet dialog = (Sheet) ShadowDialog.getLatestDialog();
        assertNotNull("The apps to choose from", dialog);
        AppTile tile = (AppTile) find(dialog.getWindow().getDecorView(), GridView.class).get(0).getChildAt(2);
        String name = tile.entry.label;
        touch(tile, 80, 0);
        assertFalse("The choice closes the page", dialog.isShowing());
        assertEquals("On this card, not on the first empty one", key(name), prefs.card(4));
        assertOpens(name, cards().get(4));
    }

    @Test public void holdingACardChangesIt() {
        put("Chrome");
        settle();
        touch(cards().get(HomePage.FIRST_FREE), 900, 0);
        assertEquals("Holding does not open the app", List.of(), host.opened);
        Sheet dialog = (Sheet) ShadowDialog.getLatestDialog();
        touch(dialog.getButton(Sheet.BUTTON_NEUTRAL), 80, 0);
        assertNull(prefs.card(HomePage.FIRST_FREE));
        assertNull(cards().get(HomePage.FIRST_FREE).app());
    }

    // ---------------------------------------------------------------- the bar

    /** Phone, then another app, then the list of apps: the phone is one tap away. */
    @Test public void theBarLeadsBackToEveryOpenApp() {
        prefs.setCard(HomePage.PHONE, key("Phone"));
        settle();
        assertEquals("Nothing is open yet", List.of(), bar());
        assertOpens("Phone", cards().get(HomePage.PHONE));
        assertOpens("Chrome", tile("Chrome"));
        launcher.apps();
        settle();
        assertEquals(List.of("Phone", "Chrome"), bar());
        assertOpens("Phone", inBar("Phone"));
        assertEquals("The order stays", List.of("Phone", "Chrome"), bar());
        assertTrue("The app in front is marked", inBar("Phone").isSelected());
        assertFalse(inBar("Chrome").isSelected());
        assertOpens("Chrome", inBar("Chrome"));
        assertTrue(inBar("Chrome").isSelected());
    }

    @Test public void aClosedAppLeavesTheBar() {
        assertOpens("Phone", tile("Phone"));
        assertOpens("Chrome", tile("Chrome"));
        host.status = ProfileContract.APP_NONE;
        settle();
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
        assertStart("All apps");
        touch(start(), 80, 0);
        assertTrue("All apps are shown", grid().isShown());
        assertStart("Home");
        touch(start(), 80, 0);
        assertEquals(6, cards().size());
        assertStart("All apps");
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

    @Test public void aCrossBesideHomeClosesTheAppOnTheScreen() {
        assertFalse("Nothing to close on Home", cross().isShown());
        assertOpens("Phone", tile("Phone"));
        assertOpens("Chrome", tile("Chrome"));
        assertTrue(cross().isShown());
        assertTrue("Right beside the main button", cross().getLeft() >= start().getRight() - cross().getWidth() / 4
                && cross().getLeft() < start().getRight() + cross().getWidth() / 4);
        touch(cross(), 80, 0);
        assertEquals(1, host.closings);
        assertEquals("Home again", 6, cards().size());
        assertEquals("Only the closed app is gone", List.of("Phone"), bar());
        assertFalse(cross().isShown());
        assertStart("All apps");
    }

    @Test public void homeLeavesTheAppOpen() {
        assertOpens("Phone", tile("Phone"));
        touch(start(), 80, 0);
        assertEquals(0, host.closings);
        assertEquals(List.of("Phone"), bar());
        launcher.apps();
        settle();
        assertFalse("The list covers nothing that could be closed", cross().isShown());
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

    @Test public void aHostThatCannotCloseAppsGetsNoCross() {
        host.more = 0;
        controller.newIntent(intent());
        settle();
        assertOpens("Phone", tile("Phone"));
        assertFalse(cross().isShown());
    }

    @Test public void theBarHasNoOtherButtonOnHome() {
        List<View> buttons = find(shown(DockBar.class).get(0), View.class).stream().filter(view -> view.isShown() && view.isClickable()).toList();
        assertEquals(List.of(start()), buttons);
    }

    private void assertStart(String description) { assertEquals(description, String.valueOf(start().getContentDescription())); }
    private View start() { return shown(DockBar.class).get(0).start; }
    private View cross() { return shown(DockBar.class).get(0).close; }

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

    /** The apps on the four free cards, as the driver sees them. */
    private List<String> names() {
        launcher.home();
        settle();
        List<String> names = cards().stream().skip(HomePage.FIRST_FREE).filter(card -> card.app() != null).map(card -> card.app().label).toList();
        launcher.apps();
        settle();
        return names;
    }

    private List<AppCard> cards() { return shown(AppCard.class); }
    private static String key(String name) { return component(name).flattenToString(); }

    private AppTile tile(String name) {
        GridView grid = appsPage();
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
        @Override public boolean sendDashboardAction(int action) { return true; }
        @Override public Bundle getNotificationStatus(boolean visible) { return null; }
        @Override public boolean setSplitLayout(boolean enabled, int divider, int dock) { return false; }
        @Override public boolean requestLaunchInPane(int pane, String packageName, String activityName) { return false; }
        @Override public Bundle getSplitStatus() { return null; }
        @Override public boolean requestWorkspace(int a, int b, boolean c, boolean d, int e, long f) { return false; }
        @Override public Bundle getWorkspaceStatus() { return null; }
        @Override public boolean requestCatalogWorkspace(int a, int b, int c, boolean d, long e) { return false; }
    }
}
