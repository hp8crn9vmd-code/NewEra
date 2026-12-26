package com.headswap.desk.ui

import com.newera.launcher.core.Contrast
import com.newera.launcher.core.Palette

/** Shared, testable visual rules. No Android dependencies, so CI can verify the geometry. */
internal object InterfaceDesign {
    // The phone, Android Desktop and the launcher have the same colors.
    val BACKGROUND = Palette.DARK.bg
    val SURFACE = Palette.DARK.surface
    val SURFACE_RAISED = Palette.DARK.surfaceHigh
    val OUTLINE = Palette.DARK.outline
    val TEXT = Palette.DARK.text
    val MUTED = Palette.DARK.textMuted
    val ACCENT = Palette.DARK.accent
    // What a state means. These never decorate.
    val SUCCESS = 0xff7ad6ae.toInt()
    val WARNING = 0xfff4cb85.toInt()
    val DANGER = 0xffffaba5.toInt()
    val DANGER_FILL = 0xffa82c34.toInt()
    /** The corner of buttons and messages; cards are rounder. */
    const val RADIUS_DP = 15
    const val CARD_RADIUS_DP = 22

    /** The readable one of a dark and a white ink for a filled button. */
    fun foreground(fill: Int): Int =
        if (Contrast.ratio(Palette.DARK.onAccent, fill) >= Contrast.ratio(-1, fill)) Palette.DARK.onAccent else -1

    const val PHONE_TARGET_DP = 48
    const val CAR_TARGET_DP = 76

    /** Keep room for the workspace and other controls even on exceptionally small receivers. */
    data class Rail(val width: Int, val itemHeight: Int)
    /** On a very low screen the buttons shrink, so that Back, Close and Home still leave one place for an app. */
    fun carRail(width: Int, height: Int, target: Int): Rail {
        require(width > 0 && height > 0 && target > 0)
        return Rail(minOf(target, (width / 3).coerceAtLeast(1)),
            minOf(target, (height / 4).coerceAtLeast(1)))
    }

    fun carOverlayDiameter(width: Int, height: Int, target: Int, edge: Int, gap: Int): Int {
        require(width > 0 && height > 0 && target > 0 && edge >= 0 && gap >= 0)
        return minOf(target, (width - 2 * edge).coerceAtLeast(1),
            ((height - 2 * edge - gap) / 2).coerceAtLeast(1))
    }
}
