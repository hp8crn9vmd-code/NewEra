package com.headswap.desk.qa;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;

/**
 * Apps of every shape for the probe app-shapes: each fills its window with one color and says how large that window is.
 * Back keeps the behaviour that Android gives to an app that does nothing about it.
 */
public class ShapeFixture extends Activity {
    /** Takes every shape. */
    public static final class Free extends ShapeFixture {}
    /** Upright, said in its manifest. */
    public static final class Upright extends ShapeFixture {}
    /** Upright, asked for while it runs. */
    public static final class UprightLate extends ShapeFixture {
        @Override public void onCreate(Bundle state) { super.onCreate(state); setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT); }
    }
    /** Upright and not to be resized. */
    public static final class UprightFixed extends ShapeFixture {}
    /** Wide, like a game or a film. */
    public static final class Wide extends ShapeFixture {}
    /** Hides the bars of the system from the start, like a game. */
    public static final class Immersive extends ShapeFixture {
        @Override public void onCreate(Bundle state) { super.onCreate(state); bars(false); }
    }
    /** A list of films, then a film on the whole screen, then the list again. */
    public static final class Film extends ShapeFixture {
        @Override public void onCreate(Bundle state) {
            super.onCreate(state);
            Handler later = new Handler(getMainLooper());
            later.postDelayed(() -> bars(false), 4_000);
            later.postDelayed(() -> bars(true), 10_000);
        }
    }

    final void bars(boolean shown) {
        getWindow().setDecorFitsSystemWindows(shown);
        if (shown) getWindow().getInsetsController().show(WindowInsets.Type.systemBars());
        else getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
        tell(shown ? "list" : "film");
    }

    private static final String TAG = "QaShape";
    private View page;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        page = new View(this);
        page.setBackgroundColor(Color.MAGENTA);
        setContentView(page);
        page.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> tell("layout"));
    }

    @Override public void onConfigurationChanged(Configuration now) { super.onConfigurationChanged(now); tell("configuration"); }
    @Override protected void onStop() { super.onStop(); tell("stopped"); }
    @Override protected void onDestroy() { super.onDestroy(); tell("destroyed"); }

    private void tell(String when) {
        Rect window = getWindowManager().getCurrentWindowMetrics().getBounds();
        Configuration now = getResources().getConfiguration();
        Log.i(TAG, getClass().getSimpleName() + " " + when + ": window " + window.toShortString() + ", page " + page.getWidth() + "x" + page.getHeight()
                + ", sw" + now.smallestScreenWidthDp + "dp, " + now.screenWidthDp + "x" + now.screenHeightDp + "dp, orientation " + now.orientation
                + ", display " + (getDisplay() == null ? "none" : getDisplay().getDisplayId() + " rotation " + getDisplay().getRotation()));
    }
}
