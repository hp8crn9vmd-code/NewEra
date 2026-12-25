package com.newera.launcher.core;

import java.util.EnumSet;

/**
 * Which controls the dock offers. Home, the app list, the apps of the user and the time are always
 * there. The rest depends on the screen, so that the dock never repeats what the page shows.
 */
public final class DockPresentation {
    private DockPresentation() {}

    public enum Control { SEARCH, MAP, MUSIC, BACK, SPLIT, MORE, SETTINGS }

    /**
     * @param appOpen     an app covers the launcher
     * @param appList     the page with all apps is open
     * @param mapElsewhere a map app is chosen and is not the open app or in the dock already
     * @param musicFits   the music column can stand beside the app
     * @param extras      the host offers window layouts or notifications
     */
    public static EnumSet<Control> controls(boolean appOpen, boolean appList, boolean mapElsewhere,
                                            boolean musicFits, boolean split, boolean extras) {
        EnumSet<Control> shown = EnumSet.noneOf(Control.class);
        if (appOpen) {
            if (mapElsewhere) shown.add(Control.MAP);
            if (musicFits) shown.add(Control.MUSIC);
            shown.add(Control.BACK);
        } else {
            if (appList) shown.add(Control.SEARCH);
            shown.add(Control.SETTINGS);
        }
        if (split) shown.add(Control.SPLIT);
        if (extras) shown.add(Control.MORE);
        return shown;
    }
}
