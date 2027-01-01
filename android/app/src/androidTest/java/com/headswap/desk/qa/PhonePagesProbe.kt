package com.headswap.desk.qa

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import com.headswap.desk.dex.*
import com.headswap.desk.reserve.WebBanner
import java.io.File

/**
 * The pages of NewEra on the phone as somebody uses them away from home: a phone in Arabic without Wi-Fi, an activation
 * that has to say what it waits for, and a Cancel that cancels.
 */
internal object PhonePagesProbe {
    private val arabic = Regex("[\\u0600-\\u06FF]")

    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        val context = test.targetContext
        val ui = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val prefs = DexPrefs(context)
        val storage = context.getSharedPreferences("headswap_dex", Context.MODE_PRIVATE)
        val saved = storage.all.toMap()
        var page: Activity? = null
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator required" }
            shell(ui, "pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
            if (Build.VERSION.SDK_INT >= 37) shell(ui, "pm grant ${context.packageName} android.permission.ACCESS_LOCAL_NETWORK")
            prefs.desktopMode = DesktopModePolicy.ANDROID_DESKTOP
            prefs.activationMethod = ActivationMethod.WIFI
            prefs.initialSetupCompleted = true
            prefs.initialSetupInProgress = false
            prefs.initialSetupAutoPending = false
            prefs.independentRecoveryWithoutWifi = false
            prefs.autoConnectUsb = false
            prefs.hasPaired = true

            await("the language of the phone", 30_000) {
                arabic.containsMatchIn(systemName(context)) || run {
                    shell(ui, "cmd locale set-app-locales ${context.packageName} --user 0 --locales ar")
                    SystemClock.sleep(1_000)
                    false
                }
            }
            page = open(test)
            var root = checkNotNull(page).window.decorView
            capture(test, ui, "home")
            onUi(test) { root.row("Help").performClick() }
            check("Common questions" in read(test) { root.words() }) { "Help on the home page did not open the answers" }
            onUi(test) { root.row("Back").performClick() }
            check(read(test) { root.row("Help").isShown }) { "Back from Help must return home" }
            onUi(test) { root.row("Settings").performClick() }
            capture(test, ui, "settings")
            val search = read(test) { root.nodes().filterIsInstance<EditText>().single { it.isShown } }
            onUi(test) { search.setText("  WI-FI   cable ") }
            check(read(test) { root.words() }.let { "Connection" in it && "Sound" !in it }) { "The search did not look for both words" }
            capture(test, ui, "settings-search")
            onUi(test) { root.row("Connection").performClick() }
            check("Connect with" in read(test) { root.words() }) { "The result did not open Connection" }
            onUi(test) { root.row("Back").performClick() }
            check(read(test) { search.isShown && search.text.toString() == "  WI-FI   cable " }) { "Back lost the search" }
            onUi(test) { search.setText("xyz123") }
            check(read(test) { root.words().any { it.startsWith("No matching settings") } }) { "Nothing found, and nothing said" }
            onUi(test) { root.row("Back").performClick() }
            check(read(test) { search.isShown && search.text.isEmpty() } && "Sound" in read(test) { root.words() }) { "The first Back must leave the search only" }
            result.putString("settingsSearch", "found, opened, kept on Back, nothing found, left")
            val seen = mutableListOf<String>()
            for (name in listOf("Permissions", "Activation", "Your car", "Picture", "Sound", "Phone screen", "Instrument cluster", "Updates", "Help")) {
                onUi(test) { root.row(name).performClick() }
                test.waitForIdleSync()
                onUi(test) {
                    seen += root.words().filter(arabic::containsMatchIn).map { "$name: $it" }
                    // The phone app of the phone makes the calls. NewEra only wants to know that there is one.
                    if (name == "Permissions") {
                        check("Phone state" in root.words()) { "No row Phone state" }
                        for (row in listOf("Place calls", "Answer calls", "Contacts", "Recent calls")) check(row !in root.words()) { "NewEra still asks for $row" }
                    }
                    root.row("Back").performClick()
                }
                test.waitForIdleSync()
            }
            check(seen.isEmpty()) { "Words in the language of the phone: $seen" }
            result.putString("language", "nine pages stay English on an Arabic phone")
            onUi(test) { root.row("Back").performClick() }
            result.putString("heldBefore", ProviderHold.of(ui))
            result.putString("webBanner", webBanner(test, ui, checkNotNull(page), result))
            result.putString("heldAfter", ProviderHold.of(ui))
            result.putString("idleHome", mainThread { SystemClock.sleep(8_000) })

            result.putString("heldLater", ProviderHold.of(ui))
            shell(ui, "svc wifi disable")
            await("Wi-Fi to be off", 15_000) { !WirelessDebugging.onWifi(context) }
            await("the home page to ask for Wi-Fi", 5_000) { read(test) { root.words() }.let { "Activation needs Wi-Fi" in it && "Connect to Wi-Fi" in it } }
            result.putString("homeWithoutWifi", "says what is missing")

            test.runOnMainSync { check(PhonePairingService.start(context, allowWithoutNotification = true) != null) }
            val began = SystemClock.elapsedRealtime()
            await("the activation to say that Wi-Fi is missing", 8_000) { "not connected to Wi-Fi" in PhonePairingService.snapshot.message }
            result.putLong("activationSaysSoAfterMs", SystemClock.elapsedRealtime() - began)
            onUi(test) { root.row("Settings").performClick(); root.row("Activation").performClick() }
            await("the reason why rows are dimmed", 5_000) { AccessLockPolicy.Lock.ACTIVATING.why in read(test) { root.words() } }
            onUi(test) { root.row("Back").performClick(); root.row("Back").performClick() }

            shell(ui, "svc wifi enable")
            // Twice in forty runs the emulator stayed without a network. What Android says about it tells that from a fault of NewEra.
            await("Wi-Fi to be back", 60_000, { "Android says: ${shell(ui, "cmd wifi status").lines().map(String::trim).filter(String::isNotEmpty).joinToString(" / ").take(600)}" }) { WirelessDebugging.onWifi(context) }
            await("the activation to go on by itself", 8_000) { "not connected to Wi-Fi" !in PhonePairingService.snapshot.message }
            check(PhonePairingService.active) { "The activation ended instead: ${PhonePairingService.snapshot.message}" }
            result.putString("wifiCameBack", "the activation went on by itself")
            result.putString("activatingHome", mainThread { SystemClock.sleep(6_000) })

            // The button that the page shows, not the service behind it.
            await("a Cancel that can be tapped", 5_000) { read(test) { root.button("Cancel")?.isEnabled == true } }
            val tapped = SystemClock.elapsedRealtime()
            onUi(test) { checkNotNull(root.button("Cancel")).performClick() }
            await("the activation to end", 5_000) { !PhonePairingService.active }
            result.putLong("cancelledAfterMs", SystemClock.elapsedRealtime() - tapped)
            await("the button to offer the activation again", 5_000) { read(test) { root.button("Activate")?.isEnabled == true } }
        } catch (error: Throwable) {
            result.putString("error", android.util.Log.getStackTraceString(error))
        } finally {
            runCatching {
                test.runOnMainSync { PhonePairingService.snapshot.attempt?.let { PhonePairingService.cancel(context, it) } }
                context.stopService(Intent(context, PhonePairingService::class.java))
                onUi(test) { page?.finish() }
                shell(ui, "svc wifi enable")
                shell(ui, "cmd locale set-app-locales ${context.packageName} --user 0 --locales \"\"")
                val edit = storage.edit().clear()
                saved.forEach { (key, value) -> when (value) {
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is Long -> edit.putLong(key, value)
                    is Float -> edit.putFloat(key, value)
                    is String -> edit.putString(key, value)
                    is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
                } }
                edit.commit()
            }
        }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    /**
     * The banner that is a page, with pages of this probe: no ad network is asked, and the browser is never reached either,
     * because the monitor takes the request before it.
     */
    private fun webBanner(test: Instrumentation, ui: UiAutomation, page: Activity, result: Bundle): String {
        val browser = IntentFilter(Intent.ACTION_VIEW).apply { for (scheme in listOf("https", "http", "intent", "market")) addDataScheme(scheme); addCategory(Intent.CATEGORY_BROWSABLE) }
        val monitor = test.addMonitor(browser, Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true)
        val content = page.findViewById<FrameLayout>(android.R.id.content)
        val density = page.resources.displayMetrics.density
        fun link(to: String, target: String) = "<a href='$to' target='$target' style='display:block;width:320px;height:50px;background:#2a6'>ad</a>"
        fun frame(inside: String) = "<iframe width='320' height='50' frameborder='0' scrolling='no' srcdoc=\"<body style='margin:0'>$inside</body>\"></iframe>"
        val did = mutableListOf<String>()
        fun case(name: String, body: String, came: Boolean, tap: Boolean, opens: Int, free: Boolean = true) {
            var answer: Boolean? = null
            val before = monitor.hits
            val banner = read(test) {
                WebBanner(page, "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='margin:0'>$body</body></html>",
                    false, { free }, 4_000L) { answer = it }.also {
                    content.addView(it, FrameLayout.LayoutParams((320 * density).toInt(), (50 * density).toInt(), android.view.Gravity.CENTER))
                    it.show(true)
                }
            }
            try {
                await("an answer of the page: $name", 15_000, { "no answer" }) { answer != null }
                check(answer == came) { "$name: an ad came = $answer" }
                SystemClock.sleep(1_500) // Time for a page that wants to move by itself.
                check(monitor.hits == before) { "$name: it opened something without a tap" }
                if (name == "frame") capture(test, ui, "web-banner")
                result.putString("held: $name", ProviderHold.of(ui))
                if (tap) {
                    val place = read(test) { IntArray(2).also(banner::getLocationOnScreen) }
                    val down = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, place[0] + 160 * density, place[1] + 25 * density, 0)
                        event.source = InputDevice.SOURCE_TOUCHSCREEN
                        ui.injectInputEvent(event, true)
                        event.recycle()
                        SystemClock.sleep(60)
                    }
                    if (opens > 0) await("the browser: $name", 5_000, { "${monitor.hits - before} requests" }) { monitor.hits > before }
                    SystemClock.sleep(1_000)
                }
                check(monitor.hits - before == opens) { "$name: ${monitor.hits - before} pages opened instead of $opens" }
                check(read(test) { page.hasWindowFocus() }) { "$name: NewEra is no longer in front" }
                did += name
            } finally { onUi(test) { content.removeView(banner); banner.close() } }
        }
        try {
            val ad = "https://example.invalid/ad"
            case("link", link(ad, "_blank"), came = true, tap = true, opens = 1)
            case("frame", frame(link(ad, "_blank")), came = true, tap = true, opens = 1)
            case("frame over the top", frame(link(ad, "_top")), came = true, tap = true, opens = 1)
            case("with the car", frame(link(ad, "_blank")), came = true, tap = true, opens = 0, free = false)
            case("another app", link("intent://ad#Intent;scheme=market;end", "_top"), came = true, tap = true, opens = 0)
            case("by itself", link(ad, "_blank") + "<script>setTimeout(function(){window.open('$ad');alert('x');location.href='$ad'},300)</script>", came = true, tap = false, opens = 0)
            case("nothing", "", came = false, tap = false, opens = 0)
        } finally { test.removeMonitor(monitor) }
        return did.joinToString()
    }

    private fun capture(test: Instrumentation, ui: UiAutomation, name: String) {
        test.waitForIdleSync()
        val folder = checkNotNull(test.targetContext.getExternalFilesDir(null))
        val screenshot = checkNotNull(ui.takeScreenshot()) { "Could not capture $name" }
        try {
            File(folder, "phone-$name.png").outputStream().use { check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { screenshot.recycle() }
    }

    /** What Android itself would call a permission now. */
    private fun systemName(context: Context): String = context.packageManager.let { pm ->
        pm.getPermissionInfo(Manifest.permission.READ_PHONE_STATE, 0).loadLabel(pm).toString()
    }

    /** What the page costs: processor time of the main thread, and how long a tap would have to wait for it. */
    private fun mainThread(during: () -> Unit): String {
        val main = Handler(Looper.getMainLooper())
        val pid = android.os.Process.myPid()
        fun spent() = File("/proc/self/task/$pid/schedstat").readText().trim().split(' ')[0].toLong() / 1_000_000
        val waits = java.util.Collections.synchronizedList(mutableListOf<Long>())
        val busy = java.util.concurrent.ConcurrentHashMap<String, Int>()
        val stacks = Thread {
            try {
                while (true) {
                    val stack = Looper.getMainLooper().thread.stackTrace
                    if (stack.isNotEmpty() && stack.none { it.methodName == "nativePollOnce" }) {
                        // The innermost lines of NewEra: what the page waits for. The probe's own beat is not work of the page.
                        val own = stack.filter { ("headswap" in it.className || "newera" in it.className) && "PhonePagesProbe" !in it.className }
                            .take(3).joinToString("<") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                        // Without a line of NewEra: what Android does there, from the message inwards.
                        val from = stack.indexOfLast { it.methodName == "dispatchMessage" }
                        val within = (if (from > 0) stack.take(from) else stack.toList()).filterNot { it.methodName.startsWith("access$") }
                        busy.merge(own.ifEmpty { "Android:" + (within.takeLast(5).reversed() + within.take(1))
                            .joinToString(">") { "${it.className.substringAfterLast('.')}.${it.methodName}" } }, 1, Int::plus)
                    }
                    Thread.sleep(4)
                }
            } catch (_: InterruptedException) { }
        }
        val probe = Thread {
            try {
                while (true) {
                    val sent = SystemClock.uptimeMillis()
                    main.post { waits += SystemClock.uptimeMillis() - sent }
                    Thread.sleep(25)
                }
            } catch (_: InterruptedException) { }
        }
        val from = SystemClock.elapsedRealtime()
        val before = spent()
        probe.start(); stacks.start()
        during()
        probe.interrupt(); stacks.interrupt(); probe.join(); stacks.join()
        val cpu = spent() - before
        val sorted = synchronized(waits) { waits.sorted() }
        return "cpuMs=$cpu of ${SystemClock.elapsedRealtime() - from}, a tap waits p95=${sorted[sorted.size * 95 / 100]} max=${sorted.last()} ms; samples: " +
            busy.entries.sortedByDescending { it.value }.take(14).joinToString(" ") { "${it.value}×${it.key}" }
    }

    private fun open(test: Instrumentation): Activity {
        val page = test.startActivitySync(Intent(Intent.ACTION_MAIN).setClass(test.targetContext, DexSetupActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        await("the page", 10_000, { "in front is " + shell(test.uiAutomation, "dumpsys window").lines().filter { "mCurrentFocus" in it || "mFocusedApp" in it }
            .joinToString(" ") { it.trim() } + ", the page is ${if (page.isDestroyed) "gone" else "there"}" }) { read(test) { page.window.decorView.hasWindowFocus() } }
        return page
    }

    private fun await(what: String, forMs: Long, instead: () -> String = { "the activation says: ${PhonePairingService.snapshot.message}" }, condition: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + forMs
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < until) { "Waited in vain for $what; ${instead()}" }
            SystemClock.sleep(50)
        }
    }

    private fun View.nodes(): Sequence<View> = sequence {
        yield(this@nodes)
        if (this@nodes is ViewGroup) for (i in 0 until childCount) yieldAll(getChildAt(i).nodes())
    }
    private fun View.words(): List<String> = nodes().filter { it.isShown }
        .flatMap { sequenceOf((it as? TextView)?.text, it.contentDescription, it.stateDescription) }.filterNotNull().map { it.toString() }.toList()
    private fun View.row(label: String) = nodes().firstOrNull { it.isShown && it.isClickable && it.contentDescription == label } ?: error("No row $label in ${words()}")
    private fun View.button(label: String) = nodes().filterIsInstance<Button>().firstOrNull { it.isShown && it.text.toString() == label }

    private fun <T> read(test: Instrumentation, what: () -> T): T {
        var answer: Result<T>? = null
        test.runOnMainSync { answer = runCatching(what) }
        return checkNotNull(answer).getOrThrow()
    }
    private fun onUi(test: Instrumentation, run: () -> Unit) = read(test, run)
    private fun shell(ui: UiAutomation, command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { String(it.readBytes()) }
}
