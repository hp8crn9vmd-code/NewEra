package com.newera.launcher.core;

import java.util.Objects;

/**
 * Restores a saved workspace one observed step at a time (). Each step is issued once,
 * and the next is decided only from observed launcher and host state. A step that was issued
 * and is no longer pending without reaching its target fails the restore instead of retrying.
 */
public final class WorkspaceRestore {
    public enum Action { WAIT, SET_EDGE, EXIT_SPLIT, CLOSE_CATALOG, SHOW_HOME, LAUNCH_FIRST, OPEN_CATALOG, REQUEST_SPLIT, DONE, FAIL }

    /** What the launcher has observed. Component strings are flattened names; null when absent. */
    public record Observed(boolean busy, boolean edgeSupported, boolean splitSupported, boolean catalogSupported,
                           int appliedEdge, boolean edgePending, boolean appPlaced, String current, boolean launchPending,
                           boolean splitRequested, boolean splitConfirmed, String second, int splitRatio,
                           boolean catalogRequested, boolean catalogApplied) {}

    private final SavedWorkspaces.Workspace target;
    private boolean edgeIssued, exitSplitIssued, closeCatalogIssued, homeIssued, launchIssued, catalogIssued, splitIssued;

    public WorkspaceRestore(SavedWorkspaces.Workspace target) { this.target = Objects.requireNonNull(target); }

    public SavedWorkspaces.Workspace target() { return target; }

    public Action next(Observed o) {
        if (o.busy()) return Action.WAIT;
        // 1. Dock edge.
        if (o.appliedEdge() != target.edge()) {
            if (target.edge() >= 0 && !o.edgeSupported()) return Action.FAIL;
            if (o.splitRequested()) return exitSplit();
            if (!edgeIssued) { edgeIssued = true; return Action.SET_EDGE; }
            return o.edgePending() ? Action.WAIT : Action.FAIL;
        }
        if (edgeIssued && o.edgePending()) return Action.WAIT;
        switch (target.mode()) {
            case MINIMAL:
                if (o.splitRequested()) return exitSplit();
                if (o.appPlaced() || o.catalogRequested()) {
                    if (homeIssued) return Action.FAIL;
                    homeIssued = true;
                    return Action.SHOW_HOME;
                }
                return Action.DONE;
            case DUAL_APPS:
                if (!o.splitSupported()) return Action.FAIL;
                if (o.splitConfirmed() && target.first().equals(o.current()) && target.second().equals(o.second())
                        && o.splitRatio() == target.ratio()) return Action.DONE;
                if (!splitIssued) {
                    if (o.splitRequested()) return exitSplit();
                    splitIssued = true;
                    return Action.REQUEST_SPLIT;
                }
                return o.splitRequested() && !o.splitConfirmed() ? Action.WAIT : Action.FAIL;
            default:
                break;
        }
        // Single-application modes.
        if (o.splitRequested()) return exitSplit();
        boolean placed = o.appPlaced() && !o.launchPending() && target.first().equals(o.current());
        if (!placed) {
            if (o.launchPending()) return Action.WAIT;
            if (target.mode() != WorkspaceMode.APP_CATALOG && o.catalogRequested()) return closeCatalog();
            if (launchIssued) return Action.FAIL;
            launchIssued = true;
            return Action.LAUNCH_FIRST;
        }
        if (target.mode() == WorkspaceMode.APP_CATALOG) {
            if (!o.catalogSupported()) return Action.FAIL;
            if (o.catalogApplied()) return Action.DONE;
            if (!catalogIssued) { catalogIssued = true; return Action.OPEN_CATALOG; }
            return o.catalogRequested() ? Action.WAIT : Action.FAIL;
        }
        if (o.catalogRequested()) return closeCatalog();
        return Action.DONE;
    }

    private Action exitSplit() {
        if (exitSplitIssued) return Action.FAIL;
        exitSplitIssued = true;
        return Action.EXIT_SPLIT;
    }

    private Action closeCatalog() {
        if (closeCatalogIssued) return Action.FAIL;
        closeCatalogIssued = true;
        return Action.CLOSE_CATALOG;
    }
}
