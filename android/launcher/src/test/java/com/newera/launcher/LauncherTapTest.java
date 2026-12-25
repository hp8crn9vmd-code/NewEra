package com.newera.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.ActivityOptions;
import android.app.AlertDialog;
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
import android.widget.GridView;
import android.widget.ImageView;

import com.headswap.desk.component.api.IDesktopPanelSession;
import com.headswap.desk.component.api.ProfileContract;
import com.newera.launcher.apps.AppCatalog;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.settings.Prefs;
import com.newera.launcher.ui.AppCard;
import com.newera.launcher.ui.AppTile;
import com.newera.launcher.ui.AppsCard;
import com.newera.launcher.ui.DockBar;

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
        Bundle session = new Bundle();
        session.putInt(ProfileContract.API_KEY, ProfileContract.API_MAJOR);
        session.putInt(ProfileContract.CAPABILITIES_KEY, ProfileContract.CAP_LAUNCH_APP | ProfileContract.CAP_OPEN_CATALOG
                | ProfileContract.CAP_PROFILE_CHROME | ProfileContract.CAP_APP_STATUS);
        session.putBinder(ProfileContract.BINDER_KEY, host);
        Intent intent = new Intent("com.headswap.desk.action.DESKTOP_COMPONENT")
                .setClass(RuntimeEnvironment.getApplication(), LauncherActivity.class)
                .putExtra(ProfileContract.EXTRA_SESSION, session);
        int display = ShadowDisplayManager.addDisplay(SCREEN);
        controller = Robolectric.buildActivity(LauncherActivity.class, intent,
                ActivityOptions.makeBasic().setLaunchDisplayId(display).toBundle()).setup();
        launcher = controller.get();
        prefs = new Prefs(launcher);
        settle();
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
        for (String name : List.of("Chrome", "Files", "Radio")) prefs.rememberOpened(app(name).component);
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
        AppTile tile = (AppTile) grid().getChildAt(0);
        assertOpens(tile.entry.label, tile);
    }

    @Test public void holdingAnAppAddsItToTheDock() {
        AppTile tile = (AppTile) appsPage().getChildAt(1);
        AppEntry app = tile.entry;
        assertFalse(prefs.favorites().contains(app.key));
        touch(tile, 900, 0);
        assertTrue(prefs.favorites().contains(app.key));
        assertEquals("Holding does not open the app", List.of(), host.opened);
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

    @Test public void everyPlaceOfTheHomePageOpensItsApp() {
        prefs.setNavigationApp(app("Maps").component);
        prefs.setPhoneApp(app("Phone").component);
        prefs.rememberOpened(app("Camera").component);
        launcher.home();
        settle();
        List<AppCard> cards = shown(AppCard.class);
        assertOpens("Maps", cards.get(0));
        launcher.home();
        settle();
        assertOpens("Phone", shown(AppCard.class).get(1));
        launcher.home();
        settle();
        for (AppTile tile : find(shown(AppsCard.class).get(0), AppTile.class)) {
            assertOpens(tile.entry.label, tile);
            launcher.home();
            settle();
        }
    }

    @Test public void anAppAddedToTheDockOpensFromThere() {
        AppTile tile = (AppTile) appsPage().getChildAt(1);
        String name = tile.entry.label;
        touch(tile, 900, 0);
        launcher.home();
        settle();
        var button = find(shown(DockBar.class).get(0), ImageView.class).stream()
                .filter(view -> name.contentEquals(String.valueOf(view.getContentDescription()))).findFirst().orElseThrow();
        assertOpens(name, button);
    }

    @Test public void theAppChosenForACardIsKept() {
        launcher.openVoice(); // No app is chosen yet, so the launcher asks for one.
        settle();
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull("The apps to choose from", dialog);
        GridView apps = find(dialog.getWindow().getDecorView(), GridView.class).get(0);
        AppTile tile = (AppTile) apps.getChildAt(2);
        touch(tile, 80, 0);
        assertFalse("The choice closes the page", dialog.isShowing());
        assertEquals(tile.entry.component, prefs.voiceApp());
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

    private AppEntry app(String name) {
        return AppCatalog.load(launcher).stream().filter(entry -> entry.label.equals(name)).findFirst().orElseThrow();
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
        @Override public boolean requestLaunch(String packageName, String activityName) { opened.add(packageName); return true; }
        @Override public int getAppStatus() { return ProfileContract.APP_NONE; }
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
