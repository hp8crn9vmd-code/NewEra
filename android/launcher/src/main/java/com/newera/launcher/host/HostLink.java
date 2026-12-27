package com.newera.launcher.host;

import android.content.ComponentName;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import com.newera.launcher.BuildConfig;
import com.newera.launcher.core.SessionEpoch;
import com.newera.launcher.core.HostCommandQueue;
import com.newera.launcher.core.HostCallTiming;

import com.headswap.desk.component.api.ProfileContract;
import com.headswap.desk.component.api.ProfileSession;

import java.util.function.Consumer;

/**
 * Owns the temporary NewEra session. Every Binder call runs on one worker thread
 * in order; results are delivered on the main thread only while the same generation is live,
 * so answers from a previous USB session or a stopped Activity are dropped.
 */
public final class HostLink {
    private final HostCommandQueue worker = new HostCommandQueue();
    private final HostCallTiming timing = new HostCallTiming(android.os.SystemClock::elapsedRealtime);

    /** Local aggregate measurements; never includes commands, app identities or payloads. */
    public HostCallTiming.Snapshot timingSnapshot() { return timing.snapshot(); }
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SessionEpoch<ProfileSession> lifecycle = new SessionEpoch<>();

    /** Replaces the session (null on standalone launch) and invalidates pending results. */
    public int attach(ProfileSession next) {
        int generation = lifecycle.attach(next);
        worker.discardStale();
        return generation;
    }

    /** Invalidates pending results without dropping the session, e.g. on onStop. */
    public int invalidate() {
        int generation = lifecycle.invalidate();
        worker.discardStale();
        logDebugTiming("invalidate", true);
        return generation;
    }

    public int generation() { return lifecycle.snapshot().generation(); }
    public boolean connected() { return lifecycle.snapshot().session() != null; }

    public boolean canLaunch() { ProfileSession s = lifecycle.snapshot().session(); return s != null && s.canLaunchApps(); }
    public boolean canChrome() { ProfileSession s = lifecycle.snapshot().session(); return s != null && s.canUseProfileChrome(); }
    public boolean canSplit() { ProfileSession s = lifecycle.snapshot().session(); return s != null && s.canReadSplitStatus(); }
    public boolean canEdgeWorkspace() { ProfileSession s = lifecycle.snapshot().session(); return s != null && s.canUseEdgeWorkspace(); }

    public void requestWorkspace(int edge, int thickness, boolean visible, boolean split, int ratio, long revision, Consumer<Boolean> done) {
        call(s -> s.requestWorkspace(edge, thickness, visible, split, ratio, revision), false, done);
    }

    public boolean canCatalogWorkspace() {
        ProfileSession s = lifecycle.snapshot().session();
        return s != null && s.canUseCatalogWorkspace();
    }

    public void requestCatalogWorkspace(int edge, int thickness, int ratio, boolean leading,
                                        long revision, Consumer<Boolean> done) {
        call(s -> s.requestCatalogWorkspace(edge, thickness, ratio, leading, revision), false, done);
    }

    public void workspaceStatus(Consumer<Bundle> done) { call(ProfileSession::getWorkspaceStatus, null, done); }

    public boolean canNotifications() {
        ProfileSession s = lifecycle.snapshot().session(); return s != null && s.supports(ProfileContract.CAP_NOTIFICATIONS);
    }

    /** The host could also keep a column for music free beside the app. This launcher has none. */
    public void setLayout(boolean target, int dockPx, Consumer<Boolean> done) {
        call(s -> s.setDashboardLayout(false, false, target, dockPx), false, done);
    }

    public void launch(ComponentName component, Consumer<Boolean> done) {
        call(s -> s.requestLaunch(component), false, done);
    }

    public boolean canAppStatus() { ProfileSession s = lifecycle.snapshot().session(); return s != null && s.canReadAppStatus(); }
    public void appStatus(Consumer<Integer> done) { call(ProfileSession::getAppStatus, -1, done); }

    public boolean canCloseApp() { ProfileSession s = lifecycle.snapshot().session(); return s != null && s.canCloseApp(); }
    /** The answer is the package that was closed, "" for an app that this launcher did not open, null for a failure. */
    public void closeApp(Consumer<String> done) { call(ProfileSession::closeApp, null, done); }

