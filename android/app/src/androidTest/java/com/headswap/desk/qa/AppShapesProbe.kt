package com.headswap.desk.qa

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.graphics.PixelFormat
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

/** How much of its window an app of each shape fills on the car screen, and what Back does on its first page. */
internal object AppShapesProbe {
    private const val TEST = "com.newera.app.test"
    private val shapes = listOf("Free", "Upright", "UprightLate", "UprightFixed", "Wide", "Immersive")

    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        var ui: UiAutomation? = null
        var vdm: AutoCloseable? = null
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator required" }
            val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            ui = automation
            automation.adoptShellPermissionIdentity(DelegatedDesktopAccess.ADD_TRUSTED_DISPLAY, DelegatedDesktopAccess.INJECT_EVENTS,
                DelegatedDesktopAccess.REAL_GET_TASKS, DelegatedDesktopAccess.MEDIA_CONTENT_CONTROL, ShellDisplayIme.PERMISSION, "android.permission.DUMP")
            val context = test.targetContext
            DesktopComponents.clear(context)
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
                ImageReader.newInstance(1280, 720, PixelFormat.RGBA_8888, 3).use { pixels ->
                    val drain = HandlerThread("qa-shape-images").apply { start() }
                    val filled = AtomicReference("nothing")
                    pixels.setOnImageAvailableListener({ it.acquireLatestImage()?.use { image -> filled.set(magenta(image)) } }, Handler(drain.looper))
                    try {
                        val parent = service.startDesktopSized(pixels.surface, token, 1280, 720, 128, DesktopModePolicy.ANDROID_DESKTOP)
                        EmbeddedSessionRegistry.activate(owner, service, parent, calls, DesktopModePolicy.ANDROID_DESKTOP, 128)
                        DexState.displayId = parent; DexState.running = true; CarLifeState.running = true
                        fun page() = (monitor.lastActivity as? AndroidDesktopActivity)?.takeIf { !it.isDestroyed }
                        fun entry(name: String) = page()?.let { (field(it, "entries") as List<*>).filterIsInstance<DesktopAppCatalog.Entry>()
                            .firstOrNull { app -> app.packageName == TEST && app.className.endsWith("ShapeFixture$$name") } }
                        await("the list of apps") { entry("Free") != null }
                        fun open(name: String) = onMain(test) { AndroidDesktopActivity::class.java.getDeclaredMethod("launchApp", DesktopAppCatalog.Entry::class.java, Boolean::class.javaPrimitiveType)
                            .apply { isAccessible = true }.invoke(page(), checkNotNull(entry(name)), false) }
                        fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { String(it.readBytes()).trim() }
                        fun said(name: String) = shell("logcat -d -s QaShape:I -v raw").lines().lastOrNull { it.startsWith("$name ") }.orEmpty()
                        fun child(): Int = tasks(context).filter { it.topActivity?.packageName == TEST }
                            .mapNotNull { FrameworkTaskIdentityReader.read(it)?.displayId }.firstOrNull { it > 0 && it != parent } ?: -1
                        fun stop() { shell("am force-stop $TEST"); SystemClock.sleep(700) }
                        fun measure(way: String, name: String, start: () -> Unit) {
                            filled.set("nothing")
                            shell("logcat -c")
                            runCatching(start).onFailure { result.putString("$way $name", "not started: $it"); return }
                            SystemClock.sleep(2_600)
                            result.putString("$way $name", "fills ${filled.get()}; ${said(name)}")
                        }

                        for (name in shapes) { measure("now", name) { open(name) }; if (name != "Free") stop() }
                        for (name in listOf("Upright", "Immersive")) {
                            open(name); SystemClock.sleep(1_500)
                            result.putString("task $name", tasks(context).firstOrNull { it.topActivity?.className?.endsWith("$$name") == true }.toString().take(1_400))
                            stop()
                        }

                        // What Back leaves behind on the first page of an app that does nothing about it.
                        open("Free"); SystemClock.sleep(2_000)
                        val display = child()
                        onMain(test) { @Suppress("DEPRECATION") checkNotNull(page()).onBackPressed() }
                        val pressed = SystemClock.elapsedRealtime()
                        var home = -1L
                        while (SystemClock.elapsedRealtime() - pressed < 5_000) {
                            if (fieldOrNull(checkNotNull(page()), "openKey") == null) { home = SystemClock.elapsedRealtime() - pressed; break }
                            SystemClock.sleep(50)
                        }
                        result.putString("back on the first page", "the list of apps after $home ms; tasks: " + tasks(context).filter { it.topActivity?.packageName == TEST }
                            .joinToString { "${it.topActivity?.className?.substringAfter('$')} on ${FrameworkTaskIdentityReader.read(it)?.displayId} visible=${it.toString().substringAfter("isVisible=", "?").take(5)}" } + "; ${said("Free")}")
                        stop()

                        open("Free"); SystemClock.sleep(1_500)
                        val id = child().takeIf { it > 0 } ?: display
                        result.putInt("display of the app", id)
                        result.putString("command ignore", shell("cmd window set-ignore-orientation-request -d $id true") + " / " + shell("cmd window get-ignore-orientation-request -d $id"))
                        stop()
                        for (name in listOf("Upright", "UprightLate", "UprightFixed", "Wide")) { measure("ignoring", name) { open(name) }; stop() }

                        fun direct(name: String, mode: Int) {
                            val options = ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle().apply { if (mode != 0) putInt("android.activity.windowingMode", mode) }
                            context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                                .setComponent(ComponentName(TEST, "com.headswap.desk.qa.ShapeFixture$$name")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options)
                        }
                        // The pane only shows its display while an app is open in it.
                        open("Free"); SystemClock.sleep(1_200)
                        for (name in listOf("Upright", "UprightLate", "UprightFixed", "Wide", "Immersive")) { measure("multi-window, ignoring", name) { direct(name, 6) }; stop(); open("Free"); SystemClock.sleep(900) }
                        shell("cmd window set-ignore-orientation-request -d $id false")
                        for (name in listOf("Upright", "UprightLate", "UprightFixed")) { measure("multi-window", name) { direct(name, 6) }; stop(); open("Free"); SystemClock.sleep(900) }

                        // Android's own switches for one app. Android 13 has none of them.
                        shell("cmd window set-ignore-orientation-request -d $id true")
                        stop()
                        for (change in listOf("265464455", "265451093", "310816437")) result.putString("override $change", shell("am compat enable $change $TEST"))
                        for (name in listOf("Upright", "UprightLate", "UprightFixed")) { measure("overridden, ignoring", name) { open(name) }; stop() }
                        for (change in listOf("265464455", "265451093", "310816437")) shell("am compat reset $change $TEST")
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
        } catch (error: Throwable) { result.putString("error", android.util.Log.getStackTraceString(error)) }
        finally {
            runCatching { vdm?.close() }
            ui?.dropShellPermissionIdentity()
        }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    /** The place of the app's color in the picture that goes to the car. */
    private fun magenta(image: Image): String {
        val plane = image.planes[0]
        var left = Int.MAX_VALUE; var top = Int.MAX_VALUE; var right = -1; var bottom = -1
        for (y in 0 until image.height step 4) for (x in 0 until image.width step 4) {
            val at = y * plane.rowStride + x * plane.pixelStride
            val r = plane.buffer.get(at).toInt() and 255; val g = plane.buffer.get(at + 1).toInt() and 255; val b = plane.buffer.get(at + 2).toInt() and 255
            if (Color.rgb(r, g, b) == Color.MAGENTA) { if (x < left) left = x; if (x > right) right = x; if (y < top) top = y; if (y > bottom) bottom = y }
        }
        return if (right < 0) "nothing" else "$left,$top to ${right + 4},${bottom + 4} = ${right + 4 - left}x${bottom + 4 - top}"
    }

    @Suppress("DEPRECATION")
    private fun tasks(context: Context) = context.getSystemService(ActivityManager::class.java).getRunningTasks(100)
    private fun onMain(test: Instrumentation, action: () -> Unit) {
        var failure: Throwable? = null
        test.runOnMainSync { failure = runCatching(action).exceptionOrNull() }
        failure?.let { throw it }
    }
    private fun field(owner: Any, name: String): Any? = fieldOrNull(owner, name)
    private fun fieldOrNull(owner: Any, name: String): Any? = AndroidDesktopActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(owner)
    private fun await(what: String, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 15_000
        while (!condition()) { check(SystemClock.elapsedRealtime() < end) { "Timed out waiting for $what" }; SystemClock.sleep(50) }
    }
}
