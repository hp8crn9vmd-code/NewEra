package com.newera.launcher.core;

/** An app as the launcher stores it: its flattened component, "package/class". */
public final class AppKey {
    private AppKey() {}

    /** Both parts are non-empty and contain no whitespace or separators. */
    public static boolean valid(String value) {
        if (value == null) return false;
        int slash = value.indexOf('/');
        if (slash <= 0 || slash != value.lastIndexOf('/') || slash == value.length() - 1) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c)) return false;
        }
        return true;
    }
}
