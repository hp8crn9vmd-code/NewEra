package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.app.KeyguardManager
import android.app.UiAutomation
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import com.headswap.desk.aa.GlRelay
import com.headswap.desk.dex.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * The phone is locked, or its screen times out, on a phone that keeps the car display in its own power group. An emulator
 * does not do that by itself, so the display is made without a group of its own. What counts is the picture that would go
 * to the car, read behind the same relay that a car session uses. Disposable emulator only: the PIN and the time until the
 * screen goes off are set and taken away again.
 */
internal object PhoneSleepProbe {
    private const val PIN = "1234"

    private class Learned : PhoneSleepKeeper.Memory {
        @Volatile var state: CarLock? = null
        @Volatile var proofs = 0
        override val sleepsTogether get() = false
        override fun lock(state: CarLock) { this.state = state }
        override fun sleepTookThePicture() { proofs++ }
        override fun panelTookThePicture() = Unit
    }

    /** [pinRounds]: only the lock with a PIN, so many times, and what Android lays over the car screen meanwhile. */
    @JvmStatic @JvmOverloads fun run(test: Instrumentation, pinRounds: Int = 0, kinds: Boolean = false) {
        val result = Bundle()
        var ui: UiAutomation? = null
        var keeper: PhoneSleepKeeper? = null
        var ownsPin = false
        var timeout: String? = null
        val thread = HandlerThread("phone-sleep-pictures").apply { start() }
        val context = test.targetContext
        val manager = context.getSystemService(DisplayManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator required" }
            check(!keyguard.isDeviceSecure) { "A PIN is set already" }
            val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            ui = automation
            automation.adoptShellPermissionIdentity(DelegatedDesktopAccess.ADD_TRUSTED_DISPLAY,
                DelegatedDesktopAccess.ADD_ALWAYS_UNLOCKED_DISPLAY, "android.permission.INJECT_EVENTS", "android.permission.WAKE_LOCK")
            result.putInt("sdk", Build.VERSION.SDK_INT)
            val encoded = AtomicInteger()
            ImageReader.newInstance(640, 360, PixelFormat.RGBA_8888, 3).use { images ->
                val ground = AtomicInteger()
                val sign = AtomicInteger()
                val map = AtomicReference("")
                images.setOnImageAvailableListener({
                    it.acquireLatestImage()?.use { image ->
                        ground.set(colour(image, 600, 340)); sign.set(colour(image, 100, 260))
                        map.set(map(image))
                        encoded.incrementAndGet()
                    }
                }, Handler(thread.looper))
                val relay = GlRelay(images.surface, 640, 360).also { it.start() }
                val flags = DesktopModePolicy.displayFlags(DesktopModePolicy.ANDROID_DESKTOP, Build.VERSION.SDK_INT, true) and
                    DesktopModePolicy.VIRTUAL_DISPLAY_OWN_DISPLAY_GROUP.inv()
                val display = checkNotNull(manager.createVirtualDisplay("NewEra shared sleep probe", 640, 360, 128, relay.inputSurface, flags))
                var id = display.display.displayId
                /** Pictures so far and the brightest spot of the last one, exactly as a car session sees them. */
                fun car(): Pair<Long, Int> {
                    val got = CountDownLatch(1)
                    var answer = 0L to -1
                    relay.look { frames, brightest -> answer = frames to brightest; got.countDown() }
                    got.await(2, TimeUnit.SECONDS)
                    return answer
                }
                /** The car gets the test app itself: its green ground and its blue sign. The clock of a lock screen is bright as well, and it may lie over a part. */
                fun app(): Boolean = map.get().let { seen -> seen.count { it == 'g' } > 350 && seen.count { it == 'c' } > 10 }
                fun colours() = "app=${app()} ground=#%06x sign=#%06x over it=${foreign(map.get())}".format(ground.get() and 0xffffff, sign.get() and 0xffffff)
                fun bright() = car().second > 100 && app()
                /** It is bright and new pictures come. */
                fun goesOn(forMs: Long) {
                    val before = car()
                    val began = SystemClock.elapsedRealtime()
                    val until = SystemClock.elapsedRealtime() + forMs
                    while (SystemClock.elapsedRealtime() < until) {
                        SystemClock.sleep(500)
                        // Below 0: a slow emulator did not answer in time. That says nothing about the picture, so it is asked again.
                        val seen = generateSequence { car().second }.take(3).firstOrNull { it >= 0 } ?: -1
                        check(power.isInteractive && seen > 100 && app()) {
                            // For how long, how dark, and what lies over the car screen meanwhile.
                            val at = SystemClock.elapsedRealtime()
                            val then = List(4) { car() }.joinToString { "${it.second} (${it.first})" }
                            val over = windows(automation, id)
                            val later = List(20) { SystemClock.sleep(100); car().second }
                            "The car went dark after ${at - began} ms: phone awake=${power.isInteractive}, ${colours()}, brightest=$seen, then $then, then every 100 ms $later; " +
                                "lock screen=${keyguard.isKeyguardLocked}, locked=${keyguard.isDeviceLocked}, black page=${PhoneSleepCover.shown}; ${top(automation)}; then $over; now ${windows(automation, id)}"
                        }
                    }
                    val came = car().first - before.first
                    check(came > forMs / 1_000 * 2) { "The picture of the car stands still: $came in $forMs ms" }
                }
                fun state() = "phone awake=${power.isInteractive}, black page=${PhoneSleepCover.shown}, lock screen=${keyguard.isKeyguardLocked}, " +
                    "locked=${keyguard.isDeviceLocked}, brightest=${car().second}, ${colours()}"
                /** How many pictures came in each second, and their brightest spot. The clock of a lock screen is white as well, but it stands still. */
                fun watch(seconds: Int): List<Pair<Long, Int>> {
                    var before = car().first
                    return List(seconds) {
                        SystemClock.sleep(1_000)
                        val (frames, brightest) = car()
                        (frames - before to brightest).also { before = frames }
                    }
                }
                /** Like a person: opens the page for the PIN and enters it. */
                fun unlock() {
                    repeat(4) { round ->
                        shell(automation, "wm dismiss-keyguard")
                        // Keys that come before the page for the PIN are lost. A slow emulator needs seconds to light its screen.
                        SystemClock.sleep(1_500L * (round + 1))
                        // The keys belong to the phone, whichever screen was touched last.
                        shell(automation, "input -d 0 text $PIN")
                        shell(automation, "input -d 0 keyevent KEYCODE_ENTER")
                        val until = SystemClock.elapsedRealtime() + 3_000L * (round + 1)
                        while (SystemClock.elapsedRealtime() < until) { if (!keyguard.isKeyguardLocked) return; SystemClock.sleep(50) }
                    }
                    error("The PIN did not unlock the phone: ${state()}; ${top(automation)}")
                }
                fun open(overLock: Boolean) {
                    val before = car().first
                    shell(automation, "am start --display $id --ez overLock $overLock -n ${context.packageName}.test/${VirtualDeviceLockFixture::class.java.name}")
                    await("the app on the car display", 20_000) { car().first > before + 5 && bright() }
                }
                fun keep(apart: Boolean?): Learned {
                    val learned = Learned()
                    test.runOnMainSync {
                        keeper?.stop()
                        keeper = PhoneSleepKeeper(context, sessionReady = { true }, carDisplays = { setOf(id) }, confirmed = { apart },
                            picture = CarPictureWatch(Handler(Looper.getMainLooper()), redraw = { false }, look = { relay.look(it); true })::ask,
                            panelOff = { false }, memory = learned).also { it.start() }
                    }
                    SystemClock.sleep(500)
                    return learned
                }
                fun leave() { test.runOnMainSync { keeper?.stop(); keeper = null } }
                fun wake() {
                    shell(automation, "input keyevent KEYCODE_WAKEUP")
                    shell(automation, "wm dismiss-keyguard")
                    await("the phone to wake up") { power.isInteractive && !PhoneSleepCover.shown }
                }
                /** Presses the power button and tells after how long everything was well for good. */
                // When the phone's own screen was off. A slow system needs seconds for that, and the car goes dark only then.
                var phoneOff: Long? = null
                fun press(until: () -> Boolean): Long {
                    val at = SystemClock.elapsedRealtime()
                    phoneOff = null
                    shell(automation, "input keyevent KEYCODE_POWER")
                    var since: Long? = null
                    while (true) {
                        SystemClock.sleep(50)
                        val now = SystemClock.elapsedRealtime()
                        if (phoneOff == null && manager.getDisplay(Display.DEFAULT_DISPLAY)?.state != Display.STATE_ON) phoneOff = now - at
                        if (!until()) since = null else if (since == null) since = now
                        // The lock of Android may come a second after the button.
                        if (since != null && now - since > 2_000) return since - at
                        // The way to sleep is the system's own. From there on NewEra has to be quick.
                        check(phoneOff?.let { now - at - it < 10_000 } ?: (now - at < 20_000)) { "It did not come back, the phone's screen was off after $phoneOff ms: ${state()}" }
                    }
                }
                try {
                    check(DesktopDisplayIsolation.confirmedIndependence(display.display) == false) { "The display has a group of its own" }

                    if (kinds) {
                        // What a lock does to a car display of each kind. Private: only its owner and the apps on it know it.
                        val public = 1; val insecure = 1 shl 5; val group = DesktopModePolicy.VIRTUAL_DISPLAY_OWN_DISPLAY_GROUP
                        fun case(name: String, asked: Int, overLock: Boolean, kept: Boolean) {
                            val told = StringBuilder()
                            runCatching {
                                val other = checkNotNull(manager.createVirtualDisplay("NewEra lock kinds", 640, 360, 128, relay.inputSurface, asked))
                                val usual = id
                                try {
                                    id = other.display.displayId
                                    told.append("flags=0x${other.display.flags.toString(16)} group=${DesktopDisplayIsolation.groupId(other.display)}")
                                    open(overLock)
                                    if (kept) keep(apart = false)
                                    val at = SystemClock.elapsedRealtime()
                                    shell(automation, "input keyevent KEYCODE_POWER")
                                    var last = ""
                                    while (SystemClock.elapsedRealtime() - at < 9_000) {
                                        SystemClock.sleep(150)
                                        val now = "${if (app()) "APP, over it=${foreign(map.get())}" else colours()} awake=${power.isInteractive} lock=${systemUi(automation, id).substringBefore('(')}"
                                        if (now != last) { told.append(" | ${SystemClock.elapsedRealtime() - at} ms $now"); last = now }
                                    }
                                    val before = car().first
                                    SystemClock.sleep(2_000)
                                    told.append(" | END ${if (app()) "APP" else "no app"}, over it=${foreign(map.get())}, ${car().first - before} pictures in 2 s, state=${manager.getDisplay(id)?.state}")
                                } finally {
                                    leave()
                                    other.release()
                                    id = usual
                                    shell(automation, "input keyevent KEYCODE_WAKEUP")
                                    if (ownsPin) unlock() else shell(automation, "wm dismiss-keyguard")
                                    SystemClock.sleep(700)
                                }
                            }.onFailure { told.append(" | FAILED ${it.message?.take(400)}") }
                            result.putString(name, told.toString())
                        }
                        display.setSurface(null)
                        val open = flags; val private = flags and public.inv()
                        for (secure in listOf(false, true)) {
                            if (secure) {
                                ownsPin = true
                                shell(automation, "locksettings set-pin $PIN")
                                await("the PIN") { keyguard.isDeviceSecure }
                            }
                            val lock = if (secure) "pin" else "swipe"
                            for (over in listOf(false, true)) {
                                val app = if (over) "newera page" else "ordinary app"
                                case("$lock, $app, public, kept", open, over, true)
                                case("$lock, $app, private, kept", private, over, true)
                                case("$lock, $app, private+insecure, alone", private or insecure, over, false)
                                case("$lock, $app, private+insecure+group, alone", private or insecure or group, over, false)
                                case("$lock, $app, public+group, alone", open or group, over, false)
                            }
                        }
                        return@use
                    }
                    if (pinRounds > 0) {
                        ownsPin = true
                        shell(automation, "locksettings set-pin $PIN")
                        await("the PIN") { keyguard.isDeviceSecure }
                        var darkRounds = 0
                        repeat(pinRounds) { round ->
                            open(overLock = true)
                            keep(apart = false)
                            val told = StringBuilder()
                            val at = SystemClock.elapsedRealtime()
                            fun ms() = SystemClock.elapsedRealtime() - at
                            shell(automation, "input keyevent KEYCODE_POWER")
                            var last = ""
                            var dark: Long? = null
                            var worst = ""
                            while (ms() < 16_000 && dark == null) {
                                SystemClock.sleep(150)
                                val over = systemUi(automation, id)
                                val seen = car().second
                                val seenMap = map.get()
                                if (foreign(seenMap) > foreign(worst)) worst = seenMap
                                val now = "$over ${if (app()) "the app, over it=${foreign(seenMap)}" else if (seen > 100) "NOT THE APP" else "$seen"}"
                                if (now != last) { told.append(" | ${ms()} ms: $now ${if (app()) "" else colours()}"); last = now }
                                if (ms() > 5_000 && !app()) dark = ms()
                            }
                            if (dark != null) {
                                darkRounds++
                                fun tried(what: String, action: () -> Unit) {
                                    if (app()) return
                                    action()
                                    val since = SystemClock.elapsedRealtime()
                                    while (SystemClock.elapsedRealtime() - since < 3_000 && !app()) SystemClock.sleep(50)
                                    told.append(" | $what: ${colours()} after ${SystemClock.elapsedRealtime() - since} ms, ${systemUi(automation, id)}")
                                }
                                told.append(" | ALL ${windows(automation, id)}")
                                tried("waiting") { }
                                tried("the page once more") { shell(automation, "am start --display $id --ez overLock true -n ${context.packageName}.test/${VirtualDeviceLockFixture::class.java.name}") }
                                tried("the black page once more") {
                                    test.runOnMainSync { PhoneSleepCover.close() }
                                    SystemClock.sleep(300)
                                    test.runOnMainSync { PhoneSleepCover.show(context) }
                                }
                                tried("display size") { display.resize(640, 362, 128); display.resize(640, 360, 128) }
                                tried("asleep and awake") { shell(automation, "input keyevent KEYCODE_SLEEP"); SystemClock.sleep(500); shell(automation, "input keyevent KEYCODE_WAKEUP") }
                            }
                            if (foreign(worst) > 0) told.insert(0, " | MAP $worst")
                            result.putString("round %02d".format(round), "${if (dark == null) "bright" else "DARK after $dark ms"} black page=${PhoneSleepCover.shown} lock=${keyguard.isKeyguardLocked}$told")
                            leave()
                            shell(automation, "input keyevent KEYCODE_WAKEUP")
                            unlock()
                            SystemClock.sleep(500)
                        }
                        result.putString("dark", "$darkRounds of $pinRounds")
                        return@use
                    }

                    // Without the keeper: this is the fault that people see.
                    open(overLock = true)
                    shell(automation, "input keyevent KEYCODE_POWER")
                    await("the car to go dark with the phone", 20_000) { !power.isInteractive && car().second in 0..CarPicture.BLACK }
                    result.putString("without", "the car is dark while the phone sleeps, its display says state ${manager.getDisplay(id)?.state}")
                    wake()

                    // Nobody touches the phone: its screen does not time out, and nothing is locked.
                    open(overLock = false)
                    timeout = shell(automation, "settings get system screen_off_timeout").trim()
                    val plain = keep(apart = false)
                    shell(automation, "settings put system screen_off_timeout 3000")
                    goesOn(7_000)
                    shell(automation, "settings put system screen_off_timeout $timeout")
                    check(plain.state == CarLock.LOCKS)
                    result.putString("timeout", "an ordinary app goes on after the time of the phone's screen")

                    // The power button without a PIN: an ordinary app goes on as well.
                    val back = press { power.isInteractive && PhoneSleepCover.shown && !keyguard.isKeyguardLocked && bright() }
                    goesOn(4_000)
                    check(PhoneSleepCover.shown && top(automation).contains("PhoneSleepCoverActivity")) { "The black page is not in front: ${top(automation)}" }
                    result.putString("swipe", "an ordinary app is back after $back ms, the phone is black")

                    // Many phones change their wallpaper with every lock, and with it the colours of all apps.
                    PhoneColors.change(automation, context)
                    goesOn(3_000)
                    check(PhoneSleepCover.shown && top(automation).contains("PhoneSleepCoverActivity")) { "Other colours of the phone took the black page away: ${top(automation)}" }
                    result.putString("colours", "the black page stays when the phone gets other colours")
                    leave()
                    wake()

                    // Flags that promise independence are not believed when the car goes dark all the same.
                    open(overLock = true)
                    val learned = keep(apart = true)
                    check(learned.state == CarLock.APART)
                    val noticed = press { power.isInteractive && PhoneSleepCover.shown && learned.state == CarLock.TOGETHER && bright() }
                    goesOn(2_000)
                    result.putString("learned", "noticed after $noticed ms, the phone's screen was off after $phoneOff ms, by ${if (learned.proofs == 1) "the picture" else "the state of the display"}")
                    leave()
                    wake()

                    // With a PIN the phone stays locked, and the car shows what the settings say of it ([PhoneSleepText]): up to
                    // Android 15 only the clock of Android's lock, from 16 on the page with the clock over a part of it.
                    val clock = "only the clock" in PhoneSleepText.of(CarLock.LOCKS).detail
                    fun lit() = if (clock) car().second > CarPicture.BLACK && !app() else bright() && foreign(map.get()) < 60
                    open(overLock = true)
                    ownsPin = true
                    shell(automation, "locksettings set-pin $PIN")
                    await("the PIN") { keyguard.isDeviceSecure }
                    keep(apart = false)
                    val locked = press { power.isInteractive && PhoneSleepCover.shown && keyguard.isDeviceLocked && lit() }
                    // The lock screen of Android gives up after ten seconds.
                    if (clock) repeat(60) {
                        SystemClock.sleep(200)
                        check(power.isInteractive && lit()) { "The clock of the lock was expected on the car: ${state()}; ${windows(automation, id)}" }
                    } else goesOn(12_000)
                    check(power.isInteractive) { "The phone went to sleep" }
                    check(keyguard.isDeviceLocked) { "The phone has to stay locked" }
                    check(top(automation).contains("PhoneSleepCoverActivity")) { "The black page is not in front: ${top(automation)}" }
                    result.putString("pin", "the car shows ${if (clock) "the clock of the lock" else "the page, the clock over ${foreign(map.get())} of 288 parts"} after $locked ms, the phone stays locked and black")
                    press { power.isInteractive && !PhoneSleepCover.shown && lit() }
                    SystemClock.sleep(1_500)
                    check(power.isInteractive && keyguard.isDeviceLocked && !top(automation).contains("PhoneSleepCoverActivity")) { "The lock screen was expected: ${top(automation)}" }
                    unlock()
                    val open = SystemClock.elapsedRealtime()
                    while (!app()) {
                        check(SystemClock.elapsedRealtime() - open < 5_000) { "The app does not come back to the car after unlocking: ${state()}; ${windows(automation, id)}" }
                        SystemClock.sleep(20)
                    }
                    val returned = SystemClock.elapsedRealtime() - open
                    while (watch(1).single().let { it.first < 3 || it.second <= 100 || !app() })
                        check(SystemClock.elapsedRealtime() - open < 10_000) { "The car stays dark after unlocking: ${state()}; ${top(automation)}" }
                    goesOn(2_000)
                    result.putString("second", "the next press shows the lock screen, and the app is on the car $returned ms after the PIN")

                    // Android's switch "Power button instantly locks" is off: an ordinary app goes on in spite of the PIN.
                    leave()
                    wake()
                    lockAtOnce(automation, false)
                    open(overLock = false)
                    keep(apart = false)
                    val later = press { power.isInteractive && PhoneSleepCover.shown && !keyguard.isKeyguardLocked && !keyguard.isDeviceLocked && bright() }
                    goesOn(8_000)
                    check(!keyguard.isDeviceLocked && top(automation).contains("PhoneSleepCoverActivity")) { "It was expected to stay open behind the black page: ${state()}; ${top(automation)}" }
                    leave()
                    shell(automation, "input keyevent KEYCODE_SLEEP")
                    await("the lock after the drive", 15_000) { keyguard.isDeviceLocked }
                    result.putString("later", "with a PIN an ordinary app is back after $later ms when the button does not lock at once; after the drive the phone locks itself")
                    lockAtOnce(automation, true)
                    shell(automation, "input keyevent KEYCODE_WAKEUP")
                    // The check is over, and the PIN goes away. A phone is unlocked before that, as in its settings. A person waits
                    // for the screen first. Android 14 takes no keys for good if the page for the PIN is called before it is lit,
                    // and an emulator needs up to four seconds for that.
                    await("the phone's screen") { power.isInteractive && manager.getDisplay(Display.DEFAULT_DISPLAY)?.state == Display.STATE_ON }
                    SystemClock.sleep(4_000)
                    val typed = runCatching { unlock() }.isSuccess
                    shell(automation, "locksettings clear --old $PIN")
                    ownsPin = false
                    if (!typed) {
                        wake()
                        await("the lock screen to go away", 30_000) { !keyguard.isKeyguardLocked && !keyguard.isDeviceSecure }
                    }

                    // After the drive the button does what it always did.
                    leave()
                    shell(automation, "input keyevent KEYCODE_SLEEP")
                    await("the phone to sleep") { !power.isInteractive }
                    SystemClock.sleep(3_000)
                    check(!power.isInteractive) { "The phone was woken after the drive" }
                    check(encoded.get() > 0) { "Nothing reached the encoder" }
                    result.putString("after", "the phone sleeps again")
                } finally {
                    test.runOnMainSync { keeper?.stop() }
                    display.release()
                    relay.stop()
                    // No picture is being read any more when the reader closes.
                    images.setOnImageAvailableListener(null, null)
                    val read = CountDownLatch(1)
                    Handler(thread.looper).post { read.countDown() }
                    read.await(2, TimeUnit.SECONDS)
                }
            }
        } catch (error: Throwable) { result.putString("error", android.util.Log.getStackTraceString(error)) }
        finally {
            ui?.let {
                timeout?.let { ms -> runCatching { shell(it, "settings put system screen_off_timeout $ms") } }
                if (ownsPin) { runCatching { lockAtOnce(it, true) }; runCatching { shell(it, "locksettings clear --old $PIN") } }
                runCatching { PhoneColors.restore(it) }
                runCatching { shell(it, "input keyevent KEYCODE_WAKEUP") }
                runCatching { shell(it, "wm dismiss-keyguard") }
                it.dropShellPermissionIdentity()
            }
            thread.quitSafely()
        }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    private fun colour(image: Image, x: Int, y: Int): Int = image.planes[0].let { plane ->
        val at = y * image.height / 360 * plane.rowStride + x * image.width / 640 * plane.pixelStride
        fun part(offset: Int) = plane.buffer.get(at + offset).toInt() and 0xff
        Color.rgb(part(0), part(1), part(2))
    }

    /** The picture in 32 × 18 letters: g the ground of the test app, c its sign, w white, k black, ? anything else. */
    private fun map(image: Image): String = (0 until 18).joinToString("/") { row ->
        (0 until 32).joinToString("") { column ->
            val colour = colour(image, column * 20 + 10, row * 20 + 10)
            val (red, green, blue) = Triple(Color.red(colour), Color.green(colour), Color.blue(colour))
            when {
                red < 40 && green in 75..185 && blue < 75 -> "g"
                red < 60 && green > 200 && blue > 200 -> "c"
                red > 200 && green > 200 && blue > 200 -> "w"
                red < 30 && green < 30 && blue < 30 -> "k"
                else -> "?"
            }
        }
    }

    /** How many letters are not the ground where the test app draws nothing else: on the right, and under its bits. */
    private fun foreign(map: String): Int = map.split('/').withIndex().sumOf { (row, line) ->
        line.withIndex().count { (column, letter) -> letter != 'g' && (column >= 20 || row >= 10 && column >= 11) }
    }

    /** What a person does in Android's own lock settings. From outside only root may, which this kind of emulator allows. */
    private fun lockAtOnce(ui: UiAutomation, on: Boolean) {
        val call = Class.forName("com.android.internal.widget.ILockSettings\$Stub").getDeclaredField("TRANSACTION_setBoolean").apply { isAccessible = true }.getInt(null)
        val said = shell(ui, "su 0 service call lock_settings $call s16 lockscreen.power_button_instantly_locks i32 ${if (on) 1 else 0} i32 0")
        check(Regex("Parcel\\(\\s*00000000").containsMatchIn(said)) { "Android's lock settings did not take it: $said" }
    }

    private fun systemUi(ui: UiAutomation, id: Int): String = shell(ui, "dumpsys window windows").split(Regex("\\n  Window #")).drop(1)
        .filter { Regex("mDisplayId=$id\\b").containsMatchIn(it) && "com.android.systemui" in it.lineSequence().first() }
        .joinToString("+") { window -> window.lineSequence().first().substringAfter("Window{").substringBefore(" ") + "(" +
            Regex("(ty|isVisible|mPolicyVisibility|mViewVisibility)=\\S+").findAll(window).joinToString(" ") { it.value } + ")" }.ifEmpty { "none" }

    /** The windows on the car display as Android's window manager has them, front first. */
    private fun windows(ui: UiAutomation, id: Int): String {
        val all = shell(ui, "dumpsys window windows").split(Regex("\\n  Window #")).drop(1)
        return all.filter { Regex("mDisplayId=$id\\b").containsMatchIn(it) }.joinToString(" | ", "[", "]") { window ->
            window.lineSequence().first().substringAfter("Window{").substringBefore("}:") + " " +
                Regex("(mHasSurface|isVisible|isReadyForDisplay\\(\\)|mShownAlpha|mAlpha|mLastAlpha|mDrawState|dimAmount|mViewVisibility)=\\S+").findAll(window).joinToString(" ") { it.value }
        }
    }

    private fun top(ui: UiAutomation): String = shell(ui, "dumpsys activity activities").lineSequence()
        .filter { it.contains("ResumedActivity") }.joinToString(" ") { it.trim() }

    private fun await(what: String, forMs: Long = 8_000, done: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + forMs
        while (SystemClock.elapsedRealtime() < until) { if (done()) return; SystemClock.sleep(40) }
        error("Waited in vain for $what")
    }

    private fun shell(ui: UiAutomation, command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { it.readBytes().decodeToString() }
}
