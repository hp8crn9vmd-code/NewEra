package com.headswap.desk.dex

/** Permission adoption changes permission checks, never Linux identity or display ownership. */
internal object DelegatedDesktopPolicy {
    const val ADD_TRUSTED_DISPLAY = "android.permission.ADD_TRUSTED_DISPLAY"
    const val INJECT_EVENTS = "android.permission.INJECT_EVENTS"
    const val REAL_GET_TASKS = "android.permission.REAL_GET_TASKS"

    fun requireOwner(processUid: Int, appUid: Int, callerUid: Int) {
        if (appUid % 100000 < 10000 || processUid != appUid || callerUid != appUid) {
            throw SecurityException("The desktop service is only available to its own app")
        }
    }

    fun requirePermissions(trustedDisplay: Boolean, input: Boolean) {
        if (!trustedDisplay || !input) throw SecurityException("Desktop access ended; restart the access service")
    }

    fun requireMode(mode: Int) {
        DesktopModePolicy.requireMode(mode)
        require(mode != DesktopModePolicy.SAMSUNG_DEX) { "This service supports Android Desktop and DriveDeck; Samsung DeX requires Shizuku" }
    }

    data class Component(val packageName: String, val className: String, val ownActivity: Boolean)

    fun desktopComponent(mode: Int, displayId: Int, appPackage: String): Component {
        requireMode(mode)
        require(displayId > 0) { "Launching on the main display is not allowed" }
        EmbeddedDisplayPolicy.requirePackage(appPackage)
        return if (mode == DesktopModePolicy.DRIVEDECK) {
            Component(DesktopModePolicy.DRIVEDECK_PACKAGE, DesktopModePolicy.DRIVEDECK_HOME_CLASS, false)
        } else Component(appPackage, DesktopModePolicy.ANDROID_HOME_CLASS, true)
    }

    /** [rootPackage]: the app that was started. [page]: which page of the task is shown. */
    data class Task(val displayId: Int, val userId: Int, val basePackage: String?, val topPackage: String?,
        val taskId: Int = -1, val rootPackage: String? = basePackage, val page: String? = topPackage, val visibleTypes: Int? = null)

    /** null means unavailable/filtered, not an empty display. Never examine another display or user. */
    fun taskState(id: Int, userId: Int, packageName: String, permitted: Boolean, tasks: List<Task>?): Int {
        require(id > 0) { "Checking the main display is not allowed" }
        EmbeddedDisplayPolicy.requirePackage(packageName)
        if (!permitted || tasks == null) return -1
        val owned = tasks.filter { it.displayId == id && it.userId == userId }
        val foreground = owned.firstOrNull()?.topPackage
        return when {
            foreground == packageName -> 2
            // Maps can hand its route to the separate Navigator in the same child. Defer
            // automatic restore/Back decisions; only an explicit selection should reopen Maps.
            packageName == "ru.yandex.yandexmaps" && foreground == "ru.yandex.yandexnavi" -> -1
            owned.any { it.basePackage == packageName || it.topPackage == packageName } -> 1
            else -> 0
        }
    }

    /** What is in front on this one display. null means unavailable, never an empty display. */
    fun front(id: Int, userId: Int, permitted: Boolean, tasks: List<Task>?): FrontTask? {
        require(id > 0) { "Checking the main display is not allowed" }
        if (!permitted || tasks == null) return null
        val task = tasks.firstOrNull { it.displayId == id && it.userId == userId } ?: return FrontTask.NOTHING
        return if (task.taskId < 0) null else FrontTask(task.taskId, task.rootPackage, task.topPackage, task.page,
            task.visibleTypes?.let { it and STATUS_BARS == 0 })
    }

    /** The bit of android.view.WindowInsets.Type.statusBars(). */
    private const val STATUS_BARS = 1
}

/**
 * The task in front on one display of the car: which app was started, which app and page are shown. [fullscreen]: the
 * page hides the bars of the system, as a film does on the whole screen. null where Android does not tell (before 15).
 */
internal data class FrontTask(val taskId: Int, val owner: String?, val shown: String?, val page: String?,
    val fullscreen: Boolean? = null) {
    val isEmpty: Boolean get() = taskId < 0

    fun encode(): Array<String> =
        if (isEmpty) emptyArray() else arrayOf(taskId.toString(), owner.orEmpty(), shown.orEmpty(), page.orEmpty(),
            fullscreen?.toString().orEmpty())

    companion object {
        val NOTHING = FrontTask(-1, null, null, null)

        fun decode(raw: Array<String>?): FrontTask? {
            if (raw == null) return null
            if (raw.isEmpty()) return NOTHING
            val id = raw.takeIf { it.size == 5 }?.get(0)?.toIntOrNull()?.takeIf { it >= 0 } ?: return null
            val fullscreen = raw[4].ifEmpty { null }?.let { it.toBooleanStrictOrNull() ?: return null }
            return FrontTask(id, raw[1].ifEmpty { null }, raw[2].ifEmpty { null }, raw[3].ifEmpty { null }, fullscreen)
        }
    }
}

/** Which tasks end when the driver closes the app that is on the car screen. */
internal object AppClosePolicy {
    /**
     * The task in front on this one display with every other task of the same app beside it. Nothing on the phone's
     * own screen, on another display, of another user, or of NewEra itself; nothing at all if a task is unknown.
     */
    fun tasks(id: Int, userId: Int, own: String, tasks: List<DelegatedDesktopPolicy.Task>?): List<DelegatedDesktopPolicy.Task> {
        require(id > 0) { "Closing an app on the main display is not allowed" }
        val here = tasks.orEmpty().filter { it.displayId == id && it.userId == userId }
        val app = here.firstOrNull()?.basePackage ?: return emptyList()
        if (app == own) return emptyList()
        return here.filter { it.basePackage == app && it.taskId >= 0 }
    }
}

/** Every successful caller receives producer-release ACK, including concurrent/repeated destroy. */
internal class DelegatedShutdownGate {
    @Volatile var started = false
        private set
    private var failure: Throwable? = null

    fun requireOpen() {
        check(!started) { "Desktop service already ended" }
    }

    @Synchronized fun close(release: () -> Unit) {
        if (started) {
            failure?.let { throw it }
            return
        }
        started = true
        try { release() }
        catch (error: Throwable) {
            failure = error
            throw error
        }
    }
}
