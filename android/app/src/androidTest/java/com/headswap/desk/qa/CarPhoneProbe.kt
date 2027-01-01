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
import com.headswap.desk.dex.*
import com.headswap.desk.embed.EmbeddedSessionRegistry
import com.headswap.desk.phone.*
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * NewEra Phone on the real car page, with calls of the emulator. Every button is pressed by a touch at its place, so one
 * that lies under something else does not count. tools/qa/device_check.py saves the contacts beforehand and makes the calls.
 */
internal object CarPhoneProbe {
    private const val SARA = "+966501234567" // Saved as 050 123 4567.
    private const val STRANGER = "0112223344"
    private const val WIDTH = 1280
    private const val HEIGHT = 720
    private const val SWITCH = "REQUEST_SWITCH_WAITING_OR_HOLDING_AND_ACTIVE"
    private const val ANSWER = "> ANSWER"
    private val WORTH = Regex("SWITCH_WAITING|HANGUP|LAST_CALL_FAIL|RILJ.*(ANSWER|UDUB|CURRENT_CALLS)|DialerCall.*DISCONN|holdCall|unholdCall|PHONE |DESKTOP |START u0|E AndroidRuntime|E/AndroidRuntime")

    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        val steps = StringBuilder()
        val begun = SystemClock.elapsedRealtime()
        fun step(what: String) { steps.append(SystemClock.elapsedRealtime() - begun).append(' ').append(what).append("; ") }
        var ui: UiAutomation? = null
        var vdm: AutoCloseable? = null
        val context = test.targetContext
        val name = context.packageName
        val ownBefore = DexPrefs(context).ownPhoneApp
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator required" }
            val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            ui = automation
            for (permission in PhoneChoice.calls + PhoneChoice.lists + "android.permission.BLUETOOTH_CONNECT") shell(automation, "pm grant $name $permission")
            shell(automation, "cmd appops set $name MANAGE_ONGOING_CALLS allow")
            check(CarCallService.allowed(context)) { "Android does not let NewEra see the calls" }
            DexPrefs(context).ownPhoneApp = false
            fun asShell() = automation.adoptShellPermissionIdentity(DelegatedDesktopAccess.ADD_TRUSTED_DISPLAY, DelegatedDesktopAccess.INJECT_EVENTS,
                DelegatedDesktopAccess.REAL_GET_TASKS, DelegatedDesktopAccess.MEDIA_CONTENT_CONTROL, ShellDisplayIme.PERMISSION, "android.permission.DUMP")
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
            val images = HandlerThread("qa-phone-images").apply { start() }
            try {
                val intent = Intent(context, DelegatedDesktopService::class.java)
                    .setAction(DelegatedDesktopService.BIND_ACTION_PREFIX + "car-phone-" + SystemClock.uptimeMillis())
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
                        fun phone() = (field(page(), "carPhone\$delegate") as Lazy<*>).value as CarPhone
                        fun board() = CarPhone::class.java.getDeclaredField("board").apply { isAccessible = true }.get(phone()) as CallBoard

                        fun picture(what: String) {
                            test.waitForIdleSync()
                            SystemClock.sleep(700)
                            val folder = checkNotNull(context.getExternalFilesDir(null))
                            last[0]?.let { shot -> File(folder, "car-phone-$what.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                        }
                        fun nodes() = read(test) { all(phone().view).filter { it.isShown }.toList() }
                        fun words() = read(test) { all(phone().view).filter { it.isShown }.mapNotNull { (it as? TextView)?.text?.toString()?.takeIf(String::isNotBlank) }.toList() }
                        fun named(label: String): View? = nodes().let { shown ->
                            shown.firstOrNull { it.contentDescription?.toString() == label } ?: shown.firstOrNull { (it as? TextView)?.text?.toString() == label }
                                ?: shown.firstOrNull { it.contentDescription?.toString()?.startsWith(label) == true }
                        }
                        fun press(label: String) {
                            await("\"$label\" on the car screen", 10_000, { words().toString() }) { named(label) != null }
                            SystemClock.sleep(250)
                            val view = checkNotNull(named(label)) { "\"$label\" went away: ${words()}" }
                            val place = IntArray(2); view.getLocationInWindow(place)
                            val x = place[0] + view.width / 2f; val y = place[1] + view.height / 2f
                            val root = page().window.decorView
                            val down = SystemClock.uptimeMillis()
                            fun touch(action: Int) = onMain(test) { MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0).let { root.dispatchTouchEvent(it); it.recycle() } }
                            touch(MotionEvent.ACTION_DOWN); SystemClock.sleep(60); touch(MotionEvent.ACTION_UP)
                            step("pressed $label")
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
                        fun open() = onMain(test) { AndroidDesktopActivity::class.java.getDeclaredMethod("openPhone").apply { isAccessible = true }.invoke(page()) }

                        // Nothing of the phone lies above the map while nobody uses it.
                        check(words().isEmpty()) { "Shown without a reason: ${words()}" }
                        /** The phone stands in the dock while it is open, and only then. */
                        fun inDock() = (field(page(), "dockEntries") as List<*>).any { (it as DesktopAppCatalog.Entry).packageName == PhoneChoice.ownPackage(context) }
                        check(!inDock()) { "The phone stands in the dock although nobody opened it" }
                        open()
                        await("the page of the phone", 10_000) { phone().isOpen && named("Contacts") != null }
                        await("the phone in the dock", 3_000) { inDock() }
                        onMain(test) { phone().leave() }
                        SystemClock.sleep(300)
                        check(inDock()) { "The phone left the dock although it was only left" }
                        open()
                        press("Contacts")
                        await("the contacts", 15_000, { words().toString() }) { words().let { "Sara Ahmad" in it && "\u0645\u062d\u0645\u062f \u0627\u0644\u0639\u062a\u064a\u0628\u064a" in it } }
                        picture("1-contacts")
                        press("Favorites")
                        await("the favorites", 8_000, { words().toString() }) { words().let { "Sara Ahmad" in it && "\u0645\u062d\u0645\u062f \u0627\u0644\u0639\u062a\u064a\u0628\u064a" !in it } }
                        result.putString("lists", "names and favorites of the phone")
                        press("Search")
                        await("the search", 8_000) { phone().editing }
                        picture("2-search")
                        onMain(test) { phone().back() }
                        await("the end of the search", 8_000) { !phone().editing && named("Keypad") != null }
                        check(named("5") == null) { "The keys are shown although nobody asked for them" }
                        press("Keypad")
                        for (key in "727") press(key.toString())
                        await("Sara by the keys", 8_000, { words().toString() }) { "Sara Ahmad" in words() }
                        picture("2-typed")
                        onMain(test) { phone().back() }
                        onMain(test) { phone().close() }
                        check(!phone().isOpen)
                        await("the dock without the phone", 3_000) { !inDock() }
                        onMain(test) { check(phone().command("call sara")) { "\"Call Sara\" was not understood" } }
                        await("Sara by her name", 8_000, { words().toString() }) { "Sara Ahmad" in words() }
                        result.putString("found", "by keys and by voice")
                        onMain(test) { phone().close() }

                        /** What was shown for a call is gone with it. */
                        fun mapAgain(what: String) = await(what, 8_000, { "${words()} ${board()}" }) { !phone().isOpen && words().isEmpty() }
                        /** What Android asked the modem for since the last look away, and whether a call is left. */
                        fun radio() = shell(automation, "logcat -d -b radio -v brief -t 3000")
                        val telecom = context.getSystemService(android.telecom.TelecomManager::class.java)
                        /**
                         * The modem of the emulator sometimes loses a call that it was told to take or to put on hold; the probe
                         * modem-alone counts such losses without NewEra. Then the call is really over, Android has asked for that change,
                         * and nobody has asked for an end. Anything else is a fault.
                         */
                        fun lostByModem(asked: String) = board().idle && !telecom.isInCall && radio().let { asked in it && "HANGUP" !in it && "UDUB" !in it }
                        var lost = 0
                        fun afterLoss() {
                            step("the modem lost the call")
                            check(++lost < 15) { "The modem of the emulator lost $lost calls" }
                            // The emulator itself still holds the call, and the same number cannot ring again before it is gone.
                            modem("cancel:$SARA")
                            mapAgain("the map after the lost call")
                            SystemClock.sleep(2_500)
                        }
                        fun pressAndListen(label: String) { shell(automation, "logcat -b radio -c"); press(label) }
                        fun holdAndResume(): Boolean {
                            pressAndListen("Hold")
                            await("the call on hold", 10_000, { "${board()} car=$parent ${scene()}" }) { board().front?.state == CarCall.State.HELD || lostByModem(SWITCH) }
                            if (board().idle) return false
                            press("Resume")
                            await("the call again", 10_000, { "${board()} car=$parent ${scene()}" }) { board().front?.state == CarCall.State.ACTIVE || lostByModem(SWITCH) }
                            return !board().idle
                        }
                        /** Somebody calls while the map is in front, and the call is taken. */
                        fun take(): Unit {
                            modem("call:$SARA")
                            await("the incoming call", 15_000, { "${words()} $steps" }) { named("Answer") != null }
                            check("Sara Ahmad" in words()) { "The caller has no name: ${words()}" }
                            picture("3-ringing")
                            pressAndListen("Answer")
                            await("the call", 15_000, { "${board()} ${words()}" }) { board().front?.state == CarCall.State.ACTIVE || lostByModem(ANSWER) }
                            if (board().idle) { afterLoss(); return take() }
                            check(board().full) { "Android did not give NewEra the call itself: ${board()}" }
                            check(!phone().isOpen) { "The page covered the map" }
                            picture("4-strip")
                            press("Sara Ahmad")
                            await("the page of the call", 8_000) { phone().isOpen && named("Keypad") != null }
                            picture("5-call")
                        }
                        take()
                        press("Mute")
                        await("silence", 8_000, { "${board().sound}" }) { board().sound?.muted == true }
                        press("Muted")
                        await("the microphone", 8_000, { "${board().sound}" }) { board().sound?.muted == false }
                        // Hold and Resume have to work. Only a call that the modem has lost is made again.
                        while (!holdAndResume()) { afterLoss(); take() }
                        result.putString("hold", "held and resumed; calls lost by the modem until then: $lost")

                        press("Keypad"); press("5")
                        picture("6-keys")
                        press("End call")
                        await("the end", 15_000, { "${board()}" }) { board().idle }
                        mapAgain("the map again")
                        // An end that Android asks for is seen in the log of the radio. Without that lostByModem would prove nothing.
                        check("HANGUP" in radio()) { "The log of the radio does not show the end of a call" }
                        result.putString("incoming", "name, answer, mute, hold, keypad, end")

                        // Nobody answers.
                        modem("call:$STRANGER")
                        await("the second call", 15_000, { words().toString() }) { named("Decline") != null }
                        modem("cancel:$STRANGER")
                        await("the end of ringing", 15_000, { words().toString() }) { named("Decline") == null }
                        open()
                        press("Recents")
                        await("the calls", 15_000, { nodes().mapNotNull { it.contentDescription }.toString() }) {
                            val rows = nodes().mapNotNull { it.contentDescription?.toString() }
                            rows.any { it.startsWith("Sara Ahmad") } && rows.any { it.filter(Char::isDigit).startsWith(STRANGER) || it.filter(Char::isDigit).startsWith("966" + STRANGER.drop(1)) }
                        }
                        fun rows() = nodes().mapNotNull { it.contentDescription?.toString() }.filter { it.any(Char::isDigit) || "Sara" in it }
                        picture("7-recents")
                        press("Missed")
                        // Sara was answered just now. She may be here with calls that the emulator lost earlier, and then as missed ones.
                        fun stranger(row: String) = STRANGER.drop(1) in row.filter(Char::isDigit)
                        await("the missed calls alone", 8_000, { rows().toString() }) { rows().let { all -> all.any(::stranger) && all.all { "Missed" in it } } }
                        result.putString("recents", "with names, and the missed call alone")
                        // Edit takes it out of the list of the phone, after a question.
                        press("Edit")
                        await("the sign beside the call", 8_000, { "${rows()} ${context.checkSelfPermission("android.permission.WRITE_CALL_LOG")}" }) { rows().any { it.startsWith("Delete ") } }
                        press(rows().first { it.startsWith("Delete ") && stranger(it) })
                        await("the question before deleting", 8_000) { phone().dialog?.isShowing == true }
                        check(calls(context, STRANGER) == 1) { "Deleted without an answer" }
                        onMain(test) { checkNotNull(phone().dialog).getButton(-1).performClick() }
                        await("the call to be gone", 10_000, { "${calls(context, STRANGER)} ${rows()}" }) { calls(context, STRANGER) == 0 && rows().none(::stranger) }
                        check(calls(context, "") > 0) { "The other calls are gone too" }
                        result.putString("edit", "deletes one call after a question")
                        press("Voicemail")
                        await("the mailbox", 8_000, { words().toString() }) { words().any { it == "Call voicemail" || it == "No voicemail" } }
                        picture("7-voicemail")

                        // Calling from the car.
                        press("Keypad")
                        var typed = ""
                        for (key in "0501234567") {
                            press(key.toString()); typed += key
                            await("the digits $typed", 3_000, { "${words()} focus=${page().hasWindowFocus()} ${scene()}" }) { words().any { it.filter(Char::isDigit) == typed } }
                        }
                        press("Call")
                        await("the call from the car", 20_000, { "${board()} ${words()} car=$parent ${scene()}" }) { board().front?.outgoing == true }
                        await("its page", 8_000) { phone().isOpen && named("End call") != null }
                        check("Sara Ahmad" in words()) { "Whom? ${words()}" }
                        picture("8-calling")
                        press("End call")
                        await("the end of it", 15_000, { "${board()}" }) { board().idle }
                        result.putString("outgoing", "called, shown, ended")
                        SystemClock.sleep(2_500)
                        onMain(test) { phone().close() }
                        mapAgain("the map after a call from the car")

                        // Without the operation there is less to do, and a call can be taken all the same.
                        automation.dropShellPermissionIdentity()
                        shell(automation, "cmd appops set $name MANAGE_ONGOING_CALLS default")
                        while (true) {
                            modem("call:$SARA")
                            await("the call without the service", 20_000, { "${board()} ${words()}" }) { named("Answer") != null }
                            result.putString("without the service", "${board().full} ${words()}")
                            pressAndListen("Answer")
                            await("the call without the service to be taken", 15_000, { "${board()}" }) { board().front != null || lostByModem(ANSWER) }
                            if (!board().idle) break
                            afterLoss()
                        }
                        press("End call")
                        await("the end without the service", 15_000, { "${board()}" }) { board().idle }
                        mapAgain("the map after a call without the service")
                        shell(automation, "cmd appops set $name MANAGE_ONGOING_CALLS allow")

                        // Bluetooth is in sight, and one tap brings Android's own question.
                        shell(automation, "cmd bluetooth_manager disable")
                        open()
                        await("the word about Bluetooth", 20_000, { "${HandsFree.status(context)} ${words()}" }) { named("Turn on") != null }
                        picture("9-bluetooth")
                        press("Turn on")
                        var asked = ""
                        await("the question about Bluetooth", 12_000, { shell(automation, "dumpsys activity activities").lines().filter { "topResumedActivity" in it || "ResumedActivity" in it }.joinToString() }) {
                            asked = shell(automation, "dumpsys activity activities").lines().firstOrNull { "ResumedActivity" in it && "RequestPermission" in it }.orEmpty().trim()
                            asked.isNotEmpty()
                        }
                        picture("10-question")
                        result.putString("bluetooth question", asked)
                        shell(automation, "input -d $parent keyevent KEYCODE_BACK")
                        SystemClock.sleep(800)
                        shell(automation, "cmd bluetooth_manager enable")
                        await("Bluetooth", 20_000, { "${HandsFree.status(context)} ${words()}" }) { HandsFree.status(context).state != HandsFree.State.OFF && named("Turn on") == null }
                        result.putString("bluetooth after", "${HandsFree.status(context).state} ${phone().isOpen}")
                        onMain(test) { phone().close() }

                        // The person wants the phone's own app instead. Opening an app in the car takes the rights of the shell again.
                        asShell()
                        val own = PhoneChoice.ownPackage(context)
                        DexPrefs(context).ownPhoneApp = true
                        open()
                        await("the phone's own app", 12_000, {
                            val listed = (field(page(), "entries") as List<*>).let { all -> "${all.size}/${all.count { (it as DesktopAppCatalog.Entry).packageName == own }}" }
                            val pane = checkNotNull(field(page(), "pane"))
                            fun inside(name: String) = pane.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(pane)
                            // What Android itself says about that app, also about pages that are switched off.
                            val pages = own?.let { context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(it),
                                android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS) }.orEmpty().joinToString { it.activityInfo.let { page -> "${page.name} on=${page.enabled}/${page.applicationInfo.enabled} exported=${page.exported}" } }
                            "$own android=[$pages] offered=${PhoneChoice.ownEntry(context)?.className} openKey=${field(page(), "openKey")} launching=${field(page(), "launching")} listed=$listed newera=${phone().isOpen} " +
                                "window=${inside("current") != null} wanted=${inside("wanted")} view=${inside("view")} car=$parent ${scene()}"
                        }) { own != null && "${field(page(), "openKey")}".contains(own) }
                        check(!phone().isOpen)
                        picture("11-own-app")
                        result.putString("own app", "$own (${PhoneChoice.ownApp(context)})")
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
            // Who ended or refused something: the modem of the emulator, Android or NewEra. The numbers here belong to nobody.
            if (result.containsKey("error")) ui?.let { runCatching {
                result.putString("phone log", (shell(it, "logcat -d -b radio,main,system -v time -t 6000").lines()
                    .filter { line -> WORTH.containsMatchIn(line) }.map { line -> line.take(190) }.takeLast(34)).joinToString(" | "))
            } }
            DexPrefs(context).ownPhoneApp = ownBefore
            ui?.let { runCatching { shell(it, "cmd bluetooth_manager enable"); shell(it, "settings put global newera_gsm cancel:$SARA") } }
            runCatching { vdm?.close() }
            ui?.dropShellPermissionIdentity()
        }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    /** Android's own list. "" counts all of it. */
    private fun calls(context: Context, number: String): Int = checkNotNull(context.contentResolver.query(android.provider.CallLog.Calls.CONTENT_URI,
        arrayOf(android.provider.CallLog.Calls.NUMBER), null, null, null)).use { row ->
        generateSequence { if (row.moveToNext()) row.getString(0).orEmpty() else null }.count { number.drop(1) in it.filter(Char::isDigit) }
    }
    private fun all(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(all(view.getChildAt(i)))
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
