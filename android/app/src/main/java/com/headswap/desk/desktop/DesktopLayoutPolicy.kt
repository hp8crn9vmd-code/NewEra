package com.headswap.desk.desktop

import kotlin.math.ceil
import kotlin.math.roundToInt
import com.headswap.desk.ui.InterfaceDesign

/** Deterministic car catalog geometry using the actual app viewport, not the phone screen. */
internal object DesktopLayoutPolicy {
    data class Catalog(
        val columns: Int, val columnWidth: Int, val cardHeight: Int,
        val iconSize: Int, val cardPadding: Int, val labelGap: Int,
        val edge: Int, val verticalEdge: Int, val gap: Int,
        val labelSp: Int
    )

    fun catalog(width: Int, height: Int, fontScale: Float, maxColumns: Int = 6): Catalog {
        require(width > 0 && height > 0 && maxColumns in 1..6)
        val scale = if (fontScale.isFinite()) fontScale.coerceIn(1f, 2f) else 1f
        val compact = width < 460 || height < 360
        val edge = minOf(if (width < 300) 8 else if (compact) 12 else 24, (width - 1) / 2)
        val verticalEdge = minOf(if (height < 220) 5 else if (compact) 10 else 12, (height - 1) / 2)
        val gap = if (compact) 8 else 12
        val available = (width - edge * 2).coerceAtLeast(1)
        val preferredWidth = ((if (compact) 108 else 140) * (1f + .35f * (scale - 1f))).roundToInt()
        val minimum = maxOf(InterfaceDesign.CAR_TARGET_DP, preferredWidth)
        val columns = ((available.toLong() + gap) / (minimum + gap)).toInt().coerceIn(1, maxColumns)
        val column = ((available - (columns - 1) * gap) / columns).coerceAtLeast(1)
        var pad = minOf(if (compact) 8 else 12, (column - 1) / 4)
        val icon = minOf(if (compact) 46 else 54, (column - 2 * pad).coerceAtLeast(1))
        val labelSp = if (compact) 15 else 16
        val labelGap = if (compact) 6 else 9
        // Reserve space for two scaled text lines, rather than clipping with Android font scaling.
        val labelHeight = ceil(labelSp * scale * 2 * 1.4).toInt()
        var card = maxOf(InterfaceDesign.CAR_TARGET_DP, icon + pad * 2 + labelGap + labelHeight)
        // When one more row nearly fits, take the missing height from the cards' padding.
        val span = height - verticalEdge * 2 + gap
        val fitted = span / (span / (card + gap) + 1) - gap
        val less = (card - fitted + 1) / 2
        if (fitted >= InterfaceDesign.CAR_TARGET_DP && less <= pad - minOf(pad, 6)) {
            card = fitted
            pad -= less
        }
        return Catalog(columns, column, card, icon, pad, labelGap, edge, verticalEdge, gap, labelSp)
    }

    /** The dock has room for a clock when Back, Home and two pinned apps still fit below it. */
    fun railClock(height: Int, itemHeight: Int, clockHeight: Int): Boolean = height - clockHeight >= itemHeight * 4

    /** Android's clock follows the phone's language. The interface is English only, digits included. */
    fun latinDigits(text: CharSequence): String =
        text.map { if (it.isDigit()) Character.forDigit(Character.digit(it, 10), 10) else it }.joinToString("")

    /** Exactly one visible occurrence of a component when the dock is available. The full
     * admitted catalog remains unchanged, and dashboard mode shows all apps as its dock is hidden. */
    fun visibleApps(catalog: List<DesktopAppCatalog.Entry>, pins: List<DesktopAppCatalog.Entry>,
        dockVisible: Boolean): List<DesktopAppCatalog.Entry> {
        val pinned = if (dockVisible) pins.mapTo(HashSet()) { it.key } else emptySet()
        return catalog.distinctBy { it.key }.filterNot { it.key in pinned }
    }
}
