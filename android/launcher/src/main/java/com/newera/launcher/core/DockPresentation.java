package com.newera.launcher.core;

import java.util.EnumSet;

/** Which controls the bar offers now. Home, the app list, the microphone, the open apps and the time are always there. */
public final class DockPresentation {
    private DockPresentation() {}

    /** CLOSE is what Back does when it is held. SEARCH types the name of an app. The bar shows it only without a microphone. */
    public enum Control { CLOSE, SEARCH, BACK, SPLIT, MORE }

    /**
     * @param appOpen an app covers the launcher
     * @param left    the driver has left an app open, and Back leads to it
     * @param close   the host can close that app
     * @param appList the page with all apps is open
     * @param extras  the host offers window layouts or notifications
     */
    public static EnumSet<Control> controls(boolean appOpen, boolean left, boolean close, boolean appList, boolean split, boolean extras) {
        EnumSet<Control> shown = EnumSet.noneOf(Control.class);
        if (appOpen) {
            shown.add(Control.BACK);
            if (close) shown.add(Control.CLOSE);
        } else {
            if (left) shown.add(Control.BACK);
            if (appList) shown.add(Control.SEARCH);
        }
        if (split) shown.add(Control.SPLIT);
        if (extras) shown.add(Control.MORE);
        return shown;
    }
}
