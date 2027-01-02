package com.headswap.desk.desktop

import com.headswap.desk.aa.DesktopGeometryPolicy

/** The steps of the buttons − and + for sizes. */
internal object SizeSteps {
    /** From small to large. null is the size of the car screen. */
    private val app = listOf(AppScale.SMALL, AppScale.SMALLER, null, AppScale.LARGER, AppScale.LARGEST)
    private const val DPI = 8

    private fun place(now: AppScale?) = app.indexOf(now).let { if (it < 0) app.indexOf(null) else it }
    fun canApp(now: AppScale?, larger: Boolean) = place(now) + (if (larger) 1 else -1) in app.indices
    fun app(now: AppScale?, larger: Boolean): AppScale? =
        app[(place(now) + if (larger) 1 else -1).coerceIn(app.indices)]

    fun canBar(now: BarSize, larger: Boolean) = now.ordinal + (if (larger) 1 else -1) in BarSize.entries.indices
    fun bar(now: BarSize, larger: Boolean) = BarSize.entries[(now.ordinal + if (larger) 1 else -1).coerceIn(BarSize.entries.indices)]

    fun canDpi(now: Int, larger: Boolean) = if (larger) now < DesktopGeometryPolicy.MAX_DENSITY else now > DesktopGeometryPolicy.MIN_DENSITY
    /** Always a multiple of the step, so that the way back leads over the same sizes. */
    fun dpi(now: Int, larger: Boolean): Int = (if (larger) now / DPI * DPI + DPI else (now - 1) / DPI * DPI)
        .coerceIn(DesktopGeometryPolicy.MIN_DENSITY, DesktopGeometryPolicy.MAX_DENSITY)
}
