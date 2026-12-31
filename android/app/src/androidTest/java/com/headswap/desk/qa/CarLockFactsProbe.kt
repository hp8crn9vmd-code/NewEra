package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.app.KeyguardManager
import android.app.UiAutomation
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import com.headswap.desk.dex.*
import java.util.concurrent.atomic.AtomicInteger

/**
 * What Android itself does with a car display when the phone is locked, for every way in which NewEra may get one. It only
 * writes down what it sees. Run it by its name on a disposable emulator: the PIN is set and taken away again.
 */
internal object CarLockFactsProbe {
    private const val PIN = "1234"
    private const val PUBLIC = 1

    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        var ui: UiAutomation? = null
        var ownsPin = false
        val context = test.targetContext
        val manager = context.getSystemService(DisplayManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val thread = HandlerThread("car-lock-frames").apply { start() }
        val handler = Handler(thread.looper)
        val full = DesktopModePolicy.displayFlags(DesktopModePolicy.ANDROID_DESKTOP, Build.VERSION.SDK_INT, true)
        val group = DesktopModePolicy.VIRTUAL_DISPLAY_OWN_DISPLAY_GROUP
        val unlocked = DesktopModePolicy.VIRTUAL_DISPLAY_ALWAYS_UNLOCKED
        val ways = listOf("own group, unlocked" to full, "shared group, unlocked" to (full and group.inv()),
            "own group" to (full and unlocked.inv()), "shared group" to (full and (group or unlocked).inv()),
            "private, shared group" to (full and (group or unlocked or PUBLIC).inv()))
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator required" }
            check(!keyguard.isDeviceSecure) { "A PIN is set already" }
            val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            ui = automation
            automation.adoptShellPermissionIdentity()
            result.putInt("sdk", Build.VERSION.SDK_INT)
            ownsPin = true
            for ((index, way) in ways.withIndex()) {
                val said = StringBuilder()
                val frames = AtomicInteger()
                var last = 0
                var calls = ""
                runCatching {
                    ImageReader.newInstance(640, 360, PixelFormat.RGBA_8888, 3).use { images ->
                        images.setOnImageAvailableListener({ reader -> reader.acquireLatestImage()?.use { last = middle(it); frames.incrementAndGet() } }, handler)
                        val display = checkNotNull(manager.createVirtualDisplay("NewEra car lock facts", 640, 360, 128, images.surface, way.second,
                            object : VirtualDisplay.Callback() {
                                override fun onPaused() { calls += " paused" }
                                override fun onResumed() { calls += " resumed" }
                                override fun onStopped() { calls += " stopped" }
                            }, handler))
                        val id = display.display.displayId
                        fun look(name: String, ms: Long) {
                            val before = frames.get()
                            SystemClock.sleep(ms)
                            val told = manager.getDisplay(id)
                            said.append(" | $name: ${(frames.get() - before) * 1000 / ms} fps, middle=#${"%06x".format(last and 0xffffff)}, " +
                                "car state=${told?.state}, phone state=${manager.getDisplay(0).state}, interactive=${power.isInteractive}, " +
                                "locked=${keyguard.isDeviceLocked}, calls=$calls")
                            calls = ""
                        }
                        try {
                            said.append("group=${DesktopDisplayIsolation.groupId(display.display)} flags=0x${display.display.flags.toString(16)}")
                            shell(automation, "am start --display $id -n ${context.packageName}.test/${VirtualDeviceLockFixture::class.java.name}")
                            SystemClock.sleep(1_500)
                            shell(automation, "locksettings set-pin $PIN")
                            look("before", 1_000)
                            shell(automation, "input keyevent KEYCODE_POWER")
                            look("off 1 s", 1_000)
                            SystemClock.sleep(1_500)
                            look("off 4 s", 1_500)
                            said.append(" ${resumed(automation, id)}")
                            shell(automation, "input keyevent KEYCODE_WAKEUP")
                            SystemClock.sleep(1_000)
                            look("on, locked", 1_500)
                            said.append(" ${resumed(automation, id)}")
                        } finally { display.release() }
                    }
                }.onFailure { said.append(" | ${it.javaClass.simpleName}: ${it.message}") }
                shell(automation, "locksettings clear --old $PIN")
                shell(automation, "input keyevent KEYCODE_WAKEUP")
                shell(automation, "wm dismiss-keyguard")
                SystemClock.sleep(700)
                result.putString("way$index", "${way.first}: $said")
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

    private fun middle(image: Image): Int {
        val plane = image.planes[0]
        val at = 320 * plane.pixelStride + 200 * plane.rowStride
        return Color.rgb(plane.buffer.get(at).toInt() and 255, plane.buffer.get(at + 1).toInt() and 255, plane.buffer.get(at + 2).toInt() and 255)
    }

    /** What Android thinks of the fixture on this display. */
    private fun resumed(ui: UiAutomation, display: Int): String {
        val lines = shell(ui, "dumpsys activity activities").lines()
        val from = lines.indexOfFirst { it.startsWith("Display #$display ") }
        val mine = if (from < 0) emptyList() else lines.subList(from + 1, lines.size).takeWhile { !it.startsWith("Display #") }
        return mine.filter { Regex("ResumedActivity|state=|mVisibleRequested|isSleeping|SleepTokens|ActivityRecord").containsMatchIn(it) }
            .take(9).joinToString("; ", "[", "]") { it.trim().take(130) }
    }

    private fun shell(ui: UiAutomation, command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { it.readBytes().decodeToString() }
}
