package com.headswap.desk.component.api;

import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;

/** A temporary connection to the HeadSwap window that launched this Activity. Do not persist or forward it. */
public final class ProfileSession {
    private final IDesktopPanelSession remote;
    private final int capabilities;

    private ProfileSession(IDesktopPanelSession remote, int capabilities) {
        this.remote = remote;
        this.capabilities = capabilities;
    }

    /** Returns null on standalone launch, a malformed or incompatible envelope, or a missing/dead endpoint. */
    @SuppressWarnings("deprecation") // Read the two primitive values with strict type checks.
    public static ProfileSession from(Intent intent) {
        try {
            if (intent == null || !ProfileContract.ACTION.equals(intent.getAction())) return null;
            Bundle envelope = intent.getBundleExtra(ProfileContract.EXTRA_SESSION);
            if (envelope == null) return null;
            envelope.setClassLoader(null); // The envelope uses only framework primitive values and a Binder.
            IBinder binder = envelope.getBinder(ProfileContract.BINDER_KEY);
            if (binder == null || !binder.isBinderAlive() || !IDesktopPanelSession.DESCRIPTOR.equals(binder.getInterfaceDescriptor())) return null;
            return fromWire(envelope.get(ProfileContract.API_KEY), envelope.get(ProfileContract.CAPABILITIES_KEY),
                    IDesktopPanelSession.Stub.asInterface(binder));
        } catch (RemoteException | RuntimeException invalidEnvelope) {
            return null;
        }
    }

    static ProfileSession fromWire(Object major, Object flags, IDesktopPanelSession remote) {
        if (!Integer.valueOf(ProfileContract.API_MAJOR).equals(major) || !(flags instanceof Integer) || remote == null) return null;
        return new ProfileSession(remote, (int) flags);
    }

    public int getApiMajor() { return ProfileContract.API_MAJOR; }

    /** Raw mask advertised by the peer. Use supports() before exposing an operation. */
    public int getCapabilities() { return capabilities; }

    /** Only one implemented SDK capability may be requested. An advertised unknown, reserved or composite bit is insufficient. */
    public boolean supports(int capability) {
        boolean implemented = capability == ProfileContract.CAP_LAUNCH_APP || capability == ProfileContract.CAP_OPEN_CATALOG ||
                capability == ProfileContract.CAP_MEDIA || capability == ProfileContract.CAP_PROFILE_CHROME || capability == ProfileContract.CAP_NOTIFICATIONS || capability == ProfileContract.CAP_SPLIT || capability == ProfileContract.CAP_SPLIT_STATUS || capability == ProfileContract.CAP_EDGE_WORKSPACE || capability == ProfileContract.CAP_CATALOG_WORKSPACE ||
                capability == ProfileContract.CAP_APP_STATUS || capability == ProfileContract.CAP_CLOSE_APP ||
                capability == ProfileContract.CAP_VOICE_SEARCH;
        return implemented && (capabilities & capability) != 0;
    }

    public boolean canLaunchApps() { return supports(ProfileContract.CAP_LAUNCH_APP); }
    public boolean canOpenCatalog() { return supports(ProfileContract.CAP_OPEN_CATALOG); }
    public boolean canUseMicrophone() { return supports(ProfileContract.CAP_MICROPHONE_INPUT); }
    public boolean canUseVoiceChannel() { return supports(ProfileContract.CAP_VOICE_CHANNEL); }
    /** Count/status only. Call at most once per second while the native control is visible; false on pause. */
    public android.os.Bundle getNotificationStatus(boolean nativeEntryVisible) {
        if (!supports(ProfileContract.CAP_NOTIFICATIONS)) return null;
        try { return remote.getNotificationStatus(nativeEntryVisible); }
        catch (android.os.RemoteException | RuntimeException unavailable) { return null; }
    }
    public boolean openNotifications() {
        if (!supports(ProfileContract.CAP_NOTIFICATIONS)) return false;
        try { return remote.sendDashboardAction(ProfileContract.DASH_NOTIFICATIONS); }
        catch (android.os.RemoteException | RuntimeException unavailable) { return false; }
    }
    public boolean canUseMedia() { return supports(ProfileContract.CAP_MEDIA); }
    public boolean canUseProfileChrome() { return supports(ProfileContract.CAP_PROFILE_CHROME); }

    public boolean canUseSplit() { return canUseProfileChrome() && canLaunchApps() && supports(ProfileContract.CAP_SPLIT); }

    public boolean canReadSplitStatus() { return canUseSplit() && supports(ProfileContract.CAP_SPLIT_STATUS); }

    /** Edge layout uses the same verified split/launch authority, not a new privilege. */
    public boolean canUseEdgeWorkspace() {
        return canReadSplitStatus() && supports(ProfileContract.CAP_EDGE_WORKSPACE);
    }

    /** A true response means queued. Wait for matching revision and observed geometry before adopting it. */
    public boolean requestWorkspace(int edge, int dockThicknessPx, boolean targetVisible,
                                    boolean split, int dividerPermille, long revision) {
        if (!canUseEdgeWorkspace() || !ProfileContract.validWorkspace(edge, dockThicknessPx, split, dividerPermille, revision)) return false;
        try { return remote.requestWorkspace(edge, dockThicknessPx, targetVisible, split, dividerPermille, revision); }
        catch (RemoteException | RuntimeException unavailable) { return false; }
    }

    public boolean canUseCatalogWorkspace() {
        return canUseEdgeWorkspace() && supports(ProfileContract.CAP_CATALOG_WORKSPACE);
    }

