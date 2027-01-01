package com.headswap.desk.qa

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.headswap.desk.dex.*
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
                    if (name == "Permissions") for (row in listOf("Place calls", "Answer calls")) check(root.words().any { it == row }) { "No row $row" }
                    root.row("Back").performClick()
                }
                test.waitForIdleSync()
            }
            check(seen.isEmpty()) { "Words in the language of the phone: $seen" }
            result.putString("language", "nine pages stay English on an Arabic phone")
            result.putString("support", support(test, ui, checkNotNull(page)))
            onUi(test) { root.row("Back").performClick() }
            result.putString("idleHome", mainThread { SystemClock.sleep(8_000) })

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
     * "Support NewEra" asks first and opens the page only on "Open the ad". Nothing is really opened here, because a visit
     * from a test would be a false one: the monitor takes the request before a browser does.
     */
    private fun support(test: Instrumentation, ui: UiAutomation, page: Activity): String {
        val browser = IntentFilter(Intent.ACTION_VIEW).apply { addCategory(Intent.CATEGORY_BROWSABLE); addDataScheme("https") }
        val monitor = test.addMonitor(browser, Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true)
        try {
            fun answer(button: Int, still: Boolean, opened: Int) {
                val sheet = read(test) { ReservePanel.askForSupport(page) { still } }
                capture(test, ui, "support")
                check(monitor.hits == 0) { "A page opened before the answer" }
                onUi(test) { checkNotNull(sheet.getButton(button)).performClick() }
                await("the question to close", 5_000, { "it is still there" }) { !read(test) { sheet.isShowing } }
                check(monitor.hits == opened) { "${monitor.hits} pages opened instead of $opened" }
            }
            answer(DialogInterface.BUTTON_NEGATIVE, still = true, opened = 0)
            answer(DialogInterface.BUTTON_POSITIVE, still = false, opened = 0)
            answer(DialogInterface.BUTTON_POSITIVE, still = true, opened = 1)
        } finally { test.removeMonitor(monitor) }
        return "asks first, opens nothing on Not now or with the car, opens one page on Open the ad"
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
        pm.getPermissionInfo(Manifest.permission.CALL_PHONE, 0).loadLabel(pm).toString()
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
