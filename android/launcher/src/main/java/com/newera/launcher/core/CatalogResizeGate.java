package com.newera.launcher.core;

/** A slider commits only a completed gesture in its original enabled configuration. */
public final class CatalogResizeGate {
    private boolean enabled, tracking;
    private int baseline = 500;

    public void configure(boolean enabled, int ratio) {
        this.enabled = enabled;
        baseline = Math.max(250, Math.min(750, ratio));
        tracking = false;
    }

    public int baseline() { return baseline; }

    public void start() { tracking = enabled; }

    public void cancel() { tracking = false; }

    /** True while a touch gesture owns the slider. */
    public boolean tracking() { return tracking; }

    /**
     * A value set without a touch gesture (accessibility action, keyboard or D-pad).
     * Commits only in an enabled configuration, never during a touch gesture, and only a
     * valid ratio that differs from the applied baseline. Returns -1 otherwise.
     */
    public int discrete(int ratio) {
        if (!enabled || tracking || ratio < 250 || ratio > 750 || ratio == baseline) return -1;
        return ratio;
    }

    public int finish(int ratio) {
        boolean valid = enabled && tracking;
        tracking = false;
        if (!valid || ratio < 250 || ratio > 750 || ratio == baseline) return -1;
        return ratio;
    }
}
