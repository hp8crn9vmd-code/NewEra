package com.headswap.desk.desktop

import kotlin.math.ceil
import kotlin.math.roundToInt
import com.headswap.desk.ui.InterfaceDesign

/** Deterministic car catalog geometry using the actual app viewport, not the phone screen. */
internal object DesktopLayoutPolicy {
    const val HEADER_ACTION_HEIGHT_DP = 56

    data class Catalog(
        val columns: Int, val columnWidth: Int, val cardHeight: Int,
        val iconSize: Int, val cardPadding: Int, val labelGap: Int,
        val edge: Int, val verticalEdge: Int, val gap: Int,
        val titleSp: Int, val labelSp: Int, val labelLines: Int, val horizontalCards: Boolean,
        val header: Boolean, val notice: Boolean, val clock: Boolean, val recoveryInHeader: Boolean
    )

    fun catalog(width: Int, height: Int, fontScale: Float, maxColumns: Int = 6): Catalog {
        require(width > 0 && height > 0 && maxColumns in 1..6)
        val scale = if (fontScale.isFinite()) fontScale.coerceIn(1f, 2f) else 1f
        val short = height < 360
        val compact = width < 460 || short
        val edge = minOf(if (width < 300) 8 else if (compact) 12 else 24, (width - 1) / 2)
        val verticalEdge = minOf(if (height < 220) 5 else if (compact) 10 else 20, (height - 1) / 2)
        val gap = if (compact) 8 else 12
        val available = (width - edge * 2).coerceAtLeast(1)
        val preferredWidth = ((if (short) 156 else if (compact) 108 else 146) * (1f + .35f * (scale - 1f))).roundToInt()
        val minimum = maxOf(InterfaceDesign.CAR_TARGET_DP, preferredWidth)
        val columns = ((available.toLong() + gap) / (minimum + gap)).toInt().coerceIn(1, maxColumns)
        val column = ((available - (columns - 1) * gap) / columns).coerceAtLeast(1)
        val pad = minOf(if (compact) 8 else 12, (column - 1) / 4)
        val horizontal = short && column >= preferredWidth
        val icon = minOf(if (horizontal) 40 else if (compact) 46 else 54, (column - 2 * pad).coerceAtLeast(1))
        val labelSp = if (compact) 15 else 16
        val labelGap = if (compact) 6 else 9
        val labelLines = if (height >= 560 && column < 160) 3 else 2
        val labelHeight = ceil(labelSp * scale * labelLines * 1.4).toInt()
        val contentHeight = if (horizontal) maxOf(icon, labelHeight) else icon + labelGap + labelHeight
        val card = maxOf(InterfaceDesign.CAR_TARGET_DP, contentHeight + pad * 2)
        val titleSp = if (compact) 21 else 27
        val titleHeight = ceil(titleSp * scale * 1.4).toInt() + gap
        val roomAboveCard = height - 2 * verticalEdge - card
        val header = roomAboveCard >= titleHeight
        val recoveryInHeader = header && width >= 420 && scale <= 1.3f &&
            roomAboveCard >= HEADER_ACTION_HEIGHT_DP + gap
        val usedTitleHeight = when {
            recoveryInHeader -> HEADER_ACTION_HEIGHT_DP + gap
            header -> titleHeight
            else -> 0
        }
        val noticeHeight = ceil(labelSp * scale * 2 * 1.4).toInt()
        val notice = roomAboveCard >= usedTitleHeight + noticeHeight + gap
        return Catalog(columns, column, card, icon, pad, labelGap, edge, verticalEdge, gap,
            titleSp, labelSp, labelLines, horizontal, header, notice,
            header && width >= 480 && height >= 260 && scale <= 1.3f, recoveryInHeader)
    }

    fun railLabels(widthDp: Int, heightDp: Int, fontScale: Float): Boolean =
        widthDp >= 68 && heightDp >= 68 && fontScale <= 1.3f

    /** Exactly one visible occurrence of a component when the dock is available. The full
     * admitted catalog remains unchanged, and dashboard mode shows all apps as its dock is hidden. */
    fun visibleApps(catalog: List<DesktopAppCatalog.Entry>, pins: List<DesktopAppCatalog.Entry>,
        dockVisible: Boolean): List<DesktopAppCatalog.Entry> {
        val pinned = if (dockVisible) pins.mapTo(HashSet()) { it.key } else emptySet()
        return catalog.distinctBy { it.key }.filterNot { it.key in pinned }
    }
}
