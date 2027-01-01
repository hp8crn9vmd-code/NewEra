package com.newera.launcher.ui;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import com.newera.launcher.apps.AppEntry;

/**
 * Carries an app to a place of Home, as Android's own home screen does: hold it, move the finger, let go. Whoever lets go
 * without having moved gets the menu of the app. While an app is carried, no page below gets the finger.
 */
public final class DragLayer extends FrameLayout {
    public interface Target {
        /** The finger has set off with the app, so Home must be in sight. */
        void dragStarted();
        /** @param card the place where the driver has let go, or -1 if it is none */
        void dropped(AppEntry app, int card);
    }

    private static final int SLOP_DP = 20;
    private static final float LIFTED = 1.06f;
    private final HomePage home;
    private final Target target;
    private boolean down, carrying;
    private float x, y, startX, startY, gripX, gripY;
    private AppEntry app;
    private View source, ghost;
    private Runnable menu;

    public DragLayer(Context context, HomePage home, Target target) {
        super(context);
        this.home = home;
        this.target = target;
    }

    /**
     * An app is held.
     * @param from what stands under the finger
     * @param card its place on Home, or -1 if it comes from the list of apps
     * @param menu what a hold without a movement leads to; at once for a knob or a screen reader, which cannot move it
     */
    public void hold(AppEntry app, View from, int card, Runnable menu) {
        if (!down || from == null) { menu.run(); return; }
        cancel();
        this.app = app;
        this.menu = menu;
        source = from;
        startX = x; startY = y;
        int[] mine = new int[2], its = new int[2];
        getLocationInWindow(mine);
        from.getLocationInWindow(its);
        // A card stays under the finger as it was taken. A tile of the list becomes a card, held in its middle.
        gripX = card >= 0 ? x + mine[0] - its[0] : home.cardWidth() / 2f;
        gripY = card >= 0 ? y + mine[1] - its[1] : home.cardHeight() / 2f;
        source.setScaleX(LIFTED);
        source.setScaleY(LIFTED);
    }

    /** An app opens, the page changes, or the car is gone: everything stays where it was. */
    public void cancel() {
        if (source != null) { source.setScaleX(1f); source.setScaleY(1f); }
        if (ghost != null) removeView(ghost);
        if (carrying) home.endCarry();
        source = ghost = null;
        app = null;
        menu = null;
        carrying = false;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        x = event.getX(); y = event.getY();
        down = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL;
        if (action == MotionEvent.ACTION_DOWN) cancel();
        return super.dispatchTouchEvent(event);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) { return app != null && carry(event); }

    @Override public boolean onTouchEvent(MotionEvent event) { return app != null && carry(event) || super.onTouchEvent(event); }

    private boolean carry(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE -> {
                if (!carrying && Math.hypot(x - startX, y - startY) > Ui.dp(getContext(), SLOP_DP)) start();
                if (carrying) follow();
            }
            case MotionEvent.ACTION_UP -> {
                AppEntry held = app;
                Runnable open = menu;
                boolean moved = carrying;
                int place = moved && inside() ? home.near(x, y) : -1;
                cancel();
                if (moved) target.dropped(held, place); else open.run();
            }
            case MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> cancel();
            default -> {}
        }
        return true;
    }

    private void start() {
        carrying = true;
        source.setScaleX(1f);
        source.setScaleY(1f);
        target.dragStarted();
        home.carry(app);
        ghost = home.copy(app);
        ghost.setScaleX(LIFTED);
        ghost.setScaleY(LIFTED);
        addView(ghost, new LayoutParams(home.cardWidth(), home.cardHeight(), android.view.Gravity.TOP | android.view.Gravity.LEFT));
    }

    private void follow() {
        ghost.setTranslationX(x - gripX);
        ghost.setTranslationY(y - gripY);
        home.aim(inside() ? home.near(x, y) : -1);
    }

    private boolean inside() { return x >= 0 && y >= 0 && x < getWidth() && y < getHeight(); }

    @Override protected void onDetachedFromWindow() { cancel(); super.onDetachedFromWindow(); }
}
