package com.newera.launcher.apps;

import android.content.ComponentName;

/** One launchable activity. Icons are loaded separately through {@link IconCache}. */
public final class AppEntry {
    public final ComponentName component;
    public final String label;
    public final String key;

    public AppEntry(ComponentName component, String label) {
        this.component = component;
        this.label = label;
        this.key = component.flattenToString();
    }

    @Override public String toString() { return label; }
}
