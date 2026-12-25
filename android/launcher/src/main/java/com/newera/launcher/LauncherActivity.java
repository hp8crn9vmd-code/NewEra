package com.newera.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import com.headswap.desk.component.api.ProfileContract;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.newera.launcher.apps.AppCatalog;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.AutoLaunchGate;
import com.newera.launcher.core.CatalogIndex;
import com.newera.launcher.core.SavedPairs;
import com.newera.launcher.core.SavedWorkspaces;
import com.newera.launcher.core.WorkspaceRestore;
import com.newera.launcher.core.LaunchRequestGate;
import com.newera.launcher.core.ClockText;
import com.newera.launcher.core.AdaptiveWorkspace;
import com.newera.launcher.core.DockPresentation;
import com.newera.launcher.core.EditingContext;
import com.newera.launcher.core.HomeApps;
import com.newera.launcher.core.InterfaceScale;
import com.newera.launcher.core.WorkspaceConfirmation;
import com.newera.launcher.core.WorkspaceChoice;
import com.newera.launcher.core.WorkspaceMode;
import com.newera.launcher.core.WorkspaceRenderPlan;
import com.newera.launcher.core.CatalogConfirmation;
import com.newera.launcher.core.CatalogDrag;
import android.view.MotionEvent;
import com.newera.launcher.core.DashboardGeometry;
import com.newera.launcher.core.Favorites;
import com.newera.launcher.core.SplitResumePolicy;
import com.newera.launcher.host.HostLink;
import com.newera.launcher.settings.Prefs;
import com.newera.launcher.settings.Weather;
import com.newera.launcher.ui.AppDrawer;
import com.newera.launcher.ui.DockBar;
import com.newera.launcher.ui.HomePage;
import com.newera.launcher.ui.SettingsPanel;
import com.newera.launcher.ui.MusicCard;
import com.newera.launcher.ui.Ui;
import com.newera.launcher.ui.WidgetEditor;
import com.headswap.desk.component.api.ProfileSession;

import java.util.ArrayList;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The car-screen desktop. NewEra opens this Activity on the head-unit display and
 * draws the live app window over the area this class leaves free (see DashboardGeometry).
 * Everything else on screen belongs to this Activity.
 */
