package newera.desk.shell

import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import org.lsposed.hiddenapibypass.HiddenApiBypass
import kotlin.system.exitProcess

/**
 * The privileged half of the desktop profile. Shizuku starts it in a separate process as the shell user (uid 2000),
 * which may create a trusted virtual display that any app can be launched on, and inject input into it.
 *
 * Everything here uses public platform behaviour plus three hidden methods reached by reflection:
 * the DisplayManager(Context) constructor, InputManager(Global).injectInputEvent and InputEvent.setDisplayId.
 */
class ShellService(context: Context) : IShellService.Stub() {
    private val shellContext = ShellContext(context)
    private var display: VirtualDisplay? = null
    private val lock = Any()

    init {
        if (Build.VERSION.SDK_INT >= 28) runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
    }

    override fun destroy() = exitProcess(0)

    override fun attach(surface: Surface?, width: Int, height: Int, dpi: Int): Int = synchronized(lock) {
        require(width > 0 && height > 0 && dpi > 0)
        display?.let {
            it.resize(width, height, dpi)
            it.surface = surface
            return it.display.displayId
        }
        val created = create(surface, width, height, dpi)
        display = created
        keepImeOnDisplay(created.display.displayId)
        Log.i(TAG, "display ${created.display.displayId} ${width}x$height@$dpi")
        created.display.displayId
    }

    override fun detach() = synchronized(lock) { display?.surface = null }

    override fun release() = synchronized(lock) {
        display?.release()
        display = null
    }

    override fun displayId(): Int = synchronized(lock) { display?.display?.displayId ?: -1 }

    override fun injectMotion(event: MotionEvent?): Boolean {
        val id = displayId()
        if (event == null || id < 0) return false
        return try { inject(event, id) } finally { event.recycle() }
    }

    override fun injectKey(keyCode: Int): Boolean {
        val id = displayId()
        if (id < 0) return false
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
        val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0)
        return inject(down, id) && inject(up, id)
    }

    override fun launch(component: String?): Boolean {
        val id = displayId()
        if (component.isNullOrBlank() || id < 0) return false
        // The shell may start any activity on any display; `am` handles the task and user bookkeeping.
        val process = ProcessBuilder("am", "start", "--display", id.toString(), "--windowingMode", "1",
            "-f", "0x10000000", "-n", component).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        val ok = process.waitFor() == 0 && !output.contains("Error")
        if (!ok) Log.w(TAG, "launch failed: $output")
        return ok
    }

    private fun create(surface: Surface?, width: Int, height: Int, dpi: Int): VirtualDisplay {
        val manager = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }.newInstance(shellContext)
        // Try the richest flag set first; older releases reject flags they do not know.
        var last: Exception? = null
        for (flags in candidateFlags()) {
            try {
                return manager.createVirtualDisplay("NewEra", width, height, dpi, surface, flags)
            } catch (e: SecurityException) { last = e } catch (e: IllegalArgumentException) { last = e }
        }
        throw IllegalStateException("cannot create the display", last)
    }

    /** Shows the keyboard on the head unit for apps there, instead of on the phone. Best effort. */
    private fun keepImeOnDisplay(id: Int) {
        runCatching {
            val wm = Class.forName("android.view.WindowManagerGlobal").getMethod("getWindowManagerService").invoke(null)!!
            if (Build.VERSION.SDK_INT >= 31) {
                wm.javaClass.getMethod("setDisplayImePolicy", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    .invoke(wm, id, DISPLAY_IME_POLICY_LOCAL)
            } else {
                wm.javaClass.getMethod("setShouldShowIme", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                    .invoke(wm, id, true)
            }
        }.onFailure { Log.w(TAG, "keyboard stays on the phone", it) }
    }

    private fun inject(event: InputEvent, displayId: Int): Boolean {
        InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType).invoke(event, displayId)
        return injector.invoke(inputManager, event, INJECT_ASYNC) as Boolean
    }

    /** Hidden on every release; InputManagerGlobal holds it from Android 14. */
    private val inputManager: Any by lazy {
        runCatching {
            Class.forName("android.hardware.input.InputManagerGlobal").getMethod("getInstance").invoke(null)
        }.getOrNull() ?: Class.forName("android.hardware.input.InputManager").getMethod("getInstance").invoke(null)!!
    }
    private val injector by lazy {
        inputManager.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
    }

    /** The platform checks that the calling package belongs to the calling uid: here, the shell. */
    private class ShellContext(base: Context) : ContextWrapper(base) {
        override fun getPackageName() = SHELL_PACKAGE
        override fun getOpPackageName() = SHELL_PACKAGE
    }

    companion object {
        private const val TAG = "NewEraShell"
        private const val SHELL_PACKAGE = "com.android.shell"
        private const val INJECT_ASYNC = 0
        private const val DISPLAY_IME_POLICY_LOCAL = 0

        // DisplayManager.VIRTUAL_DISPLAY_FLAG_* (several are @hide).
        private const val PUBLIC = 1 shl 0
        private const val PRESENTATION = 1 shl 1
        private const val OWN_CONTENT_ONLY = 1 shl 3
        private const val SUPPORTS_TOUCH = 1 shl 6
        private const val DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
        private const val TRUSTED = 1 shl 10
        private const val OWN_DISPLAY_GROUP = 1 shl 11
        private const val ALWAYS_UNLOCKED = 1 shl 12
        private const val OWN_FOCUS = 1 shl 14

        fun candidateFlags(sdk: Int = Build.VERSION.SDK_INT): List<Int> {
            val base = PUBLIC or PRESENTATION or OWN_CONTENT_ONLY or SUPPORTS_TOUCH or DESTROY_CONTENT_ON_REMOVAL
            // No SHOULD_SHOW_SYSTEM_DECORATIONS: the system would start its own secondary home there.
            val trusted = base or TRUSTED
            val full = trusted or (if (sdk >= 31) OWN_DISPLAY_GROUP else 0) or
                (if (sdk >= 33) ALWAYS_UNLOCKED else 0) or (if (sdk >= 34) OWN_FOCUS else 0)
            return listOf(full, trusted, base).distinct()
        }
    }
}
