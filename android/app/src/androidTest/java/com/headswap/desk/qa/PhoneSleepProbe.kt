package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.app.KeyguardManager
import android.app.UiAutomation
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import com.headswap.desk.dex.*
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * The power button on a phone that keeps the car display in its own power group, as many of Samsung and older phones do.
 * An emulator does not do that by itself, so the display is made without a group of its own. Its app is an ordinary one
 * that never asks to be shown over the lock screen. Disposable emulator only: the PIN is set and taken away again.
 */
internal object PhoneSleepProbe {
    private const val PIN = "1234"

    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        var ui: UiAutomation? = null
        var keeper: PhoneSleepKeeper? = null
        var ownsPin = false
        val frames = AtomicInteger()
        val thread = HandlerThread("phone-sleep-frames").apply { start() }
        val context = test.targetContext
        val manager = context.getSystemService(DisplayManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val reported = AtomicReference<Boolean?>()
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator required" }
            check(!keyguard.isDeviceSecure) { "A PIN is set already" }
            val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            ui = automation
            automation.adoptShellPermissionIdentity(DelegatedDesktopAccess.ADD_TRUSTED_DISPLAY,
                DelegatedDesktopAccess.ADD_ALWAYS_UNLOCKED_DISPLAY, "android.permission.INJECT_EVENTS", "android.permission.WAKE_LOCK")
            result.putInt("sdk", Build.VERSION.SDK_INT)
            ImageReader.newInstance(640, 360, PixelFormat.RGBA_8888, 3).use { images ->
                images.setOnImageAvailableListener({ it.acquireLatestImage()?.use { frames.incrementAndGet() } }, Handler(thread.looper))
                val flags = DesktopModePolicy.displayFlags(DesktopModePolicy.ANDROID_DESKTOP, Build.VERSION.SDK_INT, true) and
                    DesktopModePolicy.VIRTUAL_DISPLAY_OWN_DISPLAY_GROUP.inv()
                val display = checkNotNull(manager.createVirtualDisplay("NewEra shared sleep probe", 640, 360, 128, images.surface, flags))
                val id = display.display.displayId
                fun car() = manager.getDisplay(id)?.state
                try {
                    check(DesktopDisplayIsolation.confirmedIndependence(display.display) == false) { "The display has a group of its own" }
                    shell(automation, "am start --display $id -n ${context.packageName}.test/${VirtualDeviceLockFixture::class.java.name}")
                    await("the picture on the car display", 15_000) { frames.get() > 5 }
                    ownsPin = true
                    shell(automation, "locksettings set-pin $PIN")
                    await("the PIN") { keyguard.isDeviceSecure }

                    // Without the keeper: this is the fault that people see.
                    shell(automation, "input keyevent KEYCODE_POWER")
                    await("the car display to sleep with the phone") { !power.isInteractive && car() != Display.STATE_ON }
                    result.putString("without", "phone locked, car display state=${car()}")
                    shell(automation, "input keyevent KEYCODE_WAKEUP")
                    await("the phone to wake up") { power.isInteractive && car() == Display.STATE_ON }

                    test.runOnMainSync {
                        keeper = PhoneSleepKeeper(context, sessionReady = { true }, carDisplays = { setOf(id) }, confirmed = { false },
                            report = { reported.set(it) }).also { it.start() }
                    }
                    val pressed = SystemClock.elapsedRealtime()
                    shell(automation, "input keyevent KEYCODE_POWER")
                    await("the car display to come back") { power.isInteractive && car() == Display.STATE_ON && PhoneSleepCover.shown && keyguard.isDeviceLocked }
                    result.putLong("backAfterMs", SystemClock.elapsedRealtime() - pressed)
                    val before = frames.get()
                    // The lock screen of Android gives up after ten seconds.
                    SystemClock.sleep(14_000)
                    check(power.isInteractive && car() == Display.STATE_ON) { "The car display went dark later: phone awake=${power.isInteractive}, car=${car()}" }
                    check(keyguard.isDeviceLocked) { "The phone has to stay locked" }
                    check(frames.get() > before + 20) { "The car picture stands still: ${frames.get() - before} frames" }
                    check(top(automation).contains("PhoneSleepCoverActivity")) { "The black page is not in front: ${top(automation)}" }
                    result.putString("locked", "phone locked and black, car display on, ${frames.get() - before} pictures in 14 s")

                    shell(automation, "input keyevent KEYCODE_POWER")
                    await("the phone's own screen") { power.isInteractive && !PhoneSleepCover.shown && car() == Display.STATE_ON }
                    SystemClock.sleep(3_000)
                    check(power.isInteractive && keyguard.isDeviceLocked && !top(automation).contains("PhoneSleepCoverActivity")) { "The lock screen was expected: ${top(automation)}" }
                    result.putString("second", "the next press shows the lock screen, car display on")
                    check(reported.get() == true)
                    test.runOnMainSync { keeper?.stop(); keeper = null }

                    // Flags that promise independence are not believed when the display sleeps all the same.
                    reported.set(null)
                    test.runOnMainSync {
                        keeper = PhoneSleepKeeper(context, sessionReady = { true }, carDisplays = { setOf(id) }, confirmed = { true },
                            report = { reported.set(it) }).also { it.start() }
                    }
                    SystemClock.sleep(500)
                    shell(automation, "input keyevent KEYCODE_POWER")
                    await("a firmware that keeps no promise") { power.isInteractive && car() == Display.STATE_ON && PhoneSleepCover.shown }
                    check(reported.get() == true)
                    result.putString("learned", "a display that sleeps in spite of its flags is noticed")

                    // After the drive the button does what it always did.
                    test.runOnMainSync { keeper?.stop(); keeper = null }
                    await("the black page to go") { !top(automation).contains("PhoneSleepCoverActivity") }
                    shell(automation, "input keyevent KEYCODE_SLEEP")
                    await("the phone to sleep") { !power.isInteractive }
                    SystemClock.sleep(3_000)
                    check(!power.isInteractive) { "The phone was woken after the drive" }
                    result.putString("after", "the phone sleeps again")
                } finally {
                    test.runOnMainSync { keeper?.stop() }
                    display.release()
                }
            }
        } catch (error: Throwable) { result.putString("error", android.util.Log.getStackTraceString(error)) }
        finally {
            ui?.let {
                if (ownsPin) runCatching { shell(it, "locksettings clear --old $PIN") }
                runCatching { shell(it, "input keyevent KEYCODE_WAKEUP") }
                runCatching { shell(it, "wm dismiss-keyguard") }
                it.dropShellPermissionIdentity()
            }
            thread.quitSafely()
        }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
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
