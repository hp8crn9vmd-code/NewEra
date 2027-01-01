package com.headswap.desk.desktop

import com.headswap.desk.shared.DesktopRenderPolicy
import kotlin.math.roundToInt

/** The size of one app in its window on the car screen. An app without a choice keeps the size of the screen. */
enum class AppScale(val title: String, val percent: Int, val detail: String = "") {
    SMALL("Small", 70, "Much more fits in the window"),
    SMALLER("Smaller", 85, "A little more fits in the window"),
    LARGER("Larger", 120, "Easier to read and to touch"),
    LARGEST("Largest", 140),
    /** Many maps draw signs and roads in fixed pixels, so they look coarse. Buttons keep their size. */
    FINER("Finer symbols", 100, "For maps that draw their signs too large");

    /** Buffer width, buffer height and density for a window of the car screen. Touch follows the buffer. */
    fun geometry(width: Int, height: Int, screenDpi: Int): IntArray {
        val normal = DesktopRenderPolicy.geometry(width, height, screenDpi, this == FINER)
        return when {
            percent == 100 -> normal
            // A larger surface at the same density, drawn smaller: stays sharp, and no density an app is not made for.
            percent < 100 -> {
                val scale = minOf(100.0 / percent, MAX_LONG.toDouble() / maxOf(normal[0], normal[1]), MAX_SHORT.toDouble() / minOf(normal[0], normal[1]))
                intArrayOf((normal[0] * scale).roundToInt(), (normal[1] * scale).roundToInt(), normal[2])
            }
            else -> intArrayOf(normal[0], normal[1], (normal[2] * percent / 100.0).roundToInt().coerceAtMost(MAX_DENSITY))
        }
    }

    companion object {
        private const val MAX_LONG = 3840
        private const val MAX_SHORT = 2160
        private const val MAX_DENSITY = 640

        fun geometry(scale: AppScale?, width: Int, height: Int, screenDpi: Int): IntArray =
            scale?.geometry(width, height, screenDpi) ?: DesktopRenderPolicy.geometry(width, height, screenDpi, false)

        fun store(scales: Map<String, AppScale>): Set<String> = scales.mapTo(HashSet()) { (pkg, scale) -> "$pkg|${scale.name}" }

        /** A line that cannot be read is left out, the others stay. */
        fun restore(lines: Set<String>): Map<String, AppScale> = lines.mapNotNull { line ->
            val pkg = line.substringBefore('|')
            val scale = entries.firstOrNull { it.name == line.substringAfter('|', "") }
            if (pkg.isEmpty() || scale == null) null else pkg to scale
        }.toMap()
    }
}