    public void setSplitLayout(boolean enabled, int dividerPermille, int dockPx, Consumer<Boolean> done) {
        call(s -> s.setSplitLayout(enabled, dividerPermille, dockPx), false, done);
    }

    public void splitStatus(Consumer<Bundle> done) { call(ProfileSession::getSplitStatus, null, done); }

    public void launchInPane(int pane, ComponentName component, Consumer<Boolean> done) {
        call(s -> component != null && s.requestLaunchInPane(pane, component.getPackageName(), component.getClassName()), false, done);
    }

    public void back(Consumer<Boolean> done) { call(s -> s.sendDashboardAction(ProfileContract.DASH_BACK), false, done); }
    public boolean canVoiceSearch() { ProfileSession s = lifecycle.snapshot().session(); return s != null && s.canVoiceSearch(); }
    public void voiceSearch(Consumer<Boolean> done) { call(s -> s.sendDashboardAction(ProfileContract.DASH_VOICE_SEARCH), false, done); }
    public void notificationStatus(boolean visible, Consumer<Bundle> done) {
        call(s -> s.getNotificationStatus(visible), null, done);
    }
    public void openNotifications(Consumer<Boolean> done) { call(ProfileSession::openNotifications, false, done); }

    private interface Call<T> { T run(ProfileSession session); }

    private <T> void call(Call<T> call, T fallback, Consumer<T> done) {
        final var captured = lifecycle.snapshot();
        if (captured.closed()) return;
        final ProfileSession current = captured.session();
        if (current == null) {
            if (done != null) main.post(() -> {
                if (lifecycle.isCurrent(captured)) done.accept(fallback);
            });
            return;
        }
        long submittedAt = timing.submitted();
        boolean admitted = worker.submit(() -> lifecycle.isCurrent(captured), () -> {
            if (!lifecycle.isCurrent(captured)) return;
            T result;
            long startedAt = timing.started();
            boolean exception = false;
            try { result = call.run(current); }
            catch (RuntimeException failed) { exception = true; result = fallback; }
            finally { reportTiming(submittedAt, startedAt, exception); }
            final T value = result;
            if (done != null) main.post(() -> {
                if (lifecycle.isCurrent(captured)) done.accept(value);
            });
        }, false);
        if (!admitted && lifecycle.isCurrent(captured)) {
            timing.rejected();
            android.util.Log.w("NewEraHostLink", "Host queue unavailable; request not admitted");
            if (done != null) main.post(() -> {
                if (lifecycle.isCurrent(captured)) done.accept(fallback);
            });
        }
    }

    /** Tells the host the native notification entry is hidden. Sent even after invalidate(). */
    public void hideNotificationEntry() {
        final ProfileSession current = lifecycle.snapshot().session();
        if (current == null || !current.supports(ProfileContract.CAP_NOTIFICATIONS)) return;
        long submittedAt = timing.submitted();
        boolean admitted = worker.submit(() -> !lifecycle.snapshot().closed(), () -> {
            long startedAt = timing.started();
            boolean exception = false;
            try { current.getNotificationStatus(false); }
            catch (RuntimeException ignored) { exception = true; }
            finally { reportTiming(submittedAt, startedAt, exception); }
        }, true);
        if (!admitted && !lifecycle.snapshot().closed()) {
            timing.rejected();
            android.util.Log.w("NewEraHostLink", "Notification cleanup queue full; request not admitted");
        }
    }

    private void reportTiming(long submittedAt, long startedAt, boolean exception) {
        var sample = timing.finished(submittedAt, startedAt, exception);
        if (sample.warn()) android.util.Log.w("NewEraHostLink",
                "Slow host call: queueMs=" + sample.waitMs() + "; executionMs=" + sample.executionMs());
        logDebugTiming("completion", false);
    }

    /** Debug builds only. Sparse cumulative snapshots allow paired QA to collect evidence. */
    private void logDebugTiming(String event, boolean boundary) {
        if (!BuildConfig.DEBUG) return;
        var snapshot = timing.snapshot();
        if (snapshot.completed() == 0) return;
        if (boundary || snapshot.completed() == 1 || snapshot.completed() % 16 == 0) {
            android.util.Log.i("NewEraHostTiming", event + "; " + snapshot.diagnosticLine()
                    + "; pending=" + worker.pending());
        }
    }

    public void close() {
        lifecycle.close();
        worker.close();
        logDebugTiming("close", true);
        main.removeCallbacksAndMessages(null);
    }
}
