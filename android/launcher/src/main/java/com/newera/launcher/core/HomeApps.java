package com.newera.launcher.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The apps card of Home: what the driver opened last, without the apps that the page already shows elsewhere. */
public final class HomeApps {
    private HomeApps() {}

    /** How many opened apps are remembered. More than fit, because some are in the dock. */
    public static final int REMEMBERED = 16;
    public static final int SHOWN = 8;

    /**
     * @param recent   opened apps, the latest first
     * @param starters apps to begin with, before there is a history
     * @param elsewhere apps with their own card or a place in the dock
     */
    public static List<String> pick(List<String> recent, List<String> starters, Collection<String> elsewhere, Set<String> installed) {
        Set<String> picked = new LinkedHashSet<>(recent);
        picked.addAll(starters);
        picked.removeIf(app -> elsewhere.contains(app) || !installed.contains(app));
        return List.copyOf(new ArrayList<>(picked).subList(0, Math.min(picked.size(), SHOWN)));
    }

    /** The history after an app was opened. */
    public static List<String> opened(List<String> recent, String app) {
        List<String> next = new ArrayList<>(recent);
        next.remove(app);
        next.add(0, app);
        return List.copyOf(next.subList(0, Math.min(next.size(), REMEMBERED)));
    }
}
