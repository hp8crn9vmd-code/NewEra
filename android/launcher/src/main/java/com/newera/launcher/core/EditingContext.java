package com.newera.launcher.core;

/**
 * Safe editing context. The launcher and the shared SDK have no driving-state source,
 * so the state is UNKNOWN, and unknown is never treated as verified parked. On the car screen
 * the editor needs the driver's explicit statement each time; on the phone it needs none,
 * because the phone screen is outside the projected driving view.
 */
public final class EditingContext {
    private EditingContext() {}

    /** VERIFIED_PARKED and MOVING are reserved for a future verified source; nothing produces them now. */
    public enum DrivingState { UNKNOWN, VERIFIED_PARKED, MOVING }
    public enum Surface { CAR_SCREEN, PHONE }
    public enum Decision { ALLOW, CONFIRM_PARKED, BLOCK }

    /** The only state available today. */
    public static DrivingState current() { return DrivingState.UNKNOWN; }

    public static Decision decide(Surface surface, DrivingState state) {
        if (surface == Surface.PHONE) return Decision.ALLOW;
        return switch (state) {
            case VERIFIED_PARKED -> Decision.ALLOW;
            case MOVING -> Decision.BLOCK;
            case UNKNOWN -> Decision.CONFIRM_PARKED;
        };
    }
}
