package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.Binder
import android.os.IBinder
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.headswap.desk.R
import com.headswap.desk.aa.AaPrefs
import com.headswap.desk.dex.*
import com.headswap.desk.embed.EmbeddedSessionRegistry
import com.headswap.desk.link.car.CarLifeConnectionMode
import com.headswap.desk.link.car.WirelessCarLife
import com.headswap.desk.link.car.WirelessPrefs
import com.headswap.desk.link.car.WirelessSetupActivity
import com.headswap.desk.reserve.AdIntegrity
import com.headswap.desk.reserve.ReserveCard
import com.headswap.desk.reserve.ReservePolicy
import com.headswap.desk.reserve.ReserveTestAds
import com.headswap.desk.shared.DesktopRenderPolicy
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Read the actual view tree on a disposable emulator. No updater or system installer is invoked. */
internal object DesktopSettingsProbe {
    @JvmStatic @JvmOverloads fun run(test: Instrumentation, homeOnly: Boolean = false) {
        val result = Bundle()
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Emulator only" }
            if (homeOnly) {
                checkSettings(test, homeOnly = true)
                result.putBoolean("connectionOptionsBeforeReserve", true)
                result.putBoolean("connectionOptionsExpandAndCollapse", true)
                result.putBoolean("transportFailureOffersSupportAndCopy", true)
                result.putBoolean("technicalReportExpandsOnDemand", true)
                result.putBoolean("englishOnlyResources", true)
                result.putBoolean("reserveMeterShowsTestBalance", true)
                test.finish(Activity.RESULT_OK, result)
                return
            }
            val context = test.targetContext
            onUi(test) {
                for ((width, scale) in listOf(320 to 1.3f, 360 to 1.8f)) checkLayout(context, width, scale)
            }
            result.putString("layouts", "320dp/1.3 and 360dp/1.8")
            checkReceiverCalibration(context)
            checkMapBuffers()
            result.putString("appBuffers", "screen 160 DPI; selected app buffer 320 DPI at 2x for create and resize")
            checkSettings(test)
            checkWirelessPrimaryAction(test)
            result.putBoolean("wirelessHasOnePermissionOrConnectAction", true)
            result.putString("settings", "grouped settings with English labels, actual permission rows, video/audio/phone/HUD choices, Back/recreation and Reserve safety UI")
            result.putString("screenshots", "cache/newera-settings-index.png, cache/newera-settings-hud.png")
            test.finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("error", android.util.Log.getStackTraceString(error))
            test.finish(Activity.RESULT_CANCELED, result)
        }
    }

    private fun checkReceiverCalibration(context: Context) {
        val store = context.getSharedPreferences("desktop_receiver_audio_v1", Context.MODE_PRIVATE)
        val saved = store.all
        try {
            val first = com.headswap.desk.link.ReceiverAudioCalibration(context, "usb-aoa")
            first.identify("Example", "A")
            val selection = checkNotNull(com.headswap.desk.link.ReceiverAudioCalibration.selected(context))
            com.headswap.desk.link.ReceiverAudioCalibration.set(context, selection, 1500)
            check(first.milliseconds() == 1500)
            val second = com.headswap.desk.link.ReceiverAudioCalibration(context, "tcp6")
            second.identify("Example", "A"); check(second.milliseconds() == 0)
            second.identify("Example", "B"); check(second.milliseconds() == 0)
            first.identify("Example", "A"); check(first.milliseconds() == 1500)
        } finally {
            val e = store.edit().clear()
            saved.forEach { (k, v) -> when (v) { is String -> e.putString(k, v); is Int -> e.putInt(k, v) } }
            check(e.commit())
        }
    }

    private fun checkMapBuffers() {
        val uid = android.os.Process.myUid()
        val worker = Executors.newSingleThreadExecutor()
        val texture = SurfaceTexture(false)
        val surface = Surface(texture)
        val owner = Any()
        val sampled = mutableListOf<List<Int>>()
        val producer = object : IDexUserService.Default() {
            private val binder = Binder()
            override fun asBinder(): IBinder = binder
            override fun createChildDisplay(s: Surface, token: IBinder, w: Int, h: Int, dpi: Int): Int {
                sampled.add(listOf(w, h, dpi)); return 43
            }
            override fun createFullscreenChildDisplay(s: Surface, token: IBinder, w: Int, h: Int, dpi: Int): Int =
                createChildDisplay(s, token, w, h, dpi)
            override fun resizeChildDisplay(token: IBinder, w: Int, h: Int, dpi: Int) { sampled.add(listOf(w, h, dpi)) }
        }
        try {
            EmbeddedSessionRegistry.activate(owner, producer, 42, worker, DesktopModePolicy.DRIVEDECK,
                160, true, setOf("example.reader"))
            val policy = EmbeddedSessionRegistry.renderConfig(42, false, "example.reader")
            for (fullscreen in listOf(false, true)) {
                sampled.clear()
                fun buffer(w: Int, h: Int) = DesktopRenderPolicy.geometry(w, h, policy[0], policy[1] == 1)
                val start = buffer(576, 684)
                val handle = EmbeddedSessionRegistry.create(uid, surface, Binder(), 42, start[0], start[1], start[2],
                    fullscreen = fullscreen)
                try {
                    val resized = buffer(640, 480)
                    EmbeddedSessionRegistry.resize(uid, handle, resized[0], resized[1], resized[2])
                    check(sampled == listOf(listOf(1152, 1368, 320), listOf(1280, 960, 320)))
                } finally { EmbeddedSessionRegistry.release(uid, handle) }
            }
        } finally {
            EmbeddedSessionRegistry.deactivate(owner)
            texture.release()
            surface.release()
            worker.shutdownNow()
        }
    }

    private fun checkLayout(context: Context, widthDp: Int, fontScale: Float) {
        val config = Configuration(context.resources.configuration).apply { this.fontScale = fontScale }
        val ui = DesktopSetupViews(ContextThemeWrapper(context.createConfigurationContext(config), R.style.Theme_Headswap_Dex))
        val root = ui.column().apply { setPadding(ui.dp(16), 0, ui.dp(16), 0) }
        val card = ui.section(root)
        val longLabel = "Подсказки навигации на приборной панели и HUD"
        val toggle = ui.toggle(card, longLabel, false) {}
        val toggleHelp = ui.help(toggle.row, longLabel) { "Справка о подсказках" }
        val first = ui.button(card, "Способ отключения: Затемнять экран ▾") {}
        val firstHelp = ui.help(first, "Способ отключения экрана телефона") { "Справка о гашении" }
        val next = ui.button(card, "Настройка уведомлений приложений") {}
        val navigation = ui.navigation(card, "Приборная панель и HUD", "Повороты, расстояние и данные воспроизводимой музыки") {}
        root.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(widthDp), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val label = toggle.row.getChildAt(0) as TextView
        check(label.lineCount >= 2 && label.right <= toggle.control.left)
        check(toggle.control.width >= ui.dp(48) && toggle.control.height >= ui.dp(48))
        check(toggle.control.right <= toggle.row.width && toggle.control.contentDescription == longLabel)
        check(firstHelp.view.top > toggleHelp.view.bottom && next.top > firstHelp.view.bottom)
        check(navigation.view.top > next.bottom && navigation.view.height >= ui.dp(64))
        check(navigation.view.isClickable && navigation.view.isFocusable)
        for (help in listOf(toggleHelp, firstHelp)) {
            check(help.info.width >= ui.dp(48) && help.info.height >= ui.dp(48))
            check(help.info.left >= help.view.getChildAt(0).right && help.info.right <= help.view.width)
            check(help.info.isFocusable && help.info.isClickable && !help.info.contentDescription.isNullOrBlank())
        }
        for (text in listOf(label, first, next, toggleHelp.info, firstHelp.info) + navigation.view.nodes().filterIsInstance<TextView>().toList()) {
            val layout = checkNotNull(text.layout)
            check(layout.getLineEnd(layout.lineCount - 1) == text.text.length)
            check(layout.getEllipsisCount(layout.lineCount - 1) == 0)
        }
        toggle.row.performClick()
        check(toggle.control.isChecked)
        toggle.setEnabled(false)
        first.isEnabled = false
        check(toggleHelp.info.isEnabled && firstHelp.info.isEnabled)
    }

    /** The removed component updater and inactive notification shade are not valid UI targets. */
    private fun checkSettings(test: Instrumentation, homeOnly: Boolean = false) {
        val context = test.targetContext
        val prefs = DexPrefs(context)
        val oldMode = prefs.desktopMode
        val oldActivation = prefs.activationMethod
        val oldSetup = prefs.initialSetupCompleted
        val oldProgress = prefs.initialSetupInProgress
        val oldAuto = prefs.initialSetupAutoPending
        val oldPanel = prefs.desktopPanelControl
        val oldMusic = prefs.autoMusicPlayback
        val oldAudio = prefs.usbPlaybackAudio
        val oldNav = AaPrefs(context).metaNavi
        val oldStreet = AaPrefs(context).metaNaviStreetNames
        val oldDpi = prefs.compactMapSymbols
        val oldPackages = prefs.dpiCorrectionPackages
        val oldStep = prefs.initialSetupStep
        val oldReviewed = prefs.initialSetupReviewed
        var activity: Activity? = null
        try {
            prefs.desktopMode = DesktopModePolicy.ANDROID_DESKTOP
            prefs.activationMethod = ActivationMethod.WIFI
            prefs.initialSetupCompleted = true
            prefs.initialSetupInProgress = false
            prefs.initialSetupAutoPending = false
            prefs.desktopPanelControl = true
            activity = test.startActivitySync(Intent(Intent.ACTION_MAIN)
                .setClass(context, DexSetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            var root = checkNotNull(activity).window.decorView
            awaitVisibleWindow(test, root)

            onUi(test) { checkHomeWorkflows(root) }
            test.waitForIdleSync()
            if (homeOnly) {
                saveScreenshot(test, root, "newera-phone-home-reviewed.png")
                checkReserveMeter(test, root)
                return
            }
            onUi(test) {
                check(root.navigation("Connection options").performClick())
                check(root.navigation("Settings").performClick())
            }
            test.waitForIdleSync()
            onUi(test) {
                checkIndex(root)
                val back = root.navigation("Back")
                val scroll = root.nodes().filterIsInstance<ScrollView>().first { it.isShown }
                val before = IntArray(2).also(back::getLocationInWindow)
                check(back !in scroll.nodes()) { "Settings Back must be outside the scrolling content" }
                scroll.scrollTo(0, scroll.getChildAt(0).height)
                check(IntArray(2).also(back::getLocationInWindow).contentEquals(before))
                scroll.scrollTo(0, 0)
            }
            saveScreenshot(test, root, "newera-settings-index.png")

            onUi(test) {
                root.navigation("Video and display").performClick()
                for (prefix in listOf("Resolution:", "Interface size:", "Video bitrate:"))
                    check(root.choice(prefix).isShown)
                val help = root.navigation("Help: Video bitrate")
                check(help.isEnabled)
                help.performClick()
                val dialog = android.view.inspector.WindowInspector.getGlobalWindowViews().last { view ->
                    view.nodes().filterIsInstance<Button>().any { it.isShown && it.text == "Got it" }
                }
                check(dialog.nodes().filterIsInstance<TextView>().any { it.text.toString().contains("upper limit") })
                dialog.nodes().filterIsInstance<Button>().first { it.text == "Got it" }.performClick()
            }
            test.waitForIdleSync()
            checkDpiPage(test, root, prefs)
            onUi(test) {
                root.navigation("Back").performClick()
                root.navigation("Audio").performClick()
                val music = root.toggle("Automatically resume music on connection")
                if (music.isEnabled) {
                    val before = prefs.autoMusicPlayback
                    music.performClick(); check(prefs.autoMusicPlayback != before)
                    music.performClick(); check(prefs.autoMusicPlayback == before)
                }
                val audio = root.toggle("Send audio over USB (CarLife)")
                if (audio.isEnabled) {
                    val before = prefs.usbPlaybackAudio
                    audio.performClick(); check(prefs.usbPlaybackAudio != before)
                    audio.performClick(); check(prefs.usbPlaybackAudio == before)
                }
                root.navigation("Back").performClick()
                root.navigation("Phone screen control").performClick()
                val panel = root.toggle("Phone display control")
                if (panel.isEnabled && panel.isChecked) {
                    panel.performClick()
                    check(!prefs.desktopPanelControl && !root.choice("Screen-off method:").isEnabled)
                    panel.performClick()
                    check(prefs.desktopPanelControl)
                }
                root.navigation("Back").performClick()
                root.navigation("Instrument cluster and HUD").performClick()
                val street = root.toggle("Show street name prompts")
                val before = AaPrefs(context).metaNaviStreetNames
                street.performClick(); check(AaPrefs(context).metaNaviStreetNames != before)
                street.performClick(); check(AaPrefs(context).metaNaviStreetNames == before)
            }
            test.waitForIdleSync()
            saveScreenshot(test, root, "newera-settings-hud.png")
            onUi(test) {
                root.navigation("Back").performClick()
                root.navigation("App permissions").performClick()
                checkPermissions(root)
            }
            test.waitForIdleSync()
            val recreate = test.addMonitor(DexSetupActivity::class.java.name, null, false)
            try {
                val previous = checkNotNull(activity)
                onUi(test) { previous.recreate() }
                activity = checkNotNull(test.waitForMonitorWithTimeout(recreate, 6_000))
                check(activity !== previous)
                root = checkNotNull(activity).window.decorView
                awaitVisibleWindow(test, root)
            } finally { test.removeMonitor(recreate) }
            onUi(test) {
                checkPermissions(root)
                root.navigation("Back").performClick()
                checkIndex(root)
                root.navigation("Activation").performClick()
                check(root.choice("Method:").isShown)
                root.navigation("Back").performClick()
                root.navigation("Updates").performClick()
                check(root.nodes().filterIsInstance<Button>().any { it.isShown && it.text == "Check for updates" })
                root.navigation("Back").performClick()
                root.navigation("Support and maintenance").performClick()
                check(root.nodes().filterIsInstance<Button>().any { it.isShown && it.text == "Run initial setup again" })
            }
            checkOnboarding(test, root)
            onUi(test) {
                root.navigation("Back").performClick()
                root.navigation("Back").performClick()
                check(root.navigation("Settings").isShown)
                check(root.navigation("Connection options").stateDescription.toString().contains("Expanded"))
                check(root.choice("Profile:").isShown)
            }
        } finally {
            onUi(test) { activity?.finish() }
            prefs.desktopMode = oldMode
            prefs.activationMethod = oldActivation
            prefs.initialSetupCompleted = oldSetup
            prefs.initialSetupInProgress = oldProgress
            prefs.initialSetupAutoPending = oldAuto
            prefs.desktopPanelControl = oldPanel
            prefs.autoMusicPlayback = oldMusic
            prefs.usbPlaybackAudio = oldAudio
            AaPrefs(context).metaNavi = oldNav
            AaPrefs(context).metaNaviStreetNames = oldStreet
            prefs.compactMapSymbols = oldDpi
            prefs.dpiCorrectionPackages = oldPackages
            prefs.initialSetupStep = oldStep
            prefs.initialSetupReviewed = oldReviewed
        }
    }

    private fun checkHomeWorkflows(root: View) {
        val reserve = root.nodes().filterIsInstance<ReserveCard>().first()
        val options = root.navigation("Connection options")
        fun top(view: View): Int = IntArray(2).also(view::getLocationInWindow)[1]
        check(top(options) < top(reserve)) { "Connection options should be before Drive Reserve" }
        check(options.stateDescription.toString().contains("Android Desktop"))
        check(options.stateDescription.toString().contains("Collapsed"))
        val profile = root.nodes().filterIsInstance<Button>().first {
            it.contentDescription?.toString()?.startsWith("Profile:") == true
        }
        val transport = root.nodes().filterIsInstance<Button>().first {
            it.contentDescription?.toString()?.startsWith("Connection:") == true
        }
        check(!profile.isShown && !transport.isShown)
        check(options.performClick())
        check(options.stateDescription.toString().contains("Expanded"))
        check(profile.isShown && transport.isShown)
        check(options.performClick() && !profile.isShown && !transport.isShown)
        if (root.nodes().filterIsInstance<Button>().any { it.isShown && it.text == "Activate NewEra" }) {
            check(root.nodes().none { it.isShown && (it as? TextView)?.text == "Tap Connect to start." })
        }
        check(root.nodes().none { it.isShown && (it as? TextView)?.text == "Allow restricted settings" })
        check(reserve.nodes().filterIsInstance<TextView>().any { it.text.toString().startsWith("Test reserve ·") })
        check(reserve.nodes().filterIsInstance<TextView>().none { "modules" in it.text.toString() })
        check(root.resources.configuration.locales[0].language == "en")
        check(root.layoutDirection == View.LAYOUT_DIRECTION_LTR)
        for (tag in listOf("ar", "ru")) {
            val requested = Configuration().apply { setLocale(Locale.forLanguageTag(tag)) }
            val resources = root.context.createConfigurationContext(requested).resources
            check(resources.getString(R.string.ux_ad_help) == "Ad help")
            check(resources.getString(R.string.action_stop) == "Stop")
        }

        val controller = reserve.javaClass.getDeclaredField("controller").apply { isAccessible = true }.get(reserve)
        val diagnostic = controller.javaClass.getDeclaredField("diagnostic").apply { isAccessible = true }
        val saved = diagnostic.get(controller)
        try {
            // Inject the same sanitized callback state as the device report, without making an ad request.
            diagnostic.set(controller, AdIntegrity.Diagnostic(AdIntegrity.Stage.LOAD_CALLBACK,
                AdIntegrity.Failure.TRANSPORT, AdIntegrity.Network.VALIDATED))
            reserve.refresh()
            check(reserve.nodes().filterIsInstance<Button>().any { it.isShown && it.text == "Retry video · +12h" })
            val help = reserve.nodes().filterIsInstance<Button>().first { it.isShown && it.text == "Ad help" }
            check(help.performClick())
            val dialog = android.view.inspector.WindowInspector.getGlobalWindowViews().last { window ->
                window.nodes().filterIsInstance<Button>().any { it.text == "Copy report" }
            }
            check(dialog.nodes().filterIsInstance<Button>().any { it.text == "Copy report & open support" })
            check(dialog.nodes().filterIsInstance<TextView>().any { it.text.toString().contains("The video request did not complete") })
            val details = dialog.navigation("Reward video diagnostics")
            val report = dialog.nodes().filterIsInstance<TextView>().first { it.text.toString().contains("Result: TRANSPORT") }
            check(!report.isShown && details.stateDescription.toString().contains("Collapsed"))
            check(details.performClick() && report.isShown)
            check(details.performClick() && !report.isShown)
            dialog.nodes().filterIsInstance<Button>().first { it.text == "Cancel" }.performClick()
        } finally {
            diagnostic.set(controller, saved)
            reserve.refresh()
        }
    }

    private fun checkReserveMeter(test: Instrumentation, root: View) {
        check(!ReserveTestAds.PRODUCTION_ENABLED)
        val context = test.targetContext
        val prefs = context.getSharedPreferences("drive_reserve_test_only", Context.MODE_PRIVATE)
        val saved = prefs.all
        val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)
        val reserve = root.nodes().filterIsInstance<ReserveCard>().first()
        try {
            onUi(test) {
                // Set a balance for this emulator capture without loading an ad.
                check(prefs.edit().putLong("seconds", 3 * ReservePolicy.REWARD_SECONDS)
                    .putLong("anchor", SystemClock.elapsedRealtime()).putInt("boot", boot).commit())
                reserve.refresh()
                val labels = reserve.nodes().filterIsInstance<TextView>()
                    .filter { it.isShown }.map { it.text.toString() }
                check(labels.any { it == "36:00:00" || it.startsWith("35:59:") })
                check(labels.any { it == "60% reserve capacity" || it == "59% reserve capacity" })
                check(context.getString(R.string.ux_reserve_test_active) in labels)
            }
            test.waitForIdleSync()
            saveScreenshot(test, reserve, "newera-drive-reserve-design-test.png")
        } finally {
            val restore = prefs.edit()
            for (key in listOf("seconds", "anchor", "boot")) {
                when (val value = saved[key]) {
                    is Long -> restore.putLong(key, value)
                    is Int -> restore.putInt(key, value)
                    else -> restore.remove(key)
                }
            }
            check(restore.commit())
            onUi(test) { reserve.refresh() }
        }
    }

    private fun checkDpiPage(test: Instrumentation, root: View, prefs: DexPrefs) {
        val monitor = test.addMonitor(DpiCorrectionActivity::class.java.name, null, false)
        val page = try {
            onUi(test) { root.nodes().filterIsInstance<Button>().first { it.isShown && it.text == "Fix app DPI" }.performClick() }
            checkNotNull(test.waitForMonitorWithTimeout(monitor, 5_000))
        } finally { test.removeMonitor(monitor) }
        try {
            awaitVisibleWindow(test, page.window.decorView)
            onUi(test) {
                val toggle = page.window.decorView.toggle("Enable DPI fix")
                val before = prefs.compactMapSymbols
                toggle.performClick(); check(prefs.compactMapSymbols != before)
                toggle.performClick(); check(prefs.compactMapSymbols == before)
                check(page.window.decorView.nodes().filterIsInstance<Button>().any { it.isShown && it.text == "Add app" })
            }
        } finally { onUi(test) { page.finish() }; awaitVisibleWindow(test, root) }
    }

    private fun checkWirelessPrimaryAction(test: Instrumentation) {
        val context = test.targetContext
        val prefs = WirelessPrefs(context)
        val previous = prefs.mode
        var page: Activity? = null
        try {
            prefs.mode = CarLifeConnectionMode.WIFI
            page = test.startActivitySync(Intent(context, WirelessSetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val root = page.window.decorView
            awaitVisibleWindow(test, root)
            onUi(test) {
                val actions = root.nodes().filterIsInstance<Button>().filter { it.isShown }.map { it.text.toString() }.toList()
                val expected = if (WirelessCarLife.missingPermissions(context).isEmpty()) "Connect over Wi-Fi"
                else "Allow connection permissions"
                check(actions.filter { it in listOf("Connect over Wi-Fi", "Allow connection permissions", "Open app permissions") } ==
                    listOf(expected))
            }
        } finally {
            onUi(test) { page?.finish() }
            prefs.mode = previous
        }
    }

    private fun checkOnboarding(test: Instrumentation, root: View) {
        val wizardMonitor = test.addMonitor(DesktopOnboardingActivity::class.java.name, null, false)
        var wizard: Activity? = null
        try {
            onUi(test) { root.nodes().filterIsInstance<Button>().first { it.isShown && it.text == "Run initial setup again" }.performClick() }
            wizard = checkNotNull(test.waitForMonitorWithTimeout(wizardMonitor, 5_000))
            val view = checkNotNull(wizard).window.decorView
            awaitVisibleWindow(test, view)
            onUi(test) {
                val next = view.nodes().filterIsInstance<Button>().first { it.isShown && it.text == "Continue to permissions" }
                next.performClick()
                check(view.navigation("NewEra notifications").isShown)
                check(view.nodes().none { it.isShown && it.contentDescription == "Install updates" })
                check(view.nodes().filterIsInstance<Button>().any { it.isShown && it.text == "Continue to activation" })
                view.nodes().filterIsInstance<Button>().first { it.isShown && it.text == "Close setup" }.performClick()
            }
            awaitVisibleWindow(test, root)
        } finally { test.removeMonitor(wizardMonitor); onUi(test) { wizard?.finish() } }
    }

    private fun checkIndex(root: View) {
        for (name in listOf("Activation", "App permissions", "Video and display", "Audio",
            "Phone screen control", "Instrument cluster and HUD", "Updates", "Support and maintenance"))
            check(root.navigation(name).isShown)
        check(root.nodes().filterIsInstance<Switch>().none { it.isShown })
        check(root.nodes().none { it.isShown && it.contentDescription == "Show notification shade" })
    }

    private fun checkPermissions(root: View) {
        for (label in listOf("Desktop access", "NewEra notifications", "Notification access", "Unrestricted battery usage")) {
            val row = root.navigation(label)
            val info = row.createAccessibilityNodeInfo()
            try {
                check(info.className.toString() == Button::class.java.name && info.isClickable && !info.isCheckable)
                check(!info.stateDescription.isNullOrBlank())
            } finally { info.recycle() }
            check(row.nodes().none { it is Switch })
        }
    }

    private fun saveScreenshot(test: Instrumentation, root: View, name: String) = onUi(test) {
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        try {
            root.draw(android.graphics.Canvas(bitmap))
            java.io.File(test.targetContext.cacheDir, name).outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }

    /** Main-thread idle alone does not guarantee a new window is visible. */
    private fun awaitVisibleWindow(test: Instrumentation, root: View) {
        val ready = CountDownLatch(1)
        fun checkReady() { if (root.isAttachedToWindow && root.isShown && root.hasWindowFocus()) ready.countDown() }
        val focus = ViewTreeObserver.OnWindowFocusChangeListener { checkReady() }
        val layout = ViewTreeObserver.OnGlobalLayoutListener { checkReady() }
        onUi(test) {
            root.viewTreeObserver.addOnWindowFocusChangeListener(focus)
            root.viewTreeObserver.addOnGlobalLayoutListener(layout)
            checkReady()
        }
        try { check(ready.await(5, TimeUnit.SECONDS)); test.waitForIdleSync() }
        finally {
            onUi(test) {
                root.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
                root.viewTreeObserver.removeOnGlobalLayoutListener(layout)
            }
        }
    }

    private fun View.nodes(): Sequence<View> = sequence {
        yield(this@nodes)
        if (this@nodes is ViewGroup) for (i in 0 until childCount) yieldAll(getChildAt(i).nodes())
    }
    private fun View.navigation(label: String) = nodes().first { it.isShown && it.isClickable && it.contentDescription == label }
    private fun View.choice(prefix: String) = nodes().filterIsInstance<Button>().first {
        it.isShown && it.contentDescription?.toString()?.startsWith(prefix) == true
    }
    private fun View.toggle(label: String) = nodes().filterIsInstance<Switch>().first { it.isShown && it.contentDescription == label }
    private fun onUi(test: Instrumentation, run: () -> Unit) {
        var failure: Throwable? = null
        test.runOnMainSync { failure = runCatching(run).exceptionOrNull() }
        failure?.let { throw it }
    }
}
