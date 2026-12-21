package com.headswap.desk.qa

import carlife.phone.protocol.*
import carlife.phone.security.HuAuth
import carlife.phone.session.Handshake
import carlife.phone.session.ProtocolHandshake
import carlife.phone.session.OutCmd

import android.app.*
import android.content.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.*
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.GridView
import android.widget.Button
import android.widget.LinearLayout
import com.headswap.desk.CarLifeState
import com.headswap.desk.BridgeService
import com.headswap.desk.Ch
import com.headswap.desk.Msg
import com.headswap.desk.component.DesktopComponents
import com.headswap.desk.desktop.*
import com.headswap.desk.dex.*
import com.headswap.desk.embed.EmbeddedSessionRegistry
import com.headswap.desk.reserve.ReserveTierAccess
import com.headswap.desk.ui.InterfaceDesign
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/** Real catalog/layout/scroll/action test; never edits or inspects a foreign application's UI. */
internal object DesktopKnobProbe {
    @JvmStatic @JvmOverloads fun run(test: Instrumentation, wirelessDashboard: Boolean = false,
        rawBack: Boolean = false, catalogOnly: Boolean = false) {
        val result = Bundle()
        var ui: UiAutomation? = null
        var vdm: AutoCloseable? = null
        var phone: Activity? = null
        var phoneController: PhoneScreenIdleController? = null
        val prefs = DexPrefs(test.targetContext)
        val oldSetup = prefs.initialSetupCompleted
        val oldPanel = prefs.desktopPanelControl
        val oldMode = prefs.phoneScreenMode
        val oldAlive = BridgeService.alive
        val delivery = DesktopVideoDelivery()
        var fixtureDriveStarted = false
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish"))
            ReserveTierAccess.beginDrive(true) // The isolated catalog fixture needs the full app list.
            fixtureDriveStarted = true
            val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            ui = automation
            automation.adoptShellPermissionIdentity(DelegatedDesktopAccess.ADD_TRUSTED_DISPLAY,
                DelegatedDesktopAccess.INJECT_EVENTS, DelegatedDesktopAccess.REAL_GET_TASKS,
                DelegatedDesktopAccess.MEDIA_CONTENT_CONTROL, ShellDisplayIme.PERMISSION, "android.permission.DUMP")
            val context = test.targetContext
            DesktopComponents.clear(context)
            if (wirelessDashboard) {
                shell(automation, "run-as com.newera.app.test rm -f files/panel-ready.txt files/panel-command.txt")
                val provider = checkNotNull(DesktopComponents.installed(context,
                    ComponentName("com.newera.app.test", DesktopPanelFixture::class.java.name)))
                check(DesktopComponents.select(context, provider))
                prefs.initialSetupCompleted = true; prefs.desktopPanelControl = true; prefs.phoneScreenMode = PhoneIdleMode.CURTAIN
                phone = test.startActivitySync(Intent(context, DexSetupActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                shell(automation, "am force-stop com.android.settings")
                delivery.start(SystemClock.elapsedRealtime())
                DesktopConnectionState.attach(delivery)
            }
            val lease = DelegatedDesktopAccess.begin {}
            vdm = VdmProbeHost.start(test, automation)
            val gateway = DelegatedInputGateway(context)
            val token = Binder(); gateway.beginGeneration(1, token, true)
            val owner = Any()
            val calls = Executors.newSingleThreadExecutor()
            val ready = CountDownLatch(1)
            var remote: IDexUserService? = null
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) { remote = IDexUserService.Stub.asInterface(binder); ready.countDown() }
                override fun onServiceDisconnected(name: ComponentName) { remote = null }
            }
            var bound = false
            val monitor = test.addMonitor(AndroidDesktopActivity::class.java.name, null, false)
            try {
                val intent = Intent(context, DelegatedDesktopService::class.java)
                    .setAction(DelegatedDesktopService.BIND_ACTION_PREFIX + "knob-probe-" + SystemClock.uptimeMillis())
                intent.putExtras(Bundle().apply { putBinder(DelegatedInputGateway.EXTRA_BINDER, gateway) })
                bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
                check(bound && ready.await(25, TimeUnit.SECONDS)) { "Desktop service did not bind" }
                val service = checkNotNull(remote)
                // Use a smaller logical viewport within the supported CarLife video sizes.
                val density = when {
                    wirelessDashboard -> 128
                    catalogOnly -> 320
                    else -> 192
                }
                ImageReader.newInstance(640, 480, PixelFormat.RGBA_8888, 3).use { pixels ->
                    val drain = HandlerThread("qa-knob-images").apply { start() }
                    val focusPixels = AtomicInteger()
                    val focusBounds = AtomicReference<Rect>()
                    val childPixels = AtomicInteger()
                    pixels.setOnImageAvailableListener({ it.acquireLatestImage()?.use { image ->
                        if (wirelessDashboard) delivery.writeCompleted(Ch.VIDEO, Msg.VIDEO_DATA, 1, SystemClock.elapsedRealtime())
                        else if (!catalogOnly) {
                            val plane = image.planes[0]
                            val focus = focusBounds.get()
                            val accent = InterfaceDesign.ACCENT
                            var count = 0
                            var fixtureCount = 0
                            for (y in 0 until image.height step 2) for (x in 0 until image.width step 2) {
                                val index = y * plane.rowStride + x * plane.pixelStride
                                val red = plane.buffer[index].toInt() and 255
                                val green = plane.buffer[index + 1].toInt() and 255
                                val blue = plane.buffer[index + 2].toInt() and 255
                                if (focus?.contains(x, y) == true && abs(red - Color.red(accent)) <= 3 &&
                                    abs(green - Color.green(accent)) <= 3 && abs(blue - Color.blue(accent)) <= 3) count++
                                if (red in 4..10 && green in 88..94 && blue in 45..51) fixtureCount++
                            }
                            focusPixels.set(count)
                            childPixels.set(fixtureCount)
                        }
                    } }, Handler(drain.looper))
                    try {
                        val parent = service.startDesktopSized(pixels.surface, token, 640, 480, density, DesktopModePolicy.ANDROID_DESKTOP)
                        EmbeddedSessionRegistry.activate(owner, service, parent, calls, DesktopModePolicy.ANDROID_DESKTOP, density, false)
                        DexState.displayId = parent; DexState.running = true; CarLifeState.running = true
                        CarLifeState.wirelessSession = wirelessDashboard
                        val activity = checkNotNull(monitor.waitForActivityWithTimeout(20000))
                        if (wirelessDashboard) {
                            setBridgeAlive(true)
                            onMain(test) {
                                phoneController = PhoneScreenIdleController(checkNotNull(phone), isEnabled = { false }, isConnected = { true })
                                    .also { it.onStart() }
                            }
                            verifyWirelessDashboard(test, activity, service, parent, automation, delivery, result)
                        } else {
                        var grid: GridView? = null
                        await {
                            onMain(test) { grid = findGrid(activity.window.decorView) }
                            grid?.let { it.isShown && it.count >= 12 && it.childCount > 0 } == true
                        }
                        val catalog = checkNotNull(grid)
                        if (catalogOnly) drawCatalog(test, activity, "newera-headunit-home.png")
                        fun selected(): String? = field(activity, "knobFocus").let { it as DesktopKnobFocus }.selected
                        fun rotate(delta: Int) { onMain(test) { check(DesktopHardwareUi.rotate(parent, delta)) } }
                        fun key(code: Int) { onMain(test) { check(DesktopHardwareUi.key(parent, code)) } }
                        rotate(1)
                        val first = selected()
                        rotate(1)
                        check(first != selected()) { "One detent did not move to next app" }
                        val count = catalog.count
                        check(catalog.lastVisiblePosition < count - 1) { "Fixture must start with an offscreen row" }
                        repeat(count - 2) { rotate(1) }
                        val last = selected()
                        check(last?.contains("KnobTarget11") == true) { "Catalog traversal skipped last entry: $last" }
                        await { catalog.lastVisiblePosition == count - 1 && catalog.firstVisiblePosition > 0 }
                        result.putBoolean("semanticNextAndScroll", true)
                        onMain(test) {
                            val card = catalog.getChildAt(count - 1 - catalog.firstVisiblePosition)
                            check(card.foreground != null)
                            val location = IntArray(2)
                            if (catalogOnly) card.getLocationInWindow(location) else card.getLocationOnScreen(location)
                            focusBounds.set(Rect(location[0], location[1] + card.height / 4,
                                location[0] + 4, location[1] + 3 * card.height / 4))
                            card.invalidate()
                        }
                        if (catalogOnly) {
                            check(activity.resources.configuration.locales[0].language == "en")
                            result.putBoolean("englishCarUi", true)
                            val focusCount = drawCatalog(test, activity, "newera-headunit-focus.png", focusBounds.get())
                            check(focusCount > 5) { "Native catalog did not draw the rotary focus stroke" }
                            result.putInt("nativeViewFocusPixels", focusCount)
                            onMain(test) { checkEmptyDockTouchMenu(activity, catalog, count - 1, parent) }
                            result.putBoolean("dockMenuOwnsHardwareBack", true)
                            result.putBoolean("pinMenuWorksWithHiddenDock", true)
                            verifyCarAppClose(test, activity, catalog, parent, result)
                            verifyPersistentFailure(test, activity, catalog, parent, result)
                            verifyReloadDuringRefresh(test, activity, catalog, result)
                            return@use
                        }
                        await { focusPixels.get() > 5 }
                        result.putInt("renderedFocusPixels", focusPixels.get())
                        service.injectTouchPoints(0, 0, intArrayOf(0), floatArrayOf(250f), floatArrayOf(10f))
                        service.injectTouchPoints(1, 0, intArrayOf(0), floatArrayOf(250f), floatArrayOf(10f))
                        await { !(field(activity, "knobFocus") as DesktopKnobFocus).visible }
                        await { focusPixels.get() == 0 }
                        rotate(-1); check(selected() == last) { "First detent after touch must reveal, not move" }
                        rotate(-1); check(selected() != last); rotate(1); check(selected() == last)
                        result.putBoolean("touchHidesAndFirstDetentReveals", true)
                        onMain(test) { checkDockDialog(catalog, count - 1, parent) }
                        result.putBoolean("dockMenuOwnsHardwareBack", true)
                        shell(automation, "run-as com.newera.app.test rm -f files/knob-back.txt")
                        key(23)
                        var fixtureDisplay = -1
                        await {
                            @Suppress("DEPRECATION")
                            context.getSystemService(ActivityManager::class.java).getRunningTasks(100).any {
                                val identity = FrameworkTaskIdentityReader.read(it)
                                (identity?.displayId?.let { id -> id > 0 && id != parent } == true &&
                                    it.topActivity?.packageName == "com.newera.app.test").also { matched ->
                                        if (matched) fixtureDisplay = checkNotNull(identity).displayId
                                    }
                            }
                        }
                        await { !catalog.isShown }
                        onMain(test) { check(!DesktopHardwareUi.rotate(parent, 1)) { "Foreign window must retain DPAD fallback" } }
                        result.putBoolean("okOpensSelectedOwnChild", true)
                        await { childPixels.get() > 1000 }
                        var backTarget: DesktopHardwareUi.BackTarget? = null
                        onMain(test) { backTarget = DesktopHardwareUi.captureBack(parent) }
                        val actualBack = checkNotNull(backTarget)
                        check(!actualBack.modal)
                        service.resetHardwareInput()
                        if (rawBack) {
                            // Diagnostic comparison only: one old parent-injected Back, then report
                            // both callback and task state. A missing marker is not labelled a product failure.
                            fun childAlive(): Boolean {
                                @Suppress("DEPRECATION")
                                return context.getSystemService(ActivityManager::class.java).getRunningTasks(100).any {
                                    FrameworkTaskIdentityReader.read(it)?.displayId == fixtureDisplay &&
                                        (it.topActivity?.packageName == "com.newera.app.test" ||
                                            it.baseActivity?.packageName == "com.newera.app.test")
                                }
                            }
                            service.injectKey(0, KeyEvent.KEYCODE_BACK); service.injectKey(1, KeyEvent.KEYCODE_BACK)
                            val until = SystemClock.elapsedRealtime() + 2500
                            var marker: String
                            do {
                                marker = shell(automation, "run-as com.newera.app.test cat files/knob-back.txt")
                                if (marker.startsWith("back display=") || !childAlive()) break
                                SystemClock.sleep(40)
                            } while (SystemClock.elapsedRealtime() < until)
                            result.putBoolean("rawBackCallbackObserved", marker.startsWith("back display="))
                            result.putBoolean("rawBackChildTaskAlive", childAlive())
                            result.putString("rawBackMarker", marker.take(240))
                            result.putString("rawBackScope", "One parent-injected Back; 2500ms observation; diagnostic only")
                        } else {
                            check(service.routeHostBack(parent, actualBack.modal))
                            onMain(test) { check(actualBack.dispatch()) }
                            await { shell(automation, "run-as com.newera.app.test cat files/knob-back.txt").startsWith("back display=") }
                            result.putBoolean("singleBackReachesDisplayedChildWithoutIme", true)
                        }
                        service.showDesktop()
                        await { catalog.isShown }
                        if (!rawBack) {
                            onMain(test) { check(!actualBack.dispatch()) { "Old Back was redirected after Home" } }
                            result.putBoolean("staleHostBackRejectedAfterHome", true)
                        }
                        if (Build.VERSION.SDK_INT == 33) {
                            await { activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0 }
                            result.putBoolean("catalogHomeReclaimsParentFocus", true)
                        }
                        rotate(1)
                        // Traverse from the retained last app to every rail/control, including Home.
                        repeat(64) {
                            if (selected() != "home") rotate(1)
                        }
                        check(selected() == "home")
                        key(23)
                        check(catalog.isShown)
                        result.putBoolean("sidebarHomeReachable", true)
                        }
                    } finally {
                        EmbeddedSessionRegistry.deactivate(owner)
                        service.stop(); EmbeddedSessionRegistry.producerStopped(owner)
                        pixels.setOnImageAvailableListener(null, null)
                        drain.quitSafely(); drain.join(2000)
                        check(!drain.isAlive) { "Image reader callback did not finish before close" }
                    }
                }
            } finally {
                test.removeMonitor(monitor)
                if (bound) context.unbindService(connection)
                calls.shutdownNow(); gateway.deactivate(); DelegatedDesktopAccess.end(lease)
                DexState.displayId = -1; DexState.running = false; CarLifeState.running = false
                CarLifeState.wirelessSession = false
            }
        } catch (error: Throwable) { result.putString("error", android.util.Log.getStackTraceString(error)) }
        finally {
            if (fixtureDriveStarted) ReserveTierAccess.endDrive()
            runCatching { vdm?.close() }
            onMain(test) { phoneController?.onStop(); phone?.finish() }
            DesktopConnectionState.detach(delivery); delivery.close(); setBridgeAlive(oldAlive)
            if (wirelessDashboard) {
                prefs.initialSetupCompleted = oldSetup; prefs.desktopPanelControl = oldPanel; prefs.phoneScreenMode = oldMode
                DesktopComponents.clear(test.targetContext)
            }
            ui?.dropShellPermissionIdentity()
        }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    @Suppress("DEPRECATION")
    private fun verifyCarAppClose(test: Instrumentation, activity: Activity, catalog: GridView, parent: Int, result: Bundle) {
        val tasks = activity.getSystemService(ActivityManager::class.java)
        val displays = activity.getSystemService(DisplayManager::class.java)
        val close = field(activity, "closeButton") as Button
        val back = field(activity, "backButton") as Button
        val home = field(activity, "homeButton") as Button
        val navigation = field(activity, "navigation") as LinearLayout
        val focus = field(activity, "knobFocus") as DesktopKnobFocus
        fun fixtureDisplay() = tasks.getRunningTasks(100).asSequence()
            .filter { it.topActivity?.packageName == test.context.packageName }
            .mapNotNull { FrameworkTaskIdentityReader.read(it)?.displayId }
            .firstOrNull { it > 0 && it != parent }
        fun keyOk() { onMain(test) { check(DesktopHardwareUi.key(parent, KeyEvent.KEYCODE_DPAD_CENTER)) } }

        fun position(view: View): List<Int> = IntArray(2).also(view::getLocationInWindow).toList() +
            listOf(view.width, view.height)
        lateinit var original: List<List<Int>>
        onMain(test) {
            check(close.visibility == View.INVISIBLE)
            check(navigation.orientation == LinearLayout.HORIZONTAL)
            check(navigation.getChildAt(0) === back && navigation.getChildAt(1) === home && navigation.getChildAt(2) === close)
            original = listOf(position(back), position(home))
        }
        keyOk()
        var child: Int? = null
        await(30_000) { fixtureDisplay()?.also { child = it } != null }
        val oldDisplay = checkNotNull(child)
        await { close.isShown && !catalog.isShown }
        onMain(test) {
            check(listOf(position(back), position(home)) == original)
            val target = (InterfaceDesign.CAR_TARGET_DP * close.resources.displayMetrics.density).toInt()
            check(close.width >= target && close.height >= target)
            check(close.compoundDrawablesRelative[0] == null && close.compoundDrawablesRelative[1] != null)
        }
        result.putBoolean("compactBottomControlsVisible", true)
        onMain(test) { check(home.performClick()) }
        await { catalog.isShown && close.isShown }
        drawCatalog(test, activity, "newera-headunit-controls.png")
        check(fixtureDisplay() == oldDisplay) { "Home should leave the projected app running" }

        onMain(test) {
            repeat(catalog.count + 12) {
                if (!focus.visible || focus.selected != "close") check(DesktopHardwareUi.rotate(parent, 1))
            }
            check(focus.visible && focus.selected == "close")
        }
        keyOk()
        onMain(test) {
            val cancel = checkNotNull(DesktopHardwareUi.captureBack(parent))
            check(cancel.modal && cancel.dispatch())
        }
        check(fixtureDisplay() == oldDisplay) { "Cancelling should leave the projected app running" }

        onMain(test) {
            check(close.performClick())
            val confirmation = field(activity, "closeConfirmation") as AlertDialog
            check(confirmation.getButton(AlertDialog.BUTTON_POSITIVE).performClick())
        }
        await(40_000) { !close.isShown && displays.getDisplay(oldDisplay)?.isValid != true && fixtureDisplay() == null }
        check(catalog.isShown && displays.getDisplay(parent)?.isValid == true) { "Closing apps should preserve the car desktop" }
        onMain(test) { check(listOf(position(back), position(home)) == original) }
        result.putBoolean("navigationStaysInPlaceAcrossOpenAndClose", true)
        result.putBoolean("homeAndCancelPreserveCarApps", true)
        result.putBoolean("closeReleasesOnlyChildDisplay", true)

        val position = catalog.count - 1
        onMain(test) { catalog.setSelection(position) }
        await { position in catalog.firstVisiblePosition..catalog.lastVisiblePosition }
        onMain(test) {
            val card = catalog.getChildAt(position - catalog.firstVisiblePosition)
            check(catalog.performItemClick(card, position, catalog.adapter.getItemId(position)))
        }
        await(30_000) { fixtureDisplay() != null && close.isShown }
        result.putBoolean("carAppsCanReopenAfterClose", true)
    }

