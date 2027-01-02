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
import com.headswap.desk.dex.*
import com.headswap.desk.embed.EmbeddedSessionRegistry
import com.headswap.desk.notify.CarNotices
import com.headswap.desk.notify.NoticeRules
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Notifications and the calls of a messenger on the real car page, with apps that post them as Android's own example does:
 * the bell, the card, its answers, a spoken one inside the card, the way through several with the finger and the knob, the
 * list, the page that is meant, and a call without the page of its app.
 */
internal object NoticeProbe {
    private const val FIXTURES = "com.newera.app.test"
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
            shell(automation, "pm grant ${context.packageName} android.permission.RECORD_AUDIO")
            shell(automation, "pm grant $FIXTURES android.permission.POST_NOTIFICATIONS")
            shell(automation, "appops set $FIXTURES USE_FULL_SCREEN_INTENT allow")
            // Android 16 quiets an app that posts as fast as this test, and says so with a card of its own.
            shell(automation, "settings put system notification_cooldown_enabled 0")
            shell(automation, "cmd notification allow_listener ${context.packageName}/com.headswap.desk.cluster.ClusterNavigationListener")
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
            val images = HandlerThread("qa-notices-images").apply { start() }
            try {
                val intent = Intent(context, DelegatedDesktopService::class.java)
                    .setAction(DelegatedDesktopService.BIND_ACTION_PREFIX + "notices-" + SystemClock.uptimeMillis())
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
                            last[0]?.let { shot -> File(folder, "notices-$what.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                        }
                        /** What is in front on each display. */
                        fun scene() = shell(automation, "dumpsys activity activities").lines().map(String::trim)
                            .filter { it.startsWith("Display #") || "ResumedActivity" in it || it.startsWith("* Hist") }.joinToString(" / ") { it.take(150) }.take(1500)
                        /** What a driver reads on the cards, and nothing else of the page. */
                        fun texts() = read(test) { page().let { p -> val board = (field(p, "notices\$delegate") as Lazy<*>).value
                            words(board!!.javaClass.getMethod("getView").invoke(board) as View) } }
                        fun board() = (field(page(), "notices\$delegate") as Lazy<*>).value as com.headswap.desk.desktop.NoticeBoard
                        fun bell() = field(page(), "bellButton") as View
                        fun said(view: View) = read(test) { view.contentDescription?.toString().orEmpty() }
                        fun ring() = onMain(test) { check(bell().isShown && bell().performClick()) { "The bell does nothing" } }
                        fun pile() = com.headswap.desk.desktop.NoticeBoard::class.java.getDeclaredField("pile").apply { isAccessible = true }.get(board()) as View
                        /** A finger on the card. Up leads to the older one below it, as in a list. */
                        fun swipe(up: Boolean) {
                            val at = android.graphics.Rect().also { place -> onMain(test) { pile().getGlobalVisibleRect(place) } }
                            val from = SystemClock.uptimeMillis()
                            fun send(action: Int, way: Float) = onMain(test) {
                                val event = MotionEvent.obtain(from, SystemClock.uptimeMillis(), action, at.exactCenterX(), at.exactCenterY() + if (up) -way else way, 0)
                                page().window.decorView.dispatchTouchEvent(event); event.recycle()
                            }
                            send(MotionEvent.ACTION_DOWN, 0f)
                            for (i in 1..6) { SystemClock.sleep(16); send(MotionEvent.ACTION_MOVE, i * 15f) }
                            send(MotionEvent.ACTION_UP, 90f)
                        }
                        fun sheet() = field(page(), "noticeSheet") as? android.app.Dialog
                        fun listed() = read(test) { words(checkNotNull(sheet()?.window) { "No list" }.decorView) }
                        fun press(label: String) {
                            var found: View? = null
                            await("the button $label", 8_000, { texts() }) { found = read(test) { button(page().window.decorView, label) }; found != null }
                            onMain(test) { found!!.performClick() }
                        }
                        fun told(file: String) = shell(automation, "run-as $FIXTURES cat files/$file").trim()
                        /**
                         * What a tap in the car brought to the app. Android 13 delivers it in turn with all that waits in the background,
                         * which takes seconds right after a start and is the same for its own shade. Later ones have to be quick.
                         */
                        fun reached(what: String, file: String, words: String) {
                            val from = SystemClock.elapsedRealtime()
                            if (runCatching { await(what, 8_000) { told(file) == words } }.isSuccess) return
                            val waiting = shell(automation, "dumpsys activity broadcasts").lines().map(String::trim)
                                .filter { Regex("^(Active|Pending|Ordered).*roadcast|^BroadcastRecord|^BroadcastProcessQueue|nextReceiver|curReceiver=").containsMatchIn(it) }.take(12).joinToString(" / ") { it.take(170) }
                            val came = runCatching { await(what, 40_000) { told(file) == words } }.isSuccess
                            if (came && android.os.Build.VERSION.SDK_INT < 34) { step("$what only after ${SystemClock.elapsedRealtime() - from} ms"); return }
                            error("$what: ${if (came) "after ${SystemClock.elapsedRealtime() - from} ms" else "never"}, “${told(file)}”. Waiting: $waiting")
                        }
                        fun post(what: String) { shell(automation, "am broadcast --include-stopped-packages -n $FIXTURES/com.headswap.desk.qa.NoticeFixture --es do $what"); step("post $what") }
                        fun reads(what: String, text: String, millis: Long = 10_000) = await("$what ($text)", millis, { texts() + " connected=${CarNotices.connected} phone=${CarNotices.notices.size}" }) { text in texts() }

                        // What only older notifications need, on the Android that has to know it.
                        for (hours in listOf(0, 3, 30, 300)) check(System.currentTimeMillis().let { NoticeRules.ago(it - hours * 3_600_000L, it) }.isNotEmpty())
                        shell(automation, "run-as $FIXTURES sh -c 'rm -f files/notice-*'")
                        await("Android to give NewEra the notifications", 15_000) { CarNotices.connected }
                        // Other probes and Android itself may have left something behind, and the cards are counted here.
                        onMain(test) { CarNotices.dismiss(CarNotices.notices.map { it.key }) }
                        await("the old notifications to go", 8_000, { "${CarNotices.notices.size} stay" }) { CarNotices.notices.none { it.clearable && !it.silent } }
                        post("message")
                        reads("the card that slides in", "Shall we meet at seven?")
                        await("the bell to count it", 3_000, { said(bell()) }) { said(bell()) == "New notifications, 1" }
                        check("Sam Test" in texts() && "Reply" in texts() && "At seven" in texts()) { "The card lacks something: ${texts()}" }
                        picture("1-card")
                        // On a slow emulator the picture takes longer than the card stays. A tap on the bell brings it back.
                        if ("At seven" !in texts()) { step("the card had gone again"); ring() }
                        press("At seven")
                        reached("the suggested answer in the app", "notice-reply.txt", "At seven")
                        await("the card to go after the answer", 5_000, ::texts) { "Sam Test" !in texts() }

                        // A spoken answer. Its words stand inside the card, where its buttons were, and nothing covers them.
                        // The words come from the test: what the speech service understands is not in the hands of NewEra.
                        val voice = (field(page(), "voice\$delegate") as Lazy<*>).value as com.headswap.desk.desktop.DesktopVoice
                        val card = { label: String -> checkNotNull(button(pile(), label)) { "No $label in the card: ${words(pile())}" } }
                        ring(); reads("the card for a spoken answer", "Sam Test")
                        onMain(test) {
                            card("Reply").performClick()
                            check(voice.active) { "Nobody listens: ${words(page().window.decorView)}" }
                            card("Cancel").performClick()
                            check(!voice.active) { "Cancel goes on listening" }
                            card("Reply").performClick()
                            voice.heard("I will be there", true, emptyList())
                        }
                        reads("the words in the card", "I will be there")
                        check("Sam Test" in texts() && "At seven" !in texts()) { "The words do not stand in place of the buttons: ${texts()}" }
                        onMain(test) { card("Say more").performClick(); voice.heard("in ten minutes", true, emptyList()) }
                        reads("one more sentence", "I will be there in ten minutes")
                        picture("1b-spoken")
                        onMain(test) {
                            val send = card("Send"); val seen = android.graphics.Rect(); val frame = android.graphics.Rect()
                            check(send.getGlobalVisibleRect(seen) && pile().getGlobalVisibleRect(frame) && frame.contains(seen) && seen.width() == send.width && seen.height() == send.height) {
                                "Send is not whole: $seen of ${send.width}x${send.height} in $frame" }
                            check(minOf(seen.width(), seen.height()) >= 48 * page().resources.displayMetrics.density) { "Send is too small: $seen" }
                        }
                        check(told("notice-reply.txt") == "At seven") { "Sent without a tap: ${told("notice-reply.txt")}" }
                        press("Send")
                        reached("the spoken answer in the app", "notice-reply.txt", "I will be there in ten minutes")
                        result.putString("answer", "a suggested and a spoken answer reached the app without its page")

                        // Two conversations and a second message: one card, and a way through them.
                        post("second"); reads("the second conversation", "The parcel is here")
                        await("the bell to count both", 3_000, { said(bell()) }) { said(bell()) == "New notifications, 2" }
                        ring()
                        await("the bell to be quiet again", 3_000, { said(bell()) }) { said(bell()) == "Notifications, 2" }
                        check("1 of 2" in texts() && "Alex Test" in texts()) { "The card does not count: ${texts()}" }
                        swipe(up = true); reads("the older one after a swipe up", "2 of 2"); reads("the older one after a swipe up", "Sam Test")
                        swipe(up = false); reads("the newer one after a swipe down", "1 of 2"); reads("the newer one after a swipe down", "Alex Test")
                        onMain(test) { check(com.headswap.desk.desktop.DesktopHardwareUi.rotate(parent, 1)) { "The knob did not lead to the next card" } }
                        reads("the card below", "2 of 2"); reads("the card below", "Sam Test")
                        picture("2-below")
                        onMain(test) { check(com.headswap.desk.desktop.DesktopHardwareUi.rotate(parent, -1)) }
                        reads("the card above", "1 of 2")
                        press("All notifications, 1 of 2")
                        await("the list", 6_000) { read(test) { sheet()?.isShowing == true } }
                        picture("3-list")
                        check(listed().let { "The parcel is here" in it && it.indexOf("Alex Test") in 0 until it.indexOf("Sam Test") && "Clear all" in it }) { "The list lacks a row, or the newest is not the first: ${listed()}" }
                        // The knob of the car reaches what stands in a row, and Back closes the list and nothing else.
                        onMain(test) {
                            fun there() = sheet()?.window?.decorView?.findFocus()?.contentDescription?.toString()
                            val met = ArrayList<String?>()
                            while (there() != "Reply to Alex Test") { met += there(); check(met.size < 12 && com.headswap.desk.desktop.DesktopHardwareUi.rotate(parent, 1)) { "The knob does not reach the answer: $met" } }
                            val back = checkNotNull(com.headswap.desk.desktop.DesktopHardwareUi.captureBack(parent))
                            check(back.modal && back.dispatch()) { "Back does not belong to the list" }
                        }
                        check(read(test) { sheet()?.isShowing != true }) { "Back did not close the list" }
                        result.putString("pile", "two conversations, one card, finger and knob lead through them, and the list shows both, the newest first")

                        // Read aloud with the voice of the phone, heard where the directions are heard.
                        val sound = context.getSystemService(android.media.AudioManager::class.java)
                        fun speaks() = sound.activePlaybackConfigurations.any { it.audioAttributes.usage == android.media.AudioAttributes.USAGE_ASSISTANT }
                        val voices = context.packageManager.queryIntentServices(Intent("android.intent.action.TTS_SERVICE"), 0).map { it.serviceInfo.packageName }
                        ring()
                        val from = SystemClock.elapsedRealtime()
                        press("Read it aloud")
                        val heard = runCatching { await("the voice", 12_000) { speaks() } }.isSuccess
                        result.putString("aloud", "voices of $voices, heard=$heard after ${SystemClock.elapsedRealtime() - from} ms, ${texts()}")
                        check(heard || voices.isEmpty()) { "Nobody reads: voices $voices ${shell(automation, "logcat -d -s TextToSpeech:* TTS:* HeadSwap:* NewEra:*").lines().takeLast(14)}" }
                        if (heard) {
                            picture("4-aloud")
                            press("Stop reading")
                            await("silence", 5_000) { !speaks() }
                            reads("the card after reading", "1 of 2")
                        }
                        onMain(test) { board().hideCard() }

                        // A tap opens the app in the car, and then the page that the notification means.
                        onMain(test) { page().let { p -> ((field(p, "notices\$delegate") as Lazy<*>).value as com.headswap.desk.desktop.NoticeBoard).open(
                            CarNotices.notices.first { it.pkg == FIXTURES && it.who == "Alex Test" }.key) } }
                        await("the page of the notification in the car", 20_000, { told("notice-page.txt") + " openKey=${field(page(), "openKey")}" }) {
                            told("notice-page.txt").removePrefix("page display=").toIntOrNull()?.let { it > 0 && it != parent } == true }
                        await("the notification to go, as on the phone", 8_000) { CarNotices.notices.none { it.pkg == FIXTURES && it.who == "Alex Test" } }
                        picture("4-opened")
                        result.putString("open", "${told("notice-page.txt")}, car page $parent")

                        // A messenger calls. Its own page stays closed.
                        post("ring"); reads("the call", "Robin Test")
                        picture("5-rings")
                        check("call" in texts()) { texts() }
                        press("Answer")
                        // Says at once that the tap was taken, unless the app was even quicker.
                        check("Answering…" in texts() || told("notice-call.txt") == "answer") { "The card does not show the tap: ${texts()}" }
                        reached("the answer in the app", "notice-call.txt", "answer")
                        reads("the running call", "0:")
                        picture("6-runs")
                        press("Hang up")
                        reached("the end in the app", "notice-call.txt", "end")
                        await("the card of the call to go", 8_000, ::texts) { "Robin Test" !in texts() }
                        post("ring"); reads("the second call", "Robin Test")
                        onMain(test) { check(com.headswap.desk.desktop.DesktopHardwareUi.key(parent, android.view.KeyEvent.KEYCODE_ENDCALL)) { "The red button of the steering wheel did nothing" } }
                        reached("the refusal in the app", "notice-call.txt", "decline")
                        result.putString("call", "answered, ended and declined without a page of the app")

                        // What is cleared in the car is cleared on the phone.
                        post("second"); reads("another message", "The parcel is here")
                        ring(); press("All notifications, 1 of 2")
                        await("the list", 6_000) { read(test) { sheet()?.isShowing == true } }
                        onMain(test) { checkNotNull(button(sheet()!!.window!!.decorView, "Clear all")) { "Nothing clears all" }.performClick() }
                        await("the phone to clear it", 8_000) { "pkg=$FIXTURES" !in shell(automation, "dumpsys notification --noredact").lines().filter { "NotificationRecord(" in it }.joinToString() }
                        // Some systems keep one of their own that nobody can clear, such as the serial console of an emulator.
                        fun kept() = CarNotices.notices.filter { !it.clearable }
                        await("the empty list", 5_000, { "${kept().size} stay: ${listed()}" }) { kept().size == CarNotices.notices.size && "The parcel is here" !in listed() &&
                            "Clear all" !in listed() && (if (kept().isEmpty()) "No notifications" in listed() else "No notifications" !in listed() && kept().all { it.who in listed() }) }
                        onMain(test) { sheet()?.dismiss() }
                        val left = CarNotices.waiting
                        await("the bell with what is left, $left", 3_000, { said(bell()) }) { said(bell()).let { if (left == 0) it == "Notifications" else "$left" in it } }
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
                    .filter { line -> Regex("DESKTOP |NOTICES |CALLS |APP NOT OPENED|START u0|AndroidRuntime").containsMatchIn(line) }.map { line -> line.take(190) }.takeLast(34).joinToString(" | "))
            } }
            ui?.let { runCatching { shell(it, "am broadcast --include-stopped-packages -n $FIXTURES/com.headswap.desk.qa.NoticeFixture --es do clear") } }
            runCatching { vdm?.close() }
            ui?.dropShellPermissionIdentity()
        }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    private fun words(view: View): String = when {
        !view.isShown -> ""
        view is TextView -> "${view.text} | "
        view is ViewGroup -> (0 until view.childCount).joinToString("") { words(view.getChildAt(it)) }
        else -> ""
    }
    private fun button(view: View, label: String): View? {
        if (view.isShown && view.hasOnClickListeners() && (view.contentDescription ?: (view as? TextView)?.text)?.toString() == label) return view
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
