package com.newera.launcher.core;

/**
 * Decides when to open the navigation app automatically: at most once per host session,
 * only after the host accepted a layout while the launcher is visible, and never after the
 * user has already chosen something. Follows the SDK guidance not to loop on rejection.
 */
public final class AutoLaunchGate {
    private int session = -1;
    private boolean armed;

    /** Called when a new host session starts. */
    public void arm(int sessionId, boolean enabled, boolean hasTarget) {
        session = sessionId;
        armed = enabled && hasTarget;
    }

    /** The user pressed Home, opened an app or otherwise acted: never override that choice. */
    public void cancel() { armed = false; }

    /** Returns true exactly once, when the launch should be sent. */
    public boolean shouldFire(int sessionId, boolean layoutAccepted, boolean resumed) {
        if (!armed || sessionId != session || !layoutAccepted || !resumed) return false;
        armed = false;
        return true;
    }

    public boolean isArmed() { return armed; }
}
