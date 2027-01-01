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
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.ScrollView
import android.widget.CompoundButton
import android.widget.TextView
import com.headswap.desk.R
import com.headswap.desk.aa.AaPrefs
import com.headswap.desk.dex.*
import com.headswap.desk.embed.EmbeddedSessionRegistry
import com.headswap.desk.shared.DesktopRenderPolicy
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Read the actual view tree on a disposable emulator. No updater or system installer is invoked. */
internal object DesktopSettingsProbe {
    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Emulator only" }
            val context = test.targetContext
            onUi(test) {
                for ((width, scale) in listOf(320 to 1.3f, 360 to 1.8f)) checkLayout(context, width, scale)
            }
            result.putString("layouts", "320dp/1.3 and 360dp/1.8")
            checkReceiverCalibration(context)
            checkMapBuffers()
            result.putString("appBuffers", "screen 160 DPI; selected app buffer 320 DPI at 2x for create and resize")
            checkSettings(test)
            result.putString("settings", "grouped settings with English labels, actual permission rows, video/audio/phone/HUD choices and Back/recreation")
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
            check(first.own() == 1500)
            check(selection.route == "USB" && store.all.values.none { it is String && it.contains("Example") }) { "The name of a head unit is kept for the page" }
            val second = com.headswap.desk.link.ReceiverAudioCalibration(context, "tcp6")
            second.identify("Example", "A"); check(second.own() == null)
            second.identify("Example", "B"); check(second.own() == null)
            first.identify("Example", "A"); check(first.own() == 1500)
            com.headswap.desk.link.ReceiverAudioCalibration.set(context, selection, -500); check(first.own() == -500)
            com.headswap.desk.link.ReceiverAudioCalibration.set(context, selection, null); check(first.own() == null)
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
                160, mapOf("example.reader" to com.headswap.desk.desktop.AppScale.FINER))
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
        val rows = ui.card(root, "Instrument cluster", "Only cars whose instrument cluster asks for navigation show these.").rows
        val longLabel = "Navigation prompts on the instrument cluster"
        val toggle = ui.toggle(rows, longLabel, false, "The next turn and its distance") {}
        val choice = ui.choice(rows, "How to turn the phone screen off") {}
        choice.summary("A black page of NewEra, which has to stay open")
        val navigation = ui.navigation(rows, "Notifications of your apps", "Opens Android's settings") {}
        val next = ui.button(root, "Continue", DesktopSetupViews.Emphasis.PRIMARY) {}
        root.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(widthDp), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val copy = toggle.row.getChildAt(0)
        check((copy as ViewGroup).getChildAt(0).let { (it as TextView).lineCount >= 2 } && copy.right <= toggle.control.left)
        check(toggle.control.width >= ui.dp(48) && toggle.control.height >= ui.dp(48))
        check(toggle.control.right <= toggle.row.width)
        check(toggle.control.contentDescription == "$longLabel. The next turn and its distance")
        for (row in listOf(toggle.row, choice.view, navigation.view)) check(row.height >= ui.dp(60))
        for (row in listOf(choice.view, navigation.view)) check(row.isClickable && row.isFocusable)
        check(choice.view.top >= toggle.row.bottom && navigation.view.top >= choice.view.bottom)
        check(next.height >= ui.dp(48))
        for (text in root.nodes().filterIsInstance<TextView>().filter { it !is CompoundButton && it.isShownIn(root) }) {
            val layout = checkNotNull(text.layout)
            check(layout.getLineEnd(layout.lineCount - 1) == text.text.length) { text.text }
            check(layout.getEllipsisCount(layout.lineCount - 1) == 0) { text.text }
        }
        toggle.row.performClick()
        check(toggle.control.isChecked)
        toggle.setEnabled(false)
        toggle.row.performClick()
        check(toggle.control.isChecked) { "A row that is not available must not change" }
    }

    private fun View.isShownIn(root: View): Boolean {
        var view: View? = this
        while (view != null && view !== root) { if (view.visibility != View.VISIBLE) return false; view = view.parent as? View }
        return true
    }

    /** The removed component updater and inactive notification shade are not valid UI targets. */
    private fun checkSettings(test: Instrumentation) {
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
        val oldScales = prefs.appScales
        val oldStep = prefs.initialSetupStep
        val oldReviewed = prefs.initialSetupReviewed
        val oldCars = AaPrefs(context).cars
        val oldHeadUnit = AaPrefs(context).lastHeadUnit
        val oldResolution = prefs.desktopResolution
        var activity: Activity? = null
        try {
            AaPrefs(context).cars = com.headswap.desk.aa.CarChoices()
            AaPrefs(context).lastHeadUnit = com.headswap.desk.aa.HeadUnitId("21050015", System.currentTimeMillis())
            prefs.desktopResolution = com.headswap.desk.aa.DesktopResolution.AUTO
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

            onUi(test) {
                root.navigation("Settings").performClick()
            }
            test.waitForIdleSync()
            onUi(test) { checkIndex(root) }
            saveScreenshot(test, "newera-settings-index.png")

            onUi(test) {
                root.navigation("Your car").performClick()
                check(root.nodes().any { it.isShown && it is TextView && it.text.toString() == "Head unit recognised" })
                check(root.nodes().none { it.isShown && it is TextView && it.text.contains("Toyota") })
                check(root.nodes().any { it.isShown && it.contentDescription == "Picture" && it.stateDescription == "1920 × 720" })
            }
            test.waitForIdleSync()
            saveScreenshot(test, "newera-settings-car.png")
            onUi(test) {
                root.nodes().filterIsInstance<Button>().first { it.isShown && it.text.toString() == "Choose your car" }.performClick()
                val list = android.view.inspector.WindowInspector.getGlobalWindowViews().last()
                list.nodes().first { it.contentDescription == "Mazda CX-50. 1920 × 720" }.performClick()
                check(AaPrefs(context).cars.of("21050015").car == com.headswap.desk.aa.CarPreset.MAZDA_CX50)
                check(root.nodes().any { it.isShown && it is TextView && it.text.toString() == "Mazda CX-50" })
                root.navigation("Back").performClick()
                root.navigation("Picture").performClick()
                for (name in listOf("Resolution", "Interface size (DPI)", "Video quality"))
                    check(!root.navigation(name).stateDescription.isNullOrBlank())
                check(root.navigation("Interface size (DPI)").stateDescription!!.endsWith("128 DPI")) { "Size of a 1920 × 720 screen: ${root.navigation("Interface size (DPI)").stateDescription}" }
                root.navigation("Video quality").performClick()
                val dialog = android.view.inspector.WindowInspector.getGlobalWindowViews().last { view ->
                    view.nodes().any { it.isShown && it.contentDescription == "Cancel" }
                }
                dialog.nodes().first { it.contentDescription == "Cancel" }.performClick()
            }
            test.waitForIdleSync()
            checkDpiPage(test, root, prefs)
            checkLivePicture(test, root, prefs)
            onUi(test) {
                root.navigation("Back").performClick()
                root.navigation("Sound").performClick()
                val music = root.toggle("Resume music")
                if (music.isEnabled) {
                    val before = prefs.autoMusicPlayback
                    music.performClick(); check(prefs.autoMusicPlayback != before)
                    music.performClick(); check(prefs.autoMusicPlayback == before)
                }
                val audio = root.toggle("Play in the car")
                if (audio.isEnabled) {
                    val before = prefs.usbPlaybackAudio
                    audio.performClick(); check(prefs.usbPlaybackAudio != before)
                    audio.performClick(); check(prefs.usbPlaybackAudio == before)
                }
                root.navigation("Back").performClick()
                root.navigation("Phone screen").performClick()
                val panel = root.toggle("Turn off while connected")
                if (panel.isEnabled && panel.isChecked) {
                    panel.performClick()
                    check(!prefs.desktopPanelControl && root.nodes().none { it.isShown && it.contentDescription == "How" })
                    panel.performClick()
                    check(prefs.desktopPanelControl && root.navigation("How").isEnabled)
                }
                root.navigation("Back").performClick()
                root.navigation("Instrument cluster").performClick()
                val street = root.toggle("Street names")
                val before = AaPrefs(context).metaNaviStreetNames
                street.performClick(); check(AaPrefs(context).metaNaviStreetNames != before)
                street.performClick(); check(AaPrefs(context).metaNaviStreetNames == before)
            }
            test.waitForIdleSync()
            saveScreenshot(test, "newera-settings-hud.png")
            onUi(test) {
                root.navigation("Back").performClick()
                root.navigation("Permissions").performClick()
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
                check(root.navigation("Method").isShown)
                root.navigation("Back").performClick()
                root.navigation("Updates").performClick()
                check(root.nodes().any { it.isShown && it is android.widget.Button && it.text.toString() == "Check for updates" })
                root.navigation("Back").performClick()
                root.navigation("Help").performClick()
                check(root.navigation("Run setup again").isShown)
            }
            checkOnboarding(test, root)
            onUi(test) { root.navigation("Back").performClick() }
            prefs.desktopResolution = com.headswap.desk.aa.DesktopResolution.R800_480
            prefs.desktopDensity = 300
            prefs.autoMusicPlayback = false
            val restored = test.addMonitor(DexSetupActivity::class.java.name, null, false)
            try {
                onUi(test) {
                    root.navigation("Restore default settings").performClick()
                    val question = android.view.inspector.WindowInspector.getGlobalWindowViews().last { view ->
                        view.nodes().any { it.isShown && it is Button && it.text.toString() == "Restore" }
                    }
                    check(prefs.desktopDensity == 300) { "Restored without an answer" }
                    question.nodes().first { it is Button && it.text.toString() == "Restore" }.performClick()
                }
                activity = checkNotNull(test.waitForMonitorWithTimeout(restored, 6_000)) { "The page did not start again" }
                root = checkNotNull(activity).window.decorView
                awaitVisibleWindow(test, root)
            } finally { test.removeMonitor(restored) }
            check(prefs.desktopResolution == com.headswap.desk.aa.DesktopResolution.AUTO && prefs.desktopDensity == 0 && prefs.autoMusicPlayback)
            check(prefs.initialSetupCompleted && AaPrefs(context).cars.of("21050015").car == com.headswap.desk.aa.CarPreset.MAZDA_CX50) { "More than the settings went back" }
            onUi(test) {
                checkIndex(root)
                root.navigation("Back").performClick()
                check(root.navigation("Settings").isShown)
            }
        } finally {
            onUi(test) { activity?.finish() }
            AaPrefs(context).cars = oldCars
            AaPrefs(context).lastHeadUnit = oldHeadUnit
            prefs.desktopResolution = oldResolution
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
            prefs.appScales = oldScales
            prefs.initialSetupStep = oldStep
            prefs.initialSetupReviewed = oldReviewed
        }
    }

    /** While the car shows a picture, another size reaches the connection at once, and goes back unless it is kept. */
    private fun checkLivePicture(test: Instrumentation, root: View, prefs: DexPrefs) {
        val sizes = java.util.concurrent.CopyOnWriteArrayList<com.headswap.desk.aa.DesktopResolution>()
        val bitrate = prefs.desktopBitrateMbps
        var quality = 0
        val connection = object : com.headswap.desk.link.LivePicture.Target {
            override val takesSize = true
            override fun takeSize(selection: com.headswap.desk.aa.DesktopVideoSelection) { sizes += selection.resolution }
            override fun takeQuality(bps: Int) { quality = bps }
        }
        val sheets = { android.view.inspector.WindowInspector.getGlobalWindowViews() }
        fun press(words: String) { sheets().last().nodes().first { it is Button && it.isShown && it.text.toString() == words }.performClick() }
        /** The options of a row say their name first. */
        fun choose(row: String, option: String) {
            check(root.navigation(row).isEnabled) { "$row cannot be changed while the car is connected" }
            root.navigation(row).performClick()
            sheets().last().nodes().first { it.contentDescription?.startsWith(option) == true }.performClick()
        }
        val wide = com.headswap.desk.aa.DesktopResolution.R1600_900
        val automatic = com.headswap.desk.aa.DesktopResolution.AUTO
        try {
            com.headswap.desk.CarLifeState.videoMode = com.headswap.desk.aa.NativeDesktopGeometry(1920, 720)
            com.headswap.desk.CarLifeState.running = true
            com.headswap.desk.link.LivePicture.attach(connection)
            onUi(test) {
                DexSetupActivity::class.java.getDeclaredMethod("renderAccessControls").apply { isAccessible = true }.invoke(root.activity())
                choose("Resolution", wide.title)
                check(prefs.desktopResolution == wide && sizes == listOf(wide)) { "Not at once: ${prefs.desktopResolution}, $sizes" }
                check(com.headswap.desk.link.LivePicture.onTrial) { "A size that nobody has seen is kept" }
                press("Change back")
                check(prefs.desktopResolution == automatic && sizes == listOf(wide, automatic)) { "Not back: ${prefs.desktopResolution}, $sizes" }
            }
            test.waitForIdleSync()
            onUi(test) { choose("Resolution", wide.title); press("Yes, keep it") }
            check(prefs.desktopResolution == wide && !com.headswap.desk.link.LivePicture.onTrial)
            test.waitForIdleSync()
            onUi(test) { choose("Video quality", com.headswap.desk.aa.PictureQuality.SMOOTH.title) }
            check(quality == prefs.desktopBitrateMbps * 1_000_000 && prefs.desktopBitrateMbps != bitrate) { "The quality did not change at once: $quality" }
        } finally {
            com.headswap.desk.link.LivePicture.detach(connection)
            com.headswap.desk.CarLifeState.running = false
            com.headswap.desk.CarLifeState.videoMode = null
            prefs.desktopResolution = automatic
            prefs.desktopBitrateMbps = bitrate
            onUi(test) { DexSetupActivity::class.java.getDeclaredMethod("renderAccessControls").apply { isAccessible = true }.invoke(root.activity()) }
        }
    }

    private fun View.activity(): Activity {
        var context = (this as ViewGroup).getChildAt(0).context
        while (context !is Activity) context = (context as android.content.ContextWrapper).baseContext
        return context
    }

    private fun checkDpiPage(test: Instrumentation, root: View, prefs: DexPrefs) {
        val monitor = test.addMonitor(DpiCorrectionActivity::class.java.name, null, false)
        val page = try {
            onUi(test) { root.navigation("App scaling").performClick() }
            checkNotNull(test.waitForMonitorWithTimeout(monitor, 5_000))
        } finally { test.removeMonitor(monitor) }
        try {
            awaitVisibleWindow(test, page.window.decorView)
            onUi(test) {
                check(page.window.decorView.navigation("Add app").isShown)
            }
        } finally { onUi(test) { page.finish() }; awaitVisibleWindow(test, root) }
    }

    private fun checkOnboarding(test: Instrumentation, root: View) {
        val wizardMonitor = test.addMonitor(DesktopOnboardingActivity::class.java.name, null, false)
        var wizard: Activity? = null
        try {
            onUi(test) { root.navigation("Run setup again").performClick() }
            wizard = checkNotNull(test.waitForMonitorWithTimeout(wizardMonitor, 5_000))
            val view = checkNotNull(wizard).window.decorView
            awaitVisibleWindow(test, view)
            onUi(test) {
                check(view.nodes().filterIsInstance<Button>().any { it.isShown && it.text == "Continue" })
                view.nodes().filterIsInstance<Button>().first { it.isShown && it.text == "Later" }.performClick()
            }
            awaitVisibleWindow(test, root)
        } finally { test.removeMonitor(wizardMonitor); onUi(test) { wizard?.finish() } }
    }

    private fun checkIndex(root: View) {
        for (name in listOf("Activation", "Permissions", "Your car", "Picture", "Sound", "Phone screen", "Instrument cluster", "Updates", "Help"))
            check(root.navigation(name).isShown)
        check(root.nodes().filterIsInstance<CompoundButton>().none { it.isShown })
        check(root.nodes().none { it.isShown && it.contentDescription == "Show notification shade" })
    }

    private fun checkPermissions(root: View) {
        for (label in listOf("Desktop access", "NewEra notifications", "Notification access", "Unrestricted battery")) {
            val row = root.navigation(label)
            val info = row.createAccessibilityNodeInfo()
            try {
                check(info.className.toString() == Button::class.java.name && info.isClickable && !info.isCheckable)
                check(!info.stateDescription.isNullOrBlank())
            } finally { info.recycle() }
            check(row.nodes().none { it is CompoundButton })
        }
    }

    private fun saveScreenshot(test: Instrumentation, name: String) {
        val bitmap = checkNotNull(test.uiAutomation.takeScreenshot())
        try {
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
    private fun View.toggle(label: String) = nodes().filterIsInstance<CompoundButton>().first {
        it.isShown && it.contentDescription?.toString()?.let { spoken -> spoken == label || spoken.startsWith("$label. ") } == true
    }
    private fun onUi(test: Instrumentation, run: () -> Unit) {
        var failure: Throwable? = null
        test.runOnMainSync { failure = runCatching(run).exceptionOrNull() }
        failure?.let { throw it }
    }
}
