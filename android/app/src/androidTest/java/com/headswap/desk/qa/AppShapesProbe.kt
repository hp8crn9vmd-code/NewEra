package com.headswap.desk.qa

import android.app.Activity
import android.app.ActivityManager
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.Image
import android.media.ImageReader
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import com.headswap.desk.CarLifeState
import com.headswap.desk.component.DesktopComponents
import com.headswap.desk.desktop.AndroidDesktopActivity
import com.headswap.desk.desktop.DesktopAppCatalog
import com.headswap.desk.dex.*
import com.headswap.desk.embed.EmbeddedSessionRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Apps of every shape on a wide and on an upright car screen: each fills its window, a film takes the whole screen and
 * gives it back, Back on the first page leads to the list of apps, and after the drive an app turns on the phone as ever.
 */
internal object AppShapesProbe {
    private const val TEST = "com.newera.app.test"
    private val shapes = listOf("Free", "Upright", "UprightLate", "UprightFixed", "Wide", "Immersive")
    /** The picture is read in steps of this many pixels. */
    private const val STEP = 4

    private val always = listOf(DelegatedDesktopAccess.ADD_TRUSTED_DISPLAY, DelegatedDesktopAccess.INJECT_EVENTS,
        DelegatedDesktopAccess.REAL_GET_TASKS, DelegatedDesktopAccess.MEDIA_CONTENT_CONTROL, ShellDisplayIme.PERMISSION, "android.permission.DUMP")

    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        var ui: UiAutomation? = null
        var vdm: AutoCloseable? = null
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator required" }
            val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            ui = automation
            automation.adoptShellPermissionIdentity(*always.toTypedArray())
            DelegatedDesktopInstrumentation.grants(DelegatedDesktopInstrumentation.Grants(automation, always))
            DesktopComponents.clear(test.targetContext)
            vdm = VdmProbeHost.start(test, automation)
            fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { String(it.readBytes()).trim() }
            fun switched() = shell("dumpsys platform_compat").lines().filter { TEST in it && ("265451093" in it || "265464455" in it) }
            result.putString("build", "${Build.TYPE} ${Build.VERSION.SDK_INT}")
            // A drive in which Android refused the switch has left the app in the list of those that have it.
            test.targetContext.getSharedPreferences("headswap_app_fill", Context.MODE_PRIVATE).edit().putStringSet("apps", setOf(TEST)).commit()
            session(test, 1280, 720, result, ::shell) { car ->
                for (name in shapes) car.fills(name)
                check(switched().isNotEmpty()) { "Android does not know the switch" }
                car.barStays()
                try { car.film() } finally { DexPrefs(test.targetContext).fullscreenApps = false }
                car.byHand()
                car.back()
                car.sizes()
                car.ownShape()
            }
            session(test, 720, 1280, result, ::shell) { car -> for (name in listOf("Free", "Upright", "Wide")) car.fills(name) }
            AppFill.tidy(test.targetContext)
            check(switched().isEmpty()) { "After the drive an app still has the shape of the car: ${switched()}" }
        } catch (error: Throwable) { result.putString("error", android.util.Log.getStackTraceString(error)) }
        finally {
            DelegatedDesktopInstrumentation.grants(null)
            runCatching { vdm?.close() }
            ui?.dropShellPermissionIdentity()
        }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    private class Car(val test: Instrumentation, val name: String, val result: Bundle, val shell: (String) -> String, val seen: AtomicReference<Rect>, val middle: AtomicReference<Int>,
        val display: Rect, val page: () -> AndroidDesktopActivity) {
        fun entry(name: String) = (field(page(), "entries") as List<*>).filterIsInstance<DesktopAppCatalog.Entry>()
            .firstOrNull { it.packageName == TEST && it.className.endsWith("ShapeFixture\$$name") }
        fun open(name: String) = onMain(test) { AndroidDesktopActivity::class.java.getDeclaredMethod("launchApp", DesktopAppCatalog.Entry::class.java, Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(page(), checkNotNull(entry(name)), false) }
        private fun said(name: String) = shell("logcat -d -s QaShape:I -v raw").lines().lastOrNull { it.startsWith("$name ") }.orEmpty()
        private fun end() { shell("am force-stop $TEST"); SystemClock.sleep(700) }
        private fun window() = Rect().also { at -> onMain(test) { (field(page(), "appsWindow") as View).getGlobalVisibleRect(at) } }
        private fun tab() = field(page(), "roomTab") as View
        private fun bar() = (field(page(), "sidebar") as View).visibility == View.VISIBLE
        private fun near(a: Rect, b: Rect) = listOf(a.left - b.left, a.top - b.top, a.right - b.right, a.bottom - b.bottom).all { it in -2 * STEP..2 * STEP }

        private fun wait(what: String, seconds: Int = 12, more: () -> String = { "" }, condition: () -> Boolean): Long {
            val start = SystemClock.elapsedRealtime()
            while (!condition()) {
                check(SystemClock.elapsedRealtime() - start < seconds * 1_000) { "$name: $what: not within $seconds s. The app is at ${seen.get()}, its window at ${window()}. ${more()}" }
                SystemClock.sleep(50)
            }
            return SystemClock.elapsedRealtime() - start
        }

        /**
         * The app is there, fills its window and goes on doing so. The last picture of the app before it can still be seen for
         * a moment, in the same color: so the new one has to have spoken, and its picture to have stood for a while.
         */
        private fun appears(shape: String): Long {
            shell("logcat -c")
            open(shape)
            var since = 0L
            return wait("$shape fills its window and stays", more = { said(shape) }) {
                val now = SystemClock.elapsedRealtime()
                if (!near(seen.get(), window())) since = 0L else if (since == 0L) since = now
                since != 0L && now - since > 1_000 && said(shape).isNotEmpty()
            } - 1_000
        }

        fun fills(shape: String) {
            val took = appears(shape)
            check(bar()) { "$name: $shape has taken the bar from the driver" }
            result.putString("$name $shape", "fills ${seen.get().toShortString()} after $took ms; ${said(shape)}")
            end()
        }

        /** The bar never goes by itself, whatever the app does with the bars of the system. */
        fun barStays() {
            check(!DexPrefs(test.targetContext).fullscreenApps) { "The bar makes room without being asked to" }
            appears("Film")
            val end = SystemClock.elapsedRealtime() + 7_000
            while (SystemClock.elapsedRealtime() < end) {
                check(bar() && tab().visibility != View.VISIBLE) { "The film has taken the bar" }
                SystemClock.sleep(60)
            }
            result.putString("$name film", "the bar stayed")
            end()
        }

        /** With the switch on and from Android 16 on, where Android tells that a page has hidden the bars. */
        fun film() {
            DexPrefs(test.targetContext).fullscreenApps = true
            appears("Film")
            check(bar() && tab().visibility != View.VISIBLE) { "The list of films has no bar" }
            if (Build.VERSION.SDK_INT >= 36) {
                wait("the film has the whole screen") { !bar() && tab().isShown && near(seen.get(), display) }
                val stayed = SystemClock.elapsedRealtime()
                val took = wait("the bar comes back with the list", 12) { bar() && tab().visibility != View.VISIBLE && near(seen.get(), window()) }
                check(SystemClock.elapsedRealtime() - stayed > 2_500) { "The bar came back during the film" }
                result.putString("$name film with the switch on", "the whole screen, and the bar again after $took ms")
            }
            end()
        }

        /** The way for every Android: chosen on the car screen, and back with the tab at the edge. */
        fun byHand() {
            appears("Free")
            onMain(test) {
                val room = checkNotNull(field(page(), "room"))
                room.javaClass.getMethod("choose", Boolean::class.javaPrimitiveType, Long::class.javaPrimitiveType).invoke(room, true, SystemClock.elapsedRealtime())
                AndroidDesktopActivity::class.java.getDeclaredMethod("giveRoom").apply { isAccessible = true }.invoke(page())
            }
            val took = wait("the app has the whole screen") { !bar() && near(seen.get(), display) }
            SystemClock.sleep(1_500)
            check(!bar()) { "The choice of the driver did not stay" }
            onMain(test) { check(tab().performClick()) { "No tab" } }
            val back = wait("the tab brings the bar back") { bar() && near(seen.get(), window()) }
            result.putString("$name by hand", "the whole screen after $took ms, the bar again after $back ms")
            end()
        }

        private fun sheet() = field(page(), "screenSheet") as? android.app.Dialog
        private fun tap(key: String) = onMain(test) {
            val found = ArrayList<View>()
            fun look(view: View) { if (view.contentDescription == key && view.isShown) found += view; (view as? android.view.ViewGroup)?.let { for (i in 0 until it.childCount) look(it.getChildAt(i)) } }
            look(checkNotNull(sheet()?.window) { "No sheet" }.decorView)
            check(found.single().performClick()) { "$key does nothing" }
        }

        /** The sheet of the car screen: the bar and the size of everything change behind it, and it stays open. */
        fun sizes() {
            val prefs = DexPrefs(test.targetContext)
            val before = Triple(prefs.desktopDensity, prefs.interfaceSize, prefs.barSize)
            fun width() = (field(page(), "sidebar") as View).width
            fun density() = field(page(), "hostDensity") as Float
            fun soon(condition: () -> Boolean) = { runCatching(condition).getOrDefault(false) }
            try {
                appears("Free")
                val normal = width(); val dpi = density(); val first = page()
                onMain(test) { AndroidDesktopActivity::class.java.getDeclaredMethod("showScreenSheet", String::class.java).apply { isAccessible = true }.invoke(first, null) }
                tap("Bar larger")
                val bar = wait("the bar is larger", 3, condition = soon { width() > normal })
                check(page() === first && sheet()?.isShowing == true) { "The sheet closed with the bar" }
                tap("Everything larger"); tap("Everything larger")
                val everything = wait("everything is larger and the sheet is there again", 15, { "density $dpi, now ${runCatching(::density)}" }, soon {
                    density() > dpi * 1.05f && page() !== first && sheet()?.isShowing == true && field(page(), "openKey") != null })
                check(prefs.desktopDensity == 144) { "Two taps lead from 128 to ${prefs.desktopDensity}" }
                onMain(test) { sheet()!!.dismiss() }
                wait("the app fills its window in the new size", 12, condition = soon { near(seen.get(), window()) })
                result.putString("$name sizes", "the bar $normal -> ${width()} after $bar ms; 128 -> 144 DPI with the app and the sheet after $everything ms")
            } finally {
                if (before.first > 0) prefs.desktopDensity = before.first else prefs.interfaceSize = before.second
                prefs.barSize = before.third
            }
            end()
        }

        /** Only told: how an upright app looks where Android refuses the switch. Android may lay its own advice over such an app. */
        fun ownShape() {
            fun fill(on: Boolean) = DelegatedDesktopInstrumentation.lending(AppFill.PERMISSIONS) { AppFill.switch(listOf(TEST), on) }
            fill(false)
            try {
                shell("logcat -c")
                open("Upright")
                SystemClock.sleep(4_000)
                result.putString("$name without the switch", "seen ${seen.get().toShortString()}, middle #${Integer.toHexString(middle.get())}; ${said("Upright")}")
            } finally { fill(true) }
            end()
        }

        /** An app that does nothing about Back leaves nothing in front of the list of apps. */
        fun back() {
            appears("Free")
            onMain(test) { @Suppress("DEPRECATION") page().onBackPressed() }
            result.putString("$name back on the first page", "the list of apps after ${wait("the list of apps", 4) { fieldOrNull(page(), "openKey") == null }} ms")
            end()
        }
    }

    private fun session(test: Instrumentation, width: Int, height: Int, result: Bundle, shell: (String) -> String, drive: (Car) -> Unit) {
        val context = test.targetContext
        val lease = DelegatedDesktopAccess.begin {}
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
        val monitor = object : Instrumentation.ActivityMonitor(AndroidDesktopActivity::class.java.name, null, false) {
            override fun onStartActivity(intent: Intent) = null
        }
        test.addMonitor(monitor)
        var bound = false
        try {
            val intent = Intent(context, DelegatedDesktopService::class.java)
                .setAction(DelegatedDesktopService.BIND_ACTION_PREFIX + "app-shapes-" + SystemClock.uptimeMillis())
                .putExtras(Bundle().apply { putBinder(DelegatedInputGateway.EXTRA_BINDER, gateway) })
            bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
            check(bound && ready.await(8, TimeUnit.SECONDS)) { "No desktop service" }
            val service = checkNotNull(remote)
            ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3).use { pixels ->
                val drain = HandlerThread("qa-shape-images").apply { start() }
                val seen = AtomicReference(Rect())
                val middle = AtomicReference(0)
                pixels.setOnImageAvailableListener({ it.acquireLatestImage()?.use { image -> seen.set(magenta(image)); middle.set(middle(image)) } }, Handler(drain.looper))
                try {
                    val density = com.headswap.desk.aa.DesktopGeometryPolicy.density(width, height)
                    val parent = service.startDesktopSized(pixels.surface, token, width, height, density, DesktopModePolicy.ANDROID_DESKTOP)
                    EmbeddedSessionRegistry.activate(owner, service, parent, calls, DesktopModePolicy.ANDROID_DESKTOP, density)
                    DexState.displayId = parent; DexState.running = true; CarLifeState.running = true
                    fun page() = (monitor.lastActivity as? AndroidDesktopActivity)?.takeIf { !it.isDestroyed && fieldOrNull(it, "roomTab") != null }
                    val car = Car(test, "${width}x$height", result, shell, seen, middle, Rect(0, 0, width, height)) { checkNotNull(page()) { "The page is gone" } }
                    val end = SystemClock.elapsedRealtime() + 15_000
                    while (page() == null || car.entry("Film") == null) { check(SystemClock.elapsedRealtime() < end) { "No list of apps" }; SystemClock.sleep(50) }
                    drive(car)
                } finally {
                    EmbeddedSessionRegistry.deactivate(owner)
                    service.stop(); EmbeddedSessionRegistry.producerStopped(owner)
                    pixels.setOnImageAvailableListener(null, null)
                    drain.quitSafely(); drain.join(2000)
                }
            }
        } finally {
            test.removeMonitor(monitor)
            if (bound) context.unbindService(connection)
            calls.shutdownNow(); gateway.deactivate(); DelegatedDesktopAccess.end(lease)
            DexState.displayId = -1; DexState.running = false; CarLifeState.running = false
        }
    }

    private fun middle(image: Image): Int {
        val plane = image.planes[0]
        val at = image.height / 2 * plane.rowStride + image.width / 2 * plane.pixelStride
        return Color.rgb(plane.buffer.get(at).toInt() and 255, plane.buffer.get(at + 1).toInt() and 255, plane.buffer.get(at + 2).toInt() and 255)
    }

    /** The place of the app's color in the picture that goes to the car. The tab of NewEra may lie on it. */
    private fun magenta(image: Image): Rect {
        val plane = image.planes[0]
        val place = Rect(Int.MAX_VALUE, Int.MAX_VALUE, -1, -1)
        for (y in 0 until image.height step STEP) for (x in 0 until image.width step STEP) {
            val at = y * plane.rowStride + x * plane.pixelStride
            val r = plane.buffer.get(at).toInt() and 255; val g = plane.buffer.get(at + 1).toInt() and 255; val b = plane.buffer.get(at + 2).toInt() and 255
            if (Color.rgb(r, g, b) == Color.MAGENTA) {
                place.left = minOf(place.left, x); place.top = minOf(place.top, y); place.right = maxOf(place.right, x + STEP); place.bottom = maxOf(place.bottom, y + STEP)
            }
        }
        return if (place.right < 0) Rect() else place
    }

    private fun onMain(test: Instrumentation, action: () -> Unit) {
        var failure: Throwable? = null
        test.runOnMainSync { failure = runCatching(action).exceptionOrNull() }
        failure?.let { throw it }
    }
    private fun field(owner: Any, name: String): Any? = fieldOrNull(owner, name)
    private fun fieldOrNull(owner: Any, name: String): Any? = AndroidDesktopActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(owner)
}
