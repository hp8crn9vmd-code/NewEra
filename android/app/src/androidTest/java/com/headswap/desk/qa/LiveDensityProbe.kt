package com.headswap.desk.qa

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.ServiceConnection
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import com.headswap.desk.CarLifeState
import com.headswap.desk.component.DesktopComponents
import com.headswap.desk.desktop.AndroidDesktopActivity
import com.headswap.desk.desktop.DesktopAppCatalog
import com.headswap.desk.dex.*
import com.headswap.desk.embed.EmbeddedSessionRegistry
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/** "Interface size" on a running car screen: the car page and the app in it take the new size, and the app stays open. */
internal object LiveDensityProbe {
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
            var bound = false
            val pages = CopyOnWriteArrayList<Activity>()
            val births = Births()
            val monitor = object : Instrumentation.ActivityMonitor(AndroidDesktopActivity::class.java.name, null, false) {
                override fun onStartActivity(intent: Intent) = null
            }
            test.addMonitor(monitor)
            (context.applicationContext as Application).registerActivityLifecycleCallbacks(births)
            fun page(density: Int, what: String): AndroidDesktopActivity {
                val end = SystemClock.elapsedRealtime() + 12_000
                while (true) {
                    val activity = monitor.lastActivity as? AndroidDesktopActivity
                    // The page draws itself larger where a screen has few dots. What counts is the density of the screen that it got.
                    val now = activity?.let { ((field(it, "hostDensity") as Float) * 160).roundToInt() }
                    if (activity != null && !activity.isDestroyed && now == density) return activity.also { pages.addIfAbsent(it) }
                    check(SystemClock.elapsedRealtime() < end) { "$what: the car page has $now DPI instead of $density" }
                    SystemClock.sleep(50)
                }
            }
            try {
                val intent = Intent(context, DelegatedDesktopService::class.java)
                    .setAction(DelegatedDesktopService.BIND_ACTION_PREFIX + "live-density-" + SystemClock.uptimeMillis())
                    .putExtras(Bundle().apply { putBinder(DelegatedInputGateway.EXTRA_BINDER, gateway) })
                bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
                check(bound && ready.await(8, TimeUnit.SECONDS)) { "No desktop service" }
                val service = checkNotNull(remote)
                ImageReader.newInstance(1280, 720, PixelFormat.RGBA_8888, 3).use { pixels ->
                    val drain = HandlerThread("qa-density-images").apply { start() }
                    val frames = AtomicInteger()
                    pixels.setOnImageAvailableListener({ it.acquireLatestImage()?.close(); frames.incrementAndGet() }, Handler(drain.looper))
                    try {
                        val parent = service.startDesktopSized(pixels.surface, token, 1280, 720, 128, DesktopModePolicy.ANDROID_DESKTOP)
                        val kept = AtomicInteger()
                        EmbeddedSessionRegistry.activate(owner, service, parent, calls, DesktopModePolicy.ANDROID_DESKTOP, 128, densityChanged = kept::set)
                        DexState.displayId = parent; DexState.running = true; CarLifeState.running = true
                        val first = page(128, "start")
                        fun entry(activity: Activity) = (field(activity, "entries") as List<*>).filterIsInstance<DesktopAppCatalog.Entry>()
                            .firstOrNull { it.packageName == "com.newera.app.test" && "KnobTarget" in it.key }
                        await("the list of apps") { entry(first) != null }
                        val app = checkNotNull(entry(first))
                        onMain(test) { AndroidDesktopActivity::class.java.getDeclaredMethod("launchApp", DesktopAppCatalog.Entry::class.java, Boolean::class.javaPrimitiveType)
                            .apply { isAccessible = true }.invoke(first, app, false) }
                        result.putString("app at 128", child(context, parent, first, 128))
                        check(EmbeddedSessionRegistry.takesDensity) { "The size of a running car screen cannot be changed" }

                        val started = SystemClock.elapsedRealtime()
                        val answer = CountDownLatch(1)
                        var changed = false
                        EmbeddedSessionRegistry.changeDensity(200) { changed = it; answer.countDown() }
                        check(answer.await(5, TimeUnit.SECONDS) && changed) { "Android did not take the new size" }
                        val second = page(200, "larger")
                        check(second !== first) { "The page was not built anew" }
                        result.putString("app at 200", child(context, parent, second, 200))
                        await("the open app", { "${page(second)}; built: ${births.told}" }) { field(second, "openKey") == app.key }
                        result.putLong("ms until the app is back", SystemClock.elapsedRealtime() - started)
                        check(kept.get() == 200) { "The connection does not keep the size" }
                        val shown = frames.get()
                        await("a picture after the change") { frames.get() > shown || frames.get() > 2 }

                        service.showDesktop()
                        SystemClock.sleep(800)
                        val back = CountDownLatch(1)
                        EmbeddedSessionRegistry.changeDensity(128) { back.countDown() }
                        check(back.await(5, TimeUnit.SECONDS))
                        val third = page(128, "back")
                        await("the list of apps again") { entry(third) != null }
                        SystemClock.sleep(800)
                        result.putString("after Home nothing opens by itself", "${fieldOrNull(third, "openKey")}")
                        check(fieldOrNull(third, "openKey") == null) { "An app opened although Home was shown" }

                        // An app that is just opening when the size changes opens all the same.
                        onMain(test) {
                            AndroidDesktopActivity::class.java.getDeclaredMethod("launchApp", DesktopAppCatalog.Entry::class.java, Boolean::class.javaPrimitiveType)
                                .apply { isAccessible = true }.invoke(third, app, false)
                            EmbeddedSessionRegistry.changeDensity(160) { }
                        }
                        val fourth = page(160, "while an app opens")
                        await("the app that was opening") { field(fourth, "openKey") == app.key }
                        result.putString("app opened during the change", child(context, parent, fourth, 160))
                        result.putInt("pages", pages.size)

                        // Another wallpaper gives the phone other colours. The page in the car has its own and goes on with its app.
                        repeat(2) {
                            PhoneColors.change(automation, context)
                            SystemClock.sleep(1_500)
                            check(!fourth.isDestroyed) { "Other colours of the phone started the page in the car again: ${births.told}" }
                            child(context, parent, fourth, 160)
                        }
                        check(births.built == 4) { "The page was started ${births.built} times instead of 4: ${births.told}" }
                        result.putString("other colours", "the page and its app go on")
                    } finally {
                        EmbeddedSessionRegistry.deactivate(owner)
                        service.stop(); EmbeddedSessionRegistry.producerStopped(owner)
                        pixels.setOnImageAvailableListener(null, null)
                        drain.quitSafely(); drain.join(2000)
                    }
                }
            } finally {
                test.removeMonitor(monitor)
                (context.applicationContext as Application).unregisterActivityLifecycleCallbacks(births)
                result.putString("page built", births.told.joinToString("; "))
                if (bound) context.unbindService(connection)
                calls.shutdownNow(); gateway.deactivate(); DelegatedDesktopAccess.end(lease)
                DexState.displayId = -1; DexState.running = false; CarLifeState.running = false
            }
        } catch (error: Throwable) { result.putString("error", android.util.Log.getStackTraceString(error)) }
        finally {
            ui?.let { runCatching { PhoneColors.restore(it) } }
            runCatching { vdm?.close() }
            ui?.dropShellPermissionIdentity()
        }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    /**
     * The size of the test app's display inside the car page. The page before this one may still be closing its own, so
     * the app has to be on one display alone, and that one has to have the size of [page].
     */
    private fun child(context: Context, parent: Int, page: Activity, dpi: Int): String {
        var found = emptyList<String>()
        await("the app on the car screen with $dpi dpi alone", { "found $found, car display $parent, ${page(page)}; tasks: ${tasks(context)}" }) {
            @Suppress("DEPRECATION")
            found = context.getSystemService(ActivityManager::class.java).getRunningTasks(100)
                .filter { it.topActivity?.packageName == "com.newera.app.test" }
                .mapNotNull { FrameworkTaskIdentityReader.read(it)?.displayId }.filter { it > 0 && it != parent }.distinct()
                .mapNotNull { context.getSystemService(DisplayManager::class.java).getDisplay(it) }
                .map { display -> DisplayMetrics().also(display::getRealMetrics).let { "${it.widthPixels} x ${it.heightPixels} ${it.densityDpi} dpi" } }
            found.singleOrNull()?.endsWith(" $dpi dpi") == true
        }
        return found.single()
    }

    /** Every time the car page is built, and what Android had changed before. */
    private class Births : Application.ActivityLifecycleCallbacks {
        val told = CopyOnWriteArrayList<String>()
        @Volatile var built = 0
            private set
        private val begun = SystemClock.elapsedRealtime()
        private var before: Configuration? = null
        private fun tell(what: String) { told += "${SystemClock.elapsedRealtime() - begun} ms $what" }
        override fun onActivityCreated(activity: Activity, state: Bundle?) {
            if (activity !is AndroidDesktopActivity) return
            val now = Configuration(activity.resources.configuration)
            val last = before
            built++
            tell(if (last == null) "first with ${now.densityDpi} dpi" else "again with ${now.densityDpi} dpi, changed 0x${Integer.toHexString(last.diff(now))}: " +
                "$last -> $now".takeIf { last.densityDpi == now.densityDpi }.orEmpty())
            before = now
        }
        override fun onActivityDestroyed(activity: Activity) { if (activity is AndroidDesktopActivity) tell("destroyed, changing=${activity.isChangingConfigurations}") }
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    }

    /** What the page itself believes, for a failure. */
    private fun page(page: Activity): String = "page destroyed=${page.isDestroyed}, " + listOf("openKey", "launching", "visible", "dashboard", "autoOpenPanel")
        .joinToString { name -> "$name=${runCatching { fieldOrNull(page, name) }.getOrElse { it.javaClass.simpleName }}" } +
        ", words=" + runCatching { words(page.window.decorView).take(12).toList() }.getOrDefault(emptyList())

    private fun words(view: android.view.View): Sequence<String> = sequence {
        if (view is android.widget.TextView && view.isShown && view.text.isNotBlank()) yield(view.text.toString().take(80))
        if (view is android.view.ViewGroup) for (i in 0 until view.childCount) yieldAll(words(view.getChildAt(i)))
    }

    @Suppress("DEPRECATION")
    private fun tasks(context: Context): String = context.getSystemService(ActivityManager::class.java).getRunningTasks(100).joinToString { task ->
        "${task.topActivity?.flattenToShortString()} on ${FrameworkTaskIdentityReader.read(task)?.displayId}" }

    private fun onMain(test: Instrumentation, action: () -> Unit) {
        var failure: Throwable? = null
        test.runOnMainSync { failure = runCatching(action).exceptionOrNull() }
        failure?.let { throw it }
    }
    private fun field(owner: Any, name: String): Any? = fieldOrNull(owner, name)
    private fun fieldOrNull(owner: Any, name: String): Any? = AndroidDesktopActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(owner)
    private fun await(what: String, state: () -> String = { "" }, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 12_000
        while (!condition()) { check(SystemClock.elapsedRealtime() < end) { "Timed out waiting for $what ${state()}" }; SystemClock.sleep(50) }
    }
}
