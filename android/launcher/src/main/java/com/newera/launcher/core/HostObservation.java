package com.newera.launcher.core;

/** Local host-layout observation, never a physical transport or vehicle-link claim. */
public enum HostObservation {
    INACTIVE, STANDALONE, UNSUPPORTED, WAITING, ACCEPTED, UNCONFIRMED;

    public static HostObservation classify(boolean started, boolean envelopePresent,
                                           boolean projectedDisplay, boolean chromeSupported) {
        if (!started) return INACTIVE;
        if (!envelopePresent || !projectedDisplay) return STANDALONE;
        if (!chromeSupported) return UNSUPPORTED;
        return WAITING;
    }
}
