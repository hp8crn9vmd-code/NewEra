package com.newera.launcher.core;

import java.util.EnumSet;

/** Which controls the bar offers now. Home, the app list, the open apps and the time are always there. */
public final class DockPresentation {
    private DockPresentation() {}

    public enum Control { CLOSE, SEARCH, BACK, SPLIT, MORE }

    /**
     * @param appOpen an app covers the launcher
     * @param close   the host can close that app
     * @param appList the page with all apps is open
     * @param extras  the host offers window layouts or notifications
     */
    public static EnumSet<Control> controls(boolean appOpen, boolean close, boolean appList, boolean split, boolean extras) {
        EnumSet<Control> shown = EnumSet.noneOf(Control.class);
        if (appOpen) {
            shown.add(Control.BACK);
            if (close) shown.add(Control.CLOSE);
        } else if (appList) shown.add(Control.SEARCH);
        if (split) shown.add(Control.SPLIT);
        if (extras) shown.add(Control.MORE);
        return shown;
    }
}
