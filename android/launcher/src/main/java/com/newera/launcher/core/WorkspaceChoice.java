package com.newera.launcher.core;

/** An open workspace dialog belongs to one stable UI and session snapshot. */
public record WorkspaceChoice(int session, long workspaceTicket, int splitOperation,
                              long epoch, int width, int height, int page) {
    public boolean matches(WorkspaceChoice current) { return equals(current); }
}
