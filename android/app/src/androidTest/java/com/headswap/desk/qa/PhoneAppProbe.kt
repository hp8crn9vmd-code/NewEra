package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.headswap.desk.CarLifeState
import com.headswap.desk.component.DesktopComponents
import com.headswap.desk.desktop.AndroidDesktopActivity
import com.headswap.desk.desktop.DesktopAppCatalog
import com.headswap.desk.desktop.DesktopAppPane
import com.headswap.desk.dex.*
import com.headswap.desk.embed.EmbeddedSessionRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The phone app of Android on the real car page: it opens like every other app and stands in the dock only while it is open. A
 * call, taken on the phone or begun in that app, never leaves the driver without the map and the bar.
 * tools/qa/device_check.py makes the calls with the modem of the emulator.
 */
internal object PhoneAppProbe {
    private const val CALLER = "0112223344"
    private const val WIDTH = 1280
    private const val HEIGHT = 720

    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        val steps = StringBuilder()
        val begun = SystemClock.elapsedRealtime()
        fun step(what: String) { steps.append(SystemClock.elapsedRealtime() - begun).append(' ').append(what).append("; ") }
        var ui: UiAutomation? = null
        var vdm: AutoCloseable? = null
        val context = test.targetContext
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator required" }
            val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            ui = automation
            val shellRights = listOf(DelegatedDesktopAccess.ADD_TRUSTED_DISPLAY, DelegatedDesktopAccess.INJECT_EVENTS,
                DelegatedDesktopAccess.REAL_GET_TASKS, DelegatedDesktopAccess.MEDIA_CONTENT_CONTROL, ShellDisplayIme.PERMISSION,
                DelegatedDesktopAccess.REMOVE_TASKS, "android.permission.DUMP")
            fun asShell() = automation.adoptShellPermissionIdentity(*shellRights.toTypedArray())
            // As after the activation.
            shell(automation, "pm grant ${context.packageName} android.permission.READ_PHONE_STATE")
            asShell()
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
            val monitor = object : Instrumentation.ActivityMonitor(AndroidDesktopActivity::class.java.name, null, false) {
                override fun onStartActivity(intent: Intent) = null
            }
            test.addMonitor(monitor)
            val images = HandlerThread("qa-phone-app-images").apply { start() }
            try {
                val intent = Intent(context, DelegatedDesktopService::class.java)
                    .setAction(DelegatedDesktopService.BIND_ACTION_PREFIX + "phone-app-" + SystemClock.uptimeMillis())
                    .putExtras(Bundle().apply { putBinder(DelegatedInputGateway.EXTRA_BINDER, gateway) })
                bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
                check(bound && ready.await(8, TimeUnit.SECONDS)) { "No desktop service" }
                val service = checkNotNull(remote)
                ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 3).use { pixels ->
                    val last = arrayOfNulls<Bitmap>(1)
                    val handler = Handler(images.looper)
                    pixels.setOnImageAvailableListener({ reader ->
                        // The reader may be closed while its last picture is copied.
                        runCatching { reader.acquireLatestImage()?.use { image ->
                            val plane = image.planes[0]
                            val wide = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, HEIGHT, Bitmap.Config.ARGB_8888)
                            wide.copyPixelsFromBuffer(plane.buffer)
                            last[0] = Bitmap.createBitmap(wide, 0, 0, WIDTH, HEIGHT)
                        } }
                    }, handler)
                    try {
                        val parent = service.startDesktopSized(pixels.surface, token, WIDTH, HEIGHT, 160, DesktopModePolicy.ANDROID_DESKTOP)
                        EmbeddedSessionRegistry.activate(owner, service, parent, calls, DesktopModePolicy.ANDROID_DESKTOP, 160)
                        DexState.displayId = parent; DexState.running = true; CarLifeState.running = true
                        fun page(): AndroidDesktopActivity = monitor.lastActivity as? AndroidDesktopActivity ?: error("No car page")
                        await("the car page") { (monitor.lastActivity as? AndroidDesktopActivity)?.let { it.hasWindowFocus() || it.window.decorView.isShown } == true }
                        await("the apps", 25_000) { (field(page(), "entries") as List<*>).isNotEmpty() }
                        fun picture(what: String) {
                            test.waitForIdleSync()
                            SystemClock.sleep(700)
                            val folder = checkNotNull(context.getExternalFilesDir(null))
                            last[0]?.let { shot -> File(folder, "phone-app-$what.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                        }
                        /** The modem of the emulator is reached from outside only. */
                        fun modem(command: String) {
                            shell(automation, "settings put global newera_gsm $command")
                            await("the modem to take $command", 15_000) { shell(automation, "settings get global newera_gsm").trim() == "null" }
                            step("modem $command")
                        }
                        /** What is in front on each display. */
                        fun scene() = shell(automation, "dumpsys activity activities").lines().map(String::trim)
                            .filter { it.startsWith("Display #") || "ResumedActivity" in it || it.startsWith("* Hist") }.joinToString(" / ") { it.take(150) }.take(1500)
                        val audio = context.getSystemService(android.media.AudioManager::class.java)
                        val telecom = context.getSystemService(android.telecom.TelecomManager::class.java)
                        val dialer = checkNotNull(telecom.defaultDialerPackage) { "This system has no phone app" }
                        fun shown() = read(test) { page().let { field(it, "visible") == true && it.window.decorView.isShown && !it.isDestroyed } }
                        /** What Android knows of the call: whether it rings, was taken or is gone, and who decides about the sound. */
                        fun call() = "mode=${audio.mode} inCall=${telecom.isInCall} " + (shell(automation, "dumpsys telecom").lines()
                            .filter { Regex("state=|mCallAudioManager|State history|Active dialing|Ringing calls|Foreground call|CallAudioModeStateMachine|current state", RegexOption.IGNORE_CASE).containsMatchIn(it) }.take(14) +
                            shell(automation, "dumpsys audio").lines().filter { "mode owner" in it.lowercase() || "Requested mode" in it || "Actual mode" in it }.take(4))
                            .joinToString(" / ") { it.trim().take(150) }
                        /** Covered for a moment is allowed. Left without the page is not. Says how often it was covered. */
                        fun stays(what: String, millis: Long): Int {
                            val end = SystemClock.elapsedRealtime() + millis
                            var covered = 0; var since = 0L; var before = true
                            while (SystemClock.elapsedRealtime() < end) {
                                val now = shown()
                                if (before && !now) { covered++; since = SystemClock.elapsedRealtime(); step("covered: $what") }
                                if (!now) check(SystemClock.elapsedRealtime() - since < 9_000) { "The car page is gone: $what mode=${audio.mode} car=$parent ${scene()}" }
                                if (!before && now) step("back: $what")
                                before = now
                                SystemClock.sleep(150)
                            }
                            await("the car page after $what", 9_000, { "mode=${audio.mode} car=$parent ${scene()}" }) { shown() }
                            return covered
                        }
                        fun inDock() = read(test) { (field(page(), "dockEntries") as List<*>).any { (it as DesktopAppCatalog.Entry).packageName == dialer } }
                        fun pane() = checkNotNull(field(page(), "pane")) as DesktopAppPane
                        fun openPhone() {
                            val entry = (field(page(), "entries") as List<*>).map { it as DesktopAppCatalog.Entry }.firstOrNull { it.packageName == dialer }
                                ?: error("$dialer is not among the apps")
                            onMain(test) { AndroidDesktopActivity::class.java.declaredMethods.first { it.name == "launchApp" }.apply { isAccessible = true }.invoke(page(), entry, false) }
                            await("the phone app", 20_000, { "openKey=${field(page(), "openKey")} ${scene()}" }) { "${field(page(), "openKey")}".startsWith(dialer) }
                        }

                        check(!inDock()) { "The phone stands in the dock although nobody opened it" }
                        openPhone()
                        await("the phone in the dock", 3_000) { inDock() }
                        picture("1-open")
                        onMain(test) { pane().home() }
                        SystemClock.sleep(600)
                        check(inDock()) { "The phone left the dock although it was only left" }
                        openPhone()
                        onMain(test) { AndroidDesktopActivity::class.java.getDeclaredMethod("closeOpenApp").apply { isAccessible = true }.invoke(page()) }
                        await("the dock without the phone", 8_000) { !inDock() }
                        result.putString("app", "$dialer opens, stays in the dock while it is open, and closes")

                        // Somebody calls while the list of apps is in front, and the call is taken with the button of the car or the phone.
                        var lost = 0
                        fun take(where: String, take: () -> Unit = { shell(automation, "input keyevent KEYCODE_CALL") }, end: () -> Unit = { shell(automation, "input keyevent KEYCODE_ENDCALL") }) {
                            modem("call:$CALLER")
                            await("the phone to ring", 15_000, { call() }) { audio.mode == android.media.AudioManager.MODE_RINGTONE || telecom.isInCall }
                            val ringing = stays("ringing, $where", 3_000)
                            step("before the answer mode=${audio.mode} inCall=${telecom.isInCall}")
                            shell(automation, "logcat -b radio -c")
                            take()
                            await("the call", 15_000, { call() }) { audio.mode == android.media.AudioManager.MODE_IN_CALL || !telecom.isInCall }
                            SystemClock.sleep(300)
                            if (!telecom.isInCall) {
                                // The modem of the emulator drops a call now and then as it is taken, also without NewEra ("modem-alone").
                                // Only its own loss is a reason to call again. An end that this phone has asked for stays a failure.
                                val asked = shell(automation, "logcat -d -b radio -v brief")
                                check("ANSWER" in asked && "HANGUP" !in asked && "UDUB" !in asked) { "The phone ended the call, $where ${call()}" }
                                check(++lost <= 2) { "The modem lost $lost calls, $where ${call()}" }
                                step("the modem lost the call")
                                modem("cancel:$CALLER")
                                await("silence after the lost call", 15_000, { call() }) { audio.mode == android.media.AudioManager.MODE_NORMAL }
                                SystemClock.sleep(1_500)
                                return take(where, take, end)
                            }
                            check(audio.mode == android.media.AudioManager.MODE_IN_CALL) { "The call has no sound, $where ${call()}" }
                            val talking = stays("a call, $where", 7_000)
                            picture("2-call-${where.replace(' ', '-')}")
                            end()
                            modem("cancel:$CALLER")
                            await("the end", 15_000, { call() }) { audio.mode == android.media.AudioManager.MODE_NORMAL }
                            stays("the end, $where", 2_000)
                            result.putString(where, "covered while ringing: $ringing, during the call: $talking")
                            SystemClock.sleep(1_500)
                        }
                        automation.dropShellPermissionIdentity()
                        take("list of apps")
                        asShell()
                        openPhone()
                        automation.dropShellPermissionIdentity()
                        take("phone app open")
                        // The card of the car page, without the phone app and with the rights that the activation lends.
                        automation.adoptShellPermissionIdentity(*(shellRights + "android.permission.ANSWER_PHONE_CALLS" + "android.permission.READ_PHONE_STATE").toTypedArray())
                        onMain(test) { pane().home() }
                        fun press(label: String) {
                            var found: View? = null
                            await("the button $label", 8_000, { "calls=${com.headswap.desk.notify.CarNotices.calls.map { "${it.state} answer=${it.canAnswer} end=${it.canEnd} buttons=${it.actions.size}" }} ${call()}" }) { found = read(test) { button(page().window.decorView, label) }; found != null }
                            onMain(test) { found!!.performClick() }
                        }
                        take("card on the car screen", { picture("3-card-rings"); press("Answer") }, {
                            // After some seconds a running call is small, and a tap brings its buttons back.
                            read(test) { smallCall(page().window.decorView) }?.let { small -> onMain(test) { small.performClick() } }
                            press("Hang up")
                        })
                        result.putString("calls lost by the modem of the emulator", "$lost")
                    } finally {
                        EmbeddedSessionRegistry.deactivate(owner)
                        service.stop(); EmbeddedSessionRegistry.producerStopped(owner)
                        pixels.setOnImageAvailableListener(null, null)
                        // The last picture may still be copied, and closing the reader takes the memory away from under it.
                        CountDownLatch(1).let { copied -> handler.post(copied::countDown); copied.await(3, TimeUnit.SECONDS) }
                    }
                }
            } finally {
                test.removeMonitor(monitor)
                if (bound) context.unbindService(connection)
                calls.shutdownNow(); gateway.deactivate(); DelegatedDesktopAccess.end(lease)
                DexState.displayId = -1; DexState.running = false; CarLifeState.running = false
                images.quitSafely(); images.join(2000)
            }
        } catch (error: Throwable) { result.putString("error", android.util.Log.getStackTraceString(error)) }
        finally {
            result.putString("steps", steps.toString())
            if (result.containsKey("error")) ui?.let { runCatching {
                result.putString("log", shell(it, "logcat -d -b main,system -v time -t 5000").lines()
                    .filter { line -> Regex("DESKTOP |CALLS |NOTICES |START u0|AndroidRuntime:").containsMatchIn(line) }.map { line -> line.take(190) }.takeLast(34).joinToString(" | "))
            } }
            ui?.let { runCatching { shell(it, "input keyevent KEYCODE_ENDCALL"); shell(it, "settings put global newera_gsm cancel:$CALLER") } }
            runCatching { vdm?.close() }
            ui?.dropShellPermissionIdentity()
        }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    private fun smallCall(view: View): View? {
        if (view.isShown && view.contentDescription?.endsWith("Show its buttons") == true) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) smallCall(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun button(view: View, label: String): View? {
        if (view.isShown && view.hasOnClickListeners() && view.contentDescription?.toString() == label) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) button(view.getChildAt(i), label)?.let { return it }
        return null
    }

    private fun field(owner: Any, name: String): Any? = AndroidDesktopActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(owner)
    private fun shell(ui: UiAutomation, command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { it.readBytes().toString(Charsets.UTF_8) }
    private fun onMain(test: Instrumentation, action: () -> Unit) {
        var failure: Throwable? = null
        test.runOnMainSync { failure = runCatching(action).exceptionOrNull() }
        failure?.let { throw it }
    }
    private fun <T> read(test: Instrumentation, action: () -> T): T {
        var value: Result<T>? = null
        test.runOnMainSync { value = runCatching(action) }
        return checkNotNull(value).getOrThrow()
    }
    private fun await(what: String, millis: Long = 12_000, state: () -> String = { "" }, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + millis
        while (!condition()) { check(SystemClock.elapsedRealtime() < end) { "Timed out waiting for $what ${state()}" }; SystemClock.sleep(100) }
    }
}
