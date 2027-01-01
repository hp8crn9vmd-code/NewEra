package com.headswap.desk.dex

import android.util.Property
import com.headswap.desk.AppLog
import java.lang.reflect.Method

/**
 * The car screen needs a few functions of Android that it does not show to apps: the keyboard, the panel and the tasks of
 * one display. `am instrument --no-hidden-api-checks` opens them, but only for a process that is started anew, and to
 * start NewEra anew Android first ends it: it vanishes from the phone in the middle of the activation. This opens them
 * for the process that runs, so the activation can leave it alone. Nothing is gained by it alone: Android still asks for
 * the permission of each function, and those come with the activation only.
 */
internal object HiddenAccess {
    /** Whether everything is within reach. If not, the activation starts NewEra anew as before. */
    val open: Boolean by lazy {
        val failure = runCatching { exempt(); check() }.exceptionOrNull()
        AppLog.i("ACTIVATION without a new start: ${if (failure == null) "possible" else "not possible, ${failure.javaClass.simpleName}"}", false)
        failure == null
    }

    /** Android itself looks the functions up here, for a property of a class, and it may see all of them. */
    private fun exempt() {
        val runtime = Class.forName("dalvik.system.VMRuntime")
        val functions = Property.of(Class::class.java, Array<Method>::class.java, "DeclaredMethods").get(runtime)
        val current = functions.first { it.name == "getRuntime" && it.parameterCount == 0 }.invoke(null)
        functions.first { it.name == "setHiddenApiExemptions" && it.parameterCount == 1 }.invoke(current, arrayOf("L"))
    }

    /** One of each kind that the car screen uses and that Android keeps from apps. */
    private fun check() {
        val number = Int::class.javaPrimitiveType
        Class.forName("android.view.IWindowManager").getMethod("setDisplayImePolicy", number, number)
        Class.forName("android.hardware.display.IDisplayManager").getMethod("getDisplayInfo", number)
        Class.forName("android.app.IActivityTaskManager").getMethod("removeTask", number)
        Class.forName("android.app.ActivityThread").getMethod("currentActivityThread")
    }
}
