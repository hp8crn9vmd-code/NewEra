package com.newera.launcher.core;

import java.util.EnumSet;

/**
 * What the bar offers now. Home, Back and the cross always stand at the same places, so that the hand finds them
 * without looking; here is decided whether Back and the cross have something to do. The microphone, the phone, the open
 * apps and the time are always there.
 */
public final class DockPresentation {
    private DockPresentation() {}

    /** SEARCH types the name of an app. The bar shows it only without a microphone. */
    public enum Control { BACK, CLOSE, SEARCH, SPLIT, MORE }

    /**
     * @param appOpen an app covers the launcher
     * @param close   the host can close that app
     * @param appList the page with all apps is open
     * @param extras  the host offers window layouts or notifications
     */
    public static EnumSet<Control> controls(boolean appOpen, boolean close, boolean appList, boolean split, boolean extras) {
        EnumSet<Control> active = EnumSet.noneOf(Control.class);
        if (appOpen || appList) active.add(Control.BACK);
        if (appOpen && close) active.add(Control.CLOSE);
        if (appList && !appOpen) active.add(Control.SEARCH);
        if (split) active.add(Control.SPLIT);
        if (extras) active.add(Control.MORE);
        return active;
    }
}
