package com.headswap.desk.dex

/** Limits for the two navigator tiles. Independent of phone display settings and parent geometry. */
internal object EmbeddedDisplayPolicy {
    const val MAX_CHILDREN = 2
    @JvmOverloads fun displayFlags(sdkInt: Int, independentLock: Boolean = false): Int =
        DesktopModePolicy.displayFlags(DesktopModePolicy.DRIVEDECK, sdkInt, independentLock)
    /** The longer and the shorter side: on an upright car screen the windows are upright too. */
    const val MAX_LONG = 3840
    const val MAX_SHORT = 2160
    const val MAX_DENSITY = 1280
    // One 2x navigator plus one ordinary tile, even at the full parent dimensions.
    const val MAX_TOTAL_PIXELS = 10_368_000L
    private val packagePattern = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")
    // Every letter that Android allows in a class name, not only the English ones. The name of an app icon may be an
    // alias, which is no class at all: a part of it may begin with a digit or hold a hyphen.
    private const val NAME = "[-$0-9A-Z_a-z\\u00a1-\\u167f\\u1681-\\u1fff\\u2010-\\u2027\\u2030-\\u205e\\u2060-\\u2fff" +
        "\\u3001-\\ud7ff\\ue000-\\uffef\\x{10000}-\\x{10ffff}]+"
    // Never read as an option of a command: no hyphen at the very beginning.
    private val classPattern = Regex("(?!-)\\.?$NAME(\\.$NAME)*")
    private val fullClassPattern = Regex("(?!-)$NAME(\\.$NAME)+")

    /** Full class name of an activity or alias. */
    fun isFullClassName(className: String): Boolean = fullClassPattern.matches(className)

    fun supportsChildren(mode: Int): Boolean =
        mode == DesktopModePolicy.ANDROID_DESKTOP || mode == DesktopModePolicy.DRIVEDECK

    /** Tile component launches remain Android Desktop-only; host fullscreen is shared by both profiles. */
    fun canTrackHostLaunch(mode: Int, fullscreen: Boolean): Boolean =
        mode == DesktopModePolicy.ANDROID_DESKTOP || (mode == DesktopModePolicy.DRIVEDECK && fullscreen)

    fun requireParent(mode: Int, displayId: Int) {
        check(displayId > 0 && supportsChildren(mode)) {
            "The window is only available on an active Android Desktop or DriveDeck"
        }
    }

    fun requireSize(width: Int, height: Int, density: Int) {
        requireDimensions(width, height)
        require(density in 96..MAX_DENSITY) { "Widget density must be between 96 and $MAX_DENSITY DPI" }
    }

    fun requireDimensions(width: Int, height: Int) {
        require(minOf(width, height) in 128..MAX_SHORT && maxOf(width, height) <= MAX_LONG) {
            "Widget size must be 128–$MAX_LONG for the longer side and 128–$MAX_SHORT for the shorter one"
        }
    }

    /** Excludes the tile being resized; admission must precede producer or input changes. */
    fun requirePixelBudget(otherPixels: Long, width: Int, height: Int, fullscreen: Boolean = false) {
        requireDimensions(width, height)
        val budget = if (fullscreen) MAX_LONG.toLong() * MAX_SHORT else MAX_TOTAL_PIXELS
        require(otherPixels in 0..budget && width.toLong() * height <= budget - otherPixels) {
            "Total size of embedded displays exceeded"
        }
    }

    fun requireCapacity(existing: Int, fullscreen: Boolean = false) {
        if (fullscreen) check(existing == 0) { "A full-screen window is already open" }
        else check(existing in 0 until MAX_CHILDREN) { "No more than two widgets can be used at the same time" }
    }

    fun requireChildId(id: Int, parentId: Int) {
        check(parentId > 0 && id > 0 && id != parentId) { "The widget didn't get its own secondary display" }
    }

    fun requirePackage(packageName: String) {
        require(packagePattern.matches(packageName)) { "Invalid widget app package" }
    }

    fun launchCommand(id: Int, parentId: Int, userId: Int, packageName: String, className: String,
        desktopPane: Boolean = false): Array<String> {
        requireChildId(id, parentId)
        require(userId >= 0)
        requirePackage(packageName)
        require(classPattern.matches(className)) { "Invalid widget app component" }
        return arrayOf("/system/bin/am", "start", "--user", userId.toString(), "--display", id.toString(),
            "--windowingMode", "1", "-f", if (desktopPane) "0x10200000" else "0x34000000", "-a", "android.intent.action.MAIN",
            "-c", "android.intent.category.LAUNCHER", "-n", "$packageName/$className")
    }
}

/** One gesture per tile; malformed/orphaned events cannot become input on another display. */
internal class EmbeddedTouchState(private val width: Int, private val height: Int) {
    data class Event(val action: Int, val x: Float, val y: Float)
    private var pressed = false
    private var lastX = 0f
    private var lastY = 0f

    fun events(action: Int, x: Float, y: Float): List<Event> {
        require(action in 0..3) { "The widget only accepts a single tap" }
        require(x.isFinite() && y.isFinite() && x >= 0 && y >= 0 && x < width && y < height) {
            "Coordinates outside the widget"
        }
        val out = ArrayList<Event>(2)
        if (action == 0) {
            cancel()?.let(out::add)
            pressed = true
        } else if (!pressed) return emptyList()
        out.add(Event(action, x, y))
        lastX = x
        lastY = y
        if (action == 1 || action == 3) pressed = false
        return out
    }

    fun cancel(): Event? {
        if (!pressed) return null
        pressed = false
        return Event(3, lastX, lastY)
    }
}
