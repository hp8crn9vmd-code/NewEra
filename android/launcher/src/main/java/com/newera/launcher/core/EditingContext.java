package com.newera.launcher.core;

/** Neither the launcher nor the shared SDK knows whether the car moves. Unknown is never treated as parked. */
public final class EditingContext {
    private EditingContext() {}

    /** VERIFIED_PARKED and MOVING are reserved for a future verified source; nothing produces them now. */
    public enum DrivingState { UNKNOWN, VERIFIED_PARKED, MOVING }

    /** The only state available today. */
    public static DrivingState current() { return DrivingState.UNKNOWN; }
}