public final class LauncherActivity extends Activity implements DockBar.Actions,
        HomePage.Actions, SharedPreferences.OnSharedPreferenceChangeListener {
    private enum Page { HOME, APPS, SETTINGS }

    private static final long LAYOUT_RETRY_MS = 650, MEDIA_POLL_MS = 1500, NOTIFICATION_POLL_MS = 1000,
            WEATHER_REFRESH_MS = 30 * 60 * 1000L;
    private static final int LAYOUT_ATTEMPTS = 8;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final com.newera.launcher.core.LatestCatalogWork catalogWork = new com.newera.launcher.core.LatestCatalogWork();
    private final com.newera.launcher.core.CatalogLabelCache catalogLabels = new com.newera.launcher.core.CatalogLabelCache(256,120000L);
    private final ExecutorService weatherWorker = Executors.newSingleThreadExecutor();
    private final Handler weatherMain = new Handler(Looper.getMainLooper());
    private final com.newera.launcher.core.WeatherWork weatherWork = new com.newera.launcher.core.WeatherWork();
    private boolean weatherDemand;
    private long weatherFresh;
    private final HostLink host = new HostLink();
    private final AutoLaunchGate autoLaunch = new AutoLaunchGate();
    private final LaunchRequestGate<ComponentName> launchRequests = new LaunchRequestGate<>();
    private final com.newera.launcher.core.WaitingTap<ComponentName> waitingTap = new com.newera.launcher.core.WaitingTap<>();
    private final com.newera.launcher.core.AppWatch appWatch = new com.newera.launcher.core.AppWatch();
    private final Runnable appPoll = this::readAppStatus;
    private static final long APP_POLL_MS = 1000L;
    private final com.newera.launcher.core.BackFallbackGate backFallback = new com.newera.launcher.core.BackFallbackGate();
    private final Runnable layoutRetry = this::publishLayout, mediaPoll = this::readMedia,
            notificationPoll = this::readNotifications, weatherRefresh = this::refreshWeather;

    private Prefs prefs;
    private IconCache icons;
    private LinearLayout root, workspace;
    private FrameLayout mainArea;
    private MusicCard side;
    private HomePage home;
    private AppDrawer drawer;
    private SettingsPanel settings;
    private DockBar dock;
    private TextView status;
    private TextView divider;
    private boolean dividerHorizontal;
    private CatalogDrag.Gesture catalogGesture;

    /** Density of the display. The launcher itself may draw larger ({@link InterfaceScale}), the host measures in this one. */
    private float hostDensity = 1f;
    private List<String> starters = List.of();
    private CatalogIndex<AppEntry> catalog = CatalogIndex.of(List.of(), app -> app.key);
    private Page page = Page.HOME;
    private boolean started, resumed, ready, target;
    private ComponentName current;
    private ComponentName second;
    private boolean splitRequested, splitPending, splitConfirmed;
    private boolean appsLoaded, restoreEligible, resetInterruptedSplit;
    private long verificationDeadline, lastResumeWrite, lastObservation;
    private final Runnable splitPoll = this::readSplitStatus;
    private int splitOperation;
    private boolean restoringSplit;
    /** Set by a user pair choice; cleared on reset and consumed by the first exact observation. */
    private boolean saveConfirmedPair;
    private static final String SPLIT_LOG = "NewEraLauncher";
    private void splitTrace(String event) { android.util.Log.i(SPLIT_LOG, event); }
    /** Connection changes only when NewEra hands over a new session; session also changes on every stop. */
    private int connection, session, attempts, layoutRevision, dockPx;
    private boolean viewportMusic;
    private long mediaRevision, mediaPollSequence;
    private final com.newera.launcher.core.PollGate notificationGate = new com.newera.launcher.core.PollGate();
    private com.newera.launcher.core.HostObservation hostObservation = com.newera.launcher.core.HostObservation.INACTIVE;
    private int viewportWidth, viewportHeight;
    private int desiredEdge = -1, appliedEdge = -1, appliedEdgePx;
    private long workspaceTicket, lastWireRevision, choiceEpoch;
    private boolean placementUserRequested;
    private boolean catalogRequested;
    private int catalogRatio = 650;
    private CatalogConfirmation.Applied catalogApplied;
    private WorkspaceRenderPlan renderedWorkspace;
    private WorkspaceMode observedMode;
    /** Connectivity widget: the default network's class and validation, while started. */
    private android.net.ConnectivityManager.NetworkCallback networkCallback;
    /** Native widgets: hosted on this display while started, bound only from the phone. */
    private android.appwidget.AppWidgetHost widgetHost;
    private final java.util.Map<Integer, android.appwidget.AppWidgetHostView> nativeViews = new java.util.HashMap<>();
    private boolean widgetHostListening;
    /** Custom Workspace restore in progress, owned by one session; null when idle. */
    private WorkspaceRestore workspaceRestore;
    private int restoreSession;
    private long restoreDeadline;
    private boolean restoreActing;
    private final Runnable restoreTick = this::advanceWorkspaceRestore;

    private final BroadcastReceiver clockTick = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { updateClock(); }
    };

    private final BroadcastReceiver catalogChanges=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            catalogLabels.clear();
            if (icons != null && intent.getData() != null) {
                icons.invalidatePackage(intent.getData().getSchemeSpecificPart());
            }
        }
    };

    // ---------------------------------------------------------------- lifecycle

    @Override protected void attachBaseContext(Context base) {
        var screen = base.getResources().getConfiguration();
        hostDensity = base.getResources().getDisplayMetrics().density;
        super.attachBaseContext(com.newera.launcher.ui.EnglishUi.wrap(base,
                InterfaceScale.factor(screen.screenWidthDp, screen.screenHeightDp)));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setDecorFitsSystemWindows(false);
        prefs = new Prefs(this);
        Ui.setPalette(prefs.palette());
        Ui.applyWindow(getWindow());
        applyMotion(false);
        icons = new IconCache(this);
        if (state != null) {
            page = Page.values()[Math.max(0, Math.min(Page.values().length - 1, state.getInt("page")))];
            target = state.getBoolean("target");
            current = ComponentName.unflattenFromString(String.valueOf(state.getString("current")));
            second = ComponentName.unflattenFromString(String.valueOf(state.getString("second")));
            splitRequested = state.getBoolean("split_requested") && current != null && second != null;
            resetInterruptedSplit = state.getBoolean("split_interrupted");
        }
        buildViews();
        connection = session = host.attach(ProfileSession.from(getIntent()));
        desiredEdge = host.canEdgeWorkspace() ? prefs.dockEdge() : -1;
        if (!host.canSplit()) { splitRequested = false; second = null; resetInterruptedSplit = false; }
        if (resetInterruptedSplit) { splitRequested = false; second = null; target = false; }
        arrange();
        // A recreated Activity (rotation, density change) keeps the user's choice; only a fresh
        // session may open the navigation app on its own.
        restoreEligible = state == null;
        autoLaunch.arm(connection, state == null && prefs.autoMap(), prefs.navigationApp() != null);
        prefs.raw().registerOnSharedPreferenceChangeListener(this);
        IntentFilter packages=new IntentFilter();
        packages.addAction(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_REPLACED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addDataScheme("package");
        registerReceiver(catalogChanges,packages,Context.RECEIVER_EXPORTED);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("page", page.ordinal());
        state.putBoolean("target", target);
        if (current != null) state.putString("current", current.flattenToString());
        if (second != null) state.putString("second", second.flattenToString());
        state.putBoolean("split_requested", splitRequested && !splitPending);
        state.putBoolean("split_interrupted", resetInterruptedSplit || splitPending);
    }

    @Override protected void onNewIntent(Intent intent) {
        invalidateNotifications();
        invalidateMedia();
        invalidateSingleLaunch();
        cancelCatalogGesture();
        drawer.cancelCatalogResize();
        super.onNewIntent(intent);
        setIntent(intent);
        connection = session = host.attach(ProfileSession.from(intent));
        workspaceTicket++;
        desiredEdge = host.canEdgeWorkspace() ? prefs.dockEdge() : -1;
        appliedEdge = -1;
        appliedEdgePx = 0;
        placementUserRequested = false;
        catalogRequested = false;
        catalogApplied = null;
        target = false;
        current = null;
        second = null;
        splitRequested = false;
        splitPending = false;
        splitConfirmed = false;
        restoringSplit = false;
        lastObservation = 0L;
        resetInterruptedSplit = false;
        restoreEligible = true;
        splitOperation++;
        ready = false;
        refreshSplitControl();
        autoLaunch.arm(connection, prefs.autoMap(), prefs.navigationApp() != null);
        if (started) startSession();
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        icons.foreground(true);
        watchPhoneNetwork();
        startNativeWidgets();
        WindowInsetsController bars = getWindow().getInsetsController();
        if (bars != null) {
            bars.hide(WindowInsets.Type.systemBars());
            bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
        IntentFilter clockEvents = new IntentFilter(Intent.ACTION_TIME_TICK);
        clockEvents.addAction(Intent.ACTION_TIME_CHANGED);
        clockEvents.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(clockTick, clockEvents);
        updateClock();
        startSession();
        syncWeather();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        applyMotion(true);
        readNotifications();
        maybeAutoLaunch();
    }

    @Override protected void onPause() {
        backFallback.invalidate();
        choiceEpoch++;
        cancelCatalogGesture();
        drawer.cancelCatalogResize();
        resumed = false;
        invalidateNotifications();
        host.hideNotificationEntry();
        drawer.dismissSearchInput();
        super.onPause();
    }

    @Override protected void onStop() {
        stopPhoneNetwork();
        stopNativeWidgets();
        cancelWorkspaceRestore();
        invalidateNotifications();
        invalidateMedia();
        invalidateSingleLaunch();
        cancelCatalogGesture();
        started = false;
        catalogWork.discardPending();
        syncWeather();
        icons.foreground(false);
        setHostObservation(com.newera.launcher.core.HostObservation.INACTIVE);
        workspaceTicket++;
        ready = false;
        splitOperation++;
        // The same Binder session can outlive a temporary Activity stop. Keep a completed
        // pair as a candidate, but require fresh observations after returning.
        if (splitPending) {
            resetInterruptedSplit = true;
            splitRequested = false;
            second = null;
            target = false;
            if (!restoringSplit) prefs.clearSplitResume();
            restoringSplit = false;
        }
        splitPending = false;
        splitConfirmed = false;
        host.hideNotificationEntry();
        session = host.invalidate();
        main.removeCallbacksAndMessages(null);
        try { unregisterReceiver(clockTick); } catch (IllegalArgumentException notRegistered) { }
        super.onStop();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (icons != null) icons.trimMemory(level);
    }

    @Override protected void onDestroy() {
        prefs.raw().unregisterOnSharedPreferenceChangeListener(this);
        unregisterReceiver(catalogChanges);
        catalogLabels.clear();
        main.removeCallbacksAndMessages(null);
        host.close();
        icons.shutdown();
        catalogWork.close();
        weatherWorker.shutdownNow();
        weatherMain.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void setHostObservation(com.newera.launcher.core.HostObservation state) {
        hostObservation = state;
        if (home != null) home.setConnectionStatus(state);
    }

    private void startSession() {
        session = host.invalidate();
        final int run = session;
        appsLoaded = false;
        if (splitRequested) {
            lastObservation = 0L;
            verificationDeadline = android.os.SystemClock.elapsedRealtime() + 20000L;
        }
        arrange();
        catalogWork.submit(() -> {
            List<AppEntry> loaded = AppCatalog.load(this,catalogLabels);
            List<String> first = com.newera.launcher.settings.FirstChoices.starters(this, loaded);
            main.post(() -> { if (started && run == session) { starters = first; setApps(loaded); } });
        });
        refreshSplitControl();
        showStatus(host.connected() ? R.string.nl_status_connecting : R.string.nl_status_standalone);
        layoutChanged();
    }

    // ---------------------------------------------------------------- views

    private void buildViews() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.workspaceBackdrop(this));

        workspace = new LinearLayout(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        workspace.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.addView(workspace, new LinearLayout.LayoutParams(-1, 0, 1));

        side = new MusicCard(this, true, this::media);
        mainArea = new FrameLayout(this);
        home = new HomePage(this, icons, this);
        home.setConnectionStatus(hostObservation);
        drawer = new AppDrawer(this, icons, this::open, this::toggleFavorite);
        drawer.onSearchChanged(this::refreshDock);
        mainArea.addView(home, new FrameLayout.LayoutParams(-1, -1));
        mainArea.addView(drawer, new FrameLayout.LayoutParams(-1, -1));
        divider = Ui.text(this,"",18,true,R.color.nl_text);
        divider.setGravity(Gravity.CENTER);
        divider.setContentDescription(getString(R.string.nl_catalog_divider));
        // Drag only; the catalog's size slider is the accessible equivalent shown with it.
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        divider.setBackground(Ui.glass(this,10));
        divider.setOnTouchListener(this::dragCatalog);
        mainArea.addView(divider,new FrameLayout.LayoutParams(1,1));
        Ui.visible(divider,false);

        status = Ui.text(this, "", 16, false, R.color.nl_text);
        status.setMaxLines(3);
        status.setGravity(Gravity.CENTER_VERTICAL);
        int pad = Ui.dp(this, 14);
        status.setPadding(pad, pad, pad, pad);
        status.setBackground(Ui.rounded(Ui.color(this, R.color.nl_surface_high), Ui.dp(this, 14)));
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        statusParams.setMargins(pad, pad, pad, pad);
        mainArea.addView(status, statusParams);
        status.setOnClickListener(v -> Ui.visible(status, false));
        status.setMinHeight(Ui.dp(this, Ui.MIN_TOUCH_DP));
        // Status changes are announced; a tap dismisses the message.
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Ui.asButton(status, getString(R.string.nl_action_dismiss));
        Ui.visible(status, false);

        dock = new DockBar(this, icons, this);
        dockPx = Ui.dp(this, AdaptiveWorkspace.DEFAULT_DOCK_DP);
        root.addView(dock, new LinearLayout.LayoutParams(-1, dockPx));
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int width = r - l, height = b - t;
            if (width <= 0 || height <= 0 || (width == viewportWidth && height == viewportHeight)) return;
            viewportWidth = width;
            viewportHeight = height;
            main.post(() -> {
                if (isDestroyed()) return;
                boolean previousMusic = viewportMusic;
                int previousDock = dockPx;
                updateWorkspacePolicy();
                if (previousMusic != viewportMusic || previousDock != dockPx || desiredEdge >= 0) {
                    arrange();
                    layoutChanged();
                }
            });
        });

        setContentView(root);
        arrange();
        showPage(page);
        refreshFavorites();
    }

    private void updateWorkspacePolicy() {
        if (viewportWidth <= 0 || viewportHeight <= 0) {
            viewportMusic = false;
            return;
        }
        AdaptiveWorkspace.Plan plan = AdaptiveWorkspace.measure(viewportWidth, viewportHeight,
                density(), hostDensity, prefs.musicVisible());
        viewportMusic = appliedEdge < 0 && plan.music();
        dockPx = appliedEdge >= 0 ? appliedEdgePx : plan.dockPx();
        positionDock();
    }

    /** Optional legacy side column is used only when the measured viewport can afford it. */
    private void arrange() {
        updateWorkspacePolicy();
        dock.setEdgeAvailable(host.canEdgeWorkspace(), appliedEdge >= 0);
        dock.setCatalogAvailable(host.canCatalogWorkspace(), catalogApplied != null);
        WorkspaceRenderPlan next = WorkspaceRenderPlan.measure(viewportMusic, splitRequested,
                prefs.musicOnRight(), catalogApplied);
        // Reparent only if the composition or verified catalog rectangle actually changes.
        // A repeated host acknowledgment must not detach the active search/editor views.
        if (!next.equals(renderedWorkspace)) {
            workspace.removeAllViews();
            workspace.setOrientation(LinearLayout.HORIZONTAL);
            switch (next.kind()) {
                case CATALOG -> {
                    var bounds = next.catalog();
                    var params = new LinearLayout.LayoutParams(bounds.width(), bounds.height());
                    params.leftMargin = bounds.left();
                    params.topMargin = bounds.top();
                    workspace.addView(mainArea, params);
                }
                case MUSIC_LEFT, MUSIC_RIGHT -> {
                    int musicWeight = DashboardGeometry.MUSIC_NUMERATOR;
                    int mainWeight = DashboardGeometry.MUSIC_DENOMINATOR - musicWeight;
                    if (next.kind() == WorkspaceRenderPlan.Kind.MUSIC_LEFT) workspace.addView(side, column(musicWeight));
                    workspace.addView(mainArea, column(mainWeight));
                    if (next.kind() == WorkspaceRenderPlan.Kind.MUSIC_RIGHT) workspace.addView(side, column(musicWeight));
                }
                case MAIN_ONLY -> workspace.addView(mainArea, column(DashboardGeometry.MUSIC_DENOMINATOR));
            }
            renderedWorkspace = next;
        }
        positionCatalogDivider();
        updateCatalogControl();
        dock.setMusicActive(next.music());
        home.setMusicBeside(next.music());
        dock.setWorkspacesAvailable(host.canEdgeWorkspace() || host.canCatalogWorkspace() || host.canSplit());
        refreshDock();
        syncWeather();
        traceWorkspaceMode();
    }

    private void watchPhoneNetwork() {
        stopPhoneNetwork();
        var connectivity = getSystemService(android.net.ConnectivityManager.class);
        if (connectivity == null) { home.setPhoneNetwork(null); return; }
        home.setPhoneNetwork(phoneNetwork(connectivity.getNetworkCapabilities(connectivity.getActiveNetwork())));
        var callback = new android.net.ConnectivityManager.NetworkCallback() {
            @Override public void onCapabilitiesChanged(android.net.Network network, android.net.NetworkCapabilities caps) {
                if (networkCallback == this) home.setPhoneNetwork(phoneNetwork(caps));
            }
            @Override public void onLost(android.net.Network network) {
                if (networkCallback == this) home.setPhoneNetwork(com.newera.launcher.core.PhoneNetwork.State.NONE);
            }
        };
        try {
            // Delivered on the main thread; a stale callback is ignored by identity.
            connectivity.registerDefaultNetworkCallback(callback, main);
            networkCallback = callback;
        } catch (RuntimeException unavailable) {
            home.setPhoneNetwork(null);
        }
    }

    private void startNativeWidgets() {
        if (widgetHost == null) widgetHost = new android.appwidget.AppWidgetHost(this, com.newera.launcher.settings.NativeWidgetFlow.HOST_ID);
        try {
            widgetHost.startListening();
            widgetHostListening = true;
        } catch (RuntimeException unavailable) {
            widgetHostListening = false;
        }
        refreshNativeWidgets();
    }

    private void stopNativeWidgets() {
        if (widgetHost == null || !widgetHostListening) return;
        try { widgetHost.stopListening(); } catch (RuntimeException ignored) { }
        widgetHostListening = false;
    }

    private void refreshNativeWidgets() {
        if (widgetHost == null) return;
        var manager = android.appwidget.AppWidgetManager.getInstance(this);
        List<android.appwidget.AppWidgetHostView> views = new ArrayList<>();
        List<Integer> heights = new ArrayList<>();
        java.util.Set<Integer> kept = new java.util.HashSet<>();
        float density = getResources().getDisplayMetrics().density;
        for (var entry : prefs.nativeWidgets().entries()) {
            var info = manager == null ? null : manager.getAppWidgetInfo(entry.id());
            // A missing provider gets the system error view from createView, never a substitute.
            var view = nativeViews.get(entry.id());
            var shownInfo = view == null ? null : view.getAppWidgetInfo();
            // Reuse the view while its provider is unchanged; info objects are fresh copies each call.
            if (view == null || !java.util.Objects.equals(shownInfo == null ? null : shownInfo.provider, info == null ? null : info.provider)) {
                view = widgetHost.createView(this, entry.id(), info);
                nativeViews.put(entry.id(), view);
            }
            kept.add(entry.id());
            views.add(view);
            heights.add(com.newera.launcher.core.NativeWidgets.heightDp(info == null ? 0 : Math.round(info.minHeight / density)));
        }
        nativeViews.keySet().retainAll(kept);
        home.setNativeWidgets(views, heights);
    }

    private void stopPhoneNetwork() {
        var callback = networkCallback;
        networkCallback = null;
        if (callback == null) return;
        var connectivity = getSystemService(android.net.ConnectivityManager.class);
        try { if (connectivity != null) connectivity.unregisterNetworkCallback(callback); } catch (RuntimeException ignored) { }
    }

    private static com.newera.launcher.core.PhoneNetwork.State phoneNetwork(android.net.NetworkCapabilities caps) {
        if (caps == null) return com.newera.launcher.core.PhoneNetwork.State.NONE;
        return com.newera.launcher.core.PhoneNetwork.classify(true,
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI),
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR),
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET),
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED));
    }

    private WorkspaceMode currentWorkspaceMode() {
        return renderedWorkspace == null ? null : WorkspaceMode.observed(target && current != null, splitRequested,
                splitConfirmed, renderedWorkspace.kind());
    }

    @Override public void saveWorkspace() {
        WorkspaceMode mode = currentWorkspaceMode();
        if (mode == null || workspaceRestore != null || splitPending || resetInterruptedSplit || launchRequests.pending()
                || (catalogRequested && catalogApplied == null)) {
            showStatus(R.string.nl_workspace_wait);
            return;
        }
        String first = mode == WorkspaceMode.MINIMAL || current == null ? null : current.flattenToString();
        String next = mode == WorkspaceMode.DUAL_APPS && second != null ? second.flattenToString() : null;
        int ratio = mode == WorkspaceMode.DUAL_APPS ? prefs.splitRatio() : mode == WorkspaceMode.APP_CATALOG ? catalogRatio : 0;
        if (!SavedWorkspaces.valid(appliedEdge, mode, first, next, ratio)) { showStatus(R.string.nl_workspace_wait); return; }
        SavedWorkspaces saved = prefs.savedWorkspaces();
        saved.save(new SavedWorkspaces.Workspace(appliedEdge, mode, first, next, ratio));
        prefs.setSavedWorkspaces(saved);
        toast(getString(R.string.nl_workspace_saved));
    }

    @Override public void chooseWorkspace() {
        cancelWorkspaceRestoreByUser();
        choiceEpoch++;
        final WorkspaceChoice choiceToken = workspaceChoice();
        if (choiceToken == null) { showStatus(R.string.nl_status_connecting); return; }
        List<SavedWorkspaces.Workspace> available = new ArrayList<>();
        for (SavedWorkspaces.Workspace w : prefs.savedWorkspaces().items())
            if ((w.first() == null || catalog.find(w.first()) != null) && (w.second() == null || catalog.find(w.second()) != null))
                available.add(w);
        if (available.isEmpty()) { showStatus(R.string.nl_workspace_none); return; }
        List<String> items = new ArrayList<>();
        for (SavedWorkspaces.Workspace w : available) items.add(workspaceLabel(w));
        items.add(getString(R.string.nl_workspace_remove));
        new AlertDialog.Builder(this).setTitle(R.string.nl_dock_workspaces)
                .setItems(items.toArray(new String[0]), (dialog, index) -> {
                    if (!choiceToken.matches(workspaceChoice())) return;
                    if (index < available.size()) startWorkspaceRestore(available.get(index));
                    else removeWorkspace(available, choiceToken);
                }).setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    private void removeWorkspace(List<SavedWorkspaces.Workspace> available, WorkspaceChoice choiceToken) {
        String[] labels = available.stream().map(this::workspaceLabel).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle(R.string.nl_workspace_remove)
                .setItems(labels, (dialog, index) -> {
                    if (!choiceToken.matches(workspaceChoice())) return;
                    SavedWorkspaces saved = prefs.savedWorkspaces();
                    if (saved.remove(available.get(index))) {
                        prefs.setSavedWorkspaces(saved);
                        showStatus(R.string.nl_workspace_removed);
                    }
                }).setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    private String workspaceLabel(SavedWorkspaces.Workspace w) {
        int mode = switch (w.mode()) {
            case MINIMAL -> R.string.nl_mode_minimal;
            case FULL_APP -> R.string.nl_mode_full_app;
            case DUAL_APPS -> R.string.nl_mode_dual_apps;
            case APP_CATALOG -> R.string.nl_mode_app_catalog;
            case APP_WIDGETS -> R.string.nl_mode_app_widgets;
            case CUSTOM -> R.string.nl_mode_minimal;
        };
        int edge = switch (w.edge()) {
            case 0 -> R.string.nl_dock_placement_bottom;
            case 1 -> R.string.nl_dock_placement_top;
            case 2 -> R.string.nl_dock_placement_left;
            case 3 -> R.string.nl_dock_placement_right;
            default -> R.string.nl_dock_placement_legacy;
        };
        if (w.first() == null) return getString(R.string.nl_workspace_label, getString(mode), getString(edge));
        String apps = appLabel(w.first());
        if (w.second() != null) apps += " + " + appLabel(w.second());
        if (w.ratio() > 0) {
            int share = Math.round(w.ratio() / 10f);
            apps += " (" + share + " / " + (100 - share) + ")";
        }
        return getString(R.string.nl_workspace_label_apps, getString(mode), apps, getString(edge));
    }

    private String appLabel(String component) {
        AppEntry app = catalog.find(component);
        return app == null ? component : app.label;
    }

    private void startWorkspaceRestore(SavedWorkspaces.Workspace w) {
        cancelWorkspaceRestore();
        if (!started || !ready) { showStatus(R.string.nl_status_connecting); return; }
        workspaceRestore = new WorkspaceRestore(w);
        restoreSession = session;
        restoreDeadline = android.os.SystemClock.elapsedRealtime() + 45000L;
        autoLaunch.cancel();
        restoreEligible = false;
        showStatus(R.string.nl_workspace_restoring);
        splitTrace("workspace-restore-start=" + w.mode().name());
        main.post(restoreTick);
    }

    private void cancelWorkspaceRestore() {
        main.removeCallbacks(restoreTick);
        workspaceRestore = null;
    }

    /** A deliberate user action supersedes a restore in progress; the restore's own steps do not. */
    private void cancelWorkspaceRestoreByUser() {
        if (restoreActing || workspaceRestore == null) return;
        splitTrace("workspace-restore-superseded");
        cancelWorkspaceRestore();
    }

    private void advanceWorkspaceRestore() {
        WorkspaceRestore restore = workspaceRestore;
        if (restore == null) return;
        if (!started || session != restoreSession) { cancelWorkspaceRestore(); return; }
        if (android.os.SystemClock.elapsedRealtime() >= restoreDeadline) { finishWorkspaceRestore(false); return; }
        SavedWorkspaces.Workspace w = restore.target();
        WorkspaceRestore.Action action = restore.next(new WorkspaceRestore.Observed(
                !ready || splitPending || resetInterruptedSplit, host.canEdgeWorkspace(), host.canSplit(),
                host.canCatalogWorkspace(), appliedEdge, placementUserRequested, target && current != null,
                current == null ? null : current.flattenToString(), launchRequests.pending(), splitRequested,
                splitConfirmed, second == null ? null : second.flattenToString(), prefs.splitRatio(),
                catalogRequested, catalogApplied != null));
        if (action != WorkspaceRestore.Action.WAIT) splitTrace("workspace-restore-step=" + action.name());
        restoreActing = true;
        try {
            switch (action) {
                case WAIT -> { }
                case SET_EDGE -> {
                    catalogRequested = false;
                    desiredEdge = w.edge();
                    placementUserRequested = true;
                    target = false;
                    showPage(Page.HOME);
                    layoutChanged();
                }
                case EXIT_SPLIT -> stopSplit();
                case CLOSE_CATALOG -> {
                    catalogRequested = false;
                    showPage(Page.HOME);
                    layoutChanged();
                }
                case SHOW_HOME -> home();
                case LAUNCH_FIRST -> {
                    if (w.mode() == WorkspaceMode.APP_WIDGETS) prefs.setMusicVisible(true);
                    else if (w.mode() == WorkspaceMode.FULL_APP) prefs.setMusicVisible(false);
                    showPage(Page.HOME);
                    launch(ComponentName.unflattenFromString(w.first()));
                }
                case OPEN_CATALOG -> {
                    catalogRatio = w.ratio();
                    toggleCatalog();
                }
                case REQUEST_SPLIT -> {
                    prefs.setSplitRatio(w.ratio());
                    saveConfirmedPair = false;
                    requestSplit(ComponentName.unflattenFromString(w.first()), ComponentName.unflattenFromString(w.second()));
                }
                case DONE -> { finishWorkspaceRestore(true); return; }
                case FAIL -> { finishWorkspaceRestore(false); return; }
            }
        } finally {
            restoreActing = false;
        }
        main.postDelayed(restoreTick, 400);
    }

    private void finishWorkspaceRestore(boolean restored) {
        splitTrace("workspace-restore-" + (restored ? "done" : "failed"));
        cancelWorkspaceRestore();
        if (restored) { hideStatus(); toast(getString(R.string.nl_workspace_restored)); }
        else showStatus(R.string.nl_workspace_failed);
    }

    /** Diagnostic only: records the mode name on change, never an app identity. */
    private void traceWorkspaceMode() {
        if (renderedWorkspace == null) return;
        WorkspaceMode mode = WorkspaceMode.observed(target && current != null, splitRequested, splitConfirmed,
                renderedWorkspace.kind());
        if (mode == observedMode) return;
        observedMode = mode;
        splitTrace("workspace-mode=" + (mode == null ? "transition" : mode.name()));
    }

    private void positionDock() {
        boolean vertical = appliedEdge == ProfileContract.EDGE_LEFT || appliedEdge == ProfileContract.EDGE_RIGHT;
        boolean leading = appliedEdge == ProfileContract.EDGE_LEFT || appliedEdge == ProfileContract.EDGE_TOP;
        int orientation = vertical ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL;
        int index = leading ? 0 : 1;
        LinearLayout.LayoutParams old = (LinearLayout.LayoutParams)dock.getLayoutParams();
        if (root.getOrientation() == orientation && root.indexOfChild(dock) == index &&
                old.width == (vertical ? dockPx : -1) && old.height == (vertical ? -1 : dockPx)) return;
        root.removeView(dock);
        root.setOrientation(orientation);
        workspace.setLayoutParams(vertical ? new LinearLayout.LayoutParams(0,-1,1) : new LinearLayout.LayoutParams(-1,0,1));
        dock.setVertical(vertical);
        root.addView(dock,index,vertical ? new LinearLayout.LayoutParams(dockPx,-1) : new LinearLayout.LayoutParams(-1,dockPx));
    }

    @Override public void toggleCatalog() {
        cancelWorkspaceRestoreByUser();
        if (launchRequests.pending()) return;
        if (!started || !ready || !host.canCatalogWorkspace() || splitPending || resetInterruptedSplit) return;
        if (catalogRequested) { catalogRequested=false; showPage(Page.HOME); layoutChanged(); return; }
        if (!target || current==null || splitRequested) { showStatus(R.string.nl_catalog_unavailable); return; }
        if (desiredEdge<0) desiredEdge=ProfileContract.EDGE_BOTTOM;
        catalogRequested=true;
        showPage(Page.APPS);
        layoutChanged();
    }

    private void positionCatalogDivider() {
        if (catalogApplied == null) {
            Ui.visible(divider,false);
            drawer.setLayoutParams(new FrameLayout.LayoutParams(-1,-1));
            return;
        }
        dividerHorizontal = catalogApplied.left() > 0;
        // A 48 dp touch band drawn as a 24 dp strip; the extra area lies over the drawer's padding.
        int size=Ui.dp(this,com.newera.launcher.core.CatalogDividerBand.TOUCH_DP);
        int offset=Ui.dp(this,com.newera.launcher.core.CatalogDividerBand.catalogOffsetDp(AppDrawer.PADDING_DP));
        int inset=size-Ui.dp(this,com.newera.launcher.core.CatalogDividerBand.VISUAL_DP);
        var p= new FrameLayout.LayoutParams(-1,-1);
        if(dividerHorizontal)p.leftMargin=offset;else p.topMargin=offset;
        drawer.setLayoutParams(p);
        divider.setBackground(new android.graphics.drawable.InsetDrawable(Ui.glass(this,10),
                0,0,dividerHorizontal?inset:0,dividerHorizontal?0:inset));
                divider.setPadding(0,0,dividerHorizontal?inset:0,dividerHorizontal?0:inset);
        divider.setText(dividerHorizontal ? "⋮" : "⋯");
        divider.setLayoutParams(dividerHorizontal
                ? new FrameLayout.LayoutParams(size,-1,Gravity.LEFT)
                : new FrameLayout.LayoutParams(-1,size,Gravity.TOP));
        Ui.visible(divider,page==Page.APPS);
        divider.bringToFront();
    }

    private CatalogDrag.Geometry dragGeometry() {
        if (!started || !ready || !catalogRequested || catalogApplied == null || page != Page.APPS)
            return null;
        return new CatalogDrag.Geometry(session, workspaceTicket, dividerHorizontal,
                workspace.getWidth(), workspace.getHeight(), catalogApplied.left(), catalogApplied.top(),
                catalogApplied.width(), catalogApplied.height());
    }

    private void cancelCatalogGesture() {
        if (catalogGesture == null) return;
        catalogGesture = null;
        if (divider != null) {
            if (divider.getParent() != null) divider.getParent().requestDisallowInterceptTouchEvent(false);
            divider.setText(dividerHorizontal ? "⋮" : "⋯");
        }
    }

    private boolean dragCatalog(View v, MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            cancelCatalogGesture();
            CatalogDrag.Geometry geometry = dragGeometry();
            float point = dividerHorizontal ? event.getRawX() : event.getRawY();
            catalogGesture = CatalogDrag.Gesture.begin(geometry, event.getPointerId(0), point);
            if (catalogGesture == null) return false;
            if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (catalogGesture == null) return false;
        if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1 ||
                action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
            cancelCatalogGesture();
            return true;
        }
        CatalogDrag.Geometry geometry = dragGeometry();
        float point = dividerHorizontal ? event.getRawX() : event.getRawY();
        int pointer = event.getPointerId(0);
        if (!catalogGesture.matches(geometry, pointer)) {
            cancelCatalogGesture();
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            int preview = catalogGesture.preview(geometry, pointer, point);
            if (preview >= 0) divider.setText(dividerHorizontal ? String.valueOf(preview / 10) : preview / 10 + "%");
        } else if (action == MotionEvent.ACTION_UP) {
            int next = catalogGesture.finish(geometry, pointer, point, Ui.dp(this, 4));
            cancelCatalogGesture();
            if (next >= 0 && next != catalogRatio) {
                catalogRatio = next;
                layoutChanged();
            }
        }
        return true;
    }

    private void traceCatalogControls() {
        if(!BuildConfig.DEBUG || !ready || !started || !host.canCatalogWorkspace())return;
        root.post(()->{
            if(!started||!ready||root.getWidth()<=0||root.getHeight()<=0)return;
            int[] xy=new int[2];dock.apps.getLocationOnScreen(xy);
            android.util.Log.i("NewEraLauncher","apps; x="+(xy[0]+dock.apps.getWidth()/2)+"; y="+(xy[1]+dock.apps.getHeight()/2)
                    +"; w="+root.getWidth()+"; h="+root.getHeight());
            if(catalogApplied!=null&&divider.isShown()){
                divider.getLocationOnScreen(xy);
                android.util.Log.i("NewEraLauncher","divider; x="+(xy[0]+divider.getWidth()/2)+"; y="+(xy[1]+divider.getHeight()/2)
                        +"; w="+root.getWidth()+"; h="+root.getHeight());
            }
        });
    }

    private void updateCatalogControl() {
        final int run = session;
        final long ticket = workspaceTicket;
        final CatalogConfirmation.Applied bounds = catalogApplied;
        drawer.setCatalogResize(bounds!=null,ready&&catalogRequested,catalogRatio,ratio -> {
            if (!liveWorkspace(run,ticket) || !ready || !catalogRequested || page!=Page.APPS ||
                    bounds==null || !bounds.equals(catalogApplied) || ratio==catalogRatio) return;
            catalogRatio=ratio;
            layoutChanged();
        });
    }

    private WorkspaceChoice workspaceChoice() {
        if (!started || !resumed || !ready || splitPending || resetInterruptedSplit || launchRequests.pending()) return null;
        return new WorkspaceChoice(session, workspaceTicket, splitOperation, choiceEpoch,
                viewportWidth, viewportHeight, page.ordinal());
    }

    @Override public void chooseDockEdge() {
        cancelWorkspaceRestoreByUser();
        if (!host.canEdgeWorkspace()) return;
        choiceEpoch++;
        final WorkspaceChoice choiceToken = workspaceChoice();
        if (choiceToken == null) return;
        String[] options = {getString(R.string.nl_dock_placement_bottom),getString(R.string.nl_dock_placement_top),
                getString(R.string.nl_dock_placement_left),getString(R.string.nl_dock_placement_right),
                getString(R.string.nl_dock_placement_legacy)};
        new AlertDialog.Builder(this).setTitle(R.string.nl_dock_placement)
                .setSingleChoiceItems(options,appliedEdge < 0 ? 4 : appliedEdge,(dialog,choice) -> {
                    dialog.dismiss();
                    if (!choiceToken.matches(workspaceChoice()) || !host.canEdgeWorkspace()) return;
                    autoLaunch.cancel();
                    restoreEligible = false;
                    catalogRequested=false;
                    desiredEdge = choice == 4 ? -1 : choice;
                    placementUserRequested = true;
                    target = false;
                    showPage(Page.HOME);
                    showStatus(R.string.nl_dock_placement_pending);
                    layoutChanged();
                }).setNegativeButton(R.string.nl_action_cancel,null).show();
    }

    private static LinearLayout.LayoutParams column(int weight) {
        return new LinearLayout.LayoutParams(0, -1, weight);
    }

    /** Settings are not part of the startup or hidden-page rendering workload. */
    private void ensureSettings() {
        if(settings!=null)return;
        settings = new SettingsPanel(this, prefs, icons, () -> catalog.entries(), new SettingsPanel.Hooks() {
            @Override public void phoneScreen() { host.phoneScreen(ok -> { if (!ok) showStatus(R.string.nl_status_rejected); }); }
            @Override public boolean weatherReady() {
                // The town is typed on the phone, not on the car screen.
                boolean known = prefs.weatherPlace() != null;
                if (!known) showStatus(R.string.nl_status_weather_place);
                return known;
            }
            @Override public void arrangeHome() { LauncherActivity.this.arrangeHome(); }
            @Override public void chooseLayout() { WidgetEditor.choosePreset(LauncherActivity.this, prefs, settings::rebuild); }
        });
        // Keep the panel above the home and drawer, below transient overlays.
        mainArea.addView(settings,2,new FrameLayout.LayoutParams(-1,-1));
    }

    private void showPage(Page next) {
        backFallback.invalidate();
        if (next != Page.APPS || target) drawer.dismissSearchInput();
        if(next==Page.SETTINGS)ensureSettings();
        page = next;
        Ui.visible(home, next == Page.HOME);
        Ui.visible(drawer, next == Page.APPS);
        if(settings!=null)Ui.visible(settings, next == Page.SETTINGS);
        Ui.visible(divider, next == Page.APPS && catalogApplied != null);
        status.bringToFront();
        if (next == Page.HOME && !target) refreshHomeApps();
        syncWeather();
        refreshSplitControl();
    }

    /** The dock follows what is in front: a page of the launcher, or an open app. */
    private void refreshDock() {
        if (dock == null) return;
        Ui.setActive(dock.home, page == Page.HOME && !target);
        Ui.setActive(dock.apps, page == Page.APPS && !target);
        Ui.setActive(dock.settings, page == Page.SETTINGS && !target);
        dock.setSearching(drawer.searching());
        ComponentName map = prefs.navigationApp();
        boolean mapElsewhere = map != null && !map.equals(current) && !prefs.favorites().contains(map.flattenToString());
        boolean musicFits = appliedEdge < 0 && host.canMedia() && viewportWidth > 0 && viewportHeight > 0
                && AdaptiveWorkspace.musicFits(viewportWidth, viewportHeight, density());
        dock.setOpenApp(target ? current : null);
        dock.show(DockPresentation.controls(target, page == Page.APPS, mapElsewhere, musicFits, host.canSplit(), dock.hasExtras()));
    }

    private float density() { return getResources().getDisplayMetrics().density; }

    @Override public void searchApps() { drawer.toggleSearch(); refreshDock(); }

    /** Driving state is unknown, so the editor needs the driver's statement each time. */
    private void arrangeHome() {
        Runnable open = () -> WidgetEditor.open(this, prefs.widgetLayout(), prefs.homeWidthDp(), prefs::setWidgetLayout);
        switch (EditingContext.decide(EditingContext.Surface.CAR_SCREEN, EditingContext.current())) {
            case ALLOW -> open.run();
            case BLOCK -> { }
            case CONFIRM_PARKED -> new AlertDialog.Builder(this).setTitle(R.string.nl_widget_edit)
                    .setMessage(R.string.nl_widget_edit_parked_message)
                    .setPositiveButton(R.string.nl_widget_edit_parked_confirm, (dialog, which) -> open.run())
                    .setNegativeButton(R.string.nl_action_cancel, null).show();
        }
    }

    private void showStatus(int message) {
        status.setText(message);
        Ui.visible(status, true);
    }

    private void hideStatus() { Ui.visible(status, false); }

    private void setApps(List<AppEntry> loaded) {
        catalog = CatalogIndex.of(loaded, app -> app.key);
        appsLoaded = true;
        com.newera.launcher.settings.FirstChoices.apply(this, prefs, loaded);
        Favorites favorites = prefs.favorites();
        if (favorites.retainInstalled(catalog.keys())) prefs.setFavorites(favorites);
        refreshFavorites(favorites);
        refreshDrawerFavorites(favorites);
        if(page==Page.SETTINGS&&settings!=null)settings.rebuild();
        maybeAutoLaunch();
    }

    private void refreshDrawerFavorites(Favorites favorites) {
        var membership = favorites.membershipSnapshot();
        drawer.setApps(catalog.entries(), app -> membership.contains(app.key));
    }

    private void refreshFavorites() { refreshFavorites(prefs.favorites()); }

    private void refreshFavorites(Favorites favorites) {
        dock.setFavorites(catalog.resolve(favorites.items()));
        home.setNavigation(find(prefs.navigationApp()));
        home.setVoiceApp(find(prefs.voiceApp()));
        home.setPhoneApp(find(prefs.phoneApp()));
        refreshHomeApps();
        refreshDock();
    }

    private AppEntry find(ComponentName app) { return app == null ? null : catalog.find(app.flattenToString()); }

    /** Not while the page is touched: the row changes when the driver comes back to it. */
    private void refreshHomeApps() {
        java.util.Set<String> elsewhere = new java.util.HashSet<>(prefs.favorites().items());
        for (ComponentName app : new ComponentName[]{prefs.navigationApp(), prefs.phoneApp(), prefs.voiceApp()})
            if (app != null) elsewhere.add(app.flattenToString());
        home.setApps(catalog.resolve(HomeApps.pick(prefs.recentApps(), starters, elsewhere, catalog.keys())));
    }

    private void updateClock() {
        boolean h24 = prefs.clock24h();
        ClockText.Value value = ClockText.format(Instant.now(), ZoneId.systemDefault(), h24);
        dock.setClock(value.time(), value.date());
    }

    // ---------------------------------------------------------------- dock actions

    @Override public void home() {
        cancelWorkspaceRestoreByUser();
        invalidateSingleLaunch();
        catalogRequested=false;
        autoLaunch.cancel();
        cancelPendingSplit();
        target = false;
        showPage(Page.HOME);
        layoutChanged();
    }

    @Override public void back() {
        restoreEligible = false;
        autoLaunch.cancel();
        if (target) {
            if (!started || !resumed || launchRequests.pending() || splitPending || resetInterruptedSplit) return;
            var ticket = backFallback.begin(session, workspaceTicket, splitOperation);
            if (ticket == null) return;
            host.back(ok -> {
                boolean live = backFallback.complete(ticket,session,workspaceTicket,splitOperation);
                if (live && !ok && started && resumed && target && !launchRequests.pending() && !splitPending) home();
            });
        } else if (page != Page.HOME) {
            showPage(Page.HOME);
        }
    }

    @Override @SuppressWarnings("deprecation") public void onBackPressed() { back(); }

    @Override public void apps() {
        invalidateSingleLaunch();
        if (host.canCatalogWorkspace() && target && current!=null && !splitRequested && !splitPending && ready) {
            if (!catalogRequested) toggleCatalog();
            else { drawer.reset(); showPage(Page.APPS); }
            return;
        }
        catalogRequested=false;
        autoLaunch.cancel();
        cancelPendingSplit();
        target = false;
        drawer.reset();
        showPage(Page.APPS);
        layoutChanged();
    }

    @Override public void settings() {
        invalidateSingleLaunch();
        catalogRequested=false;
        autoLaunch.cancel();
        cancelPendingSplit();
        target = false;
        if(settings!=null)settings.rebuild();
        showPage(Page.SETTINGS);
        layoutChanged();
    }

    @Override public void openVoice() { openChosen(prefs.voiceApp(), SettingsPanel::chooseVoice); }
    @Override public void openPhone() { openChosen(prefs.phoneApp(), SettingsPanel::choosePhone); }

    /** Ordinary launcher activity only; never initiate a call or use a private assistant API. */
    private void openChosen(ComponentName selected, java.util.function.Consumer<SettingsPanel> choose) {
        AppEntry entry = find(selected);
        if (entry != null) { open(entry); return; }
        settings();
        choose.accept(settings);
    }

    @Override public void map() {
        cancelWorkspaceRestoreByUser();
        restoreEligible = false;
        ComponentName nav = prefs.navigationApp();
        if (nav == null) { settings(); settings.chooseMap(); return; }
        AppEntry entry = catalog.find(nav.flattenToString());
        if (splitRequested) launchSplitApp(ProfileContract.PANE_FIRST, nav);
        else open(entry != null ? entry : new AppEntry(nav, nav.getPackageName()));
    }

    @Override public void toggleMusic() {
        prefs.setMusicVisible(!prefs.musicVisible());
        if (page == Page.SETTINGS && settings!=null) settings.rebuild();
    }

    @Override public void notifications() {
        host.openNotifications(ok -> { if (!ok) showStatus(R.string.nl_status_rejected); });
    }

    @Override public void open(AppEntry app) {
        cancelWorkspaceRestoreByUser();
        restoreEligible = false;
        autoLaunch.cancel();
        if (splitRequested) launchSplitApp(ProfileContract.PANE_SECOND, app.component);
        else launch(app.component);
    }

    private void refreshSplitControl() {
        if (dock != null) dock.setSplitState(splitConfirmed,
                resetInterruptedSplit || splitPending || (splitRequested && !splitConfirmed));
        refreshDock();
        traceWorkspaceMode();
    }

    @Override public void toggleSplit() {
        cancelWorkspaceRestoreByUser();
        if (!host.canSplit() || splitPending || resetInterruptedSplit) return;
        if (splitRequested) {
            stopSplit();
        } else configureSplit();
    }

    @Override public void configureSplit() {
        cancelWorkspaceRestoreByUser();
        choiceEpoch++;
        final WorkspaceChoice choiceToken = workspaceChoice();
        if (!host.canSplit() || choiceToken == null || dockPx <= 0) {
            showStatus(R.string.nl_status_connecting);
            return;
        }
        if (splitRequested) {
            // An observed pair is resized in place; a different pair starts after exiting two-app mode.
            if (splitConfirmed) chooseRatio(R.string.nl_split_change_size, ratio -> {
                if (choiceToken.matches(workspaceChoice())) resizeSplit(ratio);
            });
            return;
        }
        List<SavedPairs.Pair> saved = prefs.savedPairs().available(catalog.keys());
        if (!saved.isEmpty()) { chooseSavedPair(saved, choiceToken); return; }
        chooseNewPair(choiceToken);
    }

    /** Saved pairs: launched through the same observed split path as a new pair. */
    private void chooseSavedPair(List<SavedPairs.Pair> saved, WorkspaceChoice choiceToken) {
        List<String> items = new ArrayList<>();
        for (SavedPairs.Pair pair : saved) items.add(pairLabel(pair));
        items.add(getString(R.string.nl_split_new_pair));
        items.add(getString(R.string.nl_split_remove_pair));
        new AlertDialog.Builder(this).setTitle(R.string.nl_split_saved_pairs)
                .setItems(items.toArray(new String[0]), (dialog, index) -> {
                    if (!choiceToken.matches(workspaceChoice()) || !host.canSplit()) return;
                    if (index < saved.size()) {
                        SavedPairs.Pair pair = saved.get(index);
                        ComponentName first = ComponentName.unflattenFromString(pair.first);
                        ComponentName next = ComponentName.unflattenFromString(pair.second);
                        if (first == null || next == null || dockPx <= 0) return;
                        prefs.setSplitRatio(pair.ratio);
                        saveConfirmedPair = true;
                        requestSplit(first, next);
                    } else if (index == saved.size()) {
                        chooseNewPair(choiceToken);
                    } else removeSavedPair(saved, choiceToken);
                }).setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    private void removeSavedPair(List<SavedPairs.Pair> saved, WorkspaceChoice choiceToken) {
        String[] labels = saved.stream().map(this::pairLabel).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle(R.string.nl_split_remove_pair)
                .setItems(labels, (dialog, index) -> {
                    if (!choiceToken.matches(workspaceChoice())) return;
                    SavedPairs pairs = prefs.savedPairs();
                    if (pairs.remove(saved.get(index).first, saved.get(index).second)) {
                        prefs.setSavedPairs(pairs);
                        showStatus(R.string.nl_split_pair_removed);
                    }
                }).setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    private String pairLabel(SavedPairs.Pair pair) {
        AppEntry a = catalog.find(pair.first), b = catalog.find(pair.second);
        int share = Math.round(pair.ratio / 10f);
        String ratio = share + " / " + (100 - share);
        return getString(R.string.nl_split_pair_label, a == null ? pair.first : a.label, b == null ? pair.second : b.label, ratio);
    }

    private void chooseNewPair(WorkspaceChoice choiceToken) {
        ComponentName first = prefs.navigationApp() != null ? prefs.navigationApp() : current;
        if (first == null) {
            settings();
            showStatus(R.string.nl_split_choose_navigation);
            return;
        }
        List<AppEntry> choices = new ArrayList<>();
        for (AppEntry app : catalog.entries()) {
            if (!app.component.getPackageName().equals(first.getPackageName())) choices.add(app);
        }
        if (choices.isEmpty()) { showStatus(R.string.nl_split_no_apps); return; }
        String[] names = choices.stream().map(app -> app.label).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle(R.string.nl_split_choose_second)
                .setItems(names, (dialog, index) -> {
                    if (choiceToken.matches(workspaceChoice()) && host.canSplit())
                        chooseSplitRatio(first, choices.get(index).component, choiceToken);
                }).setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    private void chooseSplitRatio(ComponentName first, ComponentName next, WorkspaceChoice choiceToken) {
        chooseRatio(R.string.nl_split_ratio, ratio -> {
            if (choiceToken.matches(workspaceChoice()) && host.canSplit() && dockPx > 0) {
                prefs.setSplitRatio(ratio);
                saveConfirmedPair = true;
                requestSplit(first, next);
            }
        });
    }

    private void chooseRatio(int title, java.util.function.IntConsumer chosen) {
        int[] ratios = {250, 333, 500, 667, 750};
        String[] labels = {"25 / 75", "33 / 67", "50 / 50", "67 / 33", "75 / 25"};
        int selected = 2;
        for (int i = 0; i < ratios.length; i++) if (ratios[i] == prefs.splitRatio()) selected = i;
        int[] choice = {selected};
        new AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(labels, selected, (dialog, index) -> choice[0] = index)
                .setPositiveButton(R.string.nl_action_ok, (dialog, which) -> chosen.accept(ratios[choice[0]]))
                .setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    /**
     * Change the ratio of an observed pair without relaunching either app. Only the
     * layout is requested again; the pair counts as confirmed only after the host reports the
     * new ratio, and a declined request keeps the previous ratio.
     */
    private void resizeSplit(int ratio) {
        if (!started || !ready || !splitRequested || !splitConfirmed || splitPending || resetInterruptedSplit ||
                !host.canSplit() || dockPx <= 0 || ratio == prefs.splitRatio()) return;
        final int previous = prefs.splitRatio();
        final int run = session, operation = splitOperation;
        prefs.setSplitRatio(ratio);
        splitConfirmed = false;
        lastResumeWrite = 0L;
        saveConfirmedPair = true;
        verificationDeadline = android.os.SystemClock.elapsedRealtime() + 20000L;
        main.removeCallbacks(layoutRetry);
        layoutRevision++;
        splitTrace("split-resize-request");
        refreshSplitControl();
        requestSplitGeometry(true, true, accepted -> {
            if (!started || run != session || operation != splitOperation || !splitRequested) return;
            splitTrace("split-resize-accepted=" + accepted);
            if (!accepted) {
                prefs.setSplitRatio(previous);
                saveConfirmedPair = false;
                showStatus(R.string.nl_split_rejected);
            }
            scheduleSplitPoll(600);
        });
    }

    private boolean liveSplit(int run, int operation) {
        return started && run == session && operation == splitOperation && splitPending;
    }

    private void requestSplit(ComponentName first, ComponentName next) {
        if (launchRequests.pending() || !ready || splitPending || resetInterruptedSplit || !host.canSplit() || dockPx <= 0 || first == null || next == null ||
                first.getPackageName().equals(next.getPackageName())) return;
        catalogRequested=false;
        autoLaunch.cancel();
        restoreEligible = false;
        splitConfirmed = false;
        lastResumeWrite = 0L;
        lastObservation = 0L;
        if (!restoringSplit) prefs.clearSplitResume();
        splitPending = true;
        invalidateNotifications();
        setHostObservation(com.newera.launcher.core.HostObservation.WAITING);
        invalidateMedia();
        // The split transaction owns layout until its observed stages complete.
        // Invalidate a queued dashboard revision before issuing the first split request.
        main.removeCallbacks(layoutRetry);
        layoutRevision++;
        workspaceTicket++;
        splitTrace(restoringSplit ? "restore-request" : "split-request");
        refreshSplitControl();
        final int run = session, operation = ++splitOperation;
        submitSplitLayout(run, operation, first, next, 0);
    }

    /** The host's layout reservation may still be busy after an accepted dashboard update.
     * Retry only this idempotent layout operation, never an application launch. */
    private void submitSplitLayout(int run, int operation, ComponentName first, ComponentName next, int attempt) {
        if (!liveSplit(run, operation)) return;
        requestSplitGeometry(true, true, accepted -> {
            if (!liveSplit(run, operation)) return;
            splitTrace("layout-request-accepted=" + accepted + "; attempt=" + attempt);
            if (!accepted) {
                if (attempt < 3) {
                    main.postDelayed(() -> submitSplitLayout(run, operation, first, next, attempt + 1), 650);
                } else splitFailed();
                return;
            }
            awaitSplitStage(run, operation, first, next, 0, android.os.SystemClock.elapsedRealtime() + 20000L);
        });
    }

    /** Advance only after observing the preceding stage in the owned display session. */
    private void awaitSplitStage(int run, int operation, ComponentName first, ComponentName next, int stage, long deadline) {
        main.postDelayed(() -> {
            if (!liveSplit(run, operation)) return;
            if (android.os.SystemClock.elapsedRealtime() >= deadline) { splitTrace("stage-timeout=" + stage); splitFailed(); return; }
            host.splitStatus(state -> {
                if (!liveSplit(run, operation)) return;
                boolean layout = state != null && state.getBoolean(ProfileContract.SPLIT_ENABLED) &&
                        state.getBoolean(ProfileContract.SPLIT_VISIBLE) &&
                        state.getInt(ProfileContract.SPLIT_RATIO) == prefs.splitRatio();
                boolean firstPlaced = layout && first.flattenToString().equals(state.getString(ProfileContract.SPLIT_FIRST));
                if ((stage == 0 && !layout) || (stage == 1 && !firstPlaced)) {
                    awaitSplitStage(run, operation, first, next, stage, deadline);
                    return;
                }
                splitTrace("stage-observed=" + stage);
                if (stage == 0) {
                    host.launchInPane(ProfileContract.PANE_FIRST, first, accepted -> {
                        if (!liveSplit(run, operation)) return;
                        splitTrace("first-launch-accepted=" + accepted);
                        if (!accepted) { splitFailed(); return; }
                        awaitSplitStage(run, operation, first, next, 1, android.os.SystemClock.elapsedRealtime() + 20000L);
                    });
                } else {
                    host.launchInPane(ProfileContract.PANE_SECOND, next, accepted -> {
                        if (!liveSplit(run, operation)) return;
                        splitTrace("second-launch-accepted=" + accepted);
                        if (!accepted) { splitFailed(); return; }
                        splitPending = false;
                        splitRequested = true;
                        splitConfirmed = false;
                        verificationDeadline = android.os.SystemClock.elapsedRealtime() + 20000L;
                        current = first;
                        second = next;
                        target = true;
                        arrange();
                        refreshSplitControl();
                        showPage(Page.HOME);
                        layoutChanged();
                        scheduleSplitPoll(600);
                    });
                }
            });
        }, 650);
    }

    private void splitFailed() {
        splitTrace("split-failed; restore=" + restoringSplit);
        current = null;
        target = false;
        resetSplit(restoringSplit);
        restoringSplit = false;
        showPage(Page.HOME);
        showStatus(R.string.nl_split_rejected);
    }

    private void cancelPendingSplit() {
        restoreEligible = false;
        if (splitPending || (splitRequested && !splitConfirmed)) resetSplit();
    }

    private void stopSplit() {
        resetSplit();
    }

    /** Retain the first app on a deliberate exit; never assume an accepted reset is applied. */
    private void resetSplit() { resetSplit(false); restoringSplit = false; }

    private void resetSplit(boolean retainPreviouslyObserved) {
        splitOperation++;
        saveConfirmedPair = false;
        if (!retainPreviouslyObserved) prefs.clearSplitResume();
        main.removeCallbacks(splitPoll);
        splitPending = false;
        splitRequested = false;
        splitConfirmed = false;
        second = null;
        lastObservation = 0L;
        resetInterruptedSplit = host.canSplit();
        arrange();
        refreshSplitControl();
        layoutChanged();
    }

    private void launchSplitApp(int pane, ComponentName app) {
        backFallback.invalidate();
        if (!ready || splitPending || resetInterruptedSplit || !host.canSplit()) return;
        ComponentName other = pane == ProfileContract.PANE_FIRST ? second : current;
        if (other != null && other.getPackageName().equals(app.getPackageName())) {
            showStatus(R.string.nl_split_distinct_apps);
            return;
        }
        final int run = session, operation = ++splitOperation;
        splitPending = true;
        main.removeCallbacks(layoutRetry);
        layoutRevision++;
        workspaceTicket++;
        refreshSplitControl();
        host.launchInPane(pane, app, accepted -> {
            if (!liveSplit(run, operation)) return;
            splitPending = false;
            if (accepted) {
                if (pane == ProfileContract.PANE_FIRST) current = app; else second = app;
                splitConfirmed = false;
                lastResumeWrite = 0L;
                prefs.clearSplitResume();
                verificationDeadline = android.os.SystemClock.elapsedRealtime() + 20000L;
                scheduleSplitPoll(600);
                target = true;
                hideStatus();
                showPage(Page.HOME);
                layoutChanged();
            } else {
                showStatus(R.string.nl_split_rejected);
                layoutChanged();
                scheduleSplitPoll(650);
            }
            refreshSplitControl();
        });
    }

    private void scheduleSplitPoll(long delay) {
        main.removeCallbacks(splitPoll);
        if (started && host.canSplit()) main.postDelayed(splitPoll, delay);
    }

    private void readSplitStatus() {
        if (!started || !host.canSplit() || !splitRequested) return;
        final int run = session, operation = splitOperation;
        host.splitStatus(state -> {
            if (!started || run != session || operation != splitOperation) return;
            if (splitPending) { scheduleSplitPoll(1000); return; }
            if (state != null && state.containsKey(ProfileContract.SPLIT_ENABLED)) {
                boolean enabled = state.getBoolean(ProfileContract.SPLIT_ENABLED);
                String first = state.getString(ProfileContract.SPLIT_FIRST);
                String next = state.getString(ProfileContract.SPLIT_SECOND);
                boolean observed = enabled && current != null && second != null &&
                        current.flattenToString().equals(first) && second.flattenToString().equals(next) &&
                        state.getInt(ProfileContract.SPLIT_RATIO) == prefs.splitRatio();
                if (splitRequested && observed) {
                    lastObservation = android.os.SystemClock.elapsedRealtime();
                    splitConfirmed = true;
                    if (saveConfirmedPair) {
                        // Only a user-chosen pair, observed exactly as requested, becomes a saved pair.
                        saveConfirmedPair = false;
                        SavedPairs pairs = prefs.savedPairs();
                        if (pairs.save(current.flattenToString(), second.flattenToString(), prefs.splitRatio())) {
                            prefs.setSavedPairs(pairs);
                            splitTrace("saved-pair-recorded");
                        }
                    }
                    long now = System.currentTimeMillis();
                    if (SplitResumePolicy.shouldRefreshObservedRecord(state.getBoolean(ProfileContract.SPLIT_VISIBLE),
                            target,lastResumeWrite,now)) {
                        prefs.saveObservedSplit(current, second, prefs.splitRatio(), now);
                        lastResumeWrite = now;
                        // say what was restored. Windows only; each app restores its own content.
                        if (restoringSplit) toast(getString(R.string.nl_split_restored));
                        restoringSplit = false;
                        splitTrace("observed-record-saved");
                    }
                } else if (splitRequested && splitConfirmed && !enabled) {
                    splitFailed();
                    return;
                } else if (splitRequested && !observed) {
                    if (splitConfirmed) {
                        splitConfirmed = false;
                        lastResumeWrite = 0L;
                        prefs.clearSplitResume();
                        verificationDeadline = android.os.SystemClock.elapsedRealtime() + 20000L;
                    }
                }
                refreshSplitControl();
            } else if (splitConfirmed && android.os.SystemClock.elapsedRealtime() - lastObservation >= 10000L) {
                // A stale observation cannot keep advertising a confirmed split.
                splitConfirmed = false;
                prefs.clearSplitResume();
                lastResumeWrite = 0L;
                verificationDeadline = android.os.SystemClock.elapsedRealtime() + 20000L;
                refreshSplitControl();
            }
            if (splitRequested && !splitConfirmed && android.os.SystemClock.elapsedRealtime() >= verificationDeadline) {
                splitFailed();
                return;
            }
            if (splitRequested) scheduleSplitPoll(1500);
        });
    }

    private boolean tryRestoreSplit() {
        if (!restoreEligible || !appsLoaded || !ready || !resumed || dockPx <= 0) return false;
        restoreEligible = false;
        if (!host.canSplit()) { splitTrace("restore-unsupported"); return false; }
        ComponentName a = prefs.resumeFirst(), b = prefs.resumeSecond();
        boolean validRecord = a != null && b != null && SplitResumePolicy.eligible(prefs.resumeObservedAt(), System.currentTimeMillis(),
                prefs.resumeRatio(), a.getPackageName(), b.getPackageName());
        boolean firstAvailable = validRecord && catalog.find(a.flattenToString()) != null;
        boolean secondAvailable = validRecord && catalog.find(b.flattenToString()) != null;
        splitTrace("restore-record=" + validRecord + "; first-available=" + firstAvailable + "; second-available=" + secondAvailable);
        if (!validRecord) { prefs.clearSplitResume(); return false; }
        if (!firstAvailable || !secondAvailable) return false;
        restoringSplit = true;
        autoLaunch.cancel();
        prefs.setSplitRatio(prefs.resumeRatio());
        requestSplit(a, b);
        return true;
    }

    private void invalidateSingleLaunch() {
        backFallback.invalidate();
        waitingTap.clear();
        if (launchRequests.invalidate()) {
            // An issued request may already have reached the host. Do not assume the old task is still current.
            current = null;
            target = false;
        }
    }

    private void launch(ComponentName component) {
        backFallback.invalidate();
        if (component == null || splitPending) return;
        if (resetInterruptedSplit) { showStatus(R.string.nl_status_connecting); layoutChanged(); return; }
        if (!host.connected()) { showStatus(R.string.nl_status_standalone); return; }
        if (!host.canLaunch()) { showStatus(R.string.nl_status_no_launch); return; }
        if (!ready) {
            // The tap is not lost: the app opens as soon as the host has answered.
            waitingTap.keep(component, android.os.SystemClock.elapsedRealtime());
            showStatus(R.string.nl_status_connecting);
            layoutChanged();
            return;
        }
        // Also asked for the app that was opened last: the host shows it at once if it is still there,
        // and starts it again if it is not.
        final int run = session;
        boolean superseding = launchRequests.pending();
        final var ticket = launchRequests.begin(run, component);
        if (ticket == null) return;
        if (superseding) current = null;
        host.launch(component, accepted -> {
            if (!launchRequests.complete(ticket, session) || !started) return;
            if (!accepted) { showStatus(R.string.nl_status_rejected); return; }
            // Accepted means queued; NewEra still validates and places the window.
            current = component;
            prefs.rememberOpened(component);
            target = true;
            hideStatus();
            showPage(page);
            layoutChanged();
        });
    }

    private void watchApp() {
        main.removeCallbacks(appPoll);
        appWatch.restart();
        if (target && !splitRequested && host.canAppStatus()) main.postDelayed(appPoll, APP_POLL_MS);
    }

    private void readAppStatus() {
        if (!started || !target || splitRequested || splitPending || !host.canAppStatus()) return;
        final int run = session;
        final ComponentName shown = current;
        host.appStatus(state -> {
            if (!started || run != session || !target || launchRequests.pending() || !java.util.Objects.equals(shown, current)) return;
            if (!appWatch.closed(state)) { main.postDelayed(appPoll, APP_POLL_MS); return; }
            // The host already shows the launcher again; the dock and the cards follow.
            target = false;
            current = null;
            showPage(page);
            layoutChanged();
        });
    }

    /** A question first: a long press on the dock may happen by accident. An open app would cover the question. */
    @Override public void holdDockApp(AppEntry app) {
        if (target) return;
        new AlertDialog.Builder(this).setTitle(app.label)
                .setItems(new String[]{getString(R.string.nl_dock_remove)}, (dialog, which) -> {
                    if (prefs.favorites().contains(app.key)) toggleFavorite(app);
                }).setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    private void toggleFavorite(AppEntry app) {
        Favorites favorites = prefs.favorites();
        if (favorites.contains(app.key)) {
            favorites.remove(app.key);
            toast(getString(R.string.nl_apps_unpinned, app.label));
        } else if (favorites.add(app.key)) {
            toast(getString(R.string.nl_apps_pinned, app.label));
        } else {
            toast(getString(R.string.nl_apps_full));
            return;
        }
        prefs.setFavorites(favorites);
    }

    private void toast(String text) {
        status.setText(text);
        Ui.visible(status, true);
        main.removeCallbacks(hideStatusLater);
        main.postDelayed(hideStatusLater, 2500);
    }

    private final Runnable hideStatusLater = this::hideStatus;

    // ---------------------------------------------------------------- host layout

    /** Any change to the music column, dock or target visibility must be reported again. */
    private void layoutChanged() {
        backFallback.invalidate();
        invalidateNotifications();
        cancelCatalogGesture();
        invalidateMedia();
        syncWeather();
        if (splitPending) {
            // Insets, viewport or widget changes must not cancel the active split ticket.
            // Completion/reset republishes geometry using the latest measured viewport.
            main.removeCallbacks(layoutRetry);
            splitTrace("dashboard-layout-deferred-during-split");
            return;
        }
        ready = false;
        setHostObservation(com.newera.launcher.core.HostObservation.classify(started, host.connected(),
                getDisplay()!=null && getDisplay().getDisplayId()!=Display.DEFAULT_DISPLAY, host.canChrome()));
        layoutRevision++;
        updateCatalogControl();
        workspaceTicket++;
        attempts = 0;
        main.removeCallbacks(layoutRetry);
        main.removeCallbacks(mediaPoll);
        main.removeCallbacks(notificationPoll);
        if (started) main.post(layoutRetry);
    }

    private void publishLayout() {
        if (!started || splitPending) return;
        Display display = getDisplay();
        if (!host.connected() || display == null || display.getDisplayId() == Display.DEFAULT_DISPLAY || !host.canChrome()) {
            setHostObservation(com.newera.launcher.core.HostObservation.classify(started, host.connected(),
                    display!=null && display.getDisplayId()!=Display.DEFAULT_DISPLAY, host.canChrome()));
            side.showNothing();
            showNotifications(false, 0);
            showStatus(R.string.nl_status_standalone);
            return;
        }
        final int run = session, revision = layoutRevision;
        requestDashboardGeometry(accepted -> {
            if (!started || splitPending || run != session || revision != layoutRevision) return;
            ready = accepted;
            setHostObservation(accepted ? com.newera.launcher.core.HostObservation.ACCEPTED
                    : com.newera.launcher.core.HostObservation.WAITING);
            updateCatalogControl();
            if(accepted) traceCatalogControls();
            if (accepted && resetInterruptedSplit && host.canSplit()) {
                ready = false;
                setHostObservation(com.newera.launcher.core.HostObservation.WAITING);
                // A dashboard update and split reset share the host's layout reservation.
                // Do not immediately submit a second request into the same busy slot.
                main.postDelayed(() -> submitSplitReset(run, revision, 0), LAYOUT_RETRY_MS);
                return;
            }
            if (accepted) {
                if (status.getText().toString().equals(getString(R.string.nl_status_connecting))
                        || status.getText().toString().equals(getString(R.string.nl_status_unavailable))) hideStatus();
                readMedia();
                readNotifications();
                if (splitRequested) scheduleSplitPoll(650);
                watchApp();
                ComponentName waiting = waitingTap.take(android.os.SystemClock.elapsedRealtime());
                if (waiting != null) launch(waiting);
                else maybeAutoLaunch();
            } else if (++attempts < LAYOUT_ATTEMPTS) {
                main.postDelayed(layoutRetry, LAYOUT_RETRY_MS);
            } else if (catalogRequested) {
                catalogRequested=false;
                showPage(Page.HOME);
                showStatus(R.string.nl_catalog_fallback);
                layoutChanged();
            } else if (desiredEdge >= 0) {
                android.util.Log.w("NewEraLauncher", "fallback; reason=request-rejected");
                desiredEdge = -1;
                placementUserRequested = false;
                showStatus(R.string.nl_dock_placement_fallback);
                layoutChanged();
            } else {
                setHostObservation(com.newera.launcher.core.HostObservation.UNCONFIRMED);
                showStatus(R.string.nl_status_unavailable);
            }
        });
    }

    private void requestDashboardGeometry(java.util.function.Consumer<Boolean> done) {
        if (catalogRequested && host.canCatalogWorkspace() && target && current!=null && !splitRequested) {
            requestCatalogGeometry(done);
            return;
        }
        if (desiredEdge >= 0 && host.canEdgeWorkspace() && viewportWidth > 0 && viewportHeight > 0) {
            requestConfirmedWorkspace(splitRequested && !resetInterruptedSplit,target,done);
            return;
        }
        // Return to legacy only after its request has been accepted. Keep prior local controls until then.
        boolean music = viewportWidth > 0 && viewportHeight > 0 &&
                AdaptiveWorkspace.measure(viewportWidth,viewportHeight,density(),hostDensity,prefs.musicVisible()).music();
        int bottom = legacyDockThickness();
        final int run=session, rev=layoutRevision;
        host.setLayout(music,prefs.musicOnRight(),target,bottom,accepted -> {
            if (!started || run!=session || rev!=layoutRevision) return;
            if (accepted && (appliedEdge>=0 || catalogApplied!=null)) { appliedEdge=-1; appliedEdgePx=0; catalogApplied=null; arrange(); }
            if (accepted && placementUserRequested && desiredEdge<0) {
                prefs.setDockEdge(-1);
                placementUserRequested=false;
                toast(getString(R.string.nl_dock_placement_confirmed));
            }
            done.accept(accepted);
        });
    }

    private int legacyDockThickness() {
        if (viewportWidth<=0 || viewportHeight<=0) return Ui.dp(this,AdaptiveWorkspace.DEFAULT_DOCK_DP);
        return AdaptiveWorkspace.measure(viewportWidth,viewportHeight,density(),hostDensity,false).dockPx();
    }

    private void requestSplitGeometry(boolean enabled, boolean shown, java.util.function.Consumer<Boolean> done) {
        if (desiredEdge>=0 && host.canEdgeWorkspace()) requestConfirmedWorkspace(enabled,shown,done);
        else host.setSplitLayout(enabled,prefs.splitRatio(),legacyDockThickness(),done);
    }

    private void requestConfirmedWorkspace(boolean enabled, boolean shown, java.util.function.Consumer<Boolean> done) {
        final int run=session, edge=desiredEdge, width=viewportWidth, height=viewportHeight, ratio=prefs.splitRatio();
        final long ticket=++workspaceTicket;
        final long revision=lastWireRevision=Math.max(lastWireRevision+1,android.os.SystemClock.elapsedRealtimeNanos());
        int axis=edge==ProfileContract.EDGE_LEFT || edge==ProfileContract.EDGE_RIGHT ? width : height;
        final int thickness=DashboardGeometry.clampDock(Ui.dp(this,AdaptiveWorkspace.DEFAULT_DOCK_DP),axis,hostDensity);
        final long deadline=android.os.SystemClock.elapsedRealtime()+8000L;
        if (thickness<=0 || width<=0 || height<=0) { failWorkspace(done); return; }
        host.requestWorkspace(edge,thickness,shown,enabled,ratio,revision,accepted -> {
            if (!liveWorkspace(run,ticket)) return;
            if (!accepted) { done.accept(false); return; }
            awaitWorkspace(run,ticket,revision,edge,thickness,width,height,enabled,shown,ratio,deadline,done);
        });
    }

    private void requestCatalogGeometry(java.util.function.Consumer<Boolean> done) {
        final int run=session,edge=desiredEdge,width=viewportWidth,height=viewportHeight,ratio=catalogRatio;
        final long ticket=++workspaceTicket;
        final long revision=lastWireRevision=Math.max(lastWireRevision+1,android.os.SystemClock.elapsedRealtimeNanos());
        final int axis=edge==2||edge==3?width:height;
        final int thickness=DashboardGeometry.clampDock(Ui.dp(this,AdaptiveWorkspace.DEFAULT_DOCK_DP),axis,hostDensity);
        if(thickness<=0||width<=0||height<=0){catalogRequested=false;done.accept(false);return;}
        final long deadline=android.os.SystemClock.elapsedRealtime()+8000L;
        host.requestCatalogWorkspace(edge,thickness,ratio,false,revision,accepted->{
            if(!liveWorkspace(run,ticket))return;
            if(!accepted){done.accept(false);return;}
            awaitCatalog(run,ticket,revision,edge,thickness,width,height,ratio,deadline,done);
        });
    }

    private void awaitCatalog(int run,long ticket,long revision,int edge,int thickness,int width,int height,
            int ratio,long deadline,java.util.function.Consumer<Boolean> done) {
        main.postDelayed(()->{
            if(!liveWorkspace(run,ticket))return;
            if(android.os.SystemClock.elapsedRealtime()>=deadline){
                catalogRequested=false;
                showPage(Page.HOME);
                showStatus(R.string.nl_catalog_fallback);
                done.accept(false);
                return;
            }
            host.workspaceStatus(state->{
                if(!liveWorkspace(run,ticket))return;
                CatalogConfirmation.Applied bounds=null;
                if(state!=null&&state.getLong(ProfileContract.WORKSPACE_REVISION,-1)==revision
                        &&state.getInt(ProfileContract.WORKSPACE_EDGE,-1)==edge
                        &&state.getBoolean(ProfileContract.WORKSPACE_CATALOG)
                        &&state.containsKey(ProfileContract.WORKSPACE_CATALOG_FIRST)
                        &&!state.getBoolean(ProfileContract.WORKSPACE_CATALOG_FIRST)
                        &&state.getBoolean(ProfileContract.WORKSPACE_VISIBLE)
                        &&!state.getBoolean(ProfileContract.WORKSPACE_SPLIT)){
                    bounds=CatalogConfirmation.measure(edge,thickness,width,height,ratio,false,
                        state.getIntArray(ProfileContract.WORKSPACE_DOCK),state.getIntArray(ProfileContract.WORKSPACE_CONTENT),
                        state.getIntArray(ProfileContract.WORKSPACE_FIRST),state.getIntArray(ProfileContract.WORKSPACE_CATALOG_BOUNDS));
                }
                if(bounds!=null&&width==viewportWidth&&height==viewportHeight){
                    appliedEdge=edge;appliedEdgePx=thickness;catalogApplied=bounds;
                    showPage(Page.APPS);arrange();
                    android.util.Log.i("NewEraLauncher","catalog-confirmed; edge="+edge+"; ratio="+ratio+"; revision="+revision);
                    done.accept(true);
                }else awaitCatalog(run,ticket,revision,edge,thickness,width,height,ratio,deadline,done);
            });
        },650);
    }

    private boolean liveWorkspace(int run,long ticket) {
        return started && run==session && ticket==workspaceTicket;
    }

    private void awaitWorkspace(int run,long ticket,long revision,int edge,int thickness,int width,int height,
            boolean enabled,boolean shown,int ratio,long deadline,java.util.function.Consumer<Boolean> done) {
        main.postDelayed(() -> {
            if (!liveWorkspace(run,ticket)) return;
            if (android.os.SystemClock.elapsedRealtime()>=deadline) { failWorkspace(done); return; }
            host.workspaceStatus(state -> {
                if (!liveWorkspace(run,ticket)) return;
                int confirmed=0;
                if (state!=null && state.getLong(ProfileContract.WORKSPACE_REVISION,-1)==revision
                        && state.getInt(ProfileContract.WORKSPACE_EDGE,-1)==edge
                        && state.containsKey(ProfileContract.WORKSPACE_SPLIT) && state.getBoolean(ProfileContract.WORKSPACE_SPLIT)==enabled
                        && state.containsKey(ProfileContract.WORKSPACE_VISIBLE) && state.getBoolean(ProfileContract.WORKSPACE_VISIBLE)==shown) {
                    confirmed=WorkspaceConfirmation.confirmedThickness(edge,thickness,width,height,enabled,ratio,
                            state.getIntArray(ProfileContract.WORKSPACE_DOCK),state.getIntArray(ProfileContract.WORKSPACE_CONTENT),
                            state.getIntArray(ProfileContract.WORKSPACE_FIRST),state.getIntArray(ProfileContract.WORKSPACE_SECOND));
                }
                if (confirmed>0 && width==viewportWidth && height==viewportHeight) {
                    if (appliedEdge!=edge || appliedEdgePx!=confirmed || catalogApplied!=null) {
                        appliedEdge=edge; appliedEdgePx=confirmed; catalogApplied=null; arrange();
                    }
                    if (placementUserRequested) {
                        prefs.setDockEdge(edge); placementUserRequested=false;
                        toast(getString(R.string.nl_dock_placement_confirmed));
                    }
                    android.util.Log.i("NewEraLauncher", "confirmed; edge=" + edge + "; split=" + enabled + "; visible=" + shown + "; revision=" + revision);
                    done.accept(true);
                } else awaitWorkspace(run,ticket,revision,edge,thickness,width,height,enabled,shown,ratio,deadline,done);
            });
        },650);
    }

    private void failWorkspace(java.util.function.Consumer<Boolean> done) {
        android.util.Log.w("NewEraLauncher", "fallback; reason=observation-timeout-or-invalid-geometry");
        desiredEdge=-1;
        placementUserRequested=false;
        showStatus(R.string.nl_dock_placement_fallback);
        done.accept(false);
    }

    private boolean liveReset(int run, int revision) {
        return started && run == session && revision == layoutRevision && resetInterruptedSplit;
    }

    private void submitSplitReset(int run, int revision, int attempt) {
        if (!liveReset(run, revision)) return;
        requestSplitGeometry(false, target, accepted -> {
            if (!liveReset(run, revision)) return;
            splitTrace("reset-layout-accepted=" + accepted + "; attempt=" + attempt);
            if (!accepted) {
                retrySplitReset(run, revision, attempt);
                return;
            }
            main.postDelayed(() -> {
                if (!liveReset(run, revision)) return;
                host.splitStatus(observed -> {
                    if (!liveReset(run, revision)) return;
                    if (observed != null && observed.containsKey(ProfileContract.SPLIT_ENABLED)
                            && !observed.getBoolean(ProfileContract.SPLIT_ENABLED)) {
                        splitTrace("reset-layout-observed");
                        resetInterruptedSplit = false;
                        layoutChanged();
                    } else retrySplitReset(run, revision, attempt);
                });
            }, LAYOUT_RETRY_MS);
        });
    }

    private void retrySplitReset(int run, int revision, int attempt) {
        if (!liveReset(run, revision)) return;
        if (attempt + 1 < LAYOUT_ATTEMPTS) {
            main.postDelayed(() -> submitSplitReset(run, revision, attempt + 1), LAYOUT_RETRY_MS);
        } else {
            splitTrace("reset-layout-unconfirmed");
            showStatus(R.string.nl_status_unavailable);
        }
    }

    private void maybeAutoLaunch() {
        if (!appsLoaded || !ready || !resumed || splitRequested || splitPending || resetInterruptedSplit || launchRequests.pending()) return;
        if (tryRestoreSplit()) return;
        if (!autoLaunch.shouldFire(connection, ready, resumed)) return;
        ComponentName nav = prefs.navigationApp();
        if (nav != null) launch(nav);
    }

    // ---------------------------------------------------------------- polling

    private boolean mediaWanted() {
        return started && ready && !splitRequested && !splitPending && !resetInterruptedSplit
                && host.canMedia() && (viewportMusic || (!target && page == Page.HOME && home.showsMusic()));
    }

    private void invalidateMedia() {
        mediaRevision++;
        main.removeCallbacks(mediaPoll);
    }

    @Override public void media(int command) {
        if (!mediaWanted()) return;
        final int run = session;
        final long revision = mediaRevision;
        host.media(command, ok -> {
            if (run != session || revision != mediaRevision || !mediaWanted()) return;
            main.removeCallbacks(mediaPoll);
            main.postDelayed(mediaPoll, 300);
        });
    }

    private void readMedia() {
        main.removeCallbacks(mediaPoll);
        final long revision = mediaRevision;
        final long poll = ++mediaPollSequence;
        if (!mediaWanted()) {
            // The last track would be wrong soon. While the host prepares, the card keeps what it shows.
            if (ready && !host.canMedia()) { home.setMusicDenied(); side.showNoAccess(); }
            return;
        }
        final int run = session;
        host.nowPlaying(track -> {
            if (run != session || revision != mediaRevision || poll != mediaPollSequence || !mediaWanted()) return;
            side.showTrack(track);
            home.setMusic(track);
            main.postDelayed(mediaPoll, MEDIA_POLL_MS);
        });
    }

    private boolean notificationsWanted() {
        return started && resumed && ready && !splitPending && !resetInterruptedSplit && host.canNotifications();
    }

    private void invalidateNotifications() {
        notificationGate.invalidate();
        main.removeCallbacks(notificationPoll);
        showNotifications(false, 0);
    }

    private void readNotifications() {
        main.removeCallbacks(notificationPoll);
        if (!notificationsWanted()) { invalidateNotifications(); return; }
        var ticket = notificationGate.begin(session, android.os.SystemClock.elapsedRealtime(), NOTIFICATION_POLL_MS);
        if (ticket == null) {
            long delay = notificationGate.remainingDelay(android.os.SystemClock.elapsedRealtime(), NOTIFICATION_POLL_MS);
            if (delay > 0) main.postDelayed(notificationPoll, delay);
            return;
        }
        host.notificationStatus(true, bundle -> {
            if (!notificationGate.complete(ticket, session) || !notificationsWanted()) return;
            boolean enabled = bundle != null && bundle.getBoolean("enabled");
            showNotifications(enabled, bundle == null ? 0 : bundle.getInt("count"));
            main.postDelayed(notificationPoll, NOTIFICATION_POLL_MS);
        });
    }

    private void showNotifications(boolean available, int count) {
        if (dock != null && dock.setNotifications(available, count)) refreshDock();
    }

    private boolean weatherWanted() {
        return started && prefs.weather() && prefs.weatherPlace() != null
                && page == Page.HOME && !target && home.showsWeather();
    }

    private void syncWeather() {
        boolean wanted = weatherWanted();
        if (weatherDemand == wanted) return;
        weatherDemand = wanted;
        weatherWork.invalidate();
        weatherMain.removeCallbacks(weatherRefresh);
        // The last weather stays while an app is open; it is asked again when Home is back.
        if (wanted) refreshWeather();
    }

    private void refreshWeather() {
        weatherMain.removeCallbacks(weatherRefresh);
        if (!weatherWanted()) { syncWeather(); return; }
        long wait = weatherFresh - android.os.SystemClock.elapsedRealtime();
        if (wait > 0) { weatherMain.postDelayed(weatherRefresh, wait); return; }
        var ticket = weatherWork.begin();
        if (ticket == null) return;
        final var place = prefs.weatherPlace();
        weatherWorker.execute(() -> {
            final String line = Weather.fetch(place);
            weatherMain.post(() -> {
                if (isDestroyed()) return;
                boolean current = weatherWork.complete(ticket);
                if (!weatherWanted()) { syncWeather(); return; }
                if (!current) { refreshWeather(); return; }
                home.setWeather(line);
                // Coming back to Home does not ask the service again within ten minutes.
                weatherFresh = line == null ? 0 : android.os.SystemClock.elapsedRealtime() + 10 * 60 * 1000L;
                weatherMain.postDelayed(weatherRefresh, WEATHER_REFRESH_MS);
            });
        });
    }

    // ---------------------------------------------------------------- motion

    /** The user setting, Android's "Remove animations" and the (unknown) driving state. */
    private void applyMotion(boolean existingViews) {
        boolean reduced = com.newera.launcher.core.MotionPolicy.reduced(prefs.reduceMotion(),
                android.animation.ValueAnimator.areAnimatorsEnabled(),
                EditingContext.current());
        Ui.setMotionReduced(existingViews ? getWindow().getDecorView() : null, reduced);
    }

    // ---------------------------------------------------------------- settings changes

    @Override public void onSharedPreferenceChanged(SharedPreferences shared, String key) {
        if (key == null) return;
        switch (key) {
            case "music_visible":
            case "music_right":
                arrange();
                layoutChanged();
                break;
            case "native_widgets":
                refreshNativeWidgets();
                break;
            case "home_widget_layout":
                home.reloadLayout();
                if (page == Page.SETTINGS && settings != null) settings.rebuild();
                syncWeather();
                readMedia();
                break;
            case "clock_24h":
                updateClock();
                break;
            case "reduce_motion":
                applyMotion(true);
                break;
            case "theme":
                // Views take their colors when built; recreation is the same path as a rotation.
                if (prefs.palette() != Ui.palette()) recreate();
                break;
            case "favorites": {
                Favorites favorites = prefs.favorites();
                refreshFavorites(favorites);
                refreshDrawerFavorites(favorites);
                break;
            }
            case "navigation_app":
            case "voice_app":
            case "phone_app":
                refreshFavorites();
                break;
            case "weather":
                home.reloadLayout();
                syncWeather();
                break;
            case "weather_place":
                weatherWork.invalidate();
                weatherFresh = 0;
                home.setWeather(null);
                if (weatherWanted()) refreshWeather(); else syncWeather();
                break;
            default:
                break;
        }
    }
}