    private fun verifyPersistentFailure(test: Instrumentation, activity: Activity, catalog: GridView,
        parent: Int, result: Bundle) {
        val entry = DesktopAppCatalog.Entry(test.context.packageName, "com.headswap.desk.qa.MissingFixture", "Unavailable test app")
        val launch = activity.javaClass.getDeclaredMethod("launchApp", DesktopAppCatalog.Entry::class.java,
            Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        val showError = activity.javaClass.getDeclaredMethod("showError", String::class.java).apply { isAccessible = true }
        val count = catalog.count
        val firstId = catalog.adapter.getItemId(0)
        onMain(test) { launch.invoke(activity, entry, false, false) }
        await(20_000) { (fieldOrNull(activity, "lastAppError") as? String)?.contains(entry.label) == true }
        onMain(test) {
            check(!catalog.isShown) { "A failed switch should preserve the visible app" }
            check((field(activity, "homeButton") as Button).performClick())
            check(catalog.count == count + 1 && catalog.adapter.getItemId(0) == firstId)
        }
        await { catalog.isShown && catalog.childCount > 0 }
        onMain(test) { catalog.setSelection(catalog.count - 2) }
        await { catalog.firstVisiblePosition > 0 }
        test.waitForIdleSync()
        val firstVisible = catalog.firstVisiblePosition
        onMain(test) {
            // The previous app still opened Home, and the new message leaves the catalog position alone.
            check(!(field(activity, "launchFeedback") as View).isShown)
            showError.invoke(activity, "A second test error while browsing apps.")
        }
        test.waitForIdleSync()
        onMain(test) {
            check(catalog.firstVisiblePosition == firstVisible)
            val focus = field(activity, "knobFocus") as DesktopKnobFocus
            repeat(catalog.count + 12) {
                if (!focus.visible || focus.selected != "last_error") check(DesktopHardwareUi.rotate(parent, 1))
            }
            check(focus.visible && focus.selected == "last_error")
            check(DesktopHardwareUi.key(parent, KeyEvent.KEYCODE_DPAD_CENTER))
            val dialog = field(activity, "errorDetailsDialog") as AlertDialog
            check(dialog.isShowing && dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick())
        }
        await { fieldOrNull(activity, "lastAppError") == null }
        result.putBoolean("launchErrorSurvivesHomeUntilDismissed", true)
        result.putBoolean("errorsPreserveCatalogOrderAndScroll", true)
    }

    private fun verifyReloadDuringRefresh(test: Instrumentation, activity: Activity, catalog: GridView, result: Bundle) {
        val phase = activity.javaClass.getDeclaredField("catalogPhase").apply { isAccessible = true }
        val phases = checkNotNull(phase.type.enumConstants).associateBy { (it as Enum<*>).name }
        val refresh = activity.javaClass.getDeclaredMethod("refreshTiles").apply { isAccessible = true }
        onMain(test) {
            val original = phase.get(activity)
            val count = catalog.count
            val firstId = catalog.adapter.getItemId(0)
            try {
                phase.set(activity, phases.getValue("FAILED"))
                refresh.invoke(activity)
                val retry = catalog.count - 1
                check(retry == count && catalog.adapter.isEnabled(retry))
                val retryId = catalog.adapter.getItemId(retry)
                phase.set(activity, phases.getValue("LOADING"))
                refresh.invoke(activity)
                check(catalog.count == count + 1 && !catalog.adapter.isEnabled(retry))
                check(catalog.adapter.getItemId(0) == firstId && catalog.adapter.getItemId(retry) == retryId)
            } finally {
                phase.set(activity, original)
                refresh.invoke(activity)
            }
        }
        result.putBoolean("retryStaysInPlaceWhileLoading", true)
    }

    private fun checkEmptyDockTouchMenu(activity: Activity, catalog: GridView, position: Int, parent: Int) {
        check(!(field(activity, "rail") as View).isShown)
        val drag = field(activity, "railDrag") as DesktopRailDrag
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 1f, 1f, 0)
        try {
            drag.handle(down) {}
            checkDockDialog(catalog, position, parent)
        } finally {
            down.recycle()
            drag.cancel()
        }
    }

