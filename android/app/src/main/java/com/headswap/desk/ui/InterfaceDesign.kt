package com.headswap.desk.ui

import kotlin.math.pow

/** Shared, testable visual rules. No Android dependencies, so CI can verify contrast and geometry. */
internal object InterfaceDesign {
    val BACKGROUND = 0xff0c1117.toInt()
    val SURFACE = 0xff17212b.toInt()
    val SURFACE_RAISED = 0xff222f3c.toInt()
    val OUTLINE = 0xff3f5160.toInt()
    val TEXT = 0xffeef3fa.toInt()
    val MUTED = 0xffb0c0ce.toInt()
    val ACCENT = 0xffb9d0df.toInt()
    val SUCCESS = 0xff78d5ad.toInt()
    val WARNING = 0xfff4cb85.toInt()
    val DANGER = 0xffffaba5.toInt()
    val NEUTRAL = 0xffa7b7c6.toInt()
    val POSITIVE_FILL = 0xff1a8048.toInt()
    val DANGER_FILL = 0xffa82c34.toInt()
    val DARK_INK = 0xff101820.toInt()
    const val WHITE = -1
    const val PHONE_TARGET_DP = 48
    const val CAR_TARGET_DP = 76

    private fun luminance(color: Int): Double {
        fun linear(shift: Int): Double {
            val c = ((color ushr shift) and 0xff) / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
    }

    fun contrast(first: Int, second: Int): Double {
        val a = luminance(first)
        val b = luminance(second)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    /** Choose the readable foreground for the actual fill, not just its semantic state. */
    fun foreground(fill: Int): Int =
        if (contrast(DARK_INK, fill) >= contrast(WHITE, fill)) DARK_INK else WHITE

    /** Keep room for the workspace and other controls even on exceptionally small receivers. */
    data class Rail(val width: Int, val itemHeight: Int)
    fun carRail(width: Int, height: Int, target: Int, actions: Int = 2): Rail {
        require(width > 0 && height > 0 && target > 0 && actions in 2..3)
        return Rail(minOf(target, (width / 3).coerceAtLeast(1)),
            minOf(target, (height / (actions + 1)).coerceAtLeast(1)))
    }

    /** Keep the same placement whether or not the third action is available. */
    fun useBottomCarControls(width: Int, height: Int, target: Int): Boolean =
        width >= target * 3 && height in (target * 2) until (target * 4)

    fun carOverlayDiameter(width: Int, height: Int, target: Int, edge: Int, gap: Int): Int {
        require(width > 0 && height > 0 && target > 0 && edge >= 0 && gap >= 0)
        return minOf(target, (width - 2 * edge).coerceAtLeast(1),
            ((height - 2 * edge - gap) / 2).coerceAtLeast(1))
    }

    /** Give the native timer the full card width when it needs more room than the dial provides. */
    fun accessibleReserveLayout(fontScale: Float, cardWidthDp: Int): Boolean =
        fontScale > 1.15f || cardWidthDp in 1..267
}