    public boolean requestCatalogWorkspace(int edge, int dockThicknessPx, int appRatioPermille,
                                           boolean catalogFirst, long revision) {
        if (!canUseCatalogWorkspace() ||
                !ProfileContract.validWorkspace(edge, dockThicknessPx, false, appRatioPermille, revision)) return false;
        try { return remote.requestCatalogWorkspace(edge, dockThicknessPx, appRatioPermille, catalogFirst, revision); }
        catch (RemoteException | RuntimeException unavailable) { return false; }
    }

    public Bundle getWorkspaceStatus() {
        if (!canUseEdgeWorkspace()) return null;
        try { return remote.getWorkspaceStatus(); }
        catch (RemoteException | RuntimeException unavailable) { return null; }
    }

    /** Null means unavailable; a component is reported only when its task was observed in its owned window. */
    public Bundle getSplitStatus() {
        if (!canReadSplitStatus()) return null;
        try { return remote.getSplitStatus(); }
        catch (RemoteException | RuntimeException unavailable) { return null; }
    }

    /** Acceptance is not proof that a window was allocated. Call on a worker. */
    public boolean setSplitLayout(boolean enabled, int dividerPermille, int dockHeightPx) {
        if (!canUseSplit() || !ProfileContract.validSplitLayout(dividerPermille, dockHeightPx)) return false;
        try { return remote.setSplitLayout(enabled, dividerPermille, dockHeightPx); }
        catch (RemoteException | RuntimeException unavailable) { return false; }
    }

    /** Only explicit public launcher activities may be requested; the host revalidates the target. */
    public boolean requestLaunchInPane(int pane, String packageName, String activityName) {
        if (!canUseSplit() || !ProfileContract.validPane(pane) || packageName == null || packageName.trim().isEmpty() ||
                activityName == null || activityName.trim().isEmpty() || packageName.length() > 255 || activityName.length() > 512) return false;
        try { return remote.requestLaunchInPane(pane, packageName, activityName); }
        catch (RemoteException | RuntimeException unavailable) { return false; }
    }

    /** Reports this profile's full layout. Hiding the target reveals the profile without ending the target task.
     * Dock height is measured in this Activity's display pixels; 0 is allowed for auto-hide. Call on a worker. */
    public boolean setDashboardLayout(boolean musicVisible, boolean musicOnRight, boolean targetVisible, int dockHeightPx) {
        if (!canUseProfileChrome() || dockHeightPx < 0 || dockHeightPx > 4096) return false;
        try {
            return remote.setDashboardLayout(musicVisible, musicOnRight, targetVisible, dockHeightPx);
        } catch (RemoteException | RuntimeException unavailable) {
            return false;
        }
    }

    public boolean canReadAppStatus() { return canUseProfileChrome() && supports(ProfileContract.CAP_APP_STATUS); }

    /** APP_NONE, APP_OPENING or APP_OPEN; -1 if unknown. Call on a worker, at most once per second. */
    public int getAppStatus() {
        if (!canReadAppStatus()) return -1;
        try {
            return remote.getAppStatus();
        } catch (RemoteException | RuntimeException unavailable) {
            return -1;
        }
    }

    public boolean canVoiceSearch() { return canUseProfileChrome() && supports(ProfileContract.CAP_VOICE_SEARCH); }

    public boolean canCloseApp() { return canUseProfileChrome() && supports(ProfileContract.CAP_CLOSE_APP); }

    /**
     * Ends the app in front in this profile's app area; other open apps stay open. Call on a worker: it returns when
     * Android has answered. The package of the app if this profile opened it, "" for any other app, null if nothing
     * was closed.
     */
    public String closeApp() {
        if (!canCloseApp()) return null;
        try {
            return remote.closeApp();
        } catch (RemoteException | RuntimeException unavailable) {
            return null;
        }
    }

    /** Requests one host action for the active projection. Returns false for unsupported actions or an expired session. */
    public boolean sendDashboardAction(int action) {
        boolean allowed = action == ProfileContract.DASH_VOICE_SEARCH ? canVoiceSearch()
                : canUseProfileChrome() && (action == ProfileContract.DASH_BACK ||
                action == ProfileContract.DASH_NAVIGATION || action == ProfileContract.DASH_PHONE_TOGGLE);
        if (!allowed) return false;
        try {
            return remote.sendDashboardAction(action);
        } catch (RemoteException | RuntimeException unavailable) {
            return false;
        }
    }

    /** Returns null if no track is available or the music pane no longer has access. Call on a worker. */
    public ProfileNowPlaying getNowPlaying() {
        if (!canUseMedia()) return null;
        try {
            return ProfileNowPlaying.fromBundle(remote.getNowPlaying());
        } catch (RemoteException | RuntimeException unavailable) {
            return null;
        }
    }

    /** Request a supported transport action on the current local player. Call on a worker after a user click. */
    public boolean sendMediaCommand(int command) {
        if (!canUseMedia() || command != ProfileContract.MEDIA_PREVIOUS && command != ProfileContract.MEDIA_PLAY_PAUSE &&
                command != ProfileContract.MEDIA_NEXT) return false;
        try {
            return remote.sendMediaCommand(command);
        } catch (RemoteException | RuntimeException unavailable) {
            return false;
        }
    }

    /** Returns true if HeadSwap accepted the request for validation. The actual launch can still fail. */
    public boolean requestLaunch(ComponentName target) {
        if (!canLaunchApps() || target == null) return false;
        try {
            return remote.requestLaunch(target.getPackageName(), target.getClassName());
        } catch (RemoteException | RuntimeException unavailable) {
            return false;
        }
    }

    /** Ask the host to show its own application catalog. A rejected or expired session returns false. */
    public boolean openCatalog() {
        if (!canOpenCatalog()) return false;
        try {
            return remote.requestCatalog();
        } catch (RemoteException | RuntimeException unavailable) {
            return false;
        }
    }
}
