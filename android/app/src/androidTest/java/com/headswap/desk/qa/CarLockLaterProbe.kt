package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.app.KeyguardManager
import android.app.UiAutomation
import android.content.Context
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
import android.provider.Settings
import com.headswap.desk.dex.DesktopModePolicy
import java.util.concurrent.atomic.AtomicInteger

/**
 * Whether an ordinary app on a car display that sleeps with the phone goes on over a lock with a PIN when the power button
 * does not lock at once ("Power button instantly locks" of Android's own lock settings), and who may change that. It only
 * writes down what it sees. Run it by its name on a disposable emulator: the PIN is set and taken away again.
 */
internal object CarLockLaterProbe {
    private const val PIN = "1234"

    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        var ui: UiAutomation? = null
        var ownsPin = false
        val context = test.targetContext
        val thread = HandlerThread("car-lock-frames").apply { start() }
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator required" }
            val keyguard = context.getSystemService(KeyguardManager::class.java)
            check(!keyguard.isDeviceSecure) { "A PIN is set already" }
            val power = context.getSystemService(PowerManager::class.java)
            val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            ui = automation
            for (permission in listOf("ACCESS_KEYGUARD_SECURE_STORAGE", "CONTROL_KEYGUARD", "TRUST_LISTENER"))
                result.putInt("shell.$permission", context.packageManager.checkPermission("android.permission.$permission", "com.android.shell"))
            result.putString("read without rights", runCatching { "${instantly(context)}" }.getOrElse(::name))
            automation.adoptShellPermissionIdentity()
            ownsPin = true
            shell(automation, "locksettings set-pin $PIN")
            result.putString("lock after timeout", "${Settings.Secure.getString(context.contentResolver, "lock_screen_lock_after_timeout")}")
            result.putString("read", runCatching { "${instantly(context)}" }.getOrElse(::name))
            val flags = DesktopModePolicy.displayFlags(DesktopModePolicy.ANDROID_DESKTOP, Build.VERSION.SDK_INT, true) and
                (DesktopModePolicy.VIRTUAL_DISPLAY_OWN_DISPLAY_GROUP or DesktopModePolicy.VIRTUAL_DISPLAY_ALWAYS_UNLOCKED).inv()
            val frames = AtomicInteger()
            ImageReader.newInstance(640, 360, PixelFormat.RGBA_8888, 3).use { images ->
                images.setOnImageAvailableListener({ it.acquireLatestImage()?.close(); frames.incrementAndGet() }, Handler(thread.looper))
                val display = checkNotNull(context.getSystemService(DisplayManager::class.java)
                    .createVirtualDisplay("NewEra car lock later", 640, 360, 128, images.surface, flags))
                try {
                    val id = display.display.displayId
                    shell(automation, "am start --display $id -n ${context.packageName}.test/${VirtualDeviceLockFixture::class.java.name}")
                    SystemClock.sleep(1_500)
                    fun look(name: String) {
                        val before = frames.get()
                        SystemClock.sleep(1_000)
                        result.putString(name, "${frames.get() - before} fps, locked=${keyguard.isDeviceLocked}, keyguard=${keyguard.isKeyguardLocked}, awake=${power.isInteractive}")
                    }
                    look("1 before")
                    result.putString("set", runCatching { set(context, false); "now ${instantly(context)}" }.getOrElse(::name))
                    shell(automation, "input keyevent KEYCODE_POWER")
                    SystemClock.sleep(700)
                    look("2 asleep")
                    shell(automation, "input keyevent KEYCODE_WAKEUP")
                    SystemClock.sleep(700)
                    look("3 awake again, later lock")
                    SystemClock.sleep(6_000)
                    look("4 seven seconds later")
                    runCatching { set(context, true) }
                    shell(automation, "input keyevent KEYCODE_POWER")
                    SystemClock.sleep(700)
                    shell(automation, "input keyevent KEYCODE_WAKEUP")
                    SystemClock.sleep(700)
                    look("5 instant lock")
                } finally { display.release() }
            }
        } catch (error: Throwable) { result.putString("error", android.util.Log.getStackTraceString(error)) }
        finally {
            ui?.let {
                runCatching { set(context, true) }
                if (ownsPin) runCatching { shell(it, "locksettings clear --old $PIN") }
                runCatching { shell(it, "input keyevent KEYCODE_WAKEUP") }
                runCatching { shell(it, "wm dismiss-keyguard") }
                it.dropShellPermissionIdentity()
            }
            thread.quitSafely()
        }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    private fun utils(context: Context): Any = Class.forName("com.android.internal.widget.LockPatternUtils").getConstructor(Context::class.java).newInstance(context)
    private fun instantly(context: Context): Any? = utils(context).let {
        it.javaClass.getMethod("getPowerButtonInstantlyLocks", Int::class.javaPrimitiveType).invoke(it, 0) }
    private fun set(context: Context, on: Boolean) { utils(context).let {
        it.javaClass.getMethod("setPowerButtonInstantlyLocks", Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType).invoke(it, on, 0) } }
    private fun name(error: Throwable): String = generateSequence(error) { it.cause }.last().let { "${it.javaClass.simpleName}: ${it.message?.take(160)}" }

    private fun shell(ui: UiAutomation, command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { it.readBytes().decodeToString() }
}
