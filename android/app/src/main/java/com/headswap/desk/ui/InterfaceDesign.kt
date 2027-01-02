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
    val SUCCESS = Palette.SUCCESS
    val WARNING = Palette.WARNING
    val DANGER = Palette.DANGER
    val DANGER_FILL = Palette.DANGER_FILL
    /** What the button of the Drive Reserve is made of. */
    val PLATINUM = 0xFFC8D2DC.toInt()
    // Glass: cool white, seen through. It stands on the ground of the phone's pages, and text on it stays readable (a test).
    val GLASS_LIT = 0x1BD3E3F5
    val GLASS = 0x0CD3E3F5
    val GLASS_EDGE_LIT = 0x5CE4EEF8
    val GLASS_EDGE = 0x17E4EEF8
    val GLASS_EDGE_FAR = 0x30E4EEF8
    /** On glass: quiet buttons and the lines between rows. */
    val GLASS_RAISED = 0x1CD9E6F4
    /** The brightest place of the ground. */
    val GROUND_LIGHT = 0xFF1C2127.toInt()
    /** The corner of buttons and messages; cards are rounder. */
    const val RADIUS_DP = 18
    const val CARD_RADIUS_DP = 26

    /** The readable one of a dark and a white ink for a filled button. */
    fun foreground(fill: Int): Int =
        if (Contrast.ratio(Palette.DARK.onAccent, fill) >= Contrast.ratio(-1, fill)) Palette.DARK.onAccent else -1

    const val PHONE_TARGET_DP = 48
    const val CAR_TARGET_DP = 76

    /** Keep room for the workspace and other controls even on exceptionally small receivers. */
    data class Rail(val width: Int, val itemHeight: Int)
    /**
     * On a very low screen the buttons shrink, so that Back, Close and Home still leave one place for an app.
     * [least]: with this much of their height, in percent, all [slots] and the clock stay. Below it the clock goes, and the
     * places for apps become fewer, down to [few] buttons.
     */
    fun carRail(width: Int, height: Int, target: Int, slots: Int = 4, clock: Int = 0, least: Int = 90, few: Int = slots): Rail {
        require(width > 0 && height > 0 && target > 0 && few in 1..slots && least in 1..100)
        val besideClock = (height - clock) / slots
        val item = if (besideClock * 100 >= target * least) besideClock else height / few
        return Rail(minOf(target, (width / 3).coerceAtLeast(1)), minOf(target, item.coerceAtLeast(1)))
    }

    fun carOverlayDiameter(width: Int, height: Int, target: Int, edge: Int, gap: Int): Int {
        require(width > 0 && height > 0 && target > 0 && edge >= 0 && gap >= 0)
        return minOf(target, (width - 2 * edge).coerceAtLeast(1),
            ((height - 2 * edge - gap) / 2).coerceAtLeast(1))
    }
}
