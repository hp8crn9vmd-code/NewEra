package com.headswap.desk.cluster

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.assist.AssistStructure
import android.content.ComponentName
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import java.lang.reflect.Proxy
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Asks Android what the app in front on an owned HU display shows, the way it tells an assistant. No accessibility
 * service, no screenshot, and nothing of the phone's own screen. Callers prove that the display is theirs.
 */
@SuppressLint("PrivateApi", "BlockedPrivateApi")
internal object ShellAssist {
    private const val RECEIVER = "android.app.IAssistDataReceiver"
    private val intType = Integer.TYPE
    private val boolType = java.lang.Boolean.TYPE
    private val taskManager by lazy { Class.forName("android.app.IActivityTaskManager") }
    private val manager by lazy { Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null) }
    private val receiverType by lazy { Class.forName(RECEIVER) }
    // Older Android implementations hard-code fetchStructure=false in the three/four-argument overload.
    private val request by lazy {
        taskManager.getMethod("requestAssistDataForTask", receiverType, intType, String::class.java, String::class.java, boolType)
    }
    /** From Android 16 on. Before, Android answers without the views. */
    val available by lazy { runCatching { request }.isSuccess }
    private val tasks by lazy { runCatching { taskManager.getMethod("getTasks", intType, boolType, boolType, intType) }.getOrNull() }
    private val tasksOfAllDisplays by lazy { taskManager.getMethod("getTasks", intType, boolType, boolType) }
    private val structureTask by lazy { AssistStructure::class.java.getMethod("getTaskId") }

    data class Target(val task: Int, val component: ComponentName) { val pkg: String get() = component.packageName }

    /** The visible app in front on this display. */
    fun front(display: Int, user: Int, requireOwnership: () -> Unit): Target? = top(display, user, { true }, requireOwnership)

    /** How wide the task in front is, in pixels. 0 if Android does not say. */
    fun width(display: Int, user: Int, requireOwnership: () -> Unit): Int = runCatching {
        val info = info(display, requireOwnership)
        val config = info?.javaClass?.getField("configuration")?.get(info) as? android.content.res.Configuration
        if (config == null || info.javaClass.getField("userId").getInt(info) != user) 0 else config.screenWidthDp * config.densityDpi / 160
    }.getOrDefault(0)

    private fun info(display: Int, requireOwnership: () -> Unit): ActivityManager.RunningTaskInfo? {
        requireOwnership()
        // The service filters by display; it returns just the top task, without intent extras. Android 13 cannot filter.
        val all = (tasks?.invoke(manager, 1, false, false, display) ?: tasksOfAllDisplays.invoke(manager, 100, false, false)) as List<*>
        return all.firstOrNull { it is ActivityManager.RunningTaskInfo && it.javaClass.getField("displayId").getInt(it) == display }
            as? ActivityManager.RunningTaskInfo
    }

    private fun top(display: Int, user: Int, accepts: (String) -> Boolean, requireOwnership: () -> Unit): Target? {
        val info = info(display, requireOwnership) ?: return null
        val component = info.topActivity ?: return null
        if (!accepts(component.packageName) || info.taskId < 0 ||
            info.javaClass.getField("displayId").getInt(info) != display ||
            info.javaClass.getField("userId").getInt(info) != user ||
            !info.javaClass.getField("isVisible").getBoolean(info)) return null
        return Target(info.taskId, component)
    }

    /**
     * Blocking, off the UI/IME/panel thread. Late answers and switched or removed tasks are discarded.
     * [parse] runs while the task is still the one that was asked. null: the screen could not be read.
     */
    fun <T : Any> read(displayId: Int, userId: Int, caller: String, timeoutMs: Long, accepts: (String) -> Boolean,
        requireOwnership: () -> Unit, parse: (AssistStructure, String) -> T?): T? {
        return try {
            val method = request
            val target = top(displayId, userId, accepts, requireOwnership) ?: return null
            val until = SystemClock.elapsedRealtime() + timeoutMs
            val answers = ArrayBlockingQueue<List<T>>(1)
            val callback = object : Binder() {
                override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                    if (code == IBinder.INTERFACE_TRANSACTION) { reply?.writeString(RECEIVER); return true }
                    if (code != IBinder.FIRST_CALL_TRANSACTION) return false // onHandleAssistData only.
                    data.enforceInterface(RECEIVER)
                    if (SystemClock.elapsedRealtime() >= until) return true
                    val sample = try {
                        val b = data.readTypedObject(Bundle.CREATOR)
                        val identity = Binder.clearCallingIdentity()
                        try {
                            val structure = b?.getParcelable("structure", AssistStructure::class.java)
                            if (structure == null || top(displayId, userId, accepts, requireOwnership) != target ||
                                structure.activityComponent?.packageName != target.pkg ||
                                structureTask.invoke(structure) != target.task) null
                            else parse(structure, target.pkg)
                        } finally { Binder.restoreCallingIdentity(identity) }
                    } catch (_: Exception) { null }
                    catch (_: LinkageError) { null }
                    answers.offer(listOfNotNull(sample))
                    return true
                }
            }
            val receiver = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(receiverType)) { _, m, _ ->
                if (m.name == "asBinder") callback else null
            }
            if (method.invoke(manager, receiver, target.task, caller, null, true) != true) return null
            val wait = (until - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            val result = answers.poll(wait, TimeUnit.MILLISECONDS)?.firstOrNull() ?: return null
            result.takeIf { top(displayId, userId, accepts, requireOwnership) == target }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (_: ReflectiveOperationException) { null }
        catch (_: RuntimeException) { null }
        catch (_: LinkageError) { null }
    }
}
