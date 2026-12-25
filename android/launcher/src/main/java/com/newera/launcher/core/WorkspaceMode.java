package com.newera.launcher.core;

import java.util.Objects;

/**
 * Names for the six plan modes, derived only from state the launcher has observed or
 * rendered. It adds no capability: a mode is reported only when the existing composition
 * produces it, and availability says why the others cannot be shown now.
 *
 * <ul>
 *   <li>MINIMAL: the launcher home with no application placed (interpretation; see preflight).</li>
 *   <li>FULL_APP: one placed application in the whole content area.</li>
 *   <li>DUAL_APPS: a host split pair whose apps and ratio the launcher observed.</li>
 *   <li>APP_CATALOG: a placed application beside the catalog at host-confirmed bounds.</li>
 *   <li>APP_WIDGETS: a placed application beside the music widget column.</li>
 *   <li>CUSTOM: a user-saved workspace ({@link SavedWorkspaces}) restored by {@link WorkspaceRestore}.
 *   Once restored it presents as its underlying mode, so it is never the observed mode.</li>
 * </ul>
 */
public enum WorkspaceMode {
    MINIMAL, FULL_APP, DUAL_APPS, APP_CATALOG, APP_WIDGETS, CUSTOM;

    public enum Availability { AVAILABLE, HOST_UNSUPPORTED, VIEWPORT_TOO_SMALL, NEEDS_APP }

    /**
     * The mode now presented, or null while a split or catalog transition is unconfirmed:
     * a requested layout is never reported as the current mode.
     */
    public static WorkspaceMode observed(boolean appPlaced, boolean splitRequested, boolean splitConfirmed,
                                         WorkspaceRenderPlan.Kind rendered) {
        Objects.requireNonNull(rendered);
        if (splitRequested) return splitConfirmed ? DUAL_APPS : null;
        if (rendered == WorkspaceRenderPlan.Kind.CATALOG) return appPlaced ? APP_CATALOG : null;
        if (!appPlaced) return MINIMAL;
        if (rendered == WorkspaceRenderPlan.Kind.MUSIC_LEFT || rendered == WorkspaceRenderPlan.Kind.MUSIC_RIGHT)
            return APP_WIDGETS;
        return FULL_APP;
    }

    /** Whether this mode can be entered now with the host capabilities and measured viewport. */
    public Availability availability(boolean appPlaced, boolean hostSplit, boolean hostCatalog, boolean viewportMusic) {
        switch (this) {
            case MINIMAL: return Availability.AVAILABLE;
            case FULL_APP: return appPlaced ? Availability.AVAILABLE : Availability.NEEDS_APP;
            case DUAL_APPS: return hostSplit ? Availability.AVAILABLE : Availability.HOST_UNSUPPORTED;
            case APP_CATALOG:
                if (!hostCatalog) return Availability.HOST_UNSUPPORTED;
                return appPlaced ? Availability.AVAILABLE : Availability.NEEDS_APP;
            case APP_WIDGETS:
                if (!viewportMusic) return Availability.VIEWPORT_TOO_SMALL;
                return appPlaced ? Availability.AVAILABLE : Availability.NEEDS_APP;
            // Any presented mode can be saved; each restore step checks host support itself.
            default: return Availability.AVAILABLE;
        }
    }
}
