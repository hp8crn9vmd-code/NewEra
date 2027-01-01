package com.newera.launcher;

import android.app.Activity;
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
import com.newera.launcher.core.CardGrid;
import com.newera.launcher.core.CatalogIndex;
import com.newera.launcher.core.SavedPairs;
import com.newera.launcher.core.SavedWorkspaces;
import com.newera.launcher.core.WorkspaceRestore;
import com.newera.launcher.core.LaunchRequestGate;
import com.newera.launcher.core.ClockText;
import com.newera.launcher.core.AdaptiveWorkspace;
import com.newera.launcher.core.DockPresentation;
import com.newera.launcher.core.EditingContext;
import com.newera.launcher.core.InterfaceScale;
import com.newera.launcher.core.OpenApps;
import com.newera.launcher.core.WorkspaceConfirmation;
import com.newera.launcher.core.WorkspaceChoice;
import com.newera.launcher.core.WorkspaceMode;
import com.newera.launcher.core.WorkspaceRenderPlan;
import com.newera.launcher.core.CatalogConfirmation;
import com.newera.launcher.core.CatalogDrag;
import android.view.MotionEvent;
import com.newera.launcher.core.DashboardGeometry;
import com.newera.launcher.host.HostLink;
import com.newera.launcher.settings.Prefs;
import com.newera.launcher.ui.AppDrawer;
import com.newera.launcher.ui.DockBar;
import com.newera.launcher.ui.HomePage;
import com.newera.launcher.ui.Sheet;
import com.newera.launcher.ui.Ui;
import com.headswap.desk.component.api.ProfileSession;

import java.util.ArrayList;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/**
 * The car-screen desktop. NewEra opens this Activity on the head-unit display and
 * draws the live app window over the area this class leaves free (see DashboardGeometry).
 * Everything else on screen belongs to this Activity.
 */
