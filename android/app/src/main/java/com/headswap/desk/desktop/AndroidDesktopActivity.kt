package com.headswap.desk.desktop

import com.headswap.desk.ui.drawBehindBars
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.AbsListView
import android.widget.TextView
import android.widget.Toast
import android.widget.TextClock
import android.text.TextUtils
import com.headswap.desk.component.DesktopComponentEntry
import com.headswap.desk.component.DesktopComponents
import com.headswap.desk.component.PanelLaunchSession
import com.headswap.desk.component.PanelMediaSource
import com.headswap.desk.cluster.ClusterArtwork
import com.headswap.desk.cluster.ClusterMediaSource
import com.headswap.desk.cluster.ClusterNowPlaying
import com.headswap.desk.AppLog
import com.headswap.desk.BridgeService
import com.headswap.desk.CarLifeState
import com.headswap.desk.component.api.ProfileContract
import com.headswap.desk.dex.DexPrefs
import com.headswap.desk.dex.canBeStarted
import com.headswap.desk.ui.InterfaceDesign
import com.headswap.desk.dex.DelegatedPanelAccess
import com.headswap.desk.dex.DesktopConnectionState
import com.headswap.desk.dex.PhoneIdleMode
import com.headswap.desk.dex.PhoneScreenIdleController
import com.headswap.desk.R
import com.headswap.desk.dex.DexState
import com.headswap.desk.embed.EmbeddedSessionRegistry
import com.headswap.desk.embed.GuidancePaneVisibility
import com.headswap.desk.voice.SpokenApp
import com.headswap.desk.voice.SpokenCommand
import com.headswap.desk.voice.VoiceEar
import com.newera.launcher.apps.EnglishLabels
import com.newera.launcher.core.AppSearch
import com.newera.launcher.core.Palette
import com.newera.launcher.ui.CatalogBar
import com.newera.launcher.ui.IconLight
import com.newera.launcher.ui.ProjectionGlass
import com.newera.launcher.ui.Sheet
import com.newera.launcher.ui.Ui
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Own launcher for the session's second display. It never becomes the phone's HOME app. */
class AndroidDesktopActivity : Activity() {
    private lateinit var grid: GridView
    private lateinit var catalogHeader: CatalogBar
    private val projectionColors = Palette.DARK.forProjection()
    private var searchIndex = DesktopAppCatalog.Search(emptyList())
    private var searchQuery = AppSearch.compile("")
    private var beforeSearch: String? = null
    private lateinit var status: TextView
    private val strong by lazy { com.newera.launcher.ui.Ui.font(this, true) }
    private lateinit var railClock: TextClock
    private lateinit var catalogEmpty: TextView
    private lateinit var launchFeedback: TextView
    private lateinit var catalogSpec: DesktopLayoutPolicy.Catalog
    private var appliedRail: InterfaceDesign.Rail? = null
    private lateinit var connectingPlaceholder: TextView
    private lateinit var catalogRetry: Button
    private lateinit var layout: LinearLayout
    /** What covers the apps: the empty desktop, or the list with all apps in front of it. */
    private lateinit var menu: FrameLayout
    private lateinit var catalogPage: LinearLayout
    private lateinit var dots: DotField
    private lateinit var board: DesktopBoard
    /** The driver has opened the list with all apps. Home leads back to the empty desktop. */
    private var listOpen = false
    private var homeChanged = -HOME_CHANGE_MS
    private lateinit var catalogArea: FrameLayout
    private lateinit var sidebar: LinearLayout
    private lateinit var workspace: FrameLayout
    /** The workspace, with the messages and the voice search above it. */
    private lateinit var stage: FrameLayout
    private lateinit var appsWindow: FrameLayout
    private lateinit var musicPane: DesktopAppPane
    @Volatile private var dashboard = false
    @Volatile private var musicVisible = true
    private var musicOnRight = false
    @Volatile private var profileExposed = false
    /** What the launcher asked for; [targetVisible] is what the driver sees. */
    private var targetWanted = false
    private var targetVisible = false
    /** The launcher has its own app pages, so the app list of Android Desktop never shows beside them. */
    private var ownPages = false
    /** The launcher was in front when the driver chose the app, and stays there until the app has come. */
    private var openingBehind = false
    @Volatile private var appStatus = ProfileContract.APP_NONE
    private val targetGuidance = GuidancePaneVisibility()
    private var dockHeightPx: Int? = null
    private var voiceBar = 0
    private var screenSheet: Sheet? = null
    /** The app of the sheet, and the sheet that stands open again after this page took another size. */
    private var sheetApp: String? = null
    private var sheetAgain: String? = null
    private var phoneConfirmation: Sheet? = null
    private val coveredByCall = CallCover()
    private val screenRequests = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (visible && ownsDisplay() && dashboard && ownPages) showScreenSheet()
        }
    }

    /** One voice search for both car screens. It writes into the app that the driver sees. */
    private val voice by lazy { DesktopVoice(this, { visible && !isFinishing && !isDestroyed && ownsDisplay() },
        ::voiceTarget, ::spokenCommand, ::spokenOpen, ::spokenWithoutApp, { showFeedback(it, InterfaceDesign.DANGER, 8_000) }, ::appArea, ::typeForApps) }
    /** Calls and notifications, above every app and every launcher. */
    private val notices by lazy { NoticeBoard(this, object : NoticeBoard.Host {
        override fun ready() = visible && !isFinishing && !isDestroyed && ownsDisplay()
        override fun speaker() = if (voiceAvailable) voice::dictate else null
        override fun open(pkg: String, key: String) = openNotice(pkg, key)
        override fun show(sheet: Sheet) { noticeSheet = showHardwareDialog(sheet) { dismissed -> if (noticeSheet === dismissed) noticeSheet = null } }
        override fun changed() = markClock()
        override fun tell(message: String) = showFeedback(message, projectionColors.text(), 5_000)
    }) }
    private var noticeSheet: Sheet? = null
    private class Following(val app: DesktopAppCatalog.Entry, val key: String, val page: android.app.PendingIntent, val until: Long)
    /** The page of a notification whose app is just being opened. */
    private var following: Following? = null
    private var pullStart: FloatArray? = null
    private val voiceAvailable by lazy { VoiceEar.available(applicationContext) }
    /** The name of an app in the language of the phone, by its key. The driver may say either name. */
    private var localNames: Map<String, String> = emptyMap()

    private lateinit var pane: DesktopAppPane
    private lateinit var rail: ListView
    private lateinit var railDrag: DesktopRailDrag
    private var pinMenu: Sheet? = null
    private var categoryChoice: Sheet? = null
    private var requestedChildFocus = false
    private var modalFocusDestroyed = false
    private val modalFocusOwners = java.util.Collections.newSetFromMap(
        java.util.IdentityHashMap<Sheet, Boolean>())
    private lateinit var musicButton: DesktopDockIcon
    /** The microphone of the app list while another publisher's launcher covers the dock. */
    private lateinit var catalogVoice: DesktopDockIcon
    private lateinit var voiceButton: DesktopDockIcon
    private lateinit var voiceLine: View
    private lateinit var backButton: DesktopDockIcon
    private lateinit var closeButton: DesktopDockIcon
    private lateinit var homeButton: DesktopDockIcon
    private val knobFocus = DesktopKnobFocus()
    private data class KnobTarget(val item: DesktopKnobFocus.Item, val select: () -> Unit, val click: () -> Unit)
    private val hardwareUi = object : DesktopHardwareUi.Sink {
        override fun hasModal(): Boolean = ownedHardwareDialog() != null
        override fun captureBack(): DesktopHardwareUi.BackTarget? {
            if (!visible || isDestroyed || !ownsDisplay()) return null
            val dialog = ownedHardwareDialog()
            val targetOwner = pane.captureBackOwner()
            val musicOwner = musicPane.captureBackOwner()
            val wasDashboard = dashboard
            val wasTargetVisible = targetVisible
            val wasProfileExposed = profileExposed
            val wasMenuShown = menu.isShown
            val session = panelSession
            return object : DesktopHardwareUi.BackTarget {
                override val modal = dialog != null
                @Suppress("DEPRECATION")
                override fun dispatch(): Boolean {
                    if (!visible || isDestroyed || !ownsDisplay()) return false
                    if (dialog != null) {
                        if (!dialog.isShowing || ownedHardwareDialog() !== dialog) return false
                        dialog.onBackPressed()
                    } else {
                        // A new modal may have appeared while the service was checking IME.
                        if (ownedHardwareDialog() != null ||
                            dashboard != wasDashboard || targetVisible != wasTargetVisible ||
                            profileExposed != wasProfileExposed || menu.isShown != wasMenuShown ||
                            panelSession !== session || !targetOwner() || !musicOwner()) return false
                        this@AndroidDesktopActivity.onBackPressed()
                    }
                    return true
                }
            }
        }
        override fun rotate(delta: Int): Boolean {
            if (delta == 0) return false
            if (ownedHardwareDialog() == null && notices.rotate(delta)) return true
            ownedHardwareDialog()?.let { dialog ->
                val list = dialog.rows().isNotEmpty()
                val code = if (list) {
                    if (delta > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
                } else KeyEvent.KEYCODE_TAB
                val meta = if (!list && delta < 0) KeyEvent.META_SHIFT_ON else 0
                repeat(kotlin.math.abs(delta.toLong()).coerceAtMost(8).toInt()) {
                    if (dialog.isShowing) dispatchDialogKey(dialog, code, meta)
                }
                return true
            }
            if (!catalogTakesHardware()) return false
            val direction = if (delta > 0) DesktopKnobFocus.Move.NEXT else DesktopKnobFocus.Move.PREVIOUS
            repeat(kotlin.math.abs(delta.toLong()).coerceAtMost(8).toInt()) { moveKnob(direction) }
            return true
        }
        override fun key(code: Int): Boolean {
            ownedHardwareDialog()?.let { dialog ->
                // Keep Back in the service's single double-Back sequence. Do not let even an
                // unhandled DPAD edge escape this modal and move the app behind it.
                if (code !in DIALOG_KEYS) return false
                dispatchDialogKey(dialog, code)
                return true
            }
            if (!hardwareAvailable()) return false
            if (notices.key(code)) return true
            if (code == KeyEvent.KEYCODE_SEARCH || code == KeyEvent.KEYCODE_VOICE_ASSIST) {
                if (!voiceAvailable) return false
                voice.toggle()
                return true
            }
            if (code == 65538 || code == KeyEvent.KEYCODE_MUSIC) {
                if (dashboard) return false // The selected component owns its navigation/music controls.
                openHardwareCategory(if (code == 65538) Intent.CATEGORY_APP_MAPS else Intent.CATEGORY_APP_MUSIC)
                return true
            }
            if (!catalogTakesHardware()) return false
            val direction = when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> DesktopKnobFocus.Move.UP
                KeyEvent.KEYCODE_DPAD_DOWN -> DesktopKnobFocus.Move.DOWN
                KeyEvent.KEYCODE_DPAD_LEFT -> DesktopKnobFocus.Move.LEFT
                KeyEvent.KEYCODE_DPAD_RIGHT -> DesktopKnobFocus.Move.RIGHT
                else -> null
            }
            if (direction != null) { moveKnob(direction); return true }
            if (code !in setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)) return false
            val targets = knobTargets()
            val selected = knobFocus.activate(targets.map { it.item })
            if (selected != null) targets.firstOrNull { it.item.id == selected }?.click?.invoke()
            else showKnobSelection(targets)
            return true
        }
    }
    private var hostDensity = 1f
    private val pins by lazy { DesktopPins(this) }
    private val spots by lazy { DesktopSpots(this) }
    private var pinnedEntries: List<DesktopAppCatalog.Entry> = emptyList()
    private val usage by lazy { DesktopUsage(this) }
    private var suggestedEntries: List<DesktopAppCatalog.Entry> = emptyList()
    private var openEntries: List<DesktopAppCatalog.Entry> = emptyList()
    /** Remembered, so that an app keeps its place. */
    private var suggestedPlaces: List<String> = emptyList()
    /** The apps opened on this car screen, until one is closed. Home and Back take none of them away. */
    private val openApps = com.newera.launcher.core.OpenApps()
    /** What the dock shows: the pinned apps, the other open ones, then the suggested ones. The same on every page. */
    private var dockEntries: List<DesktopAppCatalog.Entry> = emptyList()
    private var roles: Map<String, DesktopAppCatalog.Role> = emptyMap()
    private var launching: DesktopAppCatalog.Entry? = null
    private var openKey: String? = null
    /** The app that was open before this page was started again. */
    private var reopen: String? = null
    private val sizesChanged = { main.post { if (visible && ownsDisplay()) { pane.refreshBuffer(); musicPane.refreshBuffer(); barChanged() } }; Unit }
    private var musicSource: ClusterMediaSource? = null
    private val musicControl by lazy { PanelMediaSource(applicationContext) }
    private var nowPlaying: ClusterNowPlaying? = null
    private var shownCover: ClusterArtwork? = null
    private val main = Handler(Looper.getMainLooper())
    private val loader = Executors.newSingleThreadExecutor { task ->
        Thread(task, "headswap-app-catalog").apply { isDaemon = true }
    }
    // Full admitted catalog is independent of the visible grid. Never use filtered UI for authorization.
    private var entries: List<DesktopAppCatalog.Entry> = emptyList()
    private var gridEntries: List<DesktopAppCatalog.Entry> = emptyList()
    private var catalogDirty = false
    private val icons = IconShelf<Drawable>()
    private var loading = false
    @Volatile private var visible = false
    private var ownershipDeadline = 0L
    private val adapter = AppsAdapter()
    private val railAdapter = RailAdapter()

    private data class LoadedApps(val entries: List<DesktopAppCatalog.Entry>, val icons: Map<String, Drawable>,
        val failedIcons: Set<String>, val roles: Map<String, DesktopAppCatalog.Role>, val localNames: Map<String, String>)

    private lateinit var panelButton: Button
    private var panelChoice: DesktopComponentEntry? = null
    @Volatile private var panelSession: PanelLaunchSession? = null
    @Volatile private var panelPlaced = false
    private var autoOpenPanel = true
    private var choiceQuery = 0L
    private var stopObserving: (() -> Unit)? = null
    private val packageChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.data?.schemeSpecificPart == panelChoice?.packageName) panelChoiceChanged()
            catalogDirty = true
            intent.data?.schemeSpecificPart?.let(icons::packageChanged)
            if (visible && ownsDisplay()) {
                main.removeCallbacks(reloadCatalog)
                main.postDelayed(reloadCatalog, 350L)
            }
        }
    }
    private val reloadCatalog = Runnable { if (visible && ownsDisplay()) loadApps() }
    private val hideFeedback = Runnable {
        if (::launchFeedback.isInitialized) launchFeedback.visibility = View.GONE
    }

    private val awaitOwnership = object : Runnable {
        override fun run() {
            if (!visible || isDestroyed) return
            when {
                ownsDisplay() -> {
                    layout.visibility = View.VISIBLE
                    connectingPlaceholder.visibility = View.GONE
                    tellBarSize()
                    if (dashboard) updateTargetGuidance()
                    pane.refreshBuffer()
                    musicPane.refreshBuffer()
                    refreshPanelChoice()
                    loadApps()
                }
                currentDisplayId() <= 0 || SystemClock.elapsedRealtime() >= ownershipDeadline -> finish()
                else -> main.postDelayed(this, 100)
            }
        }
    }

    /**
     * A head unit with a low density makes everything small. This page draws itself larger there, as NewEra Launcher
     * does, so that a button keeps the size of a fingertip. The open apps keep the density of the screen.
     */
    override fun attachBaseContext(base: Context) {
        val screen = base.resources.configuration
        hostDensity = base.resources.displayMetrics.density
        val larger = com.newera.launcher.core.InterfaceScale.factor(screen.screenWidthDp, screen.screenHeightDp, screen.densityDpi)
        super.attachBaseContext(if (larger == 1f || screen.densityDpi <= 0) base else base.createConfigurationContext(
            android.content.res.Configuration().apply { densityDpi = (screen.densityDpi * larger).roundToInt() }))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Shell may launch this Activity before the connector receives start()'s display ID.
        // Render a neutral first frame; reveal the catalog only after the client confirms ownership.
        if (currentDisplayId() <= 0) { finish(); return }
        setShowWhenLocked(true)
        CarPage.opened(this)
        AppLog.init(this)
        autoOpenPanel = savedInstanceState?.getBoolean("auto_open_panel", true) ?: true
        reopen = savedInstanceState?.getString("open_app")
        savedInstanceState?.getStringArrayList("open_apps")?.forEach(openApps::opened)
        sheetAgain = savedInstanceState?.getString("screen_sheet")
        barSize = DexPrefs(this).barSize
        buildView()
        stopObserving = DesktopComponents.observeSelection(this, ::panelChoiceChanged)
        registerReceiver(screenRequests, IntentFilter(com.newera.launcher.LauncherActivity.ACTION_SCREEN), Context.RECEIVER_NOT_EXPORTED)

        registerReceiver(packageChanges, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }, Context.RECEIVER_NOT_EXPORTED)
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        // Another size of text and buttons starts this page again. What was open comes back.
        state.putBoolean("auto_open_panel", autoOpenPanel || dashboard)
        if (screenSheet?.isShowing == true) state.putString("screen_sheet", sheetApp.orEmpty())
        // One that is just opening, or that waits here for its turn, comes back as well.
        state.putStringArrayList("open_apps", ArrayList(openApps.items()))
        if (!dashboard && ::pane.isInitialized) state.putString("open_app", if (pane.showsApp) launching?.key ?: openKey else reopen)
    }

    override fun onResume() {
        super.onResume()
        if (!::grid.isInitialized) return
        if (currentDisplayId() <= 0) { finish(); return }
        coveredByCall.over() // The intent of the way back comes before this, or never.
        main.removeCallbacks(callLook)
        visible = true
        DesktopHardwareUi.register(currentDisplayId(), hardwareUi)
        EmbeddedSessionRegistry.sizesChanged = sizesChanged
        if (musicSource == null) musicSource = ClusterMediaSource(this) { nowPlaying = it; updateMusic() }.also { it.start() }
        if (dashboard) updateTargetGuidance()
        com.headswap.desk.notify.CarNotices.watch(this, notices)
        if (!ownsDisplay()) {
            layout.visibility = View.INVISIBLE
            connectingPlaceholder.visibility = View.VISIBLE
            showStatus("Connecting desktop…")
        }
        window.insetsController?.apply {
            hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        ownershipDeadline = SystemClock.elapsedRealtime() + 10_000L
        main.removeCallbacks(awaitOwnership)
        main.post(awaitOwnership)
    }

    override fun onPause() {
        visible = false
        if (::grid.isInitialized) {
            catalogHeader.dismissInput()
            voice.close()
            notices.hideCard()
        }
        musicSource?.close()
        musicSource = null
        DesktopHardwareUi.unregister(currentDisplayId(), hardwareUi)
        if (EmbeddedSessionRegistry.sizesChanged === sizesChanged) EmbeddedSessionRegistry.sizesChanged = null
        knobFocus.touch()
        paintKnobFocus()
        if (dashboard) targetGuidance.show(false)
        if (::railDrag.isInitialized) railDrag.cancel()
        clearLaunchFeedback()
        main.removeCallbacks(reloadCatalog)
        pinMenu?.dismiss()
        main.removeCallbacks(awaitOwnership)
        if (main.hasCallbacks(takeDensity)) { main.removeCallbacks(takeDensity); takeDensity.run() }
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (!::grid.isInitialized || isFinishing || isChangingConfigurations || !ownsDisplay()) return
        coveredByCall.begin(SystemClock.elapsedRealtime())
        main.post(callLook)
    }

    /**
     * The phone app shows a call on the display that was touched last. That can be the one under the apps of the car, where
     * the call would lie over the map and the bar, and nothing there leads back. The call goes on without its page.
     */
    private val callLook = object : Runnable {
        override fun run() {
            if (visible || isFinishing || isDestroyed || !ownsDisplay()) return
            val now = SystemClock.elapsedRealtime()
            // A page of NewEra for the whole screen stays: a film goes on behind a call, too.
            val ownPage = DesktopHardwareUi.present(currentDisplayId())
            val call = getSystemService(android.media.AudioManager::class.java).mode in CallCover.CALL_MODES
            when (coveredByCall.look(now, call && !ownPage)) {
                CallCover.Step.NOTHING -> {}
                CallCover.Step.LOOK_AGAIN -> main.postDelayed(this, CallCover.LOOK_MS)
                CallCover.Step.COME_BACK -> {
                    val parent = currentDisplayId()
                    val asked = EmbeddedSessionRegistry.captureParent(parent)?.let { EmbeddedSessionRegistry.requestHome(parent, it) } == true
                    if (!asked) coveredByCall.over()
                    AppLog.i("DESKTOP a call of the phone app lay on the car page, back to the car page: $asked", false)
                }
            }
        }
    }

    override fun onDestroy() {
        CarPage.closed(this)
        targetGuidance.close()
        if (stopObserving != null) {
            stopObserving?.invoke()
            unregisterReceiver(packageChanges)
            unregisterReceiver(screenRequests)
            voice.destroy()
            notices.destroy()
        }
        modalFocusDestroyed = true
        modalFocusOwners.toList().forEach { it.dismiss() }
        modalFocusOwners.clear()
        DesktopHardwareUi.unregister(currentDisplayId(), hardwareUi)
        revokePanel()
        main.removeCallbacksAndMessages(null)
        loader.shutdownNow()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Only the page of a call went away. The map stays as it was.
        if (coveredByCall.comesBack) { coveredByCall.over(); return }
        if (::pane.isInitialized && ownsDisplay()) { if (dashboard) revealProfile() else pane.home() }
    }

    @Deprecated("The desktop remains open until its CarLife session ends")
    override fun onBackPressed() {
        if (::pane.isInitialized && ownsDisplay()) {
            if (voice.active) { voice.leave(); return }
            if (notices.back()) return
            if (menu.isShown && (!dashboard || targetVisible) && catalogHeader.closeSearch()) return
            if (!dashboard && menu.isShown) { showList(false); return }
            if (dashboard && !targetVisible) musicPane.back()
            else if (dashboard && menu.isShown) revealProfile()
            else pane.back()
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) DesktopHardwareUi.interruptBack(currentDisplayId())
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { knobFocus.touch(); paintKnobFocus() }
        if (pulledDown(event)) return true
        if (!dashboard && ::railDrag.isInitialized && railDrag.handle(event) { super.dispatchTouchEvent(it) }) return true
        return super.dispatchTouchEvent(event)
    }

    /** From the upper edge, as on the phone. The app below keeps every touch until it is clear what the finger wants. */
    private fun pulledDown(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> pullStart = floatArrayOf(event.x, event.y).takeIf { ::stage.isInitialized && event.y < dp(PULL_EDGE_DP) &&
                DexPrefs(this).huNotificationsEnabled }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> pullStart = null
            MotionEvent.ACTION_MOVE -> pullStart?.let { (x, y) ->
                val down = event.y - y
                if (kotlin.math.abs(event.x - x) > maxOf(down, dp(PULL_EDGE_DP).toFloat())) pullStart = null
                else if (down > dp(PULL_DP)) {
                    pullStart = null
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    notices.toggle()
                    return true
                }
            }
        }
        return false
    }

    /** Of the bar, in the size that the person chose for it. */
    private fun barDp(value: Int): Int = dp(value) * barSize.percent / 100
    private var barSize = BarSize.NORMAL

    private fun barChanged() {
        val next = DexPrefs(this).barSize
        if (next == barSize) return
        barSize = next
        if (dashboard) tellBarSize()
        applyRailGeometry()
    }

    private fun railGeometry(): InterfaceDesign.Rail {
        val w = if (::layout.isInitialized && layout.width > 0) layout.width - layout.paddingLeft - layout.paddingRight
            else resources.displayMetrics.widthPixels
        // An app needs Home, Back, the microphone and Close, and places for two apps.
        return InterfaceDesign.carRail(w.coerceAtLeast(1), railAvailableHeight().coerceAtLeast(1),
            barDp(InterfaceDesign.CAR_TARGET_DP).coerceAtLeast(1), slots = 6, clock = barDp(RAIL_CLOCK_DP))
    }

    private fun railAvailableHeight(): Int {
        val height = if (::layout.isInitialized && layout.height > 0) layout.height - layout.paddingTop - layout.paddingBottom
            else resources.displayMetrics.heightPixels
        return height - 2 * dp(RAIL_PAD_DP)
    }

    private fun appCardHeight(): Int = dp(catalogSpec.cardHeight)

    private fun applyRailGeometry() {
        if (!::homeButton.isInitialized || !::rail.isInitialized) return
        val geometry = railGeometry()
        val railHeight = railAvailableHeight()
        railClock.visibility = if (DesktopLayoutPolicy.railClock(railHeight - 2 * geometry.itemHeight, geometry.itemHeight, barDp(RAIL_CLOCK_DP)))
            View.VISIBLE else View.GONE
        updateMusic()
        if (appliedRail == geometry) return
        appliedRail = geometry
        sidebar.layoutParams = LinearLayout.LayoutParams(geometry.width, -1)
        railClock.layoutParams = LinearLayout.LayoutParams(-1, barDp(RAIL_CLOCK_DP))
        for (button in listOf(closeButton, musicButton, voiceButton, backButton, homeButton)) {
            button.layoutParams = LinearLayout.LayoutParams(-1, geometry.itemHeight)
            val inset = if (button === voiceButton) voiceInset(geometry) else dockInset(geometry, app = button === musicButton)
            button.setPadding(inset, inset, inset, inset)
        }
        railAdapter.notifyDataSetChanged()
    }

    private fun dockInset(geometry: InterfaceDesign.Rail, app: Boolean) =
        minOf(barDp(if (app) 11 else 20), geometry.width / 4, geometry.itemHeight / 4)

    /** The microphone is a round button of its own, larger than the symbols and smaller than the apps. */
    private fun voiceInset(geometry: InterfaceDesign.Rail) =
        if (voiceAvailable) minOf(barDp(14), geometry.width / 6, geometry.itemHeight / 6) else dockInset(geometry, app = false)

    private fun applyCatalogGeometry(force: Boolean = false): Boolean {
        val width = menu.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val height = menu.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val density = resources.displayMetrics.density.coerceAtLeast(.1f)
        val spec = DesktopLayoutPolicy.catalog((width / density).toInt().coerceAtLeast(1),
            (height / density).toInt().coerceAtLeast(1), resources.configuration.fontScale,
            area = catalogArea.height.takeIf { it > 0 }?.let { (it / density).toInt() },
            apps = gridEntries.size.takeIf { it > 0 } ?: Int.MAX_VALUE)
        if (!force && catalogSpec == spec) return false
        catalogSpec = spec
        catalogPage.setPadding(dp(spec.edge), dp(spec.verticalEdge), dp(spec.edge), dp(spec.verticalEdge))
        status.textSize = spec.labelSp.toFloat()
        status.setPadding(0, 0, 0, dp(spec.gap))
        catalogEmpty.textSize = spec.labelSp.toFloat()
        // The scroll bar runs along the page's edge, outside the apps.
        (catalogArea.layoutParams as LinearLayout.LayoutParams).rightMargin = -dp(spec.edge)
        grid.setPadding(0, 0, dp(spec.edge), 0)
        catalogArea.requestLayout()
        grid.numColumns = spec.columns
        grid.columnWidth = dp(spec.columnWidth)
        grid.horizontalSpacing = dp(spec.gap)
        grid.verticalSpacing = dp(spec.gap)
        adapter.notifyDataSetChanged()
        return true
    }

    private fun fill(color: Int, outline: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(InterfaceDesign.RADIUS_DP).toFloat()
        outline?.let { setStroke(dp(1).coerceAtLeast(1), it) }
    }

    private fun touchSurface(dock: Boolean = false, glass: android.graphics.drawable.Drawable? = null): StateListDrawable {
        fun active(outline: Int) = fill(projectionColors.surfaceHigh(), outline)
        val idle = if (dock) android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            else glass ?: Ui.projectionPanel(this, projectionColors, InterfaceDesign.RADIUS_DP.toFloat())
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), active(projectionColors.accent()))
            addState(intArrayOf(android.R.attr.state_selected), active(projectionColors.accent()))
            addState(intArrayOf(android.R.attr.state_focused), active(projectionColors.accent()))
            addState(intArrayOf(android.R.attr.state_activated), active(projectionColors.outline()))
            addState(intArrayOf(), idle)
        }
    }

    private fun styleCatalogAction(button: Button) {
        button.isAllCaps = false
        button.minHeight = dp(InterfaceDesign.CAR_TARGET_DP)
        button.minimumHeight = dp(InterfaceDesign.CAR_TARGET_DP)
        button.setTextColor(projectionColors.text())
        button.textSize = 18f
        button.backgroundTintList = null
        button.background = touchSurface()
        button.stateListAnimator = null
        button.setPadding(dp(14), dp(8), dp(14), dp(8))
    }

    private fun clearLaunchFeedback() {
        main.removeCallbacks(hideFeedback)
        hideFeedback.run()
    }

    private fun showOpening(label: String) {
        updateStatus()
        showFeedback("Opening $label…", projectionColors.text(), if (dashboard || menu.isShown) 10_000 else 3_500)
    }

    /** Above the launcher's own bar, if there is one. */
    private fun placeFeedback(barHeight: Int) {
        val params = launchFeedback.layoutParams as FrameLayout.LayoutParams
        voiceBar = barHeight
        voice.place(workspace.width, barHeight)
        notices.place(workspace.width)
        val margin = barHeight + dp(16)
        if (params.bottomMargin != margin) { params.bottomMargin = margin; launchFeedback.layoutParams = params }
    }

    /** Shown over the page, so the apps do not move under a finger. */
    private fun showFeedback(message: String, color: Int, duration: Long) {
        clearLaunchFeedback()
        launchFeedback.text = message
        launchFeedback.setTextColor(color)
        launchFeedback.visibility = View.VISIBLE
        main.postDelayed(hideFeedback, duration)
    }

    /** The app that is starting stays lit in the grid and in the dock. */
    private fun paintLaunch() {
        val key = launching?.key
        val front = openKey
        for (i in 0 until grid.childCount)
            grid.getChildAt(i).isActivated = key != null && gridEntries.getOrNull(grid.firstVisiblePosition + i)?.key == key
        for (i in 0 until rail.childCount) (rail.getChildAt(i) as? DesktopDockIcon)?.let {
            val entry = dockEntries.getOrNull(rail.firstVisiblePosition + i)
            it.isActivated = key != null && entry?.key == key
            it.open = entry != null && entry.key == front
            it.running = entry != null && entry.key in openApps.items()
        }
        if (revealed != front) { revealed = front; rail.post(::revealOpenApp) }
    }

    private var revealed: String? = null

    /** A short bar holds more apps than it shows. The one in front is always among those that are seen. */
    private fun revealOpenApp() {
        val front = openKey
        val at = dockEntries.indexOfFirst { it.key == front }
        if (at < 0) return
        val row = rail.getChildAt(at - rail.firstVisiblePosition)
        if (row == null || row.top < 0 || row.bottom > rail.height)
            rail.setSelectionFromTop(at, (rail.height - railGeometry().itemHeight).coerceAtLeast(0) / 2)
    }

    /**
     * Groups from below, with a fine line between them: where to go (Home, Back and the red Close, which ends the open
     * app), what to say (the microphone), and the music. None of the three ever leaves its place, so the hand
     * finds them without a look; one that has nothing to do is dim. Back goes one step back, in the open app, in the
     * search or out of the list. Home leads to the empty desktop, and from there to all apps, as in the launcher; its
     * picture is the place it leads to. The phone is an app like the others: in the list, and in the dock while it is open.
     */
    private fun placeControls() {
        val appPage = !::menu.isInitialized || menu.visibility == View.VISIBLE
        fun show(view: View, shown: Boolean) { view.visibility = if (shown) View.VISIBLE else View.GONE }
        // Without speech recognition its place serves the search among the apps.
        show(voiceButton, voiceAvailable || appPage)
        show(catalogVoice, dashboard && !catalogHeader.isSearching)
        show(voiceLine, voiceButton.visibility == View.VISIBLE)
        backButton.active = !appPage || showsList()
        closeButton.active = !appPage && pane.showsApp
        paintPage()
    }

    private fun showsList() = ::menu.isInitialized && menu.visibility == View.VISIBLE && (dashboard || listOpen)

    private fun showList(open: Boolean) {
        if (!open) catalogHeader.closeSearch()
        if (listOpen != open) {
            listOpen = open
            if (open) grid.setSelection(0)
        }
        refreshDock()
    }

    /** All apps, over whatever is open. */
    private fun showApps() {
        autoOpenPanel = false
        if (menu.visibility != View.VISIBLE) pane.home()
        showList(true)
    }

    private fun showHome() {
        autoOpenPanel = false
        showList(false)
        if (menu.visibility != View.VISIBLE || launching != null) pane.home()
    }

    /** A second tap this soon was meant for the picture that the first one saw. */
    private fun homeTapped() {
        if (!ownsDisplay() || SystemClock.uptimeMillis() - homeChanged < HOME_CHANGE_MS) return
        if (menu.visibility == View.VISIBLE && !listOpen && launching == null) {
            showApps()
            // Whoever opened the list with the knob goes on among the apps.
            gridEntries.firstOrNull()?.let { knobFocus.go("app:" + it.key) }
            paintKnobFocus()
        } else showHome()
    }

    /** The desktop itself shows nothing but its dots. */
    private fun paintPage() {
        if (!::menu.isInitialized) return
        val list = dashboard || listOpen
        // Laid out also while nobody sees it: then the list is there at once.
        val page = if (list) View.VISIBLE else View.INVISIBLE
        if (catalogPage.visibility != page) {
            catalogPage.visibility = page
            catalogPage.animate().cancel()
            catalogPage.alpha = 1f
            if (list && menu.isShown && android.animation.ValueAnimator.areAnimatorsEnabled()) { catalogPage.alpha = 0f; catalogPage.animate().alpha(1f).setDuration(LIST_FADE_MS) }
        }
        dots.visibility = if (dashboard) View.GONE else View.VISIBLE
        dots.quiet = list
        // Behind the list of a dashboard its own pages lie, and no dots.
        catalogPage.setBackgroundColor(if (dashboard) projectionColors.bg() else Color.TRANSPARENT)
        board.visibility = if (list) View.GONE else View.VISIBLE
        val leadsToApps = menu.visibility == View.VISIBLE && !listOpen && !dashboard
        val label = if (leadsToApps) "All apps" else "Home"
        if (homeButton.contentDescription != label) {
            homeButton.contentDescription = label
            homeButton.tooltipText = label
            Ui.changeIcon(homeButton, if (leadsToApps) com.newera.launcher.R.drawable.nl_apps else com.newera.launcher.R.drawable.nl_home)
            homeChanged = SystemClock.uptimeMillis()
        }
    }

    private val desktopPrefs by lazy { DexPrefs(this) }
    private fun dotsRest() = !desktopPrefs.movingDesktop || !android.animation.ValueAnimator.areAnimatorsEnabled()

    /** What the clock and the buttons leave for the apps in the dock, also before the next layout. */
    private fun dockHeight(): Int {
        return railAvailableHeight() - (0 until sidebar.childCount).map(sidebar::getChildAt)
            .filter { it !== rail && it.visibility != View.GONE }.sumOf { it.layoutParams.height }
    }

    /** One line above the apps, which takes no space when there is nothing to say. */
    private fun showStatus(message: String?, failure: Boolean = false) {
        status.text = message.orEmpty()
        status.setTextColor(if (failure) InterfaceDesign.DANGER else projectionColors.textMuted())
        status.visibility = if (message == null) View.GONE else View.VISIBLE
    }

    private fun updateStatus() = showStatus(when {
        entries.isNotEmpty() -> null
        loading -> "Loading apps…"
        else -> "No apps found"
    })

    private fun updateCatalogEmpty() {
        if (!::catalogEmpty.isInitialized) return
        val noMatches = !searchQuery.isEmpty && entries.isNotEmpty() && gridEntries.isEmpty()
        if (noMatches) catalogEmpty.text = getText(com.newera.launcher.R.string.nl_apps_empty)
        catalogEmpty.visibility = if (noMatches) View.VISIBLE else View.GONE
        grid.visibility = if (noMatches) View.INVISIBLE else View.VISIBLE
    }

    private fun buildView() {
        window.drawBehindBars()
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        layout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR // The rail stays on the physical left in every locale.
            visibility = View.INVISIBLE
            setBackgroundColor(Color.BLACK)
        }
        layout.setOnApplyWindowInsetsListener { view, insets ->
            val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val keyboard = if (::catalogHeader.isInitialized && catalogHeader.isEditing)
                insets.getInsets(WindowInsets.Type.ime()).bottom else 0
            view.setPadding(safe.left, safe.top, safe.right, maxOf(safe.bottom, keyboard))
            view.post { applyRailGeometry() }
            insets
        }
        layout.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) applyRailGeometry()
        }
        val geometry = railGeometry()
        appliedRail = geometry
        catalogSpec = DesktopLayoutPolicy.catalog(
            resources.configuration.screenWidthDp.coerceAtLeast(1),
            resources.configuration.screenHeightDp.coerceAtLeast(1), resources.configuration.fontScale)
        val railWidth = geometry.width
        val buttonHeight = geometry.itemHeight
        dots = DotField(this, projectionColors, ::dotsRest)
        sidebar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = InsetDrawable(dots.mirror(Ui.projectionPanel(context, projectionColors, 22f), this, wall = true), dp(4), dp(6), dp(4), dp(6))
            setPadding(dp(5), dp(RAIL_PAD_DP), dp(5), dp(RAIL_PAD_DP))
        }
        rail = ListView(this).apply {
            adapter = railAdapter
            divider = null
            // Children provide their own pressed/focus surface; no bright full-width selector.
            setSelector(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            isVerticalScrollBarEnabled = false
            // More apps than fit: the last one fades, which tells that the dock goes on.
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(28))
            overScrollMode = View.OVER_SCROLL_NEVER
            contentDescription = "Dock with pinned and suggested apps"
            setOnItemClickListener { _, _, position, _ -> dockEntries.getOrNull(position)?.let { launchApp(it) } }
            setOnItemLongClickListener { _, row, position, _ ->
                dockEntries.getOrNull(position)?.let { showPinMenu(row, it) }
                true
            }
            addOnLayoutChangeListener { _, _, t, _, b, _, oldT, _, oldB -> if (b - t != oldB - oldT) main.post { refreshDock(); revealOpenApp() } }
        }
        railDrag = DesktopRailDrag(layout, projectionColors, rail, object : DesktopRailDrag.Board {
            override fun carry(entry: DesktopAppCatalog.Entry) { showList(false); board.carry(entry.key) }
            override fun aim(x: Float, y: Float, overDock: Boolean) = board.aim(if (overDock) -1 else board.near(x, y))
            override fun drop(entry: DesktopAppCatalog.Entry, x: Float, y: Float) {
                val place = board.near(x, y)
                if (place >= 0 && ownsDisplay()) { spots.drop(entries, entry.key, place); refreshBoard() }
            }
            override fun end() = board.carry(null)
        }, ::dropOnRail, ::showPinMenu)
        railClock = object : TextClock(this) {
            override fun setText(text: CharSequence?, type: BufferType?) =
                super.setText(text?.let(DesktopLayoutPolicy::latinDigits), type)
        }.apply {
            format12Hour = "h:mm"
            format24Hour = "HH:mm"
            setTextColor(projectionColors.text())
            gravity = Gravity.CENTER
            maxLines = 1
            typeface = strong
            setAutoSizeTextTypeUniformWithConfiguration(10, 22, 1, android.util.TypedValue.COMPLEX_UNIT_DIP)
            setPadding(dp(4), dp(4), dp(4), 0)
            background = Ui.pill(context, projectionColors)
            setOnClickListener { if (ownsDisplay() && DexPrefs(this@AndroidDesktopActivity).huNotificationsEnabled) notices.toggle() }
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> markClock() }
        }
        sidebar.addView(railClock, LinearLayout.LayoutParams(-1, barDp(RAIL_CLOCK_DP)))
        sidebar.addView(rail, LinearLayout.LayoutParams(-1, 0, 1f))
        fun line(room: Int = 0) = Ui.separator(this, projectionColors, false).also {
            sidebar.addView(it, LinearLayout.LayoutParams(dp(40), dp(1).coerceAtLeast(1) + 2 * room).apply { gravity = Gravity.CENTER_HORIZONTAL })
            if (room > 0) it.background = android.graphics.drawable.InsetDrawable(it.background, 0, room, 0, room)
        }
        line()
        musicButton = navButton("Play music", com.newera.launcher.R.drawable.nl_play) { toggleMusic() }.apply {
            imageTintList = null
            dockInset(geometry, app = true).let { setPadding(it, it, it, it) }
            visibility = View.GONE
        }
        sidebar.addView(musicButton, LinearLayout.LayoutParams(-1, buttonHeight))
        voiceButton = microphone()
        sidebar.addView(voiceButton, LinearLayout.LayoutParams(-1, buttonHeight))
        voiceLine = line()
        // The only button that ends something: a red plate like no other button.
        closeButton = navButton("Close app", com.newera.launcher.R.drawable.nl_close) { if (ownsDisplay()) closeOpenApp() }
        closeButton.imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        closeButton.background = Ui.endControl(this)
        sidebar.addView(closeButton, LinearLayout.LayoutParams(-1, buttonHeight))
        backButton = navButton("Back", com.newera.launcher.R.drawable.nl_back) { goBack() }
        sidebar.addView(backButton, LinearLayout.LayoutParams(-1, buttonHeight))
        for (view in listOf(voiceButton, voiceLine)) view.visibility = View.GONE
        for (button in listOf(closeButton, backButton)) button.active = false
        homeButton = navButton("All apps", com.newera.launcher.R.drawable.nl_apps, ::homeTapped).apply {
            setOnLongClickListener { if (ownsDisplay()) showApps(); true }
        }
        sidebar.addView(homeButton, LinearLayout.LayoutParams(-1, buttonHeight))
        layout.addView(sidebar, LinearLayout.LayoutParams(railWidth, -1))
        applyRailGeometry()
        workspace = FrameLayout(this)
        stage = FrameLayout(this).apply {
            addView(workspace, FrameLayout.LayoutParams(-1, -1))
        }
        layout.addView(stage, LinearLayout.LayoutParams(0, -1, 1f))
        musicPane = DesktopAppPane(this, onOpened = {
            if (dashboard && panelSession != null) {
                panelPlaced = true
                setChildInputFocus(true)
            }
        }, onHome = { if (dashboard) leaveDashboard() }, onError = ::showError)
        musicPane.view.visibility = View.GONE
        workspace.addView(musicPane.view, FrameLayout.LayoutParams(-1, -1))
        launchFeedback = TextView(this).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER
            textSize = 20f
            background = Ui.projectionPanel(context, projectionColors, InterfaceDesign.RADIUS_DP.toFloat())
            setPadding(dp(24), dp(14), dp(24), dp(14))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isClickable = false
            isFocusable = false
            // Drawn over the launcher and over the app, whichever of the two is in front.
            translationZ = dp(8).toFloat()
        }
        stage.addView(launchFeedback, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            leftMargin = dp(12); rightMargin = dp(12)
        })
        appsWindow = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        workspace.addView(appsWindow, FrameLayout.LayoutParams(-1, -1))
        workspace.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (dashboard && (r - l != oldR - oldL || b - t != oldB - oldT)) layoutDashboard()
            else if (r - l != oldR - oldL) workspace.post { voice.place(workspace.width, voiceBar); notices.place(workspace.width) }
        }
        pane = DesktopAppPane(this, onOpened = {
            clearLaunchFeedback()
            knobFocus.touch()
            paintKnobFocus()
            if (!dashboard) panelPlaced = panelSession != null
            setChildInputFocus(true)
            menu.visibility = View.GONE
            listOpen = false
            catalogHeader.closeSearch()
            launching?.let {
                openKey = it.key
                openApps.opened(it.key)
                usage.opened(it.key, localMinute())
            }
            launching = null
            openingBehind = false
            refreshDock()
            if (dashboard) layoutDashboard() else targetGuidance.show(true)
            followNotice()
        }, onHome = {
            clearLaunchFeedback()
            autoOpenPanel = false
            if (!dashboard) revokePanel()
            setChildInputFocus(dashboard && panelPlaced)
            menu.visibility = View.VISIBLE
            launching = null
            openingBehind = false
            openKey = null
            refreshDock()
            if (dashboard) { targetGuidance.show(false); layoutDashboard() }
            updateStatus()
            updateCatalogEmpty()
            // Keep the previous scroll position when returning from an app.
        }, onError = ::showError, guidanceVisibility = targetGuidance, onTapped = { voice.tapped() })
        // Keep the app display alive behind the opaque catalog, preserving tasks across Home.
        appsWindow.addView(pane.view, FrameLayout.LayoutParams(-1, -1))
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true // A tap beside an app must not reach the dots behind the list.
            clipToPadding = false
            isFocusableInTouchMode = true
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }
        // Another publisher's launcher covers the dock, and its app list still needs a microphone.
        catalogVoice = microphone().apply { visibility = View.GONE }
        body.addView(catalogVoice, LinearLayout.LayoutParams(dp(InterfaceDesign.CAR_TARGET_DP), dp(InterfaceDesign.CAR_TARGET_DP)).apply { gravity = Gravity.END })
        catalogHeader = CatalogBar(this, projectionColors, { body.requestFocus() }, ::searchCatalog)
        catalogHeader.onSearchChanged(::placeControls)
        catalogHeader.onTapped { (desktopPrefs.voiceOnTap && VoiceEar.free(this)).also { if (it) voice.toggle() } }
        body.addView(catalogHeader, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        status = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        showStatus("Connecting desktop…")
        body.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panelButton = Button(this).apply {
            styleCatalogAction(this)
            visibility = View.GONE
            setOnClickListener { panelChoice?.let(::openPanel) }
        }
        body.addView(panelButton, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        catalogRetry = Button(this).apply {
            text = "Reload apps"
            styleCatalogAction(this)
            visibility = View.GONE
            setOnClickListener { if (ownsDisplay() && !loading) loadApps() }
        }
        body.addView(catalogRetry, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        grid = GridView(this).apply {
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            gravity = Gravity.CENTER
            clipToPadding = false
            setSelector(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            adapter = this@AndroidDesktopActivity.adapter
            // Whole rows fill the page, so this bar is what tells that there are more apps.
            isScrollbarFadingEnabled = false
            scrollBarStyle = View.SCROLLBARS_OUTSIDE_OVERLAY
            scrollBarSize = dp(5)
            verticalScrollbarTrackDrawable = null
            verticalScrollbarThumbDrawable = GradientDrawable().apply { setColor(projectionColors.outline()); cornerRadius = dp(3).toFloat() }
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScroll(view: AbsListView, first: Int, count: Int, total: Int) = Unit
                override fun onScrollStateChanged(view: AbsListView, state: Int) {
                    if (state == AbsListView.OnScrollListener.SCROLL_STATE_IDLE) main.post { settleOnRow() }
                }
            })
            contentDescription = "Available apps"
            setOnItemClickListener { _, _, position, _ -> gridEntries.getOrNull(position)?.let { launchApp(it) } }
            setOnItemLongClickListener { _, card, position, _ ->
                val entry = gridEntries.getOrNull(position)
                if (entry != null && ownsDisplay()) {
                    val icon = icons[entry.key] ?: packageManager.defaultActivityIcon
                    if (dashboard) showPinMenu(card, entry) else railDrag.begin(card, entry, icon)
                }
                true
            }
        }
        catalogArea = FrameLayout(this)
        catalogArea.addView(grid, FrameLayout.LayoutParams(-1, -1))
        catalogEmpty = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(projectionColors.textMuted())
            setPadding(dp(12), dp(12), dp(12), dp(12))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
        }
        catalogArea.addView(catalogEmpty, FrameLayout.LayoutParams(-1, -1))
        body.addView(catalogArea, LinearLayout.LayoutParams(-1, 0, 1f))
        catalogPage = body
        board = DesktopBoard(this, projectionColors, strong, { view, glass -> touchSurface(glass = dots.mirror(glass, view)) }, ::setAppIcon, ::launchApp) { view, entry ->
            if (ownsDisplay()) railDrag.begin(view, entry, icons[entry.key] ?: packageManager.defaultActivityIcon)
        }
        menu = FrameLayout(this).apply {
            addView(dots, FrameLayout.LayoutParams(-1, -1))
            addView(board, FrameLayout.LayoutParams(-1, -1))
            addView(body, FrameLayout.LayoutParams(-1, -1))
        }
        body.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) applyCatalogGeometry()
        }
        catalogArea.addOnLayoutChangeListener { _, _, t, _, b, _, oldT, _, oldB -> if (b - t != oldB - oldT) applyCatalogGeometry() }
        appsWindow.addView(menu, FrameLayout.LayoutParams(-1, -1))
        applyCatalogGeometry(force = true)
        paintLaunch()
        // Keep catalog and all input hidden until display ownership is proved.
        // The neutral status frame explains the wait instead of showing a black screen.
        connectingPlaceholder = TextView(this).apply {
            text = "Connecting desktop…"
            setTextColor(projectionColors.textMuted())
            setBackgroundColor(Color.BLACK)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(safe.left + dp(24), safe.top + dp(24), safe.right + dp(24), safe.bottom + dp(24))
                insets
            }
        }
        stage.addView(voice.sheet, FrameLayout.LayoutParams(0, 0))
        stage.addView(voice.view, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        stage.addView(notices.view, FrameLayout.LayoutParams(-1, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(12) })
        placeFeedback(0)
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(layout, FrameLayout.LayoutParams(-1, -1))
            addView(connectingPlaceholder, FrameLayout.LayoutParams(-1, -1))
        })
    }

    private fun setChildInputFocus(open: Boolean) {
        requestedChildFocus = open
        applyChildInputFocus()
    }

    private fun applyChildInputFocus() {
        if (!modalFocusDestroyed && Build.VERSION.SDK_INT == Build.VERSION_CODES.TIRAMISU) {
            // Android 13 has one focused display. Keep the rail touchable without stealing
            // the child editor's focus, but a real modal must temporarily own keyboard input.
            val flag = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            val yieldToChild = requestedChildFocus && modalFocusOwners.isEmpty()
            window.setFlags(if (yieldToChild) flag else 0, flag)
        }
    }

    private fun showHardwareDialog(dialog: Sheet, onDismiss: (Sheet) -> Unit = {}): Sheet {
        check(!modalFocusDestroyed)
        modalFocusOwners.add(dialog)
        try {
            applyChildInputFocus() // Must precede addWindow; API33 inherits the parent's focusability.
            dialog.setOnDismissListener {
                if (modalFocusOwners.remove(dialog)) applyChildInputFocus()
                onDismiss(dialog)
            }
            dialog.show()
            return dialog
        } catch (failure: Throwable) {
            if (modalFocusOwners.remove(dialog)) applyChildInputFocus()
            throw failure
        }
    }

    private fun navButton(label: String, icon: Int, action: () -> Unit) = DesktopDockIcon(this).apply {
        setImageResource(icon)
        contentDescription = label
        background = touchSurface(dock = true)
        imageTintList = android.content.res.ColorStateList.valueOf(projectionColors.text())
        scaleType = ImageView.ScaleType.FIT_CENTER
        val geometry = railGeometry()
        val inset = dockInset(geometry, app = false)
        setPadding(inset, inset, inset, inset)
        setOnClickListener { action() }
    }

    /** Writes by voice, in the open app or among the apps. Held on the app page, it opens the keyboard instead. */
    private fun microphone(): DesktopDockIcon {
        val type = { if (ownsDisplay()) { if (!dashboard && !listOpen) showList(true); catalogHeader.toggleSearch() } }
        if (!voiceAvailable) return navButton("Search apps", com.newera.launcher.R.drawable.nl_search, type)
        return navButton("Voice search", com.newera.launcher.R.drawable.nl_voice) { voice.toggle() }.apply {
            imageTintList = null
            val inset = voiceInset(railGeometry())
            setPadding(inset, inset, inset, inset)
            setOnLongClickListener { (menu.visibility == View.VISIBLE).also { if (it) type() } }
        }
    }

    private fun loadApps() {
        if (loading || !ownsDisplay()) return
        main.removeCallbacks(reloadCatalog)
        catalogDirty = false
        loading = true
        catalogRetry.visibility = View.GONE
        if (entries.isEmpty()) updateStatus()
        val iconSize = dp(96).coerceIn(96, 192)
        val phoneLocale = android.content.res.Resources.getSystem().configuration.locales
        val drawn = icons.reusable(iconSize)
        loader.execute {
            val result = runCatching {
                val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val names = EnglishLabels(this, appNames)
                val installed = packageManager.queryIntentActivities(query, 0)
                val candidates = installed.mapNotNull { info ->
                    val activity = info.activityInfo ?: return@mapNotNull null
                    DesktopAppCatalog.Entry(activity.packageName, activity.name,
                        runCatching { names.of(info) }.getOrDefault(activity.packageName),
                        enabled = activity.canBeStarted(), exported = activity.exported)
                }
                val all = DesktopAppCatalog.select(candidates, packageName)
                val purpose = runCatching { drivingRoles() }.getOrDefault(emptyMap())
                val selected = DesktopAppCatalog.drivingFirst(
                    all, purpose)
                // OEM and Google app icons can be slow on a cold boot. The launcher is usable
                // as soon as its entries are known, while the worker fetches the actual icons.
                main.post { if (!isDestroyed && visible && ownsDisplay() && !catalogDirty) showEntries(selected, purpose) }
                val failed = HashSet<String>()
                LoadedApps(selected, selected.associate { entry ->
                    entry.key to (drawn[entry.key] ?: DesktopIcons.uniform(runCatching {
                        packageManager.getActivityIcon(ComponentName(entry.packageName, entry.className))
                    }.getOrElse { failed += entry.key; packageManager.defaultActivityIcon }, resources, iconSize))
                }, failed, purpose, phoneNames(selected, installed, phoneLocale))
            }
            main.post {
                loading = false
                if (isDestroyed || !visible || !ownsDisplay()) return@post
                if (catalogDirty) { loadApps(); return@post }
                result.fold(onSuccess = {
                    icons.replace(it.icons, iconSize, it.failedIcons)
                    if (entries != it.entries || roles != it.roles || entries.isEmpty()) showEntries(it.entries, it.roles)
                    localNames = it.localNames
                    updateVisibleIcons()
                }, onFailure = {
                    showError("Couldn't load the app list. Reload when parked.")
                    catalogRetry.visibility = View.VISIBLE
                    AppLog.i("Android Desktop catalog: ${it.javaClass.simpleName}", false)
                })
            }
        }
    }

    /** What the driver reads under the icons on the phone. */
    private fun phoneNames(selected: List<DesktopAppCatalog.Entry>, installed: List<android.content.pm.ResolveInfo>, locales: android.os.LocaleList): Map<String, String> {
        val names = EnglishLabels(this, appNames, locales)
        val apps = installed.associateBy { it.activityInfo?.packageName to it.activityInfo?.name }
        return selected.mapNotNull { entry ->
            val app = apps[entry.packageName to entry.className] ?: return@mapNotNull null
            runCatching { names.of(app) }.getOrNull()?.let { entry.key to it }
        }.toMap()
    }

    /** What each app is for, as Android and the app itself declare it. Names on the screen are never interpreted. */
    private fun drivingRoles(): Map<String, DesktopAppCatalog.Role> {
        val result = HashMap<String, DesktopAppCatalog.Role>()
        fun add(name: String?, role: DesktopAppCatalog.Role) { if (name != null) result.putIfAbsent(name, role) }
        fun category(name: String, role: DesktopAppCatalog.Role) = packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(name), 0).forEach { add(it.activityInfo?.packageName, role) }
        add(getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage, DesktopAppCatalog.Role.PHONE)
        add(android.provider.Telephony.Sms.getDefaultSmsPackage(this), DesktopAppCatalog.Role.MESSAGES)
        category(Intent.CATEGORY_APP_MAPS, DesktopAppCatalog.Role.NAVIGATION)
        category(Intent.CATEGORY_APP_MUSIC, DesktopAppCatalog.Role.MUSIC)
        packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).forEach {
            when (it.activityInfo?.applicationInfo?.category) {
                android.content.pm.ApplicationInfo.CATEGORY_MAPS -> add(it.activityInfo.packageName, DesktopAppCatalog.Role.NAVIGATION)
                android.content.pm.ApplicationInfo.CATEGORY_AUDIO -> add(it.activityInfo.packageName, DesktopAppCatalog.Role.MUSIC)
            }
        }
        return result
    }

    private fun showEntries(selected: List<DesktopAppCatalog.Entry>, purpose: Map<String, DesktopAppCatalog.Role>) {
        if (entries != selected) searchIndex = DesktopAppCatalog.Search(selected)
        entries = selected
        roles = purpose
        refreshPins()
        updateCatalogEmpty()
        catalogRetry.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        updateStatus()
        reopen?.let { key ->
            reopen = null
            if (openKey == null && launching == null) entries.firstOrNull { it.key == key }?.let(::launchApp)
        }
        sheetAgain?.let { key -> if (ownsDisplay()) { sheetAgain = null; showScreenSheet(key) } }
    }

    private fun refreshPins() {
        val selected = pins.entries(entries)
        val pinsChanged = pinnedEntries != selected
        pinnedEntries = selected
        refreshDock(pinsChanged)
        refreshGrid()
        refreshBoard()
    }

    private fun refreshBoard() {
        if (!::board.isInitialized) return
        board.show(spots.places(entries))
        paintKnobFocus()
    }

    private fun searchCatalog(text: String) {
        val query = AppSearch.compile(text)
        if (searchQuery.isEmpty) {
            if (query.isEmpty) return
            beforeSearch = gridEntries.getOrNull(grid.firstVisiblePosition)?.key
        }
        searchQuery = query
        knobFocus.touch()
        refreshGrid()
        val first = if (query.isEmpty) gridEntries.indexOfFirst { it.key == beforeSearch }.coerceAtLeast(0) else 0
        grid.setSelection(first)
        if (query.isEmpty) beforeSearch = null
    }

    private fun refreshGrid() {
        val next = if (searchQuery.isEmpty) entries
            else searchIndex.results(searchQuery)
        if (gridEntries != next) {
            gridEntries = next
            if (!applyCatalogGeometry()) adapter.notifyDataSetChanged()
        }
        updateCatalogEmpty()
        paintKnobFocus()
    }

    private fun refreshDock(pinsChanged: Boolean = false) {
        placeControls()
        openEntries = if (dashboard) emptyList() else DesktopLayoutPolicy.openApps(openApps.items(), entries, pinnedEntries)
        val fixed = pinnedEntries + openEntries
        val places = if (dashboard) 0
            else DesktopLayoutPolicy.suggestions(dockHeight(), railGeometry().itemHeight, fixed.size)
        suggestedEntries = if (places == 0) emptyList() else {
            // The phone is there only while it is open, or if the person has put it there.
            val settled = fixed + entries.filter { roles[it.packageName] == DesktopAppCatalog.Role.PHONE }
            val next = usage.suggest(entries.map { it.key }, settled.map { it.key },
                DesktopAppCatalog.starters(entries, roles, settled).map { it.key }, places, localMinute())
            suggestedPlaces = DesktopUsage.keepPlaces(suggestedPlaces, next)
            val available = entries.associateBy { it.key }
            suggestedPlaces.mapNotNull(available::get)
        }
        val dock = fixed + suggestedEntries
        if (pinsChanged || dock != dockEntries) {
            dockEntries = dock
            railAdapter.notifyDataSetChanged()
        }
        paintLaunch()
    }

    private fun localMinute(): Long = System.currentTimeMillis().let { (it + java.util.TimeZone.getDefault().getOffset(it)) / 60_000L }

    private fun settleOnRow() {
        val first = grid.getChildAt(0) ?: return
        if (!visible || !grid.canScrollVertically(1)) return
        val distance = DesktopLayoutPolicy.rowSnap(first.top, first.height, grid.verticalSpacing)
        if (distance != 0) grid.smoothScrollBy(distance, 180)
    }

    private fun updateMusic() {
        val track = nowPlaying
        val height = railAvailableHeight()
        val buttonHeight = railGeometry().itemHeight
        val shown = track != null && DesktopLayoutPolicy.railMusic(height - 2 * buttonHeight, buttonHeight, barDp(RAIL_CLOCK_DP))
        musicButton.visibility = if (shown) View.VISIBLE else View.GONE
        if (!shown) return
        if (musicButton.symbol == null || shownCover != track.artwork) {
            shownCover = track.artwork
            val size = dp(InterfaceDesign.CAR_TARGET_DP)
            musicButton.setImageDrawable(track.artwork?.let { DesktopIcons.cover(it.copyBytes(), resources, size) }
                ?: DesktopIcons.placeholder(size))
        }
        val label = if (track.playing) "Pause music" else "Play music"
        if (musicButton.symbol == null || musicButton.contentDescription != label) {
            musicButton.symbol = getDrawable(if (track.playing) com.newera.launcher.R.drawable.nl_pause else com.newera.launcher.R.drawable.nl_play)
                ?.mutate()?.apply { setTint(projectionColors.text()) }
            musicButton.contentDescription = label
        }
    }

    // ---------------------------------------------------------------- voice

    private fun voiceTarget(): DesktopVoice.Target? {
        if (menu.isShown || dashboard && !targetVisible) return null
        val screen = pane.voiceScreen() ?: return null
        return DesktopVoice.Target(openKey, entries.firstOrNull { it.key == openKey }?.label ?: "this app", screen)
    }

    /** The window of the open app, where the keyboard and what takes its place belong. */
    private fun appArea(): android.graphics.Rect? {
        val window = pane.view
        if (window.width <= 0 || window.height <= 0) return null
        val at = IntArray(2); val stageAt = IntArray(2)
        window.getLocationInWindow(at); stage.getLocationInWindow(stageAt)
        val left = at[0] - stageAt[0]; val top = at[1] - stageAt[1]
        return android.graphics.Rect(left, top, left + (window.width * window.scaleX).toInt(), top + (window.height * window.scaleY).toInt())
            .takeIf { it.intersect(0, 0, stage.width, stage.height) }
    }

    /** The driver would rather type the name of an app than say it. */
    private fun typeForApps() {
        if (!ownsDisplay()) return
        if (dashboard && ownPages && !menu.isShown) {
            sendBroadcast(Intent(com.newera.launcher.LauncherActivity.ACTION_VOICE).setPackage(packageName)
                .putExtra(com.newera.launcher.LauncherActivity.EXTRA_DO, "TYPE"))
            return
        }
        if (!dashboard && !listOpen) showList(true)
        catalogHeader.type()
    }

    /** On Home and in the app list the words are a command or the name of an app. Anything else is searched among the apps. */
    private fun spokenWithoutApp(all: List<String>) {
        if (spokenCommand(all)) return
        val names = spokenNames()
        val words = all.first()
        val app = all.firstNotNullOfOrNull { SpokenApp.find(it, names) }
        // "Play Fairuz" names no app, and the music app is the one that is meant.
        if (app == null) all.firstNotNullOfOrNull { SpokenCommand.song(it) }?.let { song -> musicApp()?.let { searchSpoken(it, song); return } }
        if (app == null && searchIndex.results(AppSearch.compile(words)).isEmpty())
            showFeedback("No app matches “$words”. Open an app first to search in it", projectionColors.text(), 6_000)
        else openSpoken(app, words)
    }

    /** "Open WhatsApp" is meant for NewEra, also over an open app. Other words belong to the app. */
    private fun spokenCommand(all: List<String>): Boolean {
        val names = spokenNames()
        when (val asked = all.firstNotNullOfOrNull { SpokenCommand.of(it, names) } ?: return spokenSong(all)) {
            is SpokenCommand.Open -> openSpoken(asked.app, all.first())
            is SpokenCommand.Search -> searchSpoken(asked.app, asked.words)
            is SpokenCommand.Route -> searchSpoken(appFor(DesktopAppCatalog.Role.NAVIGATION) ?: return false, asked.place)
            is SpokenCommand.Call -> searchSpoken(appFor(DesktopAppCatalog.Role.PHONE) ?: return false, asked.name)
            is SpokenCommand.Act -> return spokenAct(asked)
        }
        return true
    }

    private fun spokenOpen(words: String): Boolean {
        openSpoken(SpokenApp.command(words, spokenNames()) ?: return false, words)
        return true
    }

    /** "Play Fairuz" over a map, a conversation or the phone. Any other app may have something to play itself. */
    private fun spokenSong(all: List<String>): Boolean {
        val inFront = entries.firstOrNull { it.key == openKey }?.takeIf { !menu.isShown && (!dashboard || targetVisible) } ?: return false
        if (roles[inFront.packageName].let { it == null || it == DesktopAppCatalog.Role.MUSIC }) return false
        searchSpoken(musicApp() ?: return false, all.firstNotNullOfOrNull { SpokenCommand.song(it) } ?: return false)
        return true
    }

    private fun spokenAct(act: SpokenCommand.Act): Boolean {
        val open = !menu.isShown && (!dashboard || targetVisible)
        if (dashboard) when (act) {
            SpokenCommand.Act.HOME, SpokenCommand.Act.APPS, SpokenCommand.Act.BACK, SpokenCommand.Act.CLOSE -> {
                if (act == SpokenCommand.Act.CLOSE && !open) return false
                if (ownPages) sendBroadcast(Intent(com.newera.launcher.LauncherActivity.ACTION_VOICE).setPackage(packageName)
                    .putExtra(com.newera.launcher.LauncherActivity.EXTRA_DO, act.name))
                else when (act) {
                    SpokenCommand.Act.HOME -> revealProfile()
                    SpokenCommand.Act.APPS -> { showTarget(); pane.home() }
                    SpokenCommand.Act.BACK -> if (targetVisible && !menu.isShown) pane.back() else revealProfile()
                    else -> closeOpenApp()
                }
                return true
            }
            else -> Unit
        }
        when (act) {
            SpokenCommand.Act.HOME -> showHome()
            SpokenCommand.Act.BACK -> goBack()
            SpokenCommand.Act.CLOSE -> if (open) closeOpenApp() else return false
            SpokenCommand.Act.APPS -> showApps()
            SpokenCommand.Act.PLAY, SpokenCommand.Act.PAUSE -> {
                val play = act == SpokenCommand.Act.PLAY
                if (runCatching { musicControl.play(play) }.getOrDefault(false)) return true
                // Nothing plays yet: the music app is where it starts.
                openSpoken((if (play) musicApp() else null) ?: return false, "")
            }
            SpokenCommand.Act.NEXT, SpokenCommand.Act.PREVIOUS -> {
                val code = if (act == SpokenCommand.Act.NEXT) ProfileContract.MEDIA_NEXT else ProfileContract.MEDIA_PREVIOUS
                return runCatching { musicControl.command(code) { visible && ownsDisplay() } }.getOrDefault(false)
            }
        }
        return true
    }

    private fun searchSpoken(app: DesktopAppCatalog.Entry, words: String) {
        openSpoken(app, words)
        voice.writeWhenOpen(app.key, app.label, words)
    }

    /** The app for a purpose that the driver has pinned, else the first one of the phone. */
    private fun appFor(role: DesktopAppCatalog.Role): DesktopAppCatalog.Entry? = (pinnedEntries + entries).firstOrNull { roles[it.packageName] == role }

    /** The one that plays now comes first. */
    private fun musicApp(): DesktopAppCatalog.Entry? {
        val playing = runCatching { musicControl.app() }.getOrNull()
        return entries.firstOrNull { it.packageName == playing && roles[playing] == DesktopAppCatalog.Role.MUSIC } ?: appFor(DesktopAppCatalog.Role.MUSIC)
    }

    private fun spokenNames(): List<SpokenApp.Name<DesktopAppCatalog.Entry>> {
        val purposes = SpokenApp.purposes(entries, pinnedEntries) { roles[it.packageName] }
        return entries.map { SpokenApp.Name(it, listOfNotNull(it.label, localNames[it.key]) + purposes[it].orEmpty()) }
    }

    // ---------------------------------------------------------------- calls and notifications

    /** First the app, as with a tap on its icon, so that it stands in the dock like any other. Then the page that is meant. */
    private fun openNotice(pkg: String, key: String) {
        val page = com.headswap.desk.notify.CarNotices.ways(key)?.open
        val front = entries.firstOrNull { it.key == openKey }?.takeIf { it.packageName == pkg }
        val app = front ?: if (pkg.isEmpty()) appFor(DesktopAppCatalog.Role.PHONE) else (pinnedEntries + entries).firstOrNull { it.packageName == pkg }
        if (app == null) { showFeedback("This one opens on the phone only", projectionColors.text(), 5_000); return }
        following = page?.takeIf { it.isActivity && it.creatorPackage == app.packageName }?.let { Following(app, key, it, SystemClock.elapsedRealtime() + FOLLOW_MS) }
        if (front != null && !menu.isShown && (!dashboard || targetVisible)) followNotice() else openSpoken(app, "")
    }

    private fun followNotice() {
        val next = following ?: return
        following = null
        if (next.app.key != openKey || SystemClock.elapsedRealtime() > next.until) return
        pane.follow(next.app.packageName, next.page) { went ->
            if (went) { com.headswap.desk.notify.CarNotices.opened(next.key); targetGuidance.show(!dashboard || targetVisible) }
        }
    }

    /** A dot at the clock: something has come. */
    private fun markClock() {
        if (!::railClock.isInitialized) return
        railClock.overlay.clear()
        val fresh = com.headswap.desk.notify.CarNotices.fresh
        railClock.contentDescription = if (fresh) "Clock. New notifications" else "Clock. Notifications"
        if (!fresh || railClock.width == 0) return
        val size = dp(6)
        railClock.overlay.add(GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(projectionColors.accent())
            setBounds((railClock.width - size) / 2, dp(2), (railClock.width + size) / 2, dp(2) + size)
        })
    }

    /** The built-in launcher opens its apps itself, so that its bar knows them. */
    private fun openSpoken(app: DesktopAppCatalog.Entry?, words: String) {
        if (dashboard && ownPages) sendBroadcast(Intent(com.newera.launcher.LauncherActivity.ACTION_VOICE).setPackage(packageName)
            .putExtra(com.newera.launcher.LauncherActivity.EXTRA_APP, app?.let { ComponentName(it.packageName, it.className).flattenToString() })
            .putExtra(com.newera.launcher.LauncherActivity.EXTRA_WORDS, words))
        else if (app != null) launchApp(app)
        else { if (dashboard) { showTarget(); pane.home() } else showApps(); catalogHeader.search(words) }
    }

    /** One step back: in the open app, or out of the search. It never opens another app. */
    private fun goBack() {
        if (!ownsDisplay()) return
        if (menu.visibility != View.VISIBLE) pane.back()
        else if (!catalogHeader.closeSearch() && !dashboard) showList(false)
    }

    /** Like swiping the app away from the recent apps of the phone. The other open apps stay open. */
    private fun closeOpenApp() {
        val closing = openKey
        val label = entries.firstOrNull { it.key == closing }?.let { "“${it.label}”" } ?: "The app"
        autoOpenPanel = false
        pane.closeShown { closed ->
            if (closed && closing != null && openKey != closing && openApps.closed(closing)) refreshDock()
            // Not showError: another app may be opening already, and this message is not about it.
            if (!closed && visible && ownsDisplay()) showFeedback("$label could not be closed", InterfaceDesign.DANGER, 8_000)
        }
    }

    private fun toggleMusic() {
        if (!ownsDisplay()) return
        val done = runCatching { musicControl.command(ProfileContract.MEDIA_PLAY_PAUSE) { visible && ownsDisplay() } }.getOrDefault(false)
        if (!done) showError("This player can't be controlled from here")
    }

    // A ListView/GridView adapter refresh cancels a long press already in progress.
    // When only icons arrive, leave rows and their touch targets in place.
    private fun updateVisibleIcons() {
        for (i in 0 until rail.childCount) {
            val entry = dockEntries.getOrNull(rail.firstVisiblePosition + i) ?: continue
            (rail.getChildAt(i) as? ImageView)?.let { setAppIcon(it, entry) }
        }
        for (i in 0 until grid.childCount) {
            val entry = gridEntries.getOrNull(grid.firstVisiblePosition + i) ?: continue
            val card = grid.getChildAt(i) as? LinearLayout ?: continue
            (card.getChildAt(0) as? ImageView)?.let { setAppIcon(it, entry); (card.tag as? ProjectionGlass)?.setReflection(IconLight.of(it.drawable)) }
        }
    }

    private fun setAppIcon(view: ImageView, entry: DesktopAppCatalog.Entry) {
        val image = icons[entry.key] ?: DesktopIcons.placeholder(dp(64))
        view.setImageDrawable(image.constantState?.newDrawable(resources) ?: image)
    }

    private fun dropOnRail(entry: DesktopAppCatalog.Entry, insertion: Int) {
        if (!ownsDisplay()) return
        val oldIndex = pinnedEntries.indexOfFirst { it.key == entry.key }
        val index = if (oldIndex in 0 until insertion) insertion - 1 else insertion
        if (pins.pin(entries, entry.key, index)) refreshPins()
    }

    private fun showPinMenu(anchor: View, entry: DesktopAppCatalog.Entry) {
        if (!ownsDisplay() || !anchor.isAttachedToWindow) return
        pinMenu?.dismiss()
        fun position() = pinnedEntries.indexOfFirst { it.key == entry.key }
        val choices = buildList {
            val index = position()
            // The launcher has a Home of its own.
            if (!dashboard) {
                if (spots.has(entry.key)) add(PinChoice("Remove from desktop", com.newera.launcher.R.drawable.nl_close) { spots.remove(entries, entry.key) })
                else add(PinChoice("Add to desktop", com.newera.launcher.R.drawable.nl_home) { addToDesktop(entry) })
            }
            if (index < 0) add(PinChoice("Add to dock", R.drawable.desktop_pin) {
                usage.allow(entry.key)
                pins.pin(entries, entry.key)
            })
            if (index > 0) add(PinChoice("Move up", R.drawable.desktop_up) {
                position().let { if (it > 0) pins.pin(entries, entry.key, it - 1) }
            })
            if (index in 0 until pinnedEntries.lastIndex) add(PinChoice("Move down", R.drawable.desktop_down) {
                position().let { if (it in 0 until pinnedEntries.lastIndex) pins.pin(entries, entry.key, it + 1) }
            })
            if (index >= 0) add(PinChoice("Remove from dock", com.newera.launcher.R.drawable.nl_close) { pins.remove(entries, entry.key) })
            if (openEntries.any { it.key == entry.key } && entry.key != openKey)
                add(PinChoice("Remove from dock", com.newera.launcher.R.drawable.nl_close) { openApps.closed(entry.key) })
            if (entry.key == openKey && pane.showsApp && menu.visibility != View.VISIBLE)
                add(0, PinChoice("Sizes", R.drawable.desktop_sizes) { showScreenSheet() })
            if (suggestedEntries.any { it.key == entry.key })
                add(PinChoice("Don't suggest", com.newera.launcher.R.drawable.nl_close) { usage.reject(entry.key) })
        }
        pinMenu = showHardwareDialog(Sheet.Builder(this).setTitle(entry.label)
            .setItems(choices.map { choice ->
                Sheet.Item(choice.label, "").picture(getDrawable(choice.icon)!!.mutate().apply { setTint(projectionColors.text()) }, 28, 28)
            }) { _, index ->
                if (ownsDisplay()) { choices[index].action(); refreshPins() }
            }.setNegativeButton("Cancel", null).create()) { closed -> if (pinMenu === closed) pinMenu = null }
    }

    private fun addToDesktop(entry: DesktopAppCatalog.Entry) {
        if (spots.add(entries, entry.key)) { Toast.makeText(this, "${entry.label} is on the desktop now", Toast.LENGTH_SHORT).show(); return }
        val there = spots.places(entries)
        main.post {
            if (!ownsDisplay()) return@post
            pinMenu = showHardwareDialog(Sheet.Builder(this).setTitle("The desktop is full. Put ${entry.label} in the place of")
                .setItems(there.map { Sheet.Item(it?.label.orEmpty(), "") }) { _, place ->
                    if (ownsDisplay()) { spots.replace(entries, entry.key, place); refreshPins() }
                }.setNegativeButton("Cancel", null).create()) { closed -> if (pinMenu === closed) pinMenu = null }
        }
    }

    private class PinChoice(val label: String, val icon: Int, val action: () -> Unit)

    // ---------------------------------------------------------------- sizes

    /** The size of everything, for the whole car screen. This page starts again with it and shows the sheet again. */
    private val takeDensity = Runnable {
        val prefs = DexPrefs(this)
        com.headswap.desk.link.LivePicture.size(prefs.desktopVideoSelection()) // Another shape of the picture later keeps it.
        val next = com.headswap.desk.dex.CarScreen.of(prefs, com.headswap.desk.aa.AaPrefs(this)).dpi
        com.headswap.desk.embed.EmbeddedSessionRegistry.changeDensity(next) { changed ->
            if (!changed) main.post { if (!isDestroyed) showFeedback("The new size comes with the next connection", projectionColors.text(), 5_000) }
        }
    }

    /** The sizes, from the bar of either car page. Each tap is to be seen at once. */
    private fun showScreenSheet(again: String? = null) {
        if (!hardwareAvailable()) return
        sheetApp = again ?: openKey?.takeIf { pane.showsApp && menu.visibility != View.VISIBLE }
        val app = entries.firstOrNull { it.key == sheetApp }
        val prefs = DexPrefs(this)
        val now = com.headswap.desk.dex.CarScreen.of(prefs, com.headswap.desk.aa.AaPrefs(this))
        val content = ScreenSheet(this, app?.label, app?.let { prefs.appScales[it.packageName] }, barSize, now.dpi,
            now.dpi(com.headswap.desk.aa.InterfaceSize.AUTOMATIC),
            appScale = { scale ->
                val pkg = checkNotNull(app).packageName
                prefs.appScales = if (scale == null) prefs.appScales - pkg else prefs.appScales + (pkg to scale)
                com.headswap.desk.embed.EmbeddedSessionRegistry.updateScales(prefs.appScales)
            },
            bar = { size -> prefs.barSize = size; barChanged() },
            everything = { dpi ->
                if (dpi == null) prefs.interfaceSize = com.headswap.desk.aa.InterfaceSize.AUTOMATIC else prefs.desktopDensity = dpi
                // Several quick taps are one change.
                main.removeCallbacks(takeDensity)
                main.postDelayed(takeDensity, 350)
            })
        screenSheet = showHardwareDialog(content.create()) { closed -> if (screenSheet === closed) screenSheet = null }
    }

    private fun refreshPanelChoice() {
        val generation = ++choiceQuery
        loader.execute {
            val choice = runCatching { DesktopComponents.selected(this) }.getOrNull()
            main.post {
                if (isDestroyed || !visible || generation != choiceQuery || !ownsDisplay()) return@post
                panelChoice = choice
                panelButton.visibility = if (choice != null && !dashboard) View.VISIBLE else View.GONE
                if (choice != null) {
                    panelButton.text = "Open “${choice.label}” panel"
                    if (autoOpenPanel) openPanel(choice)
                }
                autoOpenPanel = false
            }
        }
    }

    private fun panelChoiceChanged() {
        choiceQuery++
        if (dashboard) musicPane.home() else if (panelSession != null) pane.home()
        panelChoice = null
        panelButton.visibility = View.GONE
        if (visible && ownsDisplay()) refreshPanelChoice()
    }

    private fun openPanel(entry: DesktopComponentEntry) {
        if (!ownsDisplay()) return
        autoOpenPanel = false
        launching = null
        openKey = null
        revokePanel()
        ownPages = entry.builtIn
        if (entry.profileChrome && !dashboard) enterDashboard()
        val providerPane = if (dashboard) musicPane else pane
        lateinit var session: PanelLaunchSession
        val current = { visible && !isDestroyed && !isFinishing && panelSession === session && panelPlaced && ownsDisplay() }
        val lock = getSystemService(KeyguardManager::class.java)
        val foreground = { current() && CarLifeState.running &&
            (!lock.isDeviceLocked && !lock.isKeyguardLocked || display?.let { com.headswap.desk.dex.DesktopDisplayIsolation.independent(it) } == true) &&
            providerPane.isComponentForeground(entry) && current() }
        try {
            // Another publisher gets the track only while its music column shows. The launcher of this app
            // also has a music card on its home page.
            val mediaVisible = { entry.builtIn || !dashboard || musicVisible }
            session = PanelLaunchSession(this, entry, display?.displayId ?: -1, current, mediaForeground = {
                mediaVisible() && foreground() && mediaVisible()
            }, chromeForeground = { dashboard && foreground() }, chromeVisible = { profileExposed }, appStatus = { appStatus },
                onDashboardAction = { action ->
                providerPane.ifComponentForeground(entry) { if (dashboard && profileExposed && current()) dashboardAction(action, entry, current) }
            }, onDashboardLayout = { showMusic, right, showTarget, dockPx ->
                providerPane.ifComponentForeground(entry) {
                    if (dashboard && current()) {
                        musicVisible = showMusic
                        musicOnRight = right
                        targetWanted = showTarget
                        dockHeightPx = providerPane.viewportPixels(dockPx)
                        layoutDashboard()
                    }
                }
            }, onCloseApp = {
                // Only the window beside this launcher, where the driver sees the app.
                if (dashboard) pane.closeShown() else null
            }, voice = voiceAvailable, onCatalog = {
                providerPane.ifComponentForeground(entry) {
                    if (current() && (!dashboard || profileExposed)) { if (dashboard) showTarget(); pane.home() }
                }
            }) { target ->
                providerPane.ifComponentForeground(entry) {
                    if (current() && (!dashboard || profileExposed)) {
                        val app = entries.firstOrNull { it.packageName == target.packageName && it.className == target.className }
                            ?: DesktopAppCatalog.Entry(target.packageName, target.className, target.packageName)
                        launchApp(app, requestedByPanel = true)
                    }
                }
            }
            panelSession = session
            if (!dashboard) showOpening(entry.label)
            providerPane.openComponent(entry) { intent ->
                session.attach(intent)
                if (entry.builtIn) intent.putExtra(com.newera.launcher.LauncherActivity.EXTRA_BAR, barSize.percent)
                    .putExtra(com.newera.launcher.LauncherActivity.EXTRA_SPEAK, desktopPrefs.voiceOnTap)
            }
        } catch (e: Exception) {
            providerPane.home()
            showError("“${entry.label}” is unavailable")
        }
    }

    private fun revokePanel() {
        panelSession?.revoke()
        panelSession = null
        panelPlaced = false
    }

    private fun launchApp(entry: DesktopAppCatalog.Entry, requestedByPanel: Boolean = false) {
        if (!ownsDisplay()) {
            showError("The desktop connection is not ready yet or has already ended")
            return
        }
        catalogHeader.dismissInput()
        autoOpenPanel = false
        if (!dashboard) revokePanel()
        // Going back to the app that is open already needs no announcement.
        if (!dashboard || openKey != entry.key) showOpening(entry.label)
        launching = entry
        paintLaunch()
        if (!dashboard) { pane.open(entry, requestedByPanel); return }
        val owner = panelChoice
        val session = panelSession
        if (owner?.profileChrome != true || session == null) { pane.home(); return }
        if (ownPages && !targetVisible) openingBehind = true
        showTarget()
        val current = { visible && dashboard && !isDestroyed && !isFinishing && panelPlaced &&
            panelSession === session && CarLifeState.running && ownsDisplay() }
        pane.open(entry, requestedByPanel, DesktopAppPane.DashboardLaunch(owner, current))
    }

    /** The bar of the launcher has the size that the person chose for it, and its search listens or waits for keys. */
    private fun tellBarSize() {
        if (dashboard && ownPages) sendBroadcast(Intent(com.newera.launcher.LauncherActivity.ACTION_BAR).setPackage(packageName)
            .putExtra(com.newera.launcher.LauncherActivity.EXTRA_BAR, barSize.percent)
            .putExtra(com.newera.launcher.LauncherActivity.EXTRA_SPEAK, desktopPrefs.voiceOnTap))
    }

    private fun enterDashboard() {
        catalogHeader.closeSearch()
        targetGuidance.show(false)
        dashboard = true
        musicVisible = true
        sidebar.visibility = View.GONE
        refreshPins()
        musicOnRight = false
        targetWanted = false
        openingBehind = false
        profileExposed = false
        dockHeightPx = null
        musicPane.view.visibility = View.VISIBLE
        panelButton.visibility = View.GONE
        layoutDashboard()
        updateStatus()
    }

    private fun leaveDashboard() {
        targetGuidance.show(false)
        dashboard = false
        profileExposed = false
        phoneConfirmation?.dismiss()
        revokePanel()
        pane.closeApp()
        musicPane.view.visibility = View.GONE
        appsWindow.layoutParams = FrameLayout.LayoutParams(-1, -1)
        sidebar.visibility = View.VISIBLE
        placeFeedback(0)
        refreshPins()
        panelButton.visibility = if (panelChoice != null) View.VISIBLE else View.GONE
    }

    // The author owns its entire screen, including the bottom bar. Android draws the
    // second real task over just the map rectangle. Changing Z order keeps both leases alive.
    private fun layoutDashboard() {
        if (!dashboard) return
        val appOpen = menu.visibility != View.VISIBLE
        targetVisible = DashboardTarget.visible(targetWanted, appOpen, ownPages, openingBehind)
        appStatus = when {
            launching != null -> ProfileContract.APP_OPENING
            appOpen || !ownPages -> ProfileContract.APP_OPEN
            else -> ProfileContract.APP_NONE
        }
        if (!targetVisible) targetGuidance.show(false)
        val width = workspace.width
        val height = workspace.height
        if (width <= 0 || height <= 0) return
        val viewport = DashboardViewport.measure(width, height, musicVisible, targetVisible, dockHeightPx ?: hostDp(39), hostDp(com.newera.launcher.core.DashboardGeometry.MAX_DOCK_DP))
        profileExposed = viewport.providerVisible
        placeFeedback(height - viewport.appHeight)
        val gravity = (if (musicOnRight) Gravity.LEFT else Gravity.RIGHT) or Gravity.TOP
        val old = appsWindow.layoutParams as FrameLayout.LayoutParams
        if (old.width != viewport.appWidth || old.height != viewport.appHeight || old.gravity != gravity)
            appsWindow.layoutParams = FrameLayout.LayoutParams(viewport.appWidth, viewport.appHeight, gravity)
        val front = if (targetVisible) appsWindow else musicPane.view
        if (workspace.getChildAt(workspace.childCount - 1) !== front) front.bringToFront()
        appsWindow.importantForAccessibility = if (targetVisible) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        updateTargetGuidance()
    }

    private fun updateTargetGuidance() {
        targetGuidance.show(visible && targetVisible && menu.visibility == View.GONE && appsWindow.isShown &&
            workspace.getChildAt(workspace.childCount - 1) === appsWindow)
    }

    private fun showTarget() { targetWanted = true; layoutDashboard() }
    private fun revealProfile() { targetWanted = false; layoutDashboard() }

    private fun dashboardAction(action: Int, provider: DesktopComponentEntry, current: () -> Boolean) {
        when (action) {
            ProfileContract.DASH_BACK -> if (targetVisible && !menu.isShown) pane.back() else revealProfile()
            ProfileContract.DASH_NAVIGATION -> { showTarget(); pane.home() }
            ProfileContract.DASH_PHONE_TOGGLE -> requestPhoneScreen(provider, current)
            ProfileContract.DASH_VOICE_SEARCH -> voice.toggle()
        }
    }

    private fun requestPhoneScreen(provider: DesktopComponentEntry, current: () -> Boolean) {
        val prefs = DexPrefs(this)
        fun available(): Boolean = current() && dashboard && profileExposed && CarLifeState.running &&
            BridgeService.alive && DesktopConnectionState.aliveForIdleTimer(SystemClock.elapsedRealtime()) &&
            prefs.desktopPanelControl && !DexState.phoneScreenBusy
        if (!available() || phoneConfirmation?.isShowing == true) return
        val curtain = prefs.phoneScreenMode == PhoneIdleMode.CURTAIN
        val restore = if (curtain) PhoneScreenIdleController.phoneCurtainVisible() ?: return else DexState.phoneScreenOff
        if (!curtain && !(prefs.useShizuku || prefs.useDelegated && DelegatedPanelAccess.isAvailable(this))) return
        val title = when {
            restore -> "Turn on the phone screen?"
            curtain -> "Dim the phone screen?"
            else -> "Turn off the phone screen?"
        }
        phoneConfirmation = showHardwareDialog(Sheet.Builder(this).setTitle(title)
            .setMessage("Requested by the “${provider.label}” panel.")
            .setNegativeButton("Cancel", null).setPositiveButton("Yes") { _, _ ->
                musicPane.ifComponentForeground(provider) {
                    if (available() && curtain == (prefs.phoneScreenMode == PhoneIdleMode.CURTAIN)) {
                        if (curtain) PhoneScreenIdleController.setPhoneCurtain(!restore)
                        else if (DexState.phoneScreenOff == restore) {
                            val command = if (restore) BridgeService.ACTION_PHONE_SCREEN_ON else BridgeService.ACTION_PHONE_SCREEN_OFF
                            runCatching { startService(Intent(this, BridgeService::class.java).setAction(command)) }
                        }
                    }
                }
            }.create())
    }

    private fun ownedHardwareDialog(): Sheet? {
        if (!visible || isDestroyed || !ownsDisplay()) return null
        return listOf(phoneConfirmation, categoryChoice, pinMenu, screenSheet, noticeSheet).firstOrNull { it?.isShowing == true }
    }

    private fun dispatchDialogKey(dialog: Sheet, code: Int, meta: Int = 0) {
        val now = SystemClock.uptimeMillis()
        // Capture one owner for both halves: dismissing DOWN may not redirect UP elsewhere.
        val down = dialog.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
        val up = dialog.dispatchKeyEvent(KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0, meta))
        // Direct Dialog dispatch does not run ViewRootImpl's unhandled focus-navigation stage.
        // Reproduce that stage only within this owned dialog, never in an underlying app.
        if (down || up || !dialog.isShowing) return
        val direction = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
            KeyEvent.KEYCODE_TAB -> if (meta and KeyEvent.META_SHIFT_ON != 0) View.FOCUS_BACKWARD else View.FOCUS_FORWARD
            else -> return
        }
        val decor = dialog.window?.decorView ?: return
        val focused = decor.findFocus()
        if (focused == null) (dialog.rows().firstOrNull()
            ?: decor.getFocusables(direction).firstOrNull() ?: decor).requestFocusFromTouch()
        else focused.focusSearch(direction)?.takeIf { candidate ->
            generateSequence(candidate as View?) { it.parent as? View }.any { it === decor }
        }?.requestFocusFromTouch()
    }

    private val DIALOG_KEYS = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)

    private fun hardwareAvailable() = visible && !isDestroyed && ownsDisplay() &&
        pinMenu?.isShowing != true && screenSheet?.isShowing != true && categoryChoice?.isShowing != true && phoneConfirmation?.isShowing != true &&
        noticeSheet?.isShowing != true

    private fun catalogTakesHardware() = hardwareAvailable() && menu.isShown && (!dashboard || targetVisible) &&
        !catalogHeader.isEditing

    private fun moveKnob(direction: DesktopKnobFocus.Move) {
        val targets = knobTargets()
        knobFocus.move(targets.map { it.item }, direction)
        showKnobSelection(targets)
    }

    private fun showKnobSelection(targets: List<KnobTarget>) {
        targets.firstOrNull { it.item.id == knobFocus.selected }?.select?.invoke()
        paintKnobFocus()
    }

    /** Build focus order from our model, so scrolling/recycled rows cannot skip applications. */
    private fun knobTargets(): List<KnobTarget> = buildList {
        fun button(id: String, view: View) {
            if (!view.isShown || !view.isEnabled) return
            val point = IntArray(2); view.getLocationOnScreen(point)
            add(KnobTarget(DesktopKnobFocus.Item(id, point[0] + view.width / 2, point[1] + view.height / 2),
                { view.requestFocus() }, { view.performClick() }))
        }
        fun rows(view: android.widget.AbsListView, values: List<DesktopAppCatalog.Entry>, prefix: String, columns: Int) {
            if (!view.isShown || values.isEmpty()) return
            val point = IntArray(2); view.getLocationOnScreen(point)
            val first = view.getChildAt(0)
            val rowHeight = first?.height?.takeIf { it > 0 } ?: if (prefix == "app:") appCardHeight() else railGeometry().itemHeight
            val gap = if (view === grid) grid.verticalSpacing else 0
            val originY = (first?.top ?: view.paddingTop) - view.firstVisiblePosition / columns * (rowHeight + gap)
            val xGap = if (view === grid) grid.horizontalSpacing else 0
            val width = ((view.width - view.paddingLeft - view.paddingRight - (columns - 1) * xGap) / columns).coerceAtLeast(1)
            values.forEachIndexed { position, entry ->
                val id = prefix + entry.key
                add(KnobTarget(DesktopKnobFocus.Item(id,
                    point[0] + view.paddingLeft + position % columns * (width + xGap) + width / 2,
                    point[1] + originY + position / columns * (rowHeight + gap) + rowHeight / 2), {
                    // Selection also scrolls an off-screen row into view. Rendering uses stable IDs.
                    view.setSelection(position)
                }, { launchApp(entry) }))
            }
        }
        button("clock", railClock)
        button("search", catalogVoice)
        button("clear", catalogHeader.clearAction())
        button("panel", panelButton)
        button("reload", catalogRetry)
        rows(grid, gridEntries, "app:", grid.numColumns.coerceAtLeast(1))
        for ((entry, view) in board.shown) button("spot:" + entry.key, view)
        rows(rail, dockEntries, "rail:", 1)
        button("close", closeButton)
        button("music", musicButton)
        button("voice", voiceButton)
        button("back", backButton)
        button("home", homeButton)
    }

    private fun paintKnob(view: View, id: String) {
        view.foreground = if (knobFocus.visible && knobFocus.selected == id) GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            setStroke(dp(3).coerceAtLeast(2), projectionColors.accent())
            cornerRadius = dp(InterfaceDesign.RADIUS_DP).toFloat()
        } else null
    }

    private fun paintKnobFocus() {
        if (!::grid.isInitialized) return
        for (i in 0 until grid.childCount) gridEntries.getOrNull(grid.firstVisiblePosition + i)?.let {
            paintKnob(grid.getChildAt(i), "app:" + it.key)
        }
        for ((entry, view) in board.shown) paintKnob(view, "spot:" + entry.key)
        for (i in 0 until rail.childCount) dockEntries.getOrNull(rail.firstVisiblePosition + i)?.let {
            paintKnob(rail.getChildAt(i), "rail:" + it.key)
        }
        paintKnob(catalogVoice, "search"); paintKnob(catalogHeader.clearAction(), "clear")
        paintKnob(voiceButton, "voice"); paintKnob(railClock, "clock")
        paintKnob(panelButton, "panel"); paintKnob(catalogRetry, "reload")
        paintKnob(closeButton, "close")
        paintKnob(musicButton, "music"); paintKnob(backButton, "back"); paintKnob(homeButton, "home")
    }

    /** Android-defined application categories, with explicit user choice if there is no default. */
    private fun openHardwareCategory(category: String) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
        val choices = DesktopAppCatalog.select(packageManager.queryIntentActivities(intent, 0).mapNotNull {
            val info = it.activityInfo ?: return@mapNotNull null
            if (!info.permission.isNullOrBlank() && checkSelfPermission(info.permission) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                return@mapNotNull null
            if (!info.canBeStarted()) return@mapNotNull null
            // Category aliases may be different from the public launcher Activity. The child
            // contract deliberately accepts launcher entries only; resolve that same app's
            // declared launcher instead of widening the privileged launch surface.
            entries.firstOrNull { entry -> entry.packageName == info.packageName && entry.className == info.name }
                ?: packageManager.getLaunchIntentForPackage(info.packageName)?.component?.let { launcher ->
                    entries.firstOrNull { entry -> entry.packageName == launcher.packageName && entry.className == launcher.className }
                }
        }, packageName)
        val resolved = packageManager.resolveActivity(intent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        val selected = choices.singleOrNull() ?: choices.firstOrNull { it.packageName == resolved?.packageName && it.className == resolved.name }
            ?: choices.filter { it.packageName == resolved?.packageName }.singleOrNull()
        if (selected != null) { launchApp(selected); return }
        if (choices.isEmpty()) {
            showApps()
            showError("No app is assigned to this head unit button. Choose one from the app list.")
            return
        }
        categoryChoice = showHardwareDialog(Sheet.Builder(this)
            .setTitle(if (category == Intent.CATEGORY_APP_MAPS) "Navigation" else "Music")
            .setItems(choices.map { it.label }.toTypedArray()) { _, index -> if (ownsDisplay()) launchApp(choices[index]) }
            .setNegativeButton("Cancel", null).create()) { dismissed ->
                if (categoryChoice === dismissed) categoryChoice = null
            }
    }

    private fun currentDisplayId(): Int = display?.displayId ?: -1
    private fun ownsDisplay(): Boolean = DesktopAppCatalog.ownsDisplay(currentDisplayId(), DexState.displayId) &&
        EmbeddedSessionRegistry.isAndroidDesktop(currentDisplayId())

    private fun showError(message: String) {
        launching = null
        paintLaunch()
        // Report failure without stealing focus, replacing the current app or moving the page.
        showFeedback(message, InterfaceDesign.DANGER, 8_000)
        if (entries.isEmpty()) showStatus(message, failure = true)
    }

    /** In the density of the display, in which a launcher tells the height of its bar. */
    private fun hostDp(value: Int): Int = (value * hostDensity + .5f).toInt()
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private inner class RailAdapter : BaseAdapter() {
        override fun getCount(): Int = dockEntries.size
        override fun getItem(position: Int): DesktopAppCatalog.Entry = dockEntries[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val icon = (convertView as? DesktopDockIcon) ?: DesktopDockIcon(this@AndroidDesktopActivity).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = touchSurface(dock = true)
            }
            val geometry = appliedRail ?: railGeometry()
            val height = geometry.itemHeight
            val inset = dockInset(geometry, app = true)
            icon.setPadding(inset, inset, inset, inset)
            if (icon.layoutParams?.height != height) icon.layoutParams = android.widget.AbsListView.LayoutParams(-1, height)
            val entry = getItem(position)
            setAppIcon(icon, entry)
            val suggestedFrom = pinnedEntries.size + openEntries.size
            val running = entry.key in openApps.items()
            icon.contentDescription = when { position >= suggestedFrom -> "${entry.label}, suggested"; running -> "${entry.label}, open"; else -> entry.label }
            icon.startsGroup = position > 0 && (position == suggestedFrom || position == pinnedEntries.size)
            icon.open = entry.key == openKey
            icon.running = running
            icon.isActivated = entry.key == launching?.key
            paintKnob(icon, "rail:" + entry.key)
            // The ListView handles taps and scrolls; a tooltip would consume the row touch.
            return icon
        }
    }

    private inner class AppsAdapter : BaseAdapter() {
        private fun rowNeedsTwoLines(position: Int, label: TextView): Boolean {
            val columns = catalogSpec.columns.coerceAtLeast(1); val first = position / columns * columns
            val room = dp(catalogSpec.columnWidth - 2 * catalogSpec.cardPadding)
            return (first until minOf(first + columns, gridEntries.size)).any { label.paint.measureText(gridEntries[it].label) > room }
        }

        override fun getCount(): Int = gridEntries.size
        override fun getItem(position: Int): DesktopAppCatalog.Entry = gridEntries[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val card = (convertView as? LinearLayout) ?: LinearLayout(this@AndroidDesktopActivity).apply {
                orientation = LinearLayout.VERTICAL
                val glass = Ui.projectionPanel(context, projectionColors, InterfaceDesign.RADIUS_DP.toFloat())
                background = touchSurface(glass = dots.mirror(glass, this))
                tag = glass
                // All names start at the same height, also next to one that needs two lines.
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                addView(ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(dp(48), dp(48)))
                addView(TextView(context).apply {
                    setTextColor(projectionColors.text())
                    typeface = strong
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    // The same line height in every script, so the second line is never cut off.
                    isFallbackLineSpacing = false
                    includeFontPadding = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(-1, -2))
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
            val spec = catalogSpec
            val height = appCardHeight()
            val padding = dp(spec.cardPadding)
            card.setPadding(padding, padding, padding, padding)
            if (card.layoutParams?.height != height) card.layoutParams = android.widget.AbsListView.LayoutParams(-1, height)
            val icon = card.getChildAt(0) as ImageView
            val iconSize = dp(spec.iconSize)
            if (icon.layoutParams.width != iconSize || icon.layoutParams.height != iconSize)
                icon.layoutParams = LinearLayout.LayoutParams(iconSize, iconSize)
            val label = card.getChildAt(1) as TextView
            label.textSize = spec.labelSp.toFloat()
            label.lineHeight = (label.textSize * DesktopLayoutPolicy.NAME_LINE).toInt()
            // Room for the letters that reach below the last line.
            label.setPadding(0, dp(spec.labelGap), 0, (label.textSize * .2f).toInt())
            val entry = getItem(position)
            setAppIcon(icon, entry)
            (card.tag as ProjectionGlass).setReflection(IconLight.of(icon.drawable))
            label.text = entry.label
            // Names of a row start at the same height. Without a long one in it the row stands in the middle of its tiles.
            card.gravity = (if (rowNeedsTwoLines(position, label)) Gravity.TOP else Gravity.CENTER_VERTICAL) or Gravity.CENTER_HORIZONTAL
            card.contentDescription = entry.label
            card.isActivated = entry.key == launching?.key
            paintKnob(card, "app:" + entry.key)
            return card
        }
    }

    private companion object {
        /** The names of the apps outlast a connection. An app that was updated, or another language, has names of its own. */
        val appNames = com.newera.launcher.core.CatalogLabelCache(1024, 12 * 60 * 60_000L)
        const val PULL_EDGE_DP = 22
        const val PULL_DP = 56
        const val FOLLOW_MS = 15_000L
        const val RAIL_CLOCK_DP = 38
        const val RAIL_PAD_DP = 10
        const val HOME_CHANGE_MS = 300L
        const val LIST_FADE_MS = 160L
    }
}
