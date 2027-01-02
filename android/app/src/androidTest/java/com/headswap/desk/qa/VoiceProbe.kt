package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.*
import android.view.MotionEvent
import com.headswap.desk.dex.*
import com.headswap.desk.embed.EmbeddedSessionRegistry
import com.headswap.desk.voice.*
import java.util.concurrent.Executors

/** Spoken words in an app of another author: the search opens and starts, a message waits for Send, a password stays empty. */
internal object VoiceProbe {
    private const val WORDS = "coffee near me \u0642\u0647\u0648\u0629"
    private const val WIDTH = 1000
    private const val HEIGHT = 560

    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        var ui: UiAutomation? = null
        var scene: VdmFunctionalProbe.Scene? = null
        val owner = Any()
        val calls = Executors.newSingleThreadExecutor()
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish") && Build.VERSION.SDK_INT >= 33)
            val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            ui = automation
            val always = listOf(DelegatedDesktopAccess.ADD_TRUSTED_DISPLAY, DelegatedDesktopAccess.ADD_ALWAYS_UNLOCKED_DISPLAY,
                DelegatedDesktopAccess.INJECT_EVENTS, DelegatedDesktopAccess.REAL_GET_TASKS, DelegatedDesktopAccess.MEDIA_CONTENT_CONTROL,
                ShellDisplayIme.PERMISSION, "android.permission.DUMP", "android.permission.WAKE_LOCK")
            automation.adoptShellPermissionIdentity(*always.toTypedArray())
            // As in a running activation: what reading needs is only lent.
            DelegatedDesktopInstrumentation.grants(DelegatedDesktopInstrumentation.Grants(automation, always))
            val borrowed = ShellFields.permissions.last()
            val active = VdmFunctionalProbe.Scene(test, automation).also { scene = it }
            active.start()
            EmbeddedSessionRegistry.activate(owner, active.remote, active.parent, calls, DesktopModePolicy.ANDROID_DESKTOP,
                128, nativeLifetime = active.gateway.nativeProducerLifetime ?: active.remote.asBinder())
            val output = VdmFunctionalProbe.Frames(WIDTH, HEIGHT).also(active.frames::add)
            val uid = Process.myUid()
            val handle = EmbeddedSessionRegistry.create(uid, output.reader.surface, Binder(), active.parent, WIDTH, HEIGHT, 128,
                ownDesktop = true, fullscreen = true)
            val desktop = active.context.createDisplayContext(checkNotNull(active.displays.getDisplay(active.parent)))
            val steps = StringBuilder()
            val begin = SystemClock.elapsedRealtime()
            fun step(what: String) { steps.append(SystemClock.elapsedRealtime() - begin).append(' ').append(what).append("; ") }
            val screen = object : VoiceScreen {
                override fun fields() = EmbeddedSessionRegistry.fields(handle).also { all ->
                    step("sees " + all?.map { "${it.kind}${if (it.focused) "*" else ""}${if (it.length < 0) "" else "(${it.length})"}@${it.centerX},${it.centerY}" })
                }
                override fun tap(field: ScreenField) {
                    step("taps ${field.kind}")
                    val x = field.centerX.toFloat(); val y = field.centerY.toFloat()
                    EmbeddedSessionRegistry.touch(uid, handle, MotionEvent.ACTION_DOWN, x, y)
                    Thread.sleep(45)
                    EmbeddedSessionRegistry.touch(uid, handle, MotionEvent.ACTION_UP, x, y)
                }
                override fun press(key: VoiceScreen.Key) = EmbeddedSessionRegistry.edit(handle, when (key) {
                    VoiceScreen.Key.SELECT_ALL -> ChildEditKeys.SELECT_ALL
                    VoiceScreen.Key.END -> ChildEditKeys.END
                    VoiceScreen.Key.PASTE -> ChildEditKeys.PASTE
                    VoiceScreen.Key.ENTER -> ChildEditKeys.ENTER
                }).also { step("pressed $key: $it") }
                override fun open(door: VoiceScreen.Door, words: String) = false
                override fun clipboard(words: String?) =
                    if (words == null) VoiceClipboard.release(desktop) else VoiceClipboard.put(desktop, words)
                override fun pause(millis: Long) = Thread.sleep(millis)
                override fun keyboard() = EmbeddedSessionRegistry.keyboard(handle)
                override fun hideKeyboard() { if (keyboard()?.shown == true) EmbeddedSessionRegistry.back(uid, handle) }
            }
            /** As in the desktop: the look for the keyboard begins with the end of the tap. Returns what it found, and after how long. */
            fun tapped(x: Float, y: Float): Pair<CarKeyboard?, Long> {
                EmbeddedSessionRegistry.touch(uid, handle, MotionEvent.ACTION_DOWN, x, y)
                Thread.sleep(45)
                val from = SystemClock.elapsedRealtime()
                val touch = Thread { EmbeddedSessionRegistry.touch(uid, handle, MotionEvent.ACTION_UP, x, y) }.apply { start() }
                val seen = FieldTap(screen).await { true }
                touch.join()
                return seen to SystemClock.elapsedRealtime() - from
            }
            fun page() = shell(automation, "run-as ${active.fixturePackage} cat files/voice.txt").trim()
            fun told(page: String, what: String) = Regex(" $what=(\\d+)").find(page)?.groupValues?.get(1)?.toLong()
            fun shows(what: String) = page().startsWith("$what focus=")
            fun open(name: String) {
                val last = told(page(), "born")
                shell(automation, "run-as ${active.fixturePackage} rm -f files/voice.txt")
                EmbeddedSessionRegistry.launch(uid, handle, active.fixturePackage, VoiceFixture::class.java.name + "$" + name)
                // The page before is still in front for a while, and it may be of the same kind.
                await(name, ::page) { page().let { it.startsWith(name) && told(it, "born").let { born -> born != null && born != last } } }
                SystemClock.sleep(700)
            }
            fun kinds() = screen.fields()?.map { it.kind.name + if (it.focused) "*" else "" }.toString()
            try {
                open("Search")
                val started = SystemClock.elapsedRealtime()
                result.putString("searchPage", kinds() + " in ${SystemClock.elapsedRealtime() - started} ms")
                check(active.context.checkSelfPermission(borrowed) != PackageManager.PERMISSION_GRANTED) { "$borrowed was not given back" }
                var said = VoiceDelivery(screen).deliver(WORDS)
                await("search", ::page) { shows("Search box=[$WORDS] done=[$WORDS] password=[]") }
                check(said == VoiceDelivery.Result.SEARCHED) { "search: $said" }

                open("Chat")
                result.putString("chatPage", kinds())
                said = VoiceDelivery(screen).deliver(WORDS)
                await("message", ::page) { shows("Chat box=[$WORDS] done=[] password=[]") }
                check(said == VoiceDelivery.Result.MESSAGE) { "message: $said" }
                // The number of letters, by which NewEra knows that the words have arrived. Up to Android 15 the keyboard tells it.
                result.putString("cursor", shell(automation, "dumpsys input_method").lines().map(String::trim)
                    .filter { Regex("urClient=|client state for|mActive=|CurImeId|CursorSel|mCurrentEditorInfo|initialSel|packageName=${active.fixturePackage}").containsMatchIn(it) }
                    .take(40).joinToString(" | "))
                val letters = screen.fields()?.firstOrNull { it.kind == ScreenField.Kind.MESSAGE }?.length
                check(letters == WORDS.length) { "The box tells $letters letters of ${WORDS.length}" }
                SystemClock.sleep(600)
                check(shows("Chat box=[$WORDS] done=[] password=[]")) { "It was sent without the driver: ${page()}" }
                check(VoiceDelivery(screen).send()) { "No send button" }
                await("send", ::page) { shows("Chat box=[] done=[$WORDS] password=[]") }
                result.putString("steps", steps.toString())
                val clip = desktop.getSystemService(ClipboardManager::class.java)
                automation.adoptShellPermissionIdentity(*(always + "android.permission.READ_CLIPBOARD_IN_BACKGROUND").toTypedArray())
                try { await("clearing the clipboard", { "the words are still there" }) { !clip.hasPrimaryClip() } }
                finally { automation.adoptShellPermissionIdentity(*always.toTypedArray()) }
                result.putString("words", "searched, written, sent only on demand; password untouched")

                // An assistant sees nothing here. The list of views does.
                open("Quiet")
                result.putString("quietPage", kinds())
                said = VoiceDelivery(screen).deliver(WORDS)
                await("message in a page without assistants", ::page) { shows("Quiet box=[$WORDS] done=[] password=[]") }
                check(said == VoiceDelivery.Result.MESSAGE) { "quiet message: $said" }

                // And here there are no views. The keyboard knows that there is a place for words.
                open("Drawn")
                EmbeddedSessionRegistry.touch(uid, handle, MotionEvent.ACTION_DOWN, WIDTH / 2f, HEIGHT / 2f)
                EmbeddedSessionRegistry.touch(uid, handle, MotionEvent.ACTION_UP, WIDTH / 2f, HEIGHT / 2f)
                SystemClock.sleep(500)
                result.putString("drawnPage", kinds())
                result.putString("keyboard", shell(automation, "dumpsys input_method").lines().map(String::trim)
                    .filter { Regex("urClient=|DisplayId|inputType=|packageName=|EditorInfo").containsMatchIn(it) }.take(24).joinToString(" | "))
                said = VoiceDelivery(screen).deliver(WORDS)
                await("words in a drawn page", ::page) { shows("Drawn box=[$WORDS] done=[$WORDS] password=[]") }
                check(said == VoiceDelivery.Result.SEARCHED) { "drawn search: $said" }

                // A tap on a field: the keyboard comes, and the words go where it writes.
                open("Chat")
                val message = checkNotNull(screen.fields()?.firstOrNull { it.kind == ScreenField.Kind.MESSAGE }) { "no message box" }
                val idle = SystemClock.elapsedRealtime().let { from -> repeat(20) { screen.keyboard() }; (SystemClock.elapsedRealtime() - from) / 20f }
                check(screen.keyboard()?.shown == false) { "a keyboard before the tap: ${screen.keyboard()}" }
                val (nothing, patience) = tapped(WIDTH / 2f, HEIGHT - 60f)
                check(nothing == null) { "a tap beside the field: $nothing" }
                val (field, after) = tapped(message.centerX.toFloat(), message.centerY.toFloat())
                val kind = field?.kind(screen::fields)
                result.putString("tapOnField", "$kind, $field after $after ms, one look $idle ms, a tap on nothing $patience ms")
                check(kind == ScreenField.Kind.MESSAGE) { "the tapped box: $kind, $field now=${screen.keyboard()}, page ${kinds()}" }
                val spoken = VoiceDelivery(screen)
                said = spoken.deliverHere(WORDS, kind)
                await("words in the tapped box", ::page) { shows("Chat box=[$WORDS] done=[] password=[]") }
                check(said == VoiceDelivery.Result.MESSAGE) { "tapped message: $said" }
                check(tapped(message.centerX.toFloat(), message.centerY.toFloat()).first == null) { "listens again although the keyboard is open" }
                spoken.putKeyboardAway()
                await("closing the keyboard", { "${screen.keyboard()}" }) { screen.keyboard()?.shown == false }
                check(shows("Chat box=[$WORDS] done=[] password=[]")) { "the page after closing the keyboard: ${page()}" }

                // A password is typed, never spoken: its field stands just above the magnifier.
                open("Search")
                val magnifier = checkNotNull(screen.fields()?.firstOrNull()) { "no magnifier" }
                val (secret, looked) = tapped(WIDTH / 2f, magnifier.centerY - 80f)
                // On a slow phone the keyboard may come later than NewEra looks for it. Then it has nothing to say either.
                runCatching { await("the keyboard of the password", { "${screen.keyboard()}" }) { screen.keyboard()?.shown == true } }
                val typed = screen.keyboard()
                result.putString("tapOnPassword", "$secret after $looked ms, keyboard $typed")
                check(secret == null && typed?.shown == true && typed.field == null) { "a password: $secret $typed" }

                // The keyboard is busy, as it is when it starts. The keys wait for it, and nothing is written twice or lost.
                val keyboard = shell(automation, "settings get secure default_input_method").trim().substringBefore('/')
                val slow = StringBuilder()
                for (round in 1..3) {
                    open("Search")
                    val pid = shell(automation, "pidof $keyboard").trim()
                    val stopped = pid.isNotEmpty() && "uid=0" in shell(automation, "su 0 id")
                    if (stopped) shell(automation, "su 0 kill -STOP $pid")
                    val wake = Thread { SystemClock.sleep(1_500L * round); if (stopped) shell(automation, "su 0 kill -CONT $pid") }.apply { start() }
                    val from = SystemClock.elapsedRealtime()
                    try { said = VoiceDelivery(screen).deliver(WORDS) } finally { wake.join() }
                    slow.append("$stopped $said after ${SystemClock.elapsedRealtime() - from} ms; ")
                    val seen = runCatching { await("search with a slow keyboard", ::page) { shows("Search box=[$WORDS] done=[$WORDS] password=[]") }; SystemClock.sleep(1_500); page() }
                    slow.append(seen.getOrElse { it.message.orEmpty() }).append(" | ")
                    result.putString("slowKeyboard", slow.toString())
                    check(seen.isSuccess && shows("Search box=[$WORDS] done=[$WORDS] password=[]")) { "slow keyboard $round: $slow" }
                }

                // The app goes on to its next page while the words come. For the record: nobody can tell beforehand which page gets them.
                val changes = StringBuilder()
                for (ahead in longArrayOf(200, 700, 1_200)) {
                    open("Search")
                    VoiceDelivery(screen).deliver(WORDS)
                    await("the search before the next page", ::page) { shows("Search box=[$WORDS] done=[$WORDS] password=[]") }
                    val searches = told(page(), "searches") ?: 0
                    val mark = steps.length
                    EmbeddedSessionRegistry.launch(uid, handle, active.fixturePackage, VoiceFixture::class.java.name + "\$Search")
                    SystemClock.sleep(ahead)
                    val answer = runCatching { VoiceDelivery(screen).deliver(WORDS).name }.getOrElse { it.message.orEmpty() }
                    val until = SystemClock.elapsedRealtime() + 4_000
                    fun searched() = (told(page(), "searches") ?: 0) > searches
                    while (!searched() && SystemClock.elapsedRealtime() < until) SystemClock.sleep(150)
                    changes.append("$ahead ms ahead: $answer, searched=${searched()}; ")
                    if (!searched()) changes.append(steps.substring(mark)).append(page())
                }
                result.putString("nextPage", changes.toString())

                // A message that comes late is neither called lost nor written twice.
                open("Chat")
                shell(automation, "pidof $keyboard").trim().takeIf { it.isNotEmpty() && "uid=0" in shell(automation, "su 0 id") }?.let { pid ->
                    shell(automation, "su 0 kill -STOP $pid")
                    val wake = Thread { SystemClock.sleep(2_500); shell(automation, "su 0 kill -CONT $pid") }.apply { start() }
                    val from = SystemClock.elapsedRealtime()
                    try { said = VoiceDelivery(screen).deliver(WORDS) } finally { wake.join() }
                    result.putString("slowMessage", "$said after ${SystemClock.elapsedRealtime() - from} ms")
                    await("message with a slow keyboard", ::page) { shows("Chat box=[$WORDS] done=[] password=[]") }
                    SystemClock.sleep(1_500)
                    check(said == VoiceDelivery.Result.MESSAGE && shows("Chat box=[$WORDS] done=[] password=[]")) { "slow message: $said ${page()}" }
                }

                // What the usual apps of this system show. For the record: they differ between systems.
                shell(automation, "am set-debug-app --persistent com.android.chrome")
                shell(automation, "pm grant com.google.android.youtube android.permission.POST_NOTIFICATIONS")
                for (name in listOf("com.android.settings", "com.android.chrome", "com.google.android.apps.maps", "com.google.android.youtube",
                    "com.google.android.apps.messaging", "com.google.android.dialer")) {
                    val main = active.context.packageManager.getLaunchIntentForPackage(name)?.component ?: continue
                    result.putString("app $name", runCatching {
                        EmbeddedSessionRegistry.launch(uid, handle, name, main.className)
                        SystemClock.sleep(7_000)
                        val from = SystemClock.elapsedRealtime()
                        val seen = kinds() + " in ${SystemClock.elapsedRealtime() - from} ms"
                        val front = EmbeddedSessionRegistry.front(handle)
                        // Which views the page has, to tell one without a search from one that was not understood.
                        val views = shell(automation, "dumpsys activity $name").lines()
                            .mapNotNull { Regex("([\\w$]+)\\{[0-9a-f]+ (V\\S+) \\S+ \\S+ #\\S+ \\w+:id/(\\w+)").find(it)?.destructured?.let { (type, state, id) -> "$type:$state:$id" } }
                            .distinct().let { all -> all.filter { Regex("(?i)search|edit|input|url|query|omni").containsMatchIn(it) }.take(8) + "of ${all.size}:" + all.take(14) }
                            .joinToString(" ")
                        "$seen front=${front?.shown}/${front?.page} $views"
                    }.getOrElse { it.toString() })
                }
            } catch (failed: IllegalStateException) {
                result.putString("steps", steps.toString())
                result.putString("windows", shell(automation, "dumpsys window displays").lines()
                    .filter { "mCurrentFocus" in it || "mFocusedApp" in it || "mDisplayId" in it || "mTopFocused" in it }.joinToString(" | ") { it.trim() })
                result.putString("clipboard", shell(automation, "logcat -d -s ClipboardService:* InputDispatcher:W").lines().takeLast(12).joinToString(" | "))
                throw failed
            } finally { EmbeddedSessionRegistry.release(uid, handle) }
        } catch (error: Throwable) { result.putString("error", android.util.Log.getStackTraceString(error)) }
        finally {
            DelegatedDesktopInstrumentation.grants(null)
            EmbeddedSessionRegistry.deactivate(owner)
            runCatching { scene?.close() }.onFailure { result.putString("cleanupError", it.toString()) }
            EmbeddedSessionRegistry.producerStopped(owner)
            calls.shutdownNow()
            ui?.dropShellPermissionIdentity()
        }
        test.finish(if (result.containsKey("error") || result.containsKey("cleanupError")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    private fun shell(ui: UiAutomation, command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { it.readBytes().toString(Charsets.UTF_8) }

    private fun await(what: String, state: () -> String, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 20_000
        while (!condition()) { check(SystemClock.elapsedRealtime() < end) { "$what timed out: ${state()}" }; SystemClock.sleep(100) }
    }
}