public final class LauncherActivity extends Activity implements DockBar.Actions,
        HomePage.Actions, SharedPreferences.OnSharedPreferenceChangeListener {
    private enum Page { HOME, APPS }

    private static final long LAYOUT_RETRY_MS = 650, NOTIFICATION_POLL_MS = 1000;
    private static final int LAYOUT_ATTEMPTS = 8;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final com.newera.launcher.core.LatestCatalogWork catalogWork = new com.newera.launcher.core.LatestCatalogWork();
    private final com.newera.launcher.core.CatalogLabelCache catalogLabels = new com.newera.launcher.core.CatalogLabelCache(256,120000L);
    private final HostLink host = new HostLink();
    private final LaunchRequestGate<ComponentName> launchRequests = new LaunchRequestGate<>();
    private final com.newera.launcher.core.WaitingTap<ComponentName> waitingTap = new com.newera.launcher.core.WaitingTap<>();
    private final com.newera.launcher.core.AppWatch appWatch = new com.newera.launcher.core.AppWatch();
    private final Runnable appPoll = this::readAppStatus;
    private static final long APP_POLL_MS = 1000L;
    public static final String ACTION_OPEN_PHONE = "com.newera.app.OPEN_PROJECTED_PHONE";
    /** The driver wants the whole screen for the app in front, or other sizes. NewEra answers with a page of its own. */
    public static final String ACTION_SCREEN = "com.newera.app.PROJECTED_SCREEN";
    /** To the page of NewEra Phone, which NewEra draws above this launcher: one of these steps. Left, it stays in the bar; closed, it does not. */
    public static final String ACTION_PHONE_STEP = "com.newera.app.PROJECTED_PHONE_STEP", EXTRA_STEP = "step",
            PHONE_BACK = "back", PHONE_LEAVE = "leave", PHONE_CLOSE = "close", PHONE_CHOICE = "choice", PHONE_STATE = "state";
    /** From NewEra: whether that page is in front, whether it is open at all, and whether the person wants the phone app of the phone instead. */
    public static final String ACTION_PHONE = "com.newera.app.LAUNCHER_PHONE", EXTRA_OPEN = "open", EXTRA_STAYS = "stays", EXTRA_OWN_PHONE = "own_phone_app";
    /** The size of the bar in percent. It comes with every start and with {@link #ACTION_PHONE}. */
    public static final String EXTRA_BAR = "bar_percent";
    /** What the driver said while no app was open: one of the apps, or words to search for. */
    public static final String ACTION_VOICE = "com.newera.app.LAUNCHER_VOICE", EXTRA_APP = "app", EXTRA_WORDS = "words";
    private final com.newera.launcher.core.BackFallbackGate backFallback = new com.newera.launcher.core.BackFallbackGate();
    private final Runnable layoutRetry = this::publishLayout, notificationPoll = this::readNotifications;

    private Prefs prefs;
    private IconCache icons;
    private LinearLayout root, workspace;
    private FrameLayout mainArea;
    private String defaultDialerPackage;
    private HomePage home;
    private AppDrawer drawer;
    private DockBar dock;
    private TextView status;
    private TextView divider;
    private boolean dividerHorizontal;
    private CatalogDrag.Gesture catalogGesture;

    /** Density of the display. The launcher itself may draw larger ({@link InterfaceScale}), the host measures in this one. */
    private float hostDensity = 1f;
    private final OpenApps openApps = new OpenApps();
    private CatalogIndex<AppEntry> catalog = CatalogIndex.of(List.of(), app -> app.key);
    private Page page = Page.HOME;
    private boolean started, resumed, ready, target;
    /** NewEra Phone lies above the launcher and the open app. {@link #ownPhone}: the person uses another phone app. */
    private boolean phoneOpen, ownPhone;
    private int barPercent = 100;
    /** The free place of Home that the next tap on the page with all apps fills, or -1. */
    private int placeToFill = -1;
    private ComponentName current;
    private ComponentName second;
    private boolean splitRequested, splitPending, splitConfirmed;
    private boolean appsLoaded, resetInterruptedSplit;
    private long verificationDeadline, lastObservation;
    private final Runnable splitPoll = this::readSplitStatus;
    private int splitOperation;
    /** Set by a user pair choice; cleared on reset and consumed by the first exact observation. */
    private boolean saveConfirmedPair;
    private static final String SPLIT_LOG = "NewEraLauncher";
    private void splitTrace(String event) { android.util.Log.i(SPLIT_LOG, event); }
    /** Connection changes only when NewEra hands over a new session; session also changes on every stop. */
    private int connection, session, attempts, layoutRevision, dockPx;
    private final com.newera.launcher.core.PollGate notificationGate = new com.newera.launcher.core.PollGate();
    private int viewportWidth, viewportHeight;
    private int desiredEdge = -1, appliedEdge = -1, appliedEdgePx;
    private long workspaceTicket, lastWireRevision, choiceEpoch;
    private boolean placementUserRequested;
    private boolean catalogRequested;
    private int catalogRatio = 650;
    private CatalogConfirmation.Applied catalogApplied;
    private WorkspaceRenderPlan renderedWorkspace;
    private WorkspaceMode observedMode;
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
                InterfaceScale.factor(screen.screenWidthDp, screen.screenHeightDp, screen.densityDpi)));
    }

    @Override protected void onCreate(Bundle state) {
        prefs = new Prefs(this);
        prefs.tidy();
        Ui.setPalette(prefs.palette().forProjection());
        super.onCreate(state);
        getWindow().setDecorFitsSystemWindows(false);
        Ui.applyWindow(getWindow());
        applyMotion(false);
        icons = new IconCache(this);
        if (state != null) {
            page = Page.values()[Math.max(0, Math.min(Page.values().length - 1, state.getInt("page")))];
            target = state.getBoolean("target");
            current = ComponentName.unflattenFromString(String.valueOf(state.getString("current")));
            second = ComponentName.unflattenFromString(String.valueOf(state.getString("second")));
            List<String> open = state.getStringArrayList("open_apps");
            if (open != null) open.forEach(openApps::opened);
            splitRequested = state.getBoolean("split_requested") && current != null && second != null;
            resetInterruptedSplit = state.getBoolean("split_interrupted");
        }
        barPercent = AdaptiveWorkspace.barPercent(state != null ? state.getInt("bar") : getIntent().getIntExtra(EXTRA_BAR, 100));
        buildViews();
        ownPhone = getIntent().getBooleanExtra(EXTRA_OWN_PHONE, false);
        connection = session = host.attach(ProfileSession.from(getIntent()));
        desiredEdge = host.canEdgeWorkspace() ? prefs.dockEdge() : -1;
        if (!host.canSplit()) { splitRequested = false; second = null; resetInterruptedSplit = false; }
        if (resetInterruptedSplit) { splitRequested = false; second = null; target = false; }
        arrange();
        prefs.raw().registerOnSharedPreferenceChangeListener(this);
        IntentFilter packages=new IntentFilter();
        packages.addAction(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_REPLACED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addDataScheme("package");
        registerReceiver(catalogChanges,packages,Context.RECEIVER_EXPORTED);
        registerReceiver(voiceAnswers, new IntentFilter(ACTION_VOICE), Context.RECEIVER_NOT_EXPORTED);
        registerReceiver(phoneState, new IntentFilter(ACTION_PHONE), Context.RECEIVER_NOT_EXPORTED);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("page", page.ordinal());
        state.putBoolean("target", target);
        state.putInt("bar", barPercent);
        state.putStringArrayList("open_apps", new ArrayList<>(openApps.items()));
        if (current != null) state.putString("current", current.flattenToString());
        if (second != null) state.putString("second", second.flattenToString());
        state.putBoolean("split_requested", splitRequested && !splitPending);
        state.putBoolean("split_interrupted", resetInterruptedSplit || splitPending);
    }

    @Override protected void onNewIntent(Intent intent) {
        invalidateNotifications();
        invalidateSingleLaunch();
        cancelCatalogGesture();
        drawer.cancelCatalogResize();
        super.onNewIntent(intent);
        setIntent(intent);
        ownPhone = intent.getBooleanExtra(EXTRA_OWN_PHONE, false);
        setBar(intent.getIntExtra(EXTRA_BAR, barPercent));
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
        // Another connection, another empty screen.
        openApps.clear();
        second = null;
        splitRequested = false;
        splitPending = false;
        splitConfirmed = false;
        lastObservation = 0L;
        resetInterruptedSplit = false;
        splitOperation++;
        ready = false;
        refreshSplitControl();
        if (started) startSession();
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        icons.foreground(true);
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
        phoneStep(PHONE_STATE);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        applyMotion(true);
        readNotifications();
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
        cancelWorkspaceRestore();
        invalidateNotifications();
        invalidateSingleLaunch();
        cancelCatalogGesture();
        started = false;
        catalogWork.discardPending();
        icons.foreground(false);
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
        unregisterReceiver(voiceAnswers);
        unregisterReceiver(phoneState);
        catalogLabels.clear();
        main.removeCallbacksAndMessages(null);
        host.close();
        icons.shutdown();
        catalogWork.close();
        super.onDestroy();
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
            main.post(() -> { if (started && run == session) setApps(loaded); });
        });
        refreshSplitControl();
        showStatus(host.connected() ? R.string.nl_status_connecting : R.string.nl_status_standalone);
        layoutChanged();
    }

    // ---------------------------------------------------------------- views

    private void buildViews() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.palette().bg());

        workspace = new LinearLayout(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        workspace.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.addView(workspace, new LinearLayout.LayoutParams(-1, 0, 1));

        mainArea = new FrameLayout(this);
        home = new HomePage(this, icons, this);
        drawer = new AppDrawer(this, icons, this::chooseApp, this::holdApp);
        drawer.onSearchChanged(this::refreshDock);
        mainArea.addView(home, new FrameLayout.LayoutParams(-1, -1));
        mainArea.addView(drawer, new FrameLayout.LayoutParams(-1, -1));
        divider = Ui.text(this,"",18,true,R.color.nl_text);
        divider.setGravity(Gravity.CENTER);
        divider.setContentDescription(getString(R.string.nl_catalog_divider));
        // Drag only; the catalog's size slider is the accessible equivalent shown with it.
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        divider.setBackground(Ui.rounded(Ui.palette().surface(),Ui.dp(this,Ui.RADIUS_DP)));
        divider.setOnTouchListener(this::dragCatalog);
        mainArea.addView(divider,new FrameLayout.LayoutParams(1,1));
        Ui.visible(divider,false);

        status = Ui.text(this, "", 18, false, R.color.nl_text);
        status.setMaxLines(3);
        status.setGravity(Gravity.CENTER_VERTICAL);
        int pad = Ui.dp(this, 14);
        status.setPadding(Ui.dp(this, 20), pad, Ui.dp(this, 20), pad);
        status.setBackground(Ui.projectionPanel(this, Ui.palette(), Ui.RADIUS_DP));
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
        dock.setSize(barPercent);
        dockPx = Ui.dp(this, AdaptiveWorkspace.DEFAULT_DOCK_DP * barPercent / 100f);
        root.addView(dock, new LinearLayout.LayoutParams(-1, dockPx));
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int width = r - l, height = b - t;
            if (width <= 0 || height <= 0 || (width == viewportWidth && height == viewportHeight)) return;
            viewportWidth = width;
            viewportHeight = height;
            main.post(() -> {
                if (isDestroyed()) return;
                int previousDock = dockPx;
                updateWorkspacePolicy();
                if (previousDock != dockPx || desiredEdge >= 0) {
                    arrange();
                    layoutChanged();
                }
            });
        });

        drawer.setOnApplyWindowInsetsListener((view, insets) -> {
            int keyboard = drawer.editingSearch() ? insets.getInsets(WindowInsets.Type.ime()).bottom : 0;
            int drawerPadding = Ui.dp(this, AppDrawer.PADDING_DP);
            view.setPadding(drawerPadding, drawerPadding, 0, Math.max(0, keyboard - dockPx));
            return insets;
        });
        setContentView(root);
        arrange();
        showPage(page);
    }

    private void updateWorkspacePolicy() {
        if (viewportWidth <= 0 || viewportHeight <= 0) return;
        dockPx = appliedEdge >= 0 ? appliedEdgePx : AdaptiveWorkspace.dockPx(viewportHeight, density(), hostDensity, barPercent);
        positionDock();
    }

    private void arrange() {
        updateWorkspacePolicy();
        dock.setEdgeAvailable(host.canEdgeWorkspace(), appliedEdge >= 0);
        dock.setCatalogAvailable(host.canCatalogWorkspace(), catalogApplied != null);
        WorkspaceRenderPlan next = WorkspaceRenderPlan.measure(catalogApplied);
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
                case MAIN_ONLY -> workspace.addView(mainArea, new LinearLayout.LayoutParams(-1, -1));
            }
            renderedWorkspace = next;
        }
        positionCatalogDivider();
        updateCatalogControl();
        dock.setWorkspacesAvailable(host.canEdgeWorkspace() || host.canCatalogWorkspace() || host.canSplit());
        refreshDock();
        traceWorkspaceMode();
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
        new Sheet.Builder(this).setTitle(R.string.nl_dock_workspaces)
                .setItems(items.toArray(new String[0]), (dialog, index) -> {
                    if (!choiceToken.matches(workspaceChoice())) return;
                    if (index < available.size()) startWorkspaceRestore(available.get(index));
                    else removeWorkspace(available, choiceToken);
                }).setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    private void removeWorkspace(List<SavedWorkspaces.Workspace> available, WorkspaceChoice choiceToken) {
        String[] labels = available.stream().map(this::workspaceLabel).toArray(String[]::new);
        new Sheet.Builder(this).setTitle(R.string.nl_workspace_remove)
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
        divider.setBackground(new android.graphics.drawable.InsetDrawable(Ui.rounded(Ui.palette().surface(),Ui.dp(this,Ui.RADIUS_DP)),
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
            int[] xy=new int[2];dock.start.getLocationOnScreen(xy);
            android.util.Log.i("NewEraLauncher","apps; x="+(xy[0]+dock.start.getWidth()/2)+"; y="+(xy[1]+dock.start.getHeight()/2)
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
        new Sheet.Builder(this).setTitle(R.string.nl_dock_placement)
                .setChoices(lines(options),appliedEdge < 0 ? 4 : appliedEdge,(dialog,choice) -> {
                    if (!choiceToken.matches(workspaceChoice()) || !host.canEdgeWorkspace()) return;
                    catalogRequested=false;
                    desiredEdge = choice == 4 ? -1 : choice;
                    placementUserRequested = true;
                    target = false;
                    showPage(Page.HOME);
                    showStatus(R.string.nl_dock_placement_pending);
                    layoutChanged();
                }).setNegativeButton(R.string.nl_action_cancel,null).show();
    }

    private static List<Sheet.Item> lines(String[] titles) {
        List<Sheet.Item> lines = new java.util.ArrayList<>();
        for (String title : titles) lines.add(new Sheet.Item(title, ""));
        return lines;
    }

    private void showPage(Page next) {
        backFallback.invalidate();
        if (next != Page.APPS || target) drawer.dismissSearchInput();
        page = next;
        placeToFill = -1;
        drawer.setTitle(null);
        Ui.visible(home, next == Page.HOME);
        Ui.visible(drawer, next == Page.APPS);
        Ui.visible(divider, next == Page.APPS && catalogApplied != null);
        status.bringToFront();
        refreshSplitControl();
    }

    /** The dock follows what is in front: a page of the launcher, or an open app. */
    private void refreshDock() {
        if (dock == null) return;
        dock.setOnHome(page == Page.HOME && !target && !phoneOpen);
        dock.showVoice(host.canVoiceSearch());
        dock.setSearching(drawer.searching());
        AppEntry phone = DockBar.phone(this);
        dock.setOpenApps(openInBar(phone));
        markOpenCards();
        dock.setFrontApp(phoneOpen ? phone.component : target ? current : null);
        dock.show(DockPresentation.controls(target || phoneOpen, phoneOpen || host.canCloseApp(), page == Page.APPS, host.canSplit()));
    }

    /** All open apps, on every page. The phone is one of them, or the only way to it if neither Home nor the list leads there. */
    private List<AppEntry> openInBar(AppEntry phone) {
        List<AppEntry> open = new ArrayList<>();
        for (String key : openApps.items()) {
            AppEntry app = key.equals(phone.key) ? phone : catalog.find(key);
            // NewEra Phone stands for the phone app, unless the person prefers that one.
            if (app != null && (app == phone || ownPhone || !isDialer(app))) open.add(app);
        }
        if (appsLoaded && defaultDialerPackage != null && dialer() == null && !projectedPhoneCard() && !open.contains(phone)) open.add(0, phone);
        return open;
    }

    private float density() { return getResources().getDisplayMetrics().density; }

    @Override public void typeSearch() { if (!target && page == Page.APPS) searchApps(); }

    @Override public void searchApps() { drawer.toggleSearch(); refreshDock(); }

    private void showStatus(int message) {
        status.setText(message);
        Ui.visible(status, true);
    }

    private void hideStatus() { Ui.visible(status, false); }

    private void setApps(List<AppEntry> loaded) {
        catalog = CatalogIndex.of(loaded, app -> app.key);
        appsLoaded = true;
        android.telecom.TelecomManager telecom = getSystemService(android.telecom.TelecomManager.class);
        defaultDialerPackage = telecom == null ? null : telecom.getDefaultDialerPackage();
        com.newera.launcher.settings.FirstChoices.apply(this, prefs, loaded);
        String phone = DockBar.phone(this).key;
        openApps.removeIf(app -> !app.equals(phone) && catalog.find(app) == null);
        drawer.setApps(catalog.entries());
        refreshCards();
        refreshDock();
    }

    /** An app that is not installed any more leaves its card empty. The choice stays: the app may only be updated now. */
    private void refreshCards() {
        if (!appsLoaded) return;
        List<AppEntry> apps = new ArrayList<>();
        for (int card = 0; card < CardGrid.CARDS; card++) {
            AppEntry app = cardApp(card);
            apps.add(card == HomePage.PHONE && usesProjectedPhone(app) ? null : app);
        }
        home.show(apps, projectedPhoneCard());
        markOpenCards();
    }

    private boolean projectedPhoneCard() { return usesProjectedPhone(cardApp(HomePage.PHONE)); }

    /** What a card opens. The card of the phone needs no choice to open the phone app of the phone. */
    private AppEntry cardApp(int card) {
        AppEntry app = catalog.find(prefs.card(card));
        return app == null && card == HomePage.PHONE && ownPhone && !prefs.phoneChosen() ? dialer() : app;
    }

    /** The phone app of the phone. null if it cannot be opened like an app; then NewEra Phone stays. */
    private AppEntry dialer() {
        for (AppEntry app : catalog.entries()) if (isDialer(app)) return app;
        return null;
    }

    private void markOpenCards() {
        home.showOpen(app -> openApps.items().contains(app.flattenToString()), openApps.items().contains(DockBar.phone(this).key));
    }

    private void updateClock() {
        boolean h24 = prefs.clock24h();
        ClockText.Value value = ClockText.format(Instant.now(), ZoneId.systemDefault(), h24);
        dock.setClock(value.time(), value.date());
    }

    // ---------------------------------------------------------------- dock actions

    @Override public void home() {
        leavePhone();
        cancelWorkspaceRestoreByUser();
        invalidateSingleLaunch();
        catalogRequested=false;
        cancelPendingSplit();
        target = false;
        showPage(Page.HOME);
        layoutChanged();
    }

    /** One step back: in the app, out of a search, or from the list of apps to Home. In the bar, of the car and of the system. */
    @Override public void back() {
        if (phoneOpen) phoneStep(PHONE_BACK);
        else if (target) {
            if (!started || !resumed || launchRequests.pending() || splitPending || resetInterruptedSplit) return;
            var ticket = backFallback.begin(session, workspaceTicket, splitOperation);
            if (ticket == null) return;
            host.back(ok -> {
                boolean live = backFallback.complete(ticket,session,workspaceTicket,splitOperation);
                if (live && !ok && started && resumed && target && !launchRequests.pending() && !splitPending) home();
            });
        } else if (page != Page.HOME && !drawer.closeSearch()) {
            showPage(Page.HOME);
        }
    }

    @Override @SuppressWarnings("deprecation") public void onBackPressed() { back(); }

    /** Ends the app that the driver sees. Home shows at once; the app leaves the bar when Android has ended it. */
    @Override public void closeApp() {
        // What was there before is still behind it.
        if (phoneOpen) { closePhone(); return; }
        if (!target || !host.canCloseApp()) return;
        final int run = session;
        final AppEntry shown = current == null ? null : catalog.find(current.flattenToString());
        home();
        host.closeApp(closed -> {
            if (!started || run != session) return;
            if (closed == null) {
                toast(getString(R.string.nl_dock_not_closed, shown == null ? getString(R.string.nl_dock_this_app) : shown.label));
                return;
            }
            // Back may have uncovered another open app. The one that ended is the one that leaves.
            openApps.removeIf(app -> app.startsWith(closed + "/"));
            if (current != null && current.getPackageName().equals(closed)) current = null;
            refreshDock();
        });
    }

    @Override public void apps() {
        leavePhone();
        invalidateSingleLaunch();
        if (host.canCatalogWorkspace() && target && current!=null && !splitRequested && !splitPending && ready) {
            if (!catalogRequested) toggleCatalog();
            else { drawer.reset(); showPage(Page.APPS); }
            return;
        }
        catalogRequested=false;
        cancelPendingSplit();
        target = false;
        drawer.reset();
        showPage(Page.APPS);
        layoutChanged();
    }

    // ---------------------------------------------------------------- the cards of Home

    private boolean isDialer(AppEntry app) { return app.component.getPackageName().equals(defaultDialerPackage); }

    /** NewEra Phone opens: for the free card of the phone, and in the place of the phone app, unless the person prefers that one. */
    private boolean usesProjectedPhone(AppEntry app) {
        return app == null ? !prefs.phoneChosen() : isDialer(app) && !ownPhone;
    }

    private void phoneStep(String step) {
        sendBroadcast(new Intent(ACTION_PHONE_STEP).setPackage(getPackageName()).putExtra(EXTRA_STEP, step));
    }

    @Override public void screenAndSize() { sendBroadcast(new Intent(ACTION_SCREEN).setPackage(getPackageName())); }

    private void leavePhone() {
        if (!phoneOpen) return;
        phoneOpen = false;
        phoneStep(PHONE_LEAVE);
        refreshDock();
    }

    private void closePhone() {
        phoneOpen = false;
        openApps.closed(DockBar.phone(this).key);
        phoneStep(PHONE_CLOSE);
        refreshDock();
    }

    private final BroadcastReceiver phoneState = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!started) return;
            phoneOpen = intent.getBooleanExtra(EXTRA_OPEN, false);
            String phone = DockBar.phone(context).key;
            if (phoneOpen || intent.getBooleanExtra(EXTRA_STAYS, false)) openApps.opened(phone); else openApps.closed(phone);
            boolean own = intent.getBooleanExtra(EXTRA_OWN_PHONE, false);
            if (own != ownPhone) { ownPhone = own; refreshCards(); }
            setBar(intent.getIntExtra(EXTRA_BAR, barPercent));
            refreshDock();
        }
    };

    /** At once, so that the person sees what they choose. The app in front gives or gets the room. */
    private void setBar(int percent) {
        int next = AdaptiveWorkspace.barPercent(percent);
        if (next == barPercent) return;
        barPercent = next;
        dock.setSize(next);
        updateWorkspacePolicy();
        arrange();
        layoutChanged();
    }

    private int edgeDockPx(int axis) { return DashboardGeometry.clampDock(Ui.dp(this, AdaptiveWorkspace.DEFAULT_DOCK_DP * barPercent / 100f), axis, hostDensity); }

    private void phone() {
        AppEntry own = ownPhone ? dialer() : null;
        if (own != null) { open(own); return; }
        if (!started || !ready) {
            showStatus(R.string.nl_phone_not_ready);
            return;
        }
        cancelWorkspaceRestoreByUser();
        sendBroadcast(new Intent(ACTION_OPEN_PHONE).setPackage(getPackageName()));
    }

    @Override public void openCard(int card) {
        AppEntry app = cardApp(card);
        if (card == HomePage.PHONE && usesProjectedPhone(app)) { phone(); return; }
        if (!appsLoaded) return;
        if (app == null) return;
        if (splitRequested && card == HomePage.MAP) launchSplitApp(ProfileContract.PANE_FIRST, app.component);
        else open(app);
    }

    /** A free place was tapped: the page with all apps opens, and the next tap puts one there. */
    @Override public void fillCard(int card) {
        if (!appsLoaded || target || cardName(card) != null) return;
        apps();
        placeToFill = card;
        drawer.setTitle(getString(R.string.nl_card_choose));
    }

    /** A tap on the page with all apps. */
    private void chooseApp(AppEntry app) {
        int place = placeToFill;
        if (place < 0) { open(app); return; }
        home();
        putOnHome(app, place);
    }

    /** Where an app stands on Home, or -1. */
    private int cardOf(AppEntry app) {
        for (int card = 0; card < CardGrid.CARDS; card++) if (app.key.equals(prefs.card(card))) return card;
        return isDialer(app) && (projectedPhoneCard() || cardApp(HomePage.PHONE) == app) ? HomePage.PHONE : -1;
    }

    /** What stands on a card, null for an empty one. */
    private String cardName(int card) {
        AppEntry app = cardApp(card);
        if (app != null) return app.label;
        return card == HomePage.PHONE && projectedPhoneCard() ? getString(R.string.nl_phone) : null;
    }

    @Override public void holdCard(int card) {
        String name = cardName(card);
        if (!appsLoaded || target || name == null) return;
        AppEntry app = cardApp(card);
        if (projectedPhoneCard() && card == HomePage.PHONE || app != null && isDialer(app)) phoneMenu(name, card);
        else appMenu(name, R.string.nl_card_remove, R.drawable.nl_close, () -> takeFromHome(card, name));
    }

    /** The card of the phone also leads to the choice between the two phone apps. */
    private void phoneMenu(String name, int card) {
        new Sheet.Builder(this).setTitle(name)
                .setItems(List.of(menuItem(R.string.nl_phone_choose, R.drawable.nl_phone), menuItem(R.string.nl_card_remove, R.drawable.nl_close)),
                        (dialog, index) -> { if (index == 0) phoneStep(PHONE_CHOICE); else takeFromHome(card, name); })
                .setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    private Sheet.Item menuItem(int title, int icon) {
        android.graphics.drawable.Drawable picture = getDrawable(icon).mutate();
        picture.setTint(Ui.palette().text());
        return new Sheet.Item(getString(title), "").picture(picture, 28, 28);
    }

    /** From the page with all apps. */
    private void holdApp(AppEntry app) {
        if (placeToFill >= 0) { chooseApp(app); return; }
        int card = cardOf(app);
        if (card >= 0) appMenu(app.label, R.string.nl_card_remove, R.drawable.nl_close, () -> takeFromHome(card, app.label));
        else appMenu(app.label, R.string.nl_card_add, R.drawable.nl_home, () -> putOnHome(app));
    }

    private void appMenu(String name, int title, int icon, Runnable action) {
        new Sheet.Builder(this).setTitle(name)
                .setItems(List.of(menuItem(title, icon)), (dialog, index) -> action.run())
                .setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    private void takeFromHome(int card, String name) {
        prefs.setCard(card, null);
        toast(getString(R.string.nl_card_removed, name));
    }

    /** The first place that is free. The places of the map and the phone come last. */
    private void putOnHome(AppEntry app) {
        for (int i = 0; i < CardGrid.CARDS; i++) {
            int card = (i + HomePage.FIRST_FREE) % CardGrid.CARDS;
            if (cardName(card) == null) { putOnHome(app, card); return; }
        }
        List<String> names = new ArrayList<>();
        for (int card = 0; card < CardGrid.CARDS; card++) names.add(cardName(card));
        new Sheet.Builder(this).setTitle(getString(R.string.nl_card_replace, app.label))
                .setItems(names.toArray(new String[0]), (dialog, card) -> putOnHome(app, card))
                .setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    private void putOnHome(AppEntry app, int card) {
        prefs.setCard(card, app.key);
        toast(getString(R.string.nl_card_added, app.label));
    }

    /** NewEra listens and writes into the app in front. Without one it sends the words here. */
    @Override public void voice() {
        host.voiceSearch(ok -> { if (!ok) showStatus(R.string.nl_status_rejected); });
    }

    private final BroadcastReceiver voiceAnswers = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!started || !appsLoaded) return;
            AppEntry app = catalog.find(intent.getStringExtra(EXTRA_APP));
            String words = intent.getStringExtra(EXTRA_WORDS);
            if (app != null) open(app);
            else if (words != null && !words.isBlank()) { apps(); drawer.search(words); refreshDock(); }
        }
    };

    @Override public void notifications() {
        host.openNotifications(ok -> { if (!ok) showStatus(R.string.nl_status_rejected); });
    }

    @Override public void open(AppEntry app) {
        if (DockBar.isPhone(app) || usesProjectedPhone(app)) { phone(); return; }
        leavePhone();
        cancelWorkspaceRestoreByUser();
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
        new Sheet.Builder(this).setTitle(R.string.nl_split_saved_pairs)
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
        new Sheet.Builder(this).setTitle(R.string.nl_split_remove_pair)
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
            showStatus(R.string.nl_split_choose_navigation);
            return;
        }
        List<AppEntry> choices = new ArrayList<>();
        for (AppEntry app : catalog.entries()) {
            if (!app.component.getPackageName().equals(first.getPackageName())) choices.add(app);
        }
        if (choices.isEmpty()) { showStatus(R.string.nl_split_no_apps); return; }
        String[] names = choices.stream().map(app -> app.label).toArray(String[]::new);
        new Sheet.Builder(this).setTitle(R.string.nl_split_choose_second)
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
        new Sheet.Builder(this).setTitle(title)
                .setChoices(lines(labels), selected, (dialog, index) -> choice[0] = index).keepOpen()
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
        splitConfirmed = false;
        lastObservation = 0L;
        splitPending = true;
        invalidateNotifications();
        // The split transaction owns layout until its observed stages complete.
        // Invalidate a queued dashboard revision before issuing the first split request.
        main.removeCallbacks(layoutRetry);
        layoutRevision++;
        workspaceTicket++;
        splitTrace("split-request");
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
        splitTrace("split-failed");
        current = null;
        target = false;
        resetSplit();
        showPage(Page.HOME);
        showStatus(R.string.nl_split_rejected);
    }

    private void cancelPendingSplit() {
        if (splitPending || (splitRequested && !splitConfirmed)) resetSplit();
    }

    private void stopSplit() {
        resetSplit();
    }

    /** Retain the first app on a deliberate exit; never assume an accepted reset is applied. */
    private void resetSplit() {
        splitOperation++;
        saveConfirmedPair = false;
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
                } else if (splitRequested && splitConfirmed && !enabled) {
                    splitFailed();
                    return;
                } else if (splitRequested && !observed) {
                    if (splitConfirmed) {
                        splitConfirmed = false;
                        verificationDeadline = android.os.SystemClock.elapsedRealtime() + 20000L;
                    }
                }
                refreshSplitControl();
            } else if (splitConfirmed && android.os.SystemClock.elapsedRealtime() - lastObservation >= 10000L) {
                // A stale observation cannot keep advertising a confirmed split.
                splitConfirmed = false;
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
            openApps.opened(component.flattenToString());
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
            if (shown != null) openApps.closed(shown.flattenToString());
            target = false;
            current = null;
            showPage(page);
            layoutChanged();
        });
    }

    /** Takes an app off the bar. The app itself goes on, for example with its music, until Android ends it. */
    @Override public void holdOpenApp(AppEntry app) {
        if (DockBar.isPhone(app)) {
            if (phoneOpen || !openApps.items().contains(app.key)) { phoneStep(PHONE_CHOICE); return; }
            closePhone();
        } else if (target && app.component.equals(current)) { screenAndSize(); return; }
        else { openApps.closed(app.key); refreshDock(); }
        if (!target) toast(getString(R.string.nl_dock_removed, app.label));
    }

    private void toast(String text) {
        status.setText(text);
        Ui.visible(status, true);
        main.removeCallbacks(hideStatusLater);
        main.postDelayed(hideStatusLater, 2500);
    }

    private final Runnable hideStatusLater = this::hideStatus;

    // ---------------------------------------------------------------- host layout

    /** Any change to the dock or to the visibility of the app must be reported again. */
    private void layoutChanged() {
        backFallback.invalidate();
        invalidateNotifications();
        cancelCatalogGesture();
        if (splitPending) {
            // Insets, viewport or widget changes must not cancel the active split ticket.
            // Completion/reset republishes geometry using the latest measured viewport.
            main.removeCallbacks(layoutRetry);
            splitTrace("dashboard-layout-deferred-during-split");
            return;
        }
        ready = false;
        layoutRevision++;
        updateCatalogControl();
        workspaceTicket++;
        attempts = 0;
        main.removeCallbacks(layoutRetry);
        main.removeCallbacks(notificationPoll);
        if (started) main.post(layoutRetry);
    }

    private void publishLayout() {
        if (!started || splitPending) return;
        Display display = getDisplay();
        if (!host.connected() || display == null || display.getDisplayId() == Display.DEFAULT_DISPLAY || !host.canChrome()) {
            showNotifications(false, 0);
            showStatus(R.string.nl_status_standalone);
            return;
        }
        final int run = session, revision = layoutRevision;
        requestDashboardGeometry(accepted -> {
            if (!started || splitPending || run != session || revision != layoutRevision) return;
            ready = accepted;
            updateCatalogControl();
            if(accepted) traceCatalogControls();
            if (accepted && resetInterruptedSplit && host.canSplit()) {
                ready = false;
                        // A dashboard update and split reset share the host's layout reservation.
                // Do not immediately submit a second request into the same busy slot.
                main.postDelayed(() -> submitSplitReset(run, revision, 0), LAYOUT_RETRY_MS);
                return;
            }
            if (accepted) {
                if (status.getText().toString().equals(getString(R.string.nl_status_connecting))
                        || status.getText().toString().equals(getString(R.string.nl_status_unavailable))) hideStatus();
                readNotifications();
                if (splitRequested) scheduleSplitPoll(650);
                watchApp();
                ComponentName waiting = waitingTap.take(android.os.SystemClock.elapsedRealtime());
                if (waiting != null) launch(waiting);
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
        int bottom = legacyDockThickness();
        final int run=session, rev=layoutRevision;
        host.setLayout(target,bottom,accepted -> {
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
        if (viewportWidth<=0 || viewportHeight<=0) return Ui.dp(this,AdaptiveWorkspace.DEFAULT_DOCK_DP*barPercent/100f);
        return AdaptiveWorkspace.dockPx(viewportHeight,density(),hostDensity,barPercent);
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
        final int thickness=edgeDockPx(axis);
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
        final int thickness=edgeDockPx(axis);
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

    // ---------------------------------------------------------------- polling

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
            case "clock_24h":
                updateClock();
                break;
            case "reduce_motion":
                applyMotion(true);
                break;
            case "theme":
                // Views take their colors when built; recreation is the same path as a rotation.
                if (prefs.palette().forProjection() != Ui.palette()) recreate();
                break;
            case "home_cards":
            case "navigation_app":
            case "phone_app":
                refreshCards();
                refreshDock();
                break;
            default:
                break;
        }
    }
}
