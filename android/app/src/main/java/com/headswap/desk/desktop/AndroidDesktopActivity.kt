package com.headswap.desk.desktop

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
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
import android.widget.TextView
import android.widget.TextClock
import android.text.TextUtils
import com.headswap.desk.component.DesktopComponentEntry
import com.headswap.desk.component.DesktopComponents
import com.headswap.desk.component.PanelLaunchSession
import com.headswap.desk.AppLog
import com.headswap.desk.AppLocale
import com.headswap.desk.BridgeService
import com.headswap.desk.CarLifeState
import com.headswap.desk.component.api.ProfileContract
import com.headswap.desk.dex.DexPrefs
import com.headswap.desk.dex.NewEraPalette
import com.headswap.desk.ui.InterfaceDesign
import com.headswap.desk.dex.DelegatedPanelAccess
import com.headswap.desk.dex.DesktopConnectionState
import com.headswap.desk.dex.PhoneIdleMode
import com.headswap.desk.dex.PhoneScreenIdleController
import com.headswap.desk.R
import com.headswap.desk.dex.DexState
import com.headswap.desk.embed.EmbeddedSessionRegistry
import com.headswap.desk.embed.GuidancePaneVisibility
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Own launcher for the session's second display. It never becomes the phone's HOME app. */
class AndroidDesktopActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocale.wrap(base))
    }

    private lateinit var grid: GridView
    private lateinit var catalogHeader: LinearLayout
    private lateinit var catalogTitle: TextView
    private lateinit var catalogClock: TextClock
    private lateinit var catalogRecovery: Button
    private lateinit var catalogNotice: TextView
    private lateinit var catalogEmpty: TextView
    private lateinit var launchFeedback: TextView
    private lateinit var catalogSpec: DesktopLayoutPolicy.Catalog
    private var appliedRail: InterfaceDesign.Rail? = null
    private lateinit var connectingPlaceholder: TextView
    private lateinit var layout: LinearLayout
    private lateinit var viewport: LinearLayout
    private lateinit var navigation: LinearLayout
    private lateinit var menu: LinearLayout
    private lateinit var sidebar: LinearLayout
    private lateinit var workspace: FrameLayout
    private lateinit var appsWindow: FrameLayout
    private lateinit var musicPane: DesktopAppPane
    @Volatile private var dashboard = false
    @Volatile private var musicVisible = true
    private var musicOnRight = false
    @Volatile private var profileExposed = false
    private var targetVisible = false
    private val targetGuidance = GuidancePaneVisibility()
    private var dockHeightPx: Int? = null
    private var phoneConfirmation: AlertDialog? = null
    private var confirmMove: AlertDialog? = null
    private var closeConfirmation: AlertDialog? = null
    private var errorDetailsDialog: AlertDialog? = null
    private var lastAppError: String? = null
    private var carAppsOpen = false
    private var closingCarApps = false
    private lateinit var pane: DesktopAppPane
    private lateinit var rail: ListView
    private lateinit var railDrag: DesktopRailDrag
    private var pinMenu: AlertDialog? = null
    private var categoryChoice: AlertDialog? = null
    private var requestedChildFocus = false
    private var modalFocusDestroyed = false
    private val modalFocusOwners = java.util.Collections.newSetFromMap(
        java.util.IdentityHashMap<AlertDialog, Boolean>())
    private lateinit var backButton: Button
    private lateinit var homeButton: Button
    private lateinit var closeButton: Button
    private var pendingAppKey: String? = null
    private var activeAppKey: String? = null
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
                        handleDesktopBack()
                    }
                    return true
                }
            }
        }
        override fun rotate(delta: Int): Boolean {
            if (delta == 0) return false
            ownedHardwareDialog()?.let { dialog ->
                val list = dialog.listView != null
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
            val targets = knobTargets()
            val items = targets.map { it.item }
            repeat(kotlin.math.abs(delta.toLong()).coerceAtMost(8).toInt()) { knobFocus.move(items, direction) }
            showKnobSelection(targets)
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
            if (!hardwareAvailable() || closingCarApps) return false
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
    private val pins by lazy { DesktopPins(this) }
    private var pinnedEntries: List<DesktopAppCatalog.Entry> = emptyList()
    private val main = Handler(Looper.getMainLooper())
    private val loader = Executors.newSingleThreadExecutor { task ->
        Thread(task, "headswap-app-catalog").apply { isDaemon = true }
    }
    private val pro: Boolean get() = com.headswap.desk.reserve.ReserveTierAccess.drivingPro(this)
    // Full admitted catalog is independent of the visible grid. Never use filtered UI for authorization.
    private var entries: List<DesktopAppCatalog.Entry> = emptyList()
    private enum class CatalogPhase { LOADING, READY, FAILED }
    private var catalogPhase = CatalogPhase.LOADING
    private sealed interface CatalogTile {
        val id: String
        data class App(val entry: DesktopAppCatalog.Entry) : CatalogTile {
            override val id get() = "app:${entry.key}"
        }
        data class Panel(val entry: DesktopComponentEntry) : CatalogTile {
            override val id get() = "panel"
        }
        data class Error(val message: String) : CatalogTile { override val id = "last_error" }
        data class Reload(val loading: Boolean) : CatalogTile { override val id = "reload" }
    }
    private var gridTiles: List<CatalogTile> = emptyList()
    private var catalogDirty = false
    private var icons: Map<String, Drawable> = emptyMap()
    private var loading = false
    @Volatile private var visible = false
    private var ownershipDeadline = 0L
    private val adapter = AppsAdapter()
    private val railAdapter = RailAdapter()

    private data class LoadedApps(val entries: List<DesktopAppCatalog.Entry>, val icons: Map<String, Drawable>)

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
                    viewport.visibility = View.VISIBLE
                    connectingPlaceholder.visibility = View.GONE
                    if (closingCarApps) showFeedback(getString(R.string.desktop_close_progress), 0, false)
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Shell may launch this Activity before the connector receives start()'s display ID.
        // Render a neutral first frame; reveal the catalog only after the client confirms ownership.
        if (currentDisplayId() <= 0) { finish(); return }
        setShowWhenLocked(true)
        AppLog.init(this)
        autoOpenPanel = savedInstanceState?.getBoolean("auto_open_panel", true) ?: true
        lastAppError = savedInstanceState?.getString("last_app_error")
        buildView()
        refreshTiles()
        stopObserving = DesktopComponents.observeSelection(this, ::panelChoiceChanged)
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
        state.putBoolean("auto_open_panel", autoOpenPanel)
        state.putString("last_app_error", lastAppError)
    }

    override fun onResume() {
        super.onResume()
        if (!::grid.isInitialized) return
        if (currentDisplayId() <= 0) { finish(); return }
        visible = true
        DesktopHardwareUi.register(currentDisplayId(), hardwareUi)
        if (dashboard) updateTargetGuidance()
        if (!ownsDisplay()) {
            viewport.visibility = View.INVISIBLE
            connectingPlaceholder.visibility = View.VISIBLE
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
        DesktopHardwareUi.unregister(currentDisplayId(), hardwareUi)
        knobFocus.touch()
        paintKnobFocus()
        if (dashboard) targetGuidance.show(false)
        if (::railDrag.isInitialized) railDrag.cancel()
        clearLaunchFeedback()
        main.removeCallbacks(reloadCatalog)
        pinMenu?.dismiss()
        closeConfirmation?.dismiss()
        errorDetailsDialog?.dismiss()
        main.removeCallbacks(awaitOwnership)
        super.onPause()
    }

    override fun onDestroy() {
        targetGuidance.close()
        if (stopObserving != null) {
            stopObserving?.invoke()
            unregisterReceiver(packageChanges)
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
        closeConfirmation?.dismiss()
        if (closingCarApps) return
        if (::pane.isInitialized && ownsDisplay()) { if (dashboard) revealProfile() else pane.home() }
    }

    @Deprecated("The desktop remains open until its CarLife session ends")
    override fun onBackPressed() = handleDesktopBack()

    private fun handleDesktopBack() {
        if (::pane.isInitialized && ownsDisplay() && !closingCarApps) {
            if (dashboard && !targetVisible) musicPane.back()
            else if (dashboard && menu.isShown) revealProfile()
            else if (menu.isShown) { if (pendingAppKey != null) pane.home() }
            else pane.back()
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) DesktopHardwareUi.interruptBack(currentDisplayId())
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { knobFocus.touch(); paintKnobFocus() }
        if (!dashboard && ::railDrag.isInitialized && railDrag.handle(event) { super.dispatchTouchEvent(it) }) return true
        return super.dispatchTouchEvent(event)
    }

    private fun railGeometry(): InterfaceDesign.Rail {
        val target = dp(InterfaceDesign.CAR_TARGET_DP).coerceAtLeast(1)
        val side = InterfaceDesign.carRail(availableWidth(), availableHeight(), target, actions = 3)
        return if (usesBottomControls()) side.copy(itemHeight = target) else side
    }

    private fun availableWidth() = (if (::viewport.isInitialized && viewport.width > 0)
        viewport.width - viewport.paddingLeft - viewport.paddingRight else resources.displayMetrics.widthPixels).coerceAtLeast(1)

    private fun availableHeight() = (if (::viewport.isInitialized && viewport.height > 0)
        viewport.height - viewport.paddingTop - viewport.paddingBottom else resources.displayMetrics.heightPixels).coerceAtLeast(1)

    private fun usesBottomControls(): Boolean = !dashboard &&
        InterfaceDesign.useBottomCarControls(availableWidth(), availableHeight(), dp(InterfaceDesign.CAR_TARGET_DP))

    private fun appCardHeight(): Int = dp(catalogSpec.cardHeight)

    private fun applyRailGeometry() {
        if (!::homeButton.isInitialized || !::rail.isInitialized) return
        val bottom = usesBottomControls()
        val parent = if (bottom) viewport else sidebar
        val moved = navigation.parent !== parent
        if (moved) {
            (navigation.parent as? ViewGroup)?.removeView(navigation)
            navigation.orientation = if (bottom) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            navigation.removeAllViews()
            val ordered = if (bottom) listOf(backButton, homeButton, closeButton) else listOf(closeButton, backButton, homeButton)
            ordered.forEach { navigation.addView(it) }
            parent.addView(navigation, LinearLayout.LayoutParams(-1, -2))
        }
        closeButton.visibility = when {
            carAppsOpen && !dashboard && panelSession == null -> View.VISIBLE
            bottom -> View.INVISIBLE
            else -> View.GONE
        }
        navigation.visibility = if (dashboard) View.GONE else View.VISIBLE
        sidebar.visibility = if (dashboard || bottom && pinnedEntries.isEmpty()) View.GONE else View.VISIBLE
        val geometry = railGeometry()
        if (appliedRail == geometry && !moved) return
        appliedRail = geometry
        sidebar.layoutParams = LinearLayout.LayoutParams(geometry.width, -1)
        sizeNavButton(closeButton, R.drawable.ic_close, geometry, bottom, getText(R.string.ux_close_apps), InterfaceDesign.DANGER)
        sizeNavButton(backButton, R.drawable.desktop_back, geometry, bottom)
        sizeNavButton(homeButton, R.drawable.desktop_home, geometry, bottom)
        railAdapter.notifyDataSetChanged()
    }

    private fun railLabels(geometry: InterfaceDesign.Rail): Boolean {
        val density = resources.displayMetrics.density
        return DesktopLayoutPolicy.railLabels((geometry.width / density).roundToInt(),
            (geometry.itemHeight / density).roundToInt(), resources.configuration.fontScale)
    }

    private fun applyCatalogGeometry(width: Int, height: Int, force: Boolean = false) {
        if (width <= 0 || height <= 0) return
        val density = resources.displayMetrics.density.coerceAtLeast(.1f)
        val spec = DesktopLayoutPolicy.catalog((width / density).toInt().coerceAtLeast(1),
            (height / density).toInt().coerceAtLeast(1), resources.configuration.fontScale, maxColumns = if (pro) 6 else 2)
        if (!force && catalogSpec == spec) return
        val recoveryPlacementChanged = catalogSpec.recoveryInHeader != spec.recoveryInHeader && lastAppError != null
        catalogSpec = spec
        menu.setPadding(dp(spec.edge), dp(spec.verticalEdge), dp(spec.edge), dp(spec.verticalEdge))
        catalogHeader.visibility = if (spec.header) View.VISIBLE else View.GONE
        catalogHeader.setPadding(0, 0, 0, dp(spec.gap))
        catalogHeader.minimumHeight = if (spec.recoveryInHeader)
            dp(DesktopLayoutPolicy.HEADER_ACTION_HEIGHT_DP + spec.gap) else 0
        catalogTitle.textSize = spec.titleSp.toFloat()
        catalogClock.textSize = (spec.titleSp - 4).toFloat()
        catalogNotice.textSize = spec.labelSp.toFloat()
        catalogNotice.setPadding(0, 0, 0, dp(spec.gap))
        catalogEmpty.textSize = spec.labelSp.toFloat()
        grid.numColumns = spec.columns
        grid.columnWidth = dp(spec.columnWidth)
        grid.horizontalSpacing = dp(spec.gap)
        grid.verticalSpacing = dp(spec.gap)
        if (recoveryPlacementChanged) refreshTiles()
        else {
            adapter.notifyDataSetChanged()
            updateCatalogMessage()
        }
    }

    private fun fill(top: Int, bottom: Int, radius: Int = 0, outline: Int? = null) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(top, bottom)).apply {
            cornerRadius = dp(radius).toFloat()
            outline?.let { setStroke(dp(1).coerceAtLeast(1), it) }
        }

    private fun touchSurface(dock: Boolean = false): StateListDrawable {
        val radius = if (dock) 13 else 18
        fun shape(top: Int, bottom: Int, outline: Int? = null) = fill(top, bottom, radius, outline)
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(0xff364b5c.toInt(), 0xff2a3d4c.toInt(), InterfaceDesign.ACCENT))
            addState(intArrayOf(android.R.attr.state_selected), shape(0xff304653.toInt(), 0xff253440.toInt(), InterfaceDesign.ACCENT))
            addState(intArrayOf(android.R.attr.state_focused), shape(0xff304653.toInt(), 0xff253440.toInt(), InterfaceDesign.ACCENT))
            addState(intArrayOf(android.R.attr.state_activated), shape(0xff254351.toInt(), 0xff19323f.toInt(), InterfaceDesign.ACCENT))
            addState(intArrayOf(), if (dock) shape(InterfaceDesign.SURFACE, InterfaceDesign.SURFACE)
                else shape(0xff23323f.toInt(), 0xff17232e.toInt(), InterfaceDesign.OUTLINE))
        }
    }

    private fun clearLaunchFeedback() {
        main.removeCallbacks(hideFeedback)
        hideFeedback.run()
    }

    private fun showOpening(label: String) {
        showFeedback(getString(R.string.ux_opening_app, label), 3_500, false)
    }

    private fun catalogMessage() = when {
        catalogPhase == CatalogPhase.FAILED -> getString(R.string.ux_apps_failed)
        entries.isEmpty() && catalogPhase == CatalogPhase.LOADING -> getString(R.string.ux_loading_apps)
        entries.isEmpty() && !pro -> getString(R.string.ux_no_basic_apps)
        entries.isEmpty() -> getString(R.string.ux_no_apps)
        !dashboard && pinnedEntries.size == entries.size -> getString(R.string.ux_apps_in_dock)
        !dashboard && pro && pinnedEntries.isEmpty() -> getString(R.string.ux_pin_hint)
        else -> ""
    }

    private fun updateCatalogMessage() {
        val headerHasError = catalogSpec.recoveryInHeader && lastAppError != null
        catalogRecovery.visibility = if (headerHasError) View.VISIBLE else View.GONE
        catalogClock.visibility = if (catalogSpec.clock && !headerHasError) View.VISIBLE else View.GONE
        val message = catalogMessage()
        val onlyMessage = gridTiles.isEmpty() && message.isNotEmpty()
        val inlineMessage = !onlyMessage && message.isNotEmpty() && catalogSpec.notice
        val color = if (catalogPhase == CatalogPhase.FAILED) InterfaceDesign.DANGER else InterfaceDesign.MUTED
        if (!TextUtils.equals(catalogEmpty.text, message)) catalogEmpty.text = message
        if (!TextUtils.equals(catalogNotice.text, message)) catalogNotice.text = message
        catalogEmpty.setTextColor(color)
        catalogNotice.setTextColor(color)
        catalogEmpty.visibility = if (onlyMessage) View.VISIBLE else View.GONE
        catalogNotice.visibility = if (inlineMessage) View.VISIBLE else View.GONE
        grid.visibility = if (onlyMessage) View.INVISIBLE else View.VISIBLE
    }

    private fun buildView() {
        window.setDecorFitsSystemWindows(false)
        viewport = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            visibility = View.INVISIBLE
            setBackgroundColor(Color.BLACK)
        }
        layout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR // The rail stays on the physical left in every locale.
            setBackgroundColor(Color.BLACK)
        }
        viewport.addView(layout, LinearLayout.LayoutParams(-1, 0, 1f))
        viewport.setOnApplyWindowInsetsListener { view, insets ->
            val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            view.post { applyRailGeometry() }
            insets
        }
        viewport.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) applyRailGeometry()
        }
        val geometry = railGeometry()
        catalogSpec = DesktopLayoutPolicy.catalog(
            resources.configuration.screenWidthDp.coerceAtLeast(1),
            resources.configuration.screenHeightDp.coerceAtLeast(1), resources.configuration.fontScale, maxColumns = if (pro) 6 else 2)
        val railWidth = geometry.width
        val buttonHeight = geometry.itemHeight
        sidebar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = fill(0xff16212c.toInt(), 0xff10171f.toInt())
        }
        rail = ListView(this).apply {
            adapter = railAdapter
            divider = null
            // Children provide their own pressed/focus surface; no bright full-width selector.
            setSelector(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            isVerticalScrollBarEnabled = true
            contentDescription = getText(R.string.ux_pinned_apps)
            setOnItemClickListener { _, _, position, _ -> pinnedEntries.getOrNull(position)?.let { launchApp(it) } }
            setOnItemLongClickListener { _, row, position, _ ->
                pinnedEntries.getOrNull(position)?.let { showPinMenu(row, it) }
                true
            }
        }
        railDrag = DesktopRailDrag(layout, rail, ::dropOnRail, ::showPinMenu)
        sidebar.addView(rail, LinearLayout.LayoutParams(-1, 0, 1f))
        navigation = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(InterfaceDesign.SURFACE)
        }
        sidebar.addView(navigation, LinearLayout.LayoutParams(-1, -2))
        closeButton = navButton(getString(R.string.desktop_close_apps), ::requestCloseCarApps).apply { visibility = View.GONE }
        navigation.addView(closeButton, LinearLayout.LayoutParams(-1, buttonHeight))
        backButton = navButton(getString(R.string.ux_back), ::handleDesktopBack)
        navigation.addView(backButton, LinearLayout.LayoutParams(-1, buttonHeight))
        homeButton = navButton(getString(R.string.ux_home)) {
            if (ownsDisplay() && !closingCarApps) { autoOpenPanel = false; pane.home() }
        }
        navigation.addView(homeButton, LinearLayout.LayoutParams(-1, buttonHeight))
        layout.addView(sidebar, LinearLayout.LayoutParams(railWidth, -1))
        workspace = FrameLayout(this)
        layout.addView(workspace, LinearLayout.LayoutParams(0, -1, 1f))
        musicPane = DesktopAppPane(this, onOpened = {
            if (dashboard && panelSession != null) {
                panelPlaced = true
                setChildInputFocus(true)
            }
        }, onHome = { if (dashboard) leaveDashboard() }, onError = ::showError)
        musicPane.view.visibility = View.GONE
        workspace.addView(musicPane.view, FrameLayout.LayoutParams(-1, -1))
        appsWindow = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        workspace.addView(appsWindow, FrameLayout.LayoutParams(-1, -1))
        workspace.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (dashboard && (r - l != oldR - oldL || b - t != oldB - oldT)) layoutDashboard()
        }
        pane = DesktopAppPane(this, onOpened = {
            clearLaunchFeedback()
            clearCatalogError()
            activeAppKey = pendingAppKey
            knobFocus.touch()
            if (!dashboard) {
                panelPlaced = panelSession != null
                carAppsOpen = activeAppKey != null
            }
            setChildInputFocus(true)
            menu.visibility = View.GONE
            updateNavigation()
            if (dashboard) updateTargetGuidance() else targetGuidance.show(true)
        }, onHome = {
            clearLaunchFeedback()
            pendingAppKey = null
            activeAppKey = null
            autoOpenPanel = false
            if (!dashboard) revokePanel()
            setChildInputFocus(dashboard && panelPlaced)
            menu.visibility = View.VISIBLE
            if (dashboard) targetGuidance.show(false)
            updateNavigation()
            // Keep the previous scroll position when returning from an app.
        }, onError = ::showError, guidanceVisibility = targetGuidance, onAppRetained = { retained ->
            pendingAppKey = retained.key
            activeAppKey = retained.key
            updateNavigation()
        })
        // Keep the app display alive behind the opaque catalog, preserving tasks across Home.
        appsWindow.addView(pane.view, FrameLayout.LayoutParams(-1, -1))
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = fill(0xff17212d.toInt(), InterfaceDesign.BACKGROUND)
        }
        catalogHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        catalogTitle = TextView(this).apply {
            setText(if (pro) R.string.ux_apps else R.string.ux_maps_phone)
            isAccessibilityHeading = true
            setTextColor(InterfaceDesign.TEXT)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        catalogHeader.addView(catalogTitle, LinearLayout.LayoutParams(0, -2, 1f))
        catalogClock = TextClock(this).apply {
            val locale = resources.configuration.locales[0]
            format12Hour = android.text.format.DateFormat.getBestDateTimePattern(locale, "hm")
            format24Hour = android.text.format.DateFormat.getBestDateTimePattern(locale, "Hm")
            setTextColor(InterfaceDesign.ACCENT)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
        }
        catalogHeader.addView(catalogClock, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(12) })
        catalogRecovery = navButton(getString(R.string.ux_car_last_error)) {
            lastAppError?.let(::showCatalogErrorDetails)
        }.apply {
            setText(R.string.ux_car_last_error)
            setTextColor(InterfaceDesign.DANGER)
            setPadding(dp(14), 0, dp(14), 0)
            visibility = View.GONE
        }
        catalogHeader.addView(catalogRecovery,
            LinearLayout.LayoutParams(-2, dp(DesktopLayoutPolicy.HEADER_ACTION_HEIGHT_DP)).apply { leftMargin = dp(12) })
        body.addView(catalogHeader, LinearLayout.LayoutParams(-1, -2))
        catalogNotice = TextView(this).apply {
            setTextColor(InterfaceDesign.MUTED)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        body.addView(catalogNotice, LinearLayout.LayoutParams(-1, -2))
        grid = GridView(this).apply {
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            gravity = Gravity.CENTER
            clipToPadding = false
            scrollBarStyle = View.SCROLLBARS_OUTSIDE_INSET
            setSelector(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            adapter = this@AndroidDesktopActivity.adapter
            contentDescription = getText(R.string.ux_available_apps)
            setOnItemClickListener { _, _, position, _ -> gridTiles.getOrNull(position)?.let(::launchTile) }
            setOnItemLongClickListener { _, card, position, _ ->
                val entry = (gridTiles.getOrNull(position) as? CatalogTile.App)?.entry
                if (pro && entry != null && ownsDisplay()) {
                    val icon = icons[entry.key] ?: packageManager.defaultActivityIcon
                    if (dashboard) showPinMenu(card, entry) else railDrag.begin(card, entry, icon)
                    true
                } else false
            }
        }
        val catalogArea = FrameLayout(this)
        catalogArea.addView(grid, FrameLayout.LayoutParams(-1, -1))
        catalogEmpty = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(InterfaceDesign.MUTED)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(dp(12), dp(12), dp(12), dp(12))
            visibility = View.GONE
        }
        catalogArea.addView(catalogEmpty, FrameLayout.LayoutParams(-1, -1))
        body.addView(catalogArea, LinearLayout.LayoutParams(-1, 0, 1f))
        menu = body
        body.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) applyCatalogGeometry(r - l, b - t)
        }
        appsWindow.addView(menu, FrameLayout.LayoutParams(-1, -1))
        launchFeedback = TextView(this).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(InterfaceDesign.TEXT)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            background = fill(0xff253441.toInt(), 0xff17222c.toInt(), 16, InterfaceDesign.OUTLINE)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isClickable = false
            isFocusable = false
        }
        appsWindow.addView(launchFeedback, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(12); leftMargin = dp(12); rightMargin = dp(12)
        })
        applyCatalogGeometry(resources.displayMetrics.widthPixels.coerceAtLeast(1),
            resources.displayMetrics.heightPixels.coerceAtLeast(1), force = true)
        applyRailGeometry()
        updateNavigation()
        // Keep catalog and all input hidden until display ownership is proved.
        // The neutral status frame explains the wait instead of showing a black screen.
        connectingPlaceholder = TextView(this).apply {
            setText(R.string.ux_connecting_desktop)
            setTextColor(NewEraPalette.textSecondary)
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
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(viewport, FrameLayout.LayoutParams(-1, -1))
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

    private fun showHardwareDialog(dialog: AlertDialog, onDismiss: (AlertDialog) -> Unit = {}): AlertDialog {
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

    private fun navButton(label: String, action: () -> Unit) = Button(this).apply {
        contentDescription = label
        isAllCaps = false
        minWidth = 0
        minHeight = 0
        minimumWidth = 0
        minimumHeight = 0
        gravity = Gravity.CENTER
        textSize = 13f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        backgroundTintList = null
        background = touchSurface(dock = true)
        setTextColor(InterfaceDesign.TEXT)
        stateListAnimator = null
        setOnClickListener { action() }
    }

    private fun sizeNavButton(button: Button, icon: Int, geometry: InterfaceDesign.Rail, bottom: Boolean,
        label: CharSequence = button.contentDescription, color: Int = InterfaceDesign.TEXT) {
        button.layoutParams = if (bottom) LinearLayout.LayoutParams(0, geometry.itemHeight, 1f)
            else LinearLayout.LayoutParams(-1, geometry.itemHeight)
        val labelled = bottom || railLabels(geometry)
        val size = minOf(dp(if (labelled) 25 else 28), geometry.width / 2, geometry.itemHeight / 2).coerceAtLeast(1)
        val glyph = getDrawable(icon)?.mutate()?.apply {
            setBounds(0, 0, size, size)
            setTint(color)
        }
        button.text = if (labelled) label else ""
        button.setTextColor(color)
        val showIcon = !bottom || resources.configuration.fontScale <= 1.3f
        button.maxLines = if (showIcon) 1 else 2
        button.compoundDrawablePadding = if (labelled && showIcon) dp(4) else 0
        button.setCompoundDrawablesRelative(null, if (showIcon) glyph else null, null, null)
        val inset = minOf(dp(4), geometry.width / 5, geometry.itemHeight / 5)
        button.setPadding(inset, inset, inset, inset)
    }

    private fun updateNavigation() {
        val atHome = menu.visibility == View.VISIBLE
        backButton.isEnabled = !closingCarApps && (!atHome || pendingAppKey != null)
        backButton.alpha = if (backButton.isEnabled) 1f else .48f
        homeButton.isEnabled = !closingCarApps
        homeButton.alpha = if (homeButton.isEnabled) 1f else .48f
        homeButton.isActivated = atHome
        homeButton.stateDescription = if (atHome) getText(R.string.ux_current_screen) else null
        closeButton.isEnabled = !closingCarApps
        closeButton.alpha = if (closingCarApps) .48f else 1f
        grid.isEnabled = !closingCarApps
        rail.isEnabled = !closingCarApps
        applyRailGeometry()
        for (i in 0 until rail.childCount) {
            val entry = pinnedEntries.getOrNull(rail.firstVisiblePosition + i) ?: continue
            markActivePin(rail.getChildAt(i), entry)
        }
        paintKnobFocus()
    }

    private fun canCloseCarApps() = visible && !isFinishing && ownsDisplay() && carAppsOpen &&
        !closingCarApps && !dashboard && panelSession == null

    private fun requestCloseCarApps() {
        if (!canCloseCarApps() || ownedHardwareDialog() != null) return
        val sameWindow = pane.captureBackOwner()
        closeConfirmation = showHardwareDialog(AlertDialog.Builder(this)
            .setTitle(R.string.desktop_close_title)
            .setMessage(R.string.desktop_close_explanation)
            .setNegativeButton(R.string.act_cancel, null)
            .setPositiveButton(R.string.desktop_close_apps) { _, _ ->
                if (canCloseCarApps() && sameWindow()) closeCarApps()
            }.create()) { dialog ->
            if (closeConfirmation === dialog) closeConfirmation = null
        }
        closeConfirmation?.getButton(AlertDialog.BUTTON_NEGATIVE)?.requestFocusFromTouch()
    }

    private fun closeCarApps() {
        closingCarApps = true
        pane.closeCarApps onClosed@{ closed ->
            if (isDestroyed || isFinishing) return@onClosed
            closingCarApps = false
            if (closed) carAppsOpen = false
            updateNavigation()
            if (visible && ownsDisplay()) {
                if (closed) showFeedback(getString(R.string.desktop_close_done), 3_500, false)
                else showError(getString(R.string.desktop_close_failed))
            }
        }
        showFeedback(getString(R.string.desktop_close_progress), 0, false)
    }

    private fun markActivePin(view: View, entry: DesktopAppCatalog.Entry) {
        view.isActivated = menu.visibility == View.GONE && activeAppKey == entry.key
        view.stateDescription = if (view.isActivated) getText(R.string.ux_open) else null
    }

    private fun loadApps() {
        if (loading || !ownsDisplay()) return
        main.removeCallbacks(reloadCatalog)
        catalogDirty = false
        loading = true
        catalogPhase = CatalogPhase.LOADING
        refreshTiles()
        loader.execute {
            val result = runCatching {
                val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val candidates = packageManager.queryIntentActivities(query, 0).mapNotNull { info ->
                    val activity = info.activityInfo ?: return@mapNotNull null
                    DesktopAppCatalog.Entry(activity.packageName, activity.name,
                        runCatching { info.loadLabel(packageManager).toString() }.getOrDefault(activity.packageName),
                        enabled = activity.enabled && activity.applicationInfo.enabled, exported = activity.exported)
                }
                val all = DesktopAppCatalog.select(candidates, packageName)
                val selected = if (pro) all else com.headswap.desk.reserve.ReserveTierAccess.basicApps(this, all)
                // OEM and Google app icons can be slow on a cold boot. The launcher is usable
                // as soon as its entries are known, while the worker fetches the actual icons.
                main.post { if (!isDestroyed && visible && ownsDisplay() && !catalogDirty) showEntries(selected) }
                LoadedApps(selected, selected.associate { entry ->
                    entry.key to runCatching {
                        packageManager.getActivityIcon(ComponentName(entry.packageName, entry.className))
                    }.getOrElse { packageManager.defaultActivityIcon }
                })
            }
            main.post {
                loading = false
                if (isDestroyed || !visible || !ownsDisplay()) return@post
                if (catalogDirty) { loadApps(); return@post }
                result.fold(onSuccess = {
                    icons = it.icons
                    showEntries(it.entries)
                    updateVisibleIcons()
                }, onFailure = {
                    catalogPhase = CatalogPhase.FAILED
                    refreshTiles()
                    AppLog.i("Android Desktop catalog: ${it.javaClass.simpleName}", false)
                })
            }
        }
    }

    private fun showEntries(selected: List<DesktopAppCatalog.Entry>) {
        entries = selected
        catalogPhase = CatalogPhase.READY
        refreshPins()
    }

    private fun refreshPins() {
        val selected = if (pro) pins.entries(entries) else emptyList()
        if (pinnedEntries != selected) {
            pinnedEntries = selected
            railAdapter.notifyDataSetChanged()
        }
        refreshTiles()
        updateNavigation()
    }

    private fun refreshTiles() {
        val hadReload = gridTiles.any { it is CatalogTile.Reload }
        val next = buildList {
            if (!dashboard) panelChoice?.let { add(CatalogTile.Panel(it)) }
            DesktopLayoutPolicy.visibleApps(entries, pinnedEntries, dockVisible = !dashboard)
                .forEach { add(CatalogTile.App(it)) }
            if (catalogPhase == CatalogPhase.FAILED || catalogPhase == CatalogPhase.READY && entries.isEmpty() ||
                catalogPhase == CatalogPhase.LOADING && hadReload) {
                add(CatalogTile.Reload(loading = catalogPhase == CatalogPhase.LOADING))
            }
            if (!catalogSpec.recoveryInHeader) lastAppError?.let { add(CatalogTile.Error(it)) }
        }
        if (gridTiles != next) {
            gridTiles = next
            adapter.notifyDataSetChanged()
        }
        catalogTitle.setText(when {
            dashboard -> R.string.ux_second_window
            pro -> R.string.ux_apps
            else -> R.string.ux_maps_phone
        })
        updateCatalogMessage()
    }

    private fun launchTile(tile: CatalogTile) {
        if (!ownsDisplay() || tile !in gridTiles) return
        when (tile) {
            is CatalogTile.App -> launchApp(tile.entry)
            is CatalogTile.Panel -> openPanel(tile.entry)
            is CatalogTile.Error -> showCatalogErrorDetails(tile.message)
            is CatalogTile.Reload -> if (!tile.loading && !loading) loadApps()
        }
    }

    // A ListView/GridView adapter refresh cancels a long press already in progress.
    // When only icons arrive, leave rows and their touch targets in place.
    private fun updateVisibleIcons() {
        for (i in 0 until rail.childCount) {
            val entry = pinnedEntries.getOrNull(rail.firstVisiblePosition + i) ?: continue
            val row = rail.getChildAt(i) as? LinearLayout ?: continue
            (row.getChildAt(0) as? ImageView)?.let { setAppIcon(it, entry) }
        }
        for (i in 0 until grid.childCount) {
            val entry = (gridTiles.getOrNull(grid.firstVisiblePosition + i) as? CatalogTile.App)?.entry ?: continue
            val card = grid.getChildAt(i) as? LinearLayout ?: continue
            (card.getChildAt(0) as? ImageView)?.let { setAppIcon(it, entry) }
        }
    }

    private fun setAppIcon(view: ImageView, entry: DesktopAppCatalog.Entry) {
        val image = icons[entry.key] ?: packageManager.defaultActivityIcon
        view.setImageDrawable(image.constantState?.newDrawable(resources) ?: image)
    }

    private fun dropOnRail(entry: DesktopAppCatalog.Entry, insertion: Int) {
        if (!pro || !ownsDisplay()) return
        val oldIndex = pinnedEntries.indexOfFirst { it.key == entry.key }
        val index = if (oldIndex in 0 until insertion) insertion - 1 else insertion
        if (pins.pin(entries, entry.key, index)) refreshPins()
    }

    private fun showPinMenu(anchor: View, entry: DesktopAppCatalog.Entry) {
        if (closingCarApps || !pro || !ownsDisplay() || !anchor.isAttachedToWindow) return
        pinMenu?.dismiss()
        val position = pinnedEntries.indexOfFirst { it.key == entry.key }
        val actions = buildList {
            add(0 to if (position >= 0) "Unpin from dock" else "Pin to dock")
            if (position > 0) add(-1 to "Move up")
            if (position in 0 until pinnedEntries.lastIndex) add(1 to "Move down")
        }
        val rows = object : android.widget.ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, actions.map { it.second }) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    minHeight = railGeometry().itemHeight
                    setTextColor(InterfaceDesign.TEXT)
                    setPadding(dp(20), dp(8), dp(20), dp(8))
                }
        }
        pinMenu = showHardwareDialog(AlertDialog.Builder(this)
            .setTitle(entry.label)
            .setAdapter(rows) { _, choice ->
                if (!ownsDisplay() || !pro) return@setAdapter
                val index = pinnedEntries.indexOfFirst { it.key == entry.key }
                when (actions[choice].first) {
                    0 -> if (position >= 0) pins.remove(entries, entry.key) else pins.pin(entries, entry.key)
                    -1 -> if (index > 0) pins.pin(entries, entry.key, index - 1) else Unit
                    1 -> if (index in 0 until pinnedEntries.lastIndex) pins.pin(entries, entry.key, index + 1) else Unit
                }
                refreshPins()
            }.setNegativeButton("Cancel", null).create()) { dismissed ->
            if (pinMenu === dismissed) pinMenu = null
        }
    }

    private fun refreshPanelChoice() {
        val generation = ++choiceQuery
        if (!pro) {
            autoOpenPanel = false
            panelChoice = null
            refreshTiles()
            return
        }
        loader.execute {
            val choice = runCatching { DesktopComponents.selected(this) }.getOrNull()
            main.post {
                if (isDestroyed || !visible || generation != choiceQuery || !ownsDisplay()) return@post
                panelChoice = choice
                refreshTiles()
                if (choice != null && autoOpenPanel) openPanel(choice)
                autoOpenPanel = false
            }
        }
    }

    private fun panelChoiceChanged() {
        closeConfirmation?.dismiss()
        choiceQuery++
        if (dashboard) musicPane.home() else if (panelSession != null) pane.home()
        panelChoice = null
        refreshTiles()
        if (visible && ownsDisplay()) refreshPanelChoice()
    }

    private fun openPanel(entry: DesktopComponentEntry) {
        if (closingCarApps || !pro || !ownsDisplay()) return
        autoOpenPanel = false
        pendingAppKey = null
        revokePanel()
        if (entry.profileChrome && !dashboard) enterDashboard()
        val providerPane = if (dashboard) musicPane else pane
        lateinit var session: PanelLaunchSession
        val current = { visible && !isDestroyed && !isFinishing && panelSession === session && panelPlaced && ownsDisplay() }
        val lock = getSystemService(KeyguardManager::class.java)
        val foreground = { current() && CarLifeState.running &&
            (!lock.isDeviceLocked && !lock.isKeyguardLocked || display?.let { com.headswap.desk.dex.DesktopDisplayIsolation.independent(it) } == true) &&
            providerPane.isComponentForeground(entry) && current() }
        try {
            session = PanelLaunchSession(this, entry, display?.displayId ?: -1, current, mediaForeground = {
                (!dashboard || musicVisible) && foreground() &&
                    (!dashboard || musicVisible)
            }, chromeForeground = { dashboard && foreground() }, chromeVisible = { profileExposed }, onDashboardAction = { action ->
                providerPane.ifComponentForeground(entry) { if (dashboard && profileExposed && current()) dashboardAction(action, entry, current) }
            }, onDashboardLayout = { showMusic, right, showTarget, dockPx ->
                providerPane.ifComponentForeground(entry) {
                    if (dashboard && current()) {
                        musicVisible = showMusic
                        musicOnRight = right
                        targetVisible = showTarget
                        dockHeightPx = providerPane.viewportPixels(dockPx)
                        layoutDashboard()
                    }
                }
            }, onCatalog = {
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
            providerPane.openComponent(entry, session::attach)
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

    private fun launchApp(entry: DesktopAppCatalog.Entry, requestedByPanel: Boolean = false,
        allowTaskMove: Boolean = false) {
        if (closingCarApps) return
        if (!ownsDisplay()) {
            showError("The desktop connection is not ready yet or has already ended")
            return
        }
        if (!pro && entries.none { it.key == entry.key }) {
            showError("Recharge Reserve on the phone to use more apps.")
            return
        }
        autoOpenPanel = false
        if (!dashboard) {
            revokePanel()
            pendingAppKey = entry.key
            showOpening(entry.label)
            updateNavigation()
            pane.open(entry, requestedByPanel, keepPrevious = !requestedByPanel && !menu.isShown && activeAppKey != null)
            return
        }
        val owner = panelChoice
        val session = panelSession
        if (owner?.profileChrome != true || session == null) {
            showError("The panel is no longer available")
            return
        }
        showTarget()
        showOpening(entry.label)
        val current = { visible && dashboard && !isDestroyed && !isFinishing && panelPlaced &&
            panelSession === session && CarLifeState.running && ownsDisplay() }
        pane.open(entry, requestedByPanel, DesktopAppPane.DashboardLaunch(owner, allowTaskMove, current) {
            if (!current() || confirmMove?.isShowing == true) return@DashboardLaunch
            confirmMove = showHardwareDialog(AlertDialog.Builder(this).setTitle("Open on the head unit?")
                .setMessage("“${entry.label}” may reuse a window already open on the phone. Move it to the head unit?")
                .setPositiveButton("Open on head unit") { _, _ ->
                    musicPane.ifComponentForeground(owner) {
                        if (current()) launchApp(entry, requestedByPanel, allowTaskMove = true)
                    }
                }.setNegativeButton("Choose another") { _, _ -> if (current()) { showTarget(); pane.home() } }.create())
        })
    }

    private fun enterDashboard() {
        targetGuidance.show(false)
        dashboard = true
        musicVisible = true
        sidebar.visibility = View.GONE
        refreshPins()
        musicOnRight = false
        targetVisible = false
        profileExposed = false
        dockHeightPx = null
        musicPane.view.visibility = View.VISIBLE
        layoutDashboard()
    }

    private fun leaveDashboard() {
        targetGuidance.show(false)
        dashboard = false
        carAppsOpen = false
        profileExposed = false
        confirmMove?.dismiss()
        phoneConfirmation?.dismiss()
        revokePanel()
        pane.closeApp()
        musicPane.view.visibility = View.GONE
        appsWindow.layoutParams = FrameLayout.LayoutParams(-1, -1)
        sidebar.visibility = View.VISIBLE
        refreshPins()
    }

    // The author owns its entire screen, including the bottom bar. Android draws the
    // second real task over just the map rectangle. Changing Z order keeps both leases alive.
    private fun layoutDashboard() {
        if (!dashboard) return
        if (!targetVisible) targetGuidance.show(false)
        val width = workspace.width
        val height = workspace.height
        if (width <= 0 || height <= 0) return
        val viewport = DashboardViewport.measure(width, height, musicVisible, targetVisible, dockHeightPx ?: dp(39), dp(96))
        profileExposed = viewport.providerVisible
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

    private fun showTarget() { targetVisible = true; layoutDashboard() }
    private fun revealProfile() { targetVisible = false; layoutDashboard() }

    private fun dashboardAction(action: Int, provider: DesktopComponentEntry, current: () -> Boolean) {
        when (action) {
            ProfileContract.DASH_BACK -> if (targetVisible && !menu.isShown) pane.back() else revealProfile()
            ProfileContract.DASH_NAVIGATION -> { showTarget(); pane.home() }
            ProfileContract.DASH_PHONE_TOGGLE -> requestPhoneScreen(provider, current)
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
        phoneConfirmation = showHardwareDialog(AlertDialog.Builder(this).setTitle(title)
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

    private fun ownedHardwareDialog(): AlertDialog? {
        if (!visible || isDestroyed || !ownsDisplay()) return null
        return listOf(phoneConfirmation, confirmMove, categoryChoice, pinMenu, closeConfirmation, errorDetailsDialog)
            .firstOrNull { it?.isShowing == true }
    }

    private fun dispatchDialogKey(dialog: AlertDialog, code: Int, meta: Int = 0) {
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
        if (focused == null) decor.requestFocusFromTouch()
        else focused.focusSearch(direction)?.takeIf { candidate ->
            generateSequence(candidate as View?) { it.parent as? View }.any { it === decor }
        }?.requestFocusFromTouch()
    }

    private val DIALOG_KEYS = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)

    private fun hardwareAvailable() = visible && !isDestroyed && ownsDisplay() && ownedHardwareDialog() == null

    private fun catalogTakesHardware() = hardwareAvailable() && !closingCarApps && menu.isShown && (!dashboard || targetVisible)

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
        fun rows(view: android.widget.AbsListView, ids: List<String?>, columns: Int, click: (Int) -> Unit) {
            if (!view.isShown || ids.isEmpty()) return
            val point = IntArray(2); view.getLocationOnScreen(point)
            val first = view.getChildAt(0)
            val rowHeight = first?.height?.takeIf { it > 0 } ?: if (view === grid) appCardHeight() else railGeometry().itemHeight
            val gap = if (view === grid) grid.verticalSpacing else 0
            val originY = (first?.top ?: view.paddingTop) - view.firstVisiblePosition / columns * (rowHeight + gap)
            val xGap = if (view === grid) grid.horizontalSpacing else 0
            val width = ((view.width - view.paddingLeft - view.paddingRight - (columns - 1) * xGap) / columns).coerceAtLeast(1)
            ids.forEachIndexed { position, id ->
                if (id == null) return@forEachIndexed
                add(KnobTarget(DesktopKnobFocus.Item(id,
                    point[0] + view.paddingLeft + position % columns * (width + xGap) + width / 2,
                    point[1] + originY + position / columns * (rowHeight + gap) + rowHeight / 2), {
                    val row = view.getChildAt(position - view.firstVisiblePosition)
                    if (row == null || row.top < view.paddingTop || row.bottom > view.height - view.paddingBottom) {
                        view.setSelection(position)
                    }
                }, { click(position) }))
            }
        }
        rows(grid, gridTiles.map { if (it is CatalogTile.Reload && it.loading) null else it.id },
            grid.numColumns.coerceAtLeast(1)) { position ->
            gridTiles.getOrNull(position)?.let(::launchTile)
        }
        rows(rail, pinnedEntries.map { "rail:${it.key}" }, 1) { position ->
            pinnedEntries.getOrNull(position)?.let { launchApp(it) }
        }
        button("last_error", catalogRecovery)
        val bottom = usesBottomControls()
        if (!bottom) button("close", closeButton)
        button("back", backButton)
        button("home", homeButton)
        if (bottom) button("close", closeButton)
    }

    private fun paintKnob(view: View, id: String) {
        val focused = knobFocus.visible && knobFocus.selected == id
        if (focused == (view.foreground != null)) return
        view.foreground = if (focused) GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            setStroke(dp(3).coerceAtLeast(2), InterfaceDesign.ACCENT)
            cornerRadius = dp(12).toFloat()
        } else null
    }

    private fun paintKnobFocus() {
        if (!::grid.isInitialized) return
        for (i in 0 until grid.childCount) gridTiles.getOrNull(grid.firstVisiblePosition + i)?.let {
            paintKnob(grid.getChildAt(i), it.id)
        }
        for (i in 0 until rail.childCount) pinnedEntries.getOrNull(rail.firstVisiblePosition + i)?.let {
            paintKnob(rail.getChildAt(i), "rail:" + it.key)
        }
        paintKnob(closeButton, "close")
        paintKnob(backButton, "back"); paintKnob(homeButton, "home")
        paintKnob(catalogRecovery, "last_error")
    }

    /** Android-defined application categories, with explicit user choice if there is no default. */
    private fun openHardwareCategory(category: String) {
        if (!pro && category != Intent.CATEGORY_APP_MAPS) return
        val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
        val choices = DesktopAppCatalog.select(packageManager.queryIntentActivities(intent, 0).mapNotNull {
            val info = it.activityInfo ?: return@mapNotNull null
            if (!info.permission.isNullOrBlank() && checkSelfPermission(info.permission) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                return@mapNotNull null
            if (!info.enabled || !info.applicationInfo.enabled || !info.exported) return@mapNotNull null
            // Category aliases may be different from the public launcher Activity. The child
            // contract deliberately accepts launcher entries only; resolve that same app's
            // declared launcher instead of widening the privileged launch surface.
            entries.firstOrNull { entry -> entry.packageName == info.packageName && entry.className == info.name }
                ?: packageManager.getLaunchIntentForPackage(info.packageName)?.component?.let { launcher ->
                    entries.firstOrNull { entry -> entry.packageName == launcher.packageName && entry.className == launcher.className }
                }
        }, packageName)
        val resolved = packageManager.resolveActivity(intent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        val selected = choices.singleOrNull() ?: choices.firstOrNull { it.packageName == resolved?.packageName && it.className == resolved?.name }
            ?: choices.filter { it.packageName == resolved?.packageName }.singleOrNull()
        if (selected != null) { launchApp(selected); return }
        if (choices.isEmpty()) {
            pane.home()
            showError("No app is assigned to this head unit button. Choose one from the app list.")
            return
        }
        categoryChoice = showHardwareDialog(AlertDialog.Builder(this)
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
        lastAppError = message
        refreshTiles()
        showFeedback(message, 5_000, true)
    }

    private fun showCatalogErrorDetails(message: String) {
        if (ownedHardwareDialog() != null) return
        errorDetailsDialog = showHardwareDialog(AlertDialog.Builder(this)
            .setTitle(R.string.ux_car_last_error)
            .setMessage(message)
            .setPositiveButton(R.string.ux_car_dismiss_error) { _, _ ->
                if (lastAppError == message) clearCatalogError()
                clearLaunchFeedback()
            }.setNegativeButton(android.R.string.cancel, null)
            .create()) { dialog -> if (errorDetailsDialog === dialog) errorDetailsDialog = null }
    }

    private fun clearCatalogError() {
        if (lastAppError == null) return
        lastAppError = null
        refreshTiles()
    }

    private fun showFeedback(message: String, duration: Long, error: Boolean) {
        clearLaunchFeedback()
        launchFeedback.text = message
        launchFeedback.setTextColor(if (error) InterfaceDesign.DANGER else InterfaceDesign.TEXT)
        launchFeedback.visibility = View.VISIBLE
        if (duration > 0) main.postDelayed(hideFeedback, duration)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun tileIcon() = ImageView(this).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun tileLabel() = TextView(this).apply {
        setTextColor(InterfaceDesign.TEXT)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private inner class RailAdapter : BaseAdapter() {
        override fun getCount(): Int = pinnedEntries.size
        override fun getItem(position: Int): DesktopAppCatalog.Entry = pinnedEntries[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = (convertView as? LinearLayout) ?: LinearLayout(this@AndroidDesktopActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = touchSurface(dock = true)
                addView(tileIcon(), LinearLayout.LayoutParams(dp(36), dp(36)))
                addView(tileLabel().apply { maxLines = 1; textSize = 12f }, LinearLayout.LayoutParams(-1, -2))
            }
            val geometry = appliedRail ?: railGeometry()
            val height = geometry.itemHeight
            val labelled = railLabels(geometry)
            val inset = minOf(dp(4), height / 5, geometry.width / 5)
            row.setPadding(inset, 0, inset, 0)
            if (row.layoutParams?.height != height) row.layoutParams = android.widget.AbsListView.LayoutParams(-1, height)
            val icon = row.getChildAt(0) as ImageView
            val size = minOf(dp(if (labelled) 34 else 43), height, geometry.width - inset * 2)
            if (icon.layoutParams.width != size) icon.layoutParams = LinearLayout.LayoutParams(size, size)
            val entry = getItem(position)
            setAppIcon(icon, entry)
            val label = row.getChildAt(1) as TextView
            label.text = entry.displayLabel
            label.visibility = if (labelled) View.VISIBLE else View.GONE
            row.contentDescription = entry.label
            markActivePin(row, entry)
            paintKnob(row, "rail:" + entry.key)
            return row
        }
    }

    private inner class AppsAdapter : BaseAdapter() {
        private val stableIds = mutableMapOf<String, Long>()

        override fun getCount(): Int = gridTiles.size
        override fun getItem(position: Int): CatalogTile = gridTiles[position]
        override fun getItemId(position: Int): Long = stableIds.getOrPut(getItem(position).id) { stableIds.size.toLong() }
        override fun hasStableIds() = true
        override fun areAllItemsEnabled() = false
        override fun isEnabled(position: Int) = (getItem(position) as? CatalogTile.Reload)?.loading != true

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val card = (convertView as? LinearLayout) ?: LinearLayout(this@AndroidDesktopActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = touchSurface()
                addView(tileIcon(), LinearLayout.LayoutParams(dp(48), dp(48)))
                addView(tileLabel(), LinearLayout.LayoutParams(-1, 0, 1f))
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
            val spec = catalogSpec
            val horizontal = spec.horizontalCards
            val orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            val height = appCardHeight()
            val padding = dp(spec.cardPadding)
            card.orientation = orientation
            card.setPadding(padding, padding, padding, padding)
            if (card.layoutParams?.height != height) card.layoutParams = android.widget.AbsListView.LayoutParams(-1, height)
            val icon = card.getChildAt(0) as ImageView
            val iconSize = dp(spec.iconSize)
            if (icon.layoutParams.width != iconSize || icon.layoutParams.height != iconSize)
                icon.layoutParams = LinearLayout.LayoutParams(iconSize, iconSize)
            val label = card.getChildAt(1) as TextView
            val labelWidth = if (horizontal) 0 else -1
            if (label.layoutParams.width != labelWidth) {
                label.layoutParams = LinearLayout.LayoutParams(labelWidth, if (horizontal) -1 else 0, 1f)
            }
            label.textSize = spec.labelSp.toFloat()
            label.maxLines = spec.labelLines
            label.gravity = if (horizontal) Gravity.CENTER_VERTICAL or Gravity.START else Gravity.CENTER
            val gap = dp(spec.labelGap)
            label.setPadding(if (horizontal) gap else 0, if (horizontal) 0 else gap, 0, 0)
            val tile = getItem(position)
            when (tile) {
                is CatalogTile.App -> {
                    setAppIcon(icon, tile.entry)
                    icon.imageTintList = null
                    label.text = tile.entry.displayLabel
                    card.contentDescription = tile.entry.label
                }
                is CatalogTile.Panel -> {
                    icon.setImageResource(R.drawable.ic_open)
                    label.text = "${tile.entry.label} panel"
                    card.contentDescription = "Open ${tile.entry.label} panel"
                }
                is CatalogTile.Reload -> {
                    icon.setImageResource(R.drawable.ic_refresh)
                    val action = getString(if (tile.loading) R.string.ux_loading_apps else R.string.ux_reload_apps)
                    label.text = if (tile.loading || catalogSpec.notice) action else
                        getString(if (catalogPhase == CatalogPhase.FAILED) R.string.ux_apps_failed else R.string.ux_no_apps) +
                            "\n" + action
                    card.contentDescription = listOf(catalogMessage(), action).filter(String::isNotBlank).distinct().joinToString(". ")
                }
                is CatalogTile.Error -> {
                    icon.setImageResource(R.drawable.ic_alert)
                    label.setText(R.string.ux_car_last_error)
                    card.contentDescription = "${label.text}. ${tile.message}"
                }
            }
            label.setTextColor(if (tile is CatalogTile.Error) InterfaceDesign.DANGER else InterfaceDesign.TEXT)
            card.alpha = if (tile is CatalogTile.Reload && tile.loading) .68f else 1f
            if (tile !is CatalogTile.App) icon.imageTintList = ColorStateList.valueOf(
                if (tile is CatalogTile.Error) InterfaceDesign.DANGER else InterfaceDesign.ACCENT)
            paintKnob(card, tile.id)
            return card
        }
    }
}
