package com.headswap.desk.dex

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.os.IBinder

/** The two calls of Android's task service that the desktop needs. Null or false where Android has no such call. */
@SuppressLint("PrivateApi", "BlockedPrivateApi")
internal object FrameworkTasks {
    private val type by lazy { Class.forName("android.app.IActivityTaskManager") }
    private val service: Any? by lazy {
        runCatching {
            val binder = Class.forName("android.os.ServiceManager")
                .getMethod("getService", String::class.java).invoke(null, "activity_task")
            Class.forName("android.app.IActivityTaskManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        }.getOrNull()
    }

    /** Null as soon as one task cannot be read: a part of the list proves nothing. */
    fun identified(tasks: List<ActivityManager.RunningTaskInfo>): List<DelegatedDesktopPolicy.Task>? = tasks.map { task ->
        val identity = FrameworkTaskIdentityReader.read(task) ?: return null
        DelegatedDesktopPolicy.Task(identity.displayId, identity.userId, task.baseActivity?.packageName,
            task.topActivity?.packageName, task.taskId, rootPackage(task) ?: task.baseActivity?.packageName,
            task.topActivity?.let { "${it.flattenToShortString()}#${task.numActivities}" }, FrameworkTaskIdentityReader.visibleTypes(task))
    }

    /** A first page that only leads on to another app is gone at once. The task still tells who started it. */
    private fun rootPackage(task: ActivityManager.RunningTaskInfo): String? =
        runCatching { task.baseIntent.component?.packageName }.getOrNull()

    /** Ends a task like swiping it away from the recent apps. Android checks REMOVE_TASKS on this call. */
    fun remove(taskId: Int): Boolean = runCatching {
        type.getMethod("removeTask", Int::class.javaPrimitiveType).invoke(checkNotNull(service), taskId) == true
    }.onFailure { android.util.Log.w("NewEra", "Android did not close the app", it.cause ?: it) }.getOrDefault(false)

    /** @return the package that was closed, or null if nothing was */
    fun close(tasks: List<DelegatedDesktopPolicy.Task>): String? =
        tasks.count { remove(it.taskId) }.let { closed -> if (closed > 0) tasks.first().basePackage else null }
}
