package com.headswap.desk.ui

import com.newera.launcher.core.Palette

/** Shared, testable visual rules. No Android dependencies, so CI can verify the geometry. */
internal object InterfaceDesign {
    // The car's desktop is always dark. Its colors are those of the launcher.
    val BACKGROUND = Palette.DARK.bg
    val SURFACE = Palette.DARK.surface
    val OUTLINE = Palette.DARK.line
    val TEXT = Palette.DARK.text
    val MUTED = Palette.DARK.textMuted
    /** For one mark at a time, never for text. */
    val ACCENT = Palette.DARK.accent
    /** A square with slightly soft corners, everywhere. */
    const val RADIUS_DP = 6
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