    private fun checkDockDialog(catalog: GridView, position: Int, parent: Int) {
        val card = catalog.getChildAt(position - catalog.firstVisiblePosition)
        check(checkNotNull(catalog.onItemLongClickListener).onItemLongClick(catalog, card, position,
            catalog.adapter.getItemId(position)))
        val pinBack = checkNotNull(DesktopHardwareUi.captureBack(parent))
        check(pinBack.modal && pinBack.dispatch())
        check(!DesktopHardwareUi.hasModal(parent))
    }

    private fun drawCatalog(test: Instrumentation, activity: Activity, fileName: String, focus: Rect? = null): Int {
        lateinit var frame: Bitmap
        onMain(test) {
            val decor = activity.window.decorView
            frame = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(frame))
        }
        try {
            File(test.targetContext.cacheDir, fileName).outputStream().use {
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            val strip = focus?.let(::Rect) ?: return 0
            if (!strip.intersect(0, 0, frame.width, frame.height)) return 0
            return (strip.left until strip.right).sumOf { x ->
                (strip.top until strip.bottom).count { y -> frame.getPixel(x, y) == InterfaceDesign.ACCENT }
            }
        } finally {
            frame.recycle()
        }
    }

    private fun verifyWirelessDashboard(test: Instrumentation, activity: Activity, service: IDexUserService,
        parent: Int, ui: UiAutomation, delivery: DesktopVideoDelivery, result: Bundle) {
        val context = test.targetContext
        await { field(activity, "dashboard") == true && field(activity, "panelPlaced") == true && field(activity, "profileExposed") == true }
        await { shell(ui, "run-as com.newera.app.test cat files/panel-ready.txt").startsWith("ready display=") }
        val settings = checkNotNull(context.packageManager.getLaunchIntentForPackage("com.android.settings")?.component)
        fun command(name: String) {
            context.sendBroadcast(Intent("com.newera.app.test.PANEL_COMMAND").setPackage("com.newera.app.test")
                .putExtra("command", name).putExtra("package", settings.packageName).putExtra("activity", settings.className))
            await { shell(ui, "run-as com.newera.app.test cat files/panel-command.txt") == "$name accepted=true" }
        }
        command("layout")
        await { (fieldOrNull(activity, "dockHeightPx") as? Int)?.let { it > 0 } == true }
        delivery.writeCompleted(Ch.VIDEO, Msg.VIDEO_HEARTBEAT, 0, SystemClock.elapsedRealtime())
        command("phone")
        await { fieldOrNull(activity, "phoneConfirmation")?.let { it as AlertDialog }?.isShowing == true }
        val dialog = field(activity, "phoneConfirmation") as AlertDialog
        var staleDialogBack: DesktopHardwareUi.BackTarget? = null
        onMain(test) {
            staleDialogBack = DesktopHardwareUi.captureBack(parent)
            check(DesktopHardwareUi.hasModal(parent))
            check(!DesktopHardwareUi.hasModal(parent + 1000))
            if (Build.VERSION.SDK_INT == 33) check(activity.window.attributes.flags and
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0) { "Modal did not acquire parent focus" }
            val cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            val yes = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            check(yes.requestFocusFromTouch())
            check(DesktopHardwareUi.rotate(parent, -1))
            check(cancel.hasFocus()) { "Reverse rotary did not reach the dialog Cancel button" }
            check(DesktopHardwareUi.key(parent, KeyEvent.KEYCODE_DPAD_RIGHT))
            check(yes.hasFocus()) { "DPAD did not move within the owned dialog" }
            check(DesktopHardwareUi.rotate(parent, -1))
            check(cancel.hasFocus())
            check(DesktopHardwareUi.key(parent, KeyEvent.KEYCODE_DPAD_CENTER))
        }
        await { !dialog.isShowing }
        if (Build.VERSION.SDK_INT == 33) {
            await { activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0 }
            result.putBoolean("modalFocusRestoredToChild", true)
        }
        check(PhoneScreenIdleController.phoneCurtainVisible() == false) { "Cancel changed the phone panel" }
        result.putBoolean("modalRotaryDpadOkCancel", true)
        // A fresh external Binder request opens another real modal. Back is routed by the
        // service into the parent, not locally consumed/reset and not sent to the provider child.
        shell(ui, "run-as com.newera.app.test rm -f files/panel-command.txt")
        delivery.writeCompleted(Ch.VIDEO, Msg.VIDEO_HEARTBEAT, 0, SystemClock.elapsedRealtime())
        command("phone")
        await { fieldOrNull(activity, "phoneConfirmation")?.let { it as AlertDialog }?.isShowing == true }
        val backDialog = field(activity, "phoneConfirmation") as AlertDialog
        // Global focus is not per-display readiness. Observe this exact owned View's draw,
        // then leave traversal before sending one Back; no input-channel title assumptions.
        val drawn = CountDownLatch(1)
        onMain(test) {
            val decor = checkNotNull(backDialog.window).decorView
            check(decor.display.displayId == parent)
            lateinit var listener: android.view.ViewTreeObserver.OnDrawListener
            listener = android.view.ViewTreeObserver.OnDrawListener {
                decor.post {
                    if (decor.viewTreeObserver.isAlive) decor.viewTreeObserver.removeOnDrawListener(listener)
                    drawn.countDown()
                }
            }
            decor.viewTreeObserver.addOnDrawListener(listener)
            decor.invalidate()
        }
        check(drawn.await(6, TimeUnit.SECONDS)) { "Owned dialog did not draw" }
        context.getExternalFilesDir(null)!!.resolve("modal-input.txt").writeText(shell(ui, "dumpsys input"))
        onMain(test) {
            val decor = checkNotNull(backDialog.window).decorView
            check(DesktopHardwareUi.hasModal(parent))
            check(decor.isShown && decor.isLaidOut && decor.width > 0 && decor.height > 0)
            result.putBoolean("modalOwnViewDrawn", true)
            result.putBoolean("modalHasGlobalWindowFocus", decor.hasWindowFocus())
        }
        service.resetHardwareInput() // Mirrors the preceding locally consumed rotary/OK command.
        check(!service.routeHostBack(parent + 1000, true))
        check(backDialog.isShowing) { "Stale parent unexpectedly received Back" }
        var modalBack: DesktopHardwareUi.BackTarget? = null
        onMain(test) {
            check(!checkNotNull(staleDialogBack).dispatch()) { "Old modal callback reached a replacement dialog" }
            modalBack = DesktopHardwareUi.captureBack(parent)
        }
        val actualModalBack = checkNotNull(modalBack)
        check(actualModalBack.modal && service.routeHostBack(parent, actualModalBack.modal))
        onMain(test) { check(actualModalBack.dispatch()) }
        await { !backDialog.isShowing }
        result.putBoolean("staleModalBackRejected", true)
        if (Build.VERSION.SDK_INT == 33) await { activity.window.attributes.flags and
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0 }
        onMain(test) { check(!DesktopHardwareUi.hasModal(parent)) }
        result.putBoolean("modalBackClosesOwnedDialog", true)
        result.putBoolean("wirelessRealProviderPanelConfirmation", true)
        command("launch")
        await {
            @Suppress("DEPRECATION")
            context.getSystemService(ActivityManager::class.java).getRunningTasks(100).any {
                FrameworkTaskIdentityReader.read(it)?.displayId?.let { id -> id > 0 && id != parent } == true &&
                    it.topActivity?.packageName == settings.packageName
            } && field(activity, "targetVisible") == true && !(field(activity, "menu") as View).isShown
        }
        result.putBoolean("wirelessRealProviderLaunchesSettingsChild", true)
        service.showDesktop()
        await { field(activity, "targetVisible") == false && field(activity, "profileExposed") == true }
        result.putString("scope", "Real external UID/Binder, dashboard task and confirmation; transport readiness simulated, no RF or power operation")
    }

    private fun setBridgeAlive(value: Boolean) {
        BridgeService::class.java.getDeclaredField("alive").apply { isAccessible = true }.setBoolean(null, value)
    }
    private fun onMain(test: Instrumentation, action: () -> Unit) {
        var failure: Throwable? = null
        test.runOnMainSync { failure = runCatching(action).exceptionOrNull() }
        failure?.let { throw it }
    }
    private fun field(owner: Any, name: String): Any = checkNotNull(fieldOrNull(owner, name))
    private fun fieldOrNull(owner: Any, name: String): Any? = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner)
    private fun shell(ui: UiAutomation, command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { String(it.readBytes()).trim() }
    private fun findGrid(view: View): GridView? {
        if (view is GridView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findGrid(view.getChildAt(i))?.let { return it }
        return null
    }
    private fun await(timeout: Long = 10_000, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeout
        while (!condition()) { check(SystemClock.elapsedRealtime() < end) { "Timed out waiting for catalog input" }; SystemClock.sleep(40) }
    }
}
