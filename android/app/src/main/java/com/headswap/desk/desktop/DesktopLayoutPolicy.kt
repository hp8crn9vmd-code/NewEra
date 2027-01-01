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

    const val MAX_COLUMNS = 8
    /** Height of one line of an app name, in text sizes. */
    const val NAME_LINE = 1.4f
    const val MAX_SUGGESTIONS = 3

    /**
     * [area] is the height left for the apps, when something else also needs room on the page.
     * When all [apps] fit with room to spare, they become larger instead of leaving the page empty.
     */
    fun catalog(width: Int, height: Int, fontScale: Float, area: Int? = null,
        apps: Int = Int.MAX_VALUE): Catalog {
        require(width > 0 && height > 0)
        val scale = if (fontScale.isFinite()) fontScale.coerceIn(1f, 2f) else 1f
        val compact = width < 460 || height < 360
        val edge = minOf(if (width < 300) 8 else if (compact) 12 else 24, (width - 1) / 2)
        val verticalEdge = minOf(if (height < 220) 5 else if (compact) 10 else 12, (height - 1) / 2)
        val gap = if (compact) 6 else 8
        val available = (width - edge * 2).coerceAtLeast(1)
        val preferredWidth = ((if (compact) 108 else 140) * (1f + .35f * (scale - 1f))).roundToInt()
        val minimum = maxOf(InterfaceDesign.CAR_TARGET_DP, preferredWidth)
        val columns = ((available.toLong() + gap) / (minimum + gap)).toInt().coerceIn(1, MAX_COLUMNS)
        val column = ((available - (columns - 1) * gap) / columns).coerceAtLeast(1)
        val pad = minOf(if (compact) 6 else 7, (column - 1) / 4)
        val labelGap = if (compact) 3 else 4
        // Reserve space for two scaled text lines, rather than clipping with Android font scaling.
        fun rest(labelSp: Int) = pad * 2 + labelGap + ceil(labelSp * scale * 2 * NAME_LINE).toInt()
        val smallestLabel = if (compact) 15 else 18
        val widest = (column - 2 * pad).coerceAtLeast(1)
        val smallest = minOf(if (compact) 44 else 56, widest)
        val least = maxOf(InterfaceDesign.CAR_TARGET_DP, smallest + rest(smallestLabel))
        // As many whole rows as fit. What is left over makes the names and icons larger, up to a limit.
        val span = (area ?: (height - verticalEdge * 2)) + gap
        val needed = (apps.coerceAtLeast(1) - 1) / columns + 1
        val rows = (span / (least + gap)).coerceIn(1, needed)
        val largest = minOf(96, widest)
        val room = maxOf(least, span / rows - gap)
        val labelSp = if (compact) smallestLabel
            else (22 downTo smallestLabel).firstOrNull { room - rest(it) >= minOf(64, widest) } ?: smallestLabel
        val card = minOf(room, maxOf(least, largest + rest(labelSp)))
        val icon = (card - rest(labelSp)).coerceIn(1, largest)
        return Catalog(columns, column, card, icon, pad, labelGap, edge, verticalEdge, gap, labelSp)
    }

    /** How far to scroll so that the page starts with a whole row. [top] is the first visible row's offset. */
    fun rowSnap(top: Int, rowHeight: Int, gap: Int): Int {
        val hidden = -top
        if (hidden <= 0 || rowHeight <= 0) return 0
        val step = rowHeight + gap
        return if (hidden * 2 < step) -hidden else step - hidden
    }

    /** The open apps that have no place of their own among the pinned ones, in the order in which they were opened. */
    fun openApps(open: List<String>, catalog: List<DesktopAppCatalog.Entry>, pins: List<DesktopAppCatalog.Entry>): List<DesktopAppCatalog.Entry> {
        val pinned = pins.mapTo(HashSet()) { it.key }
        val known = catalog.associateBy { it.key }
        return open.filterNot { it in pinned }.mapNotNull(known::get)
    }

    /** Free places in the dock below the pinned and the open apps. The desktop itself is empty, so the dock offers the
     * apps that the driver is likely to want, and offers the same over every page: nothing there moves with a page. */
    fun suggestions(dockHeight: Int, itemHeight: Int, pinned: Int): Int =
        if (itemHeight <= 0) 0 else (dockHeight / itemHeight - pinned).coerceIn(0, MAX_SUGGESTIONS)

    /** The music button must leave room for Back, Close, Home and at least one app; more apps scroll. */
    fun railMusic(height: Int, itemHeight: Int, clockHeight: Int): Boolean = height - clockHeight >= itemHeight * 5

    /** The dock has room for a clock when Back, Close, Home and one app still fit below it. */
    fun railClock(height: Int, itemHeight: Int, clockHeight: Int): Boolean = height - clockHeight >= itemHeight * 4

    /** Android's clock follows the phone's language. The interface is English only, digits included. */
    fun latinDigits(text: CharSequence): String =
        text.map { if (it.isDigit()) Character.forDigit(Character.digit(it, 10), 10) else it }.joinToString("")

    /** The six places of the desktop: one group in the middle, with the same distance between all of them. */
    class Spots(val columns: Int, val left: Int, val top: Int, val width: Int, val height: Int, val gap: Int, private val areaWidth: Int, private val areaHeight: Int) {
        private val rows = DesktopSpots.COUNT / columns
        fun x(place: Int) = left + place % columns * (width + gap)
        fun y(place: Int) = top + place / columns * (height + gap)

        /** The nearest place, or -1 beside the desktop. */
        fun at(x: Float, y: Float): Int {
            if (x < 0 || y < 0 || x >= areaWidth || y >= areaHeight) return -1
            fun cell(at: Float, from: Int, size: Int, count: Int) = kotlin.math.floor((at - from + gap / 2f) / (size + gap)).toInt().coerceIn(0, count - 1)
            return cell(y, top, height, rows) * columns + cell(x, left, width, columns)
        }
    }

    /** Three beside each other on a wide screen, two on an upright one. [least] and [most] limit the side of a plate. */
    fun spots(width: Int, height: Int, gap: Int, least: Int, most: Int): Spots {
        val columns = if (width >= height) 3 else 2; val rows = DesktopSpots.COUNT / columns
        val limit = (minOf(width, height) * 2 / 5).coerceIn(least, most)
        val w = minOf(limit, (width - (columns + 1) * gap) / columns).coerceAtLeast(1)
        // No plate is much higher than wide, nor the other way round.
        val h = minOf(limit, (height - (rows + 1) * gap) / rows, w * 6 / 5).coerceAtLeast(1)
        return Spots(columns, (width - columns * w - (columns - 1) * gap) / 2, (height - rows * h - (rows - 1) * gap) / 2, w, h, gap, width, height)
    }
}
