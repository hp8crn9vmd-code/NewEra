package com.headswap.desk.component.api;

import android.os.Bundle;

/** Local development API v1. True means the host accepted a request for validation on its active panel. */
interface IDesktopPanelSession {
    boolean requestLaunch(String packageName, String activityName) = 0;
    boolean requestCatalog() = 1;
    Bundle getNowPlaying() = 2;
    boolean sendMediaCommand(int command) = 3;
    boolean setDashboardLayout(boolean musicVisible, boolean musicOnRight, boolean targetVisible, int dockHeightPx) = 4;
    boolean sendDashboardAction(int action) = 5;
    /** Optional CAP_NOTIFICATIONS: refresh a visible native entry; result contains count/status only. */
    Bundle getNotificationStatus(boolean nativeEntryVisible) = 6;
    /** Optional CAP_SPLIT. Existing transaction IDs remain unchanged. */
    boolean setSplitLayout(boolean enabled, int dividerPermille, int dockHeightPx) = 7;
    boolean requestLaunchInPane(int pane, String packageName, String activityName) = 8;
    /** Optional CAP_SPLIT_STATUS: observations of this session's owned windows only. */
    Bundle getSplitStatus() = 9;
    /** Optional edge-aware workspace. Acceptance is queued, not evidence of application. */
    boolean requestWorkspace(int edge, int dockThicknessPx, boolean targetVisible, boolean split, int dividerPermille, long revision) = 10;
    /** Only observed bounds for the current authorized workspace, or null. */
    Bundle getWorkspaceStatus() = 11;
    /** Optional CAP_CATALOG_WORKSPACE. Keeps the existing app task and reserves adjacent launcher space. */
    boolean requestCatalogWorkspace(int edge, int dockThicknessPx, int appRatioPermille, boolean catalogFirst, long revision) = 12;
    /** Optional CAP_APP_STATUS: APP_NONE, APP_OPENING or APP_OPEN for this session's app area; -1 is unknown. */
    int getAppStatus() = 100;
    /** Optional CAP_CLOSE_APP: ends the app in front in this session's app area and waits for the answer. Its package
     * if this panel opened it, "" for any other app, null if nothing was closed. */
    @nullable String closeApp() = 101;
}
