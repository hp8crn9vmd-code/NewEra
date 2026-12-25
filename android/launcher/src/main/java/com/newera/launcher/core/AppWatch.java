package com.newera.launcher.core;

/** Follows the app area of the host while an app is open: the app may close by itself, by Back, or fail to open. */
public final class AppWatch {
    public static final int NONE = 0;
    /** A launch is only queued when the host accepts it, so one empty answer may be older than the tap. */
    private static final int EMPTY_ANSWERS = 2;
    private int empty;

    public void restart() { empty = 0; }

    /** True once the app area is empty for certain. Any other or unknown answer keeps the app. */
    public boolean closed(int status) {
        empty = status == NONE ? empty + 1 : 0;
        if (empty < EMPTY_ANSWERS) return false;
        empty = 0;
        return true;
    }
}
