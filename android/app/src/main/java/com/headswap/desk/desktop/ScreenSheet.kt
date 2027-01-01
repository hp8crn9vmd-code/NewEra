package com.headswap.desk.desktop

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import com.headswap.desk.R
import com.headswap.desk.aa.DesktopGeometryPolicy
import com.headswap.desk.phone.PhoneLook
import com.newera.launcher.ui.Sheet
import com.newera.launcher.ui.Ui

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

/**
 * What the driver can change about the picture without the phone: the whole screen for the app in front, the size of that
 * app, of the bar, and of everything. Each tap changes the car screen at once; the sheet stands at its side.
 */
internal class ScreenSheet(private val context: Context, private val app: String?, private var scale: AppScale?, private var barSize: BarSize,
    private var dpi: Int, private val automaticDpi: Int, private val fullscreen: () -> Unit, private val appScale: (AppScale?) -> Unit,
    private val bar: (BarSize) -> Unit, private val everything: (Int?) -> Unit) {
    private val look = PhoneLook(context)

    private inner class Stepper(title: String, detail: String, name: String, val value: () -> String, val can: (Boolean) -> Boolean, val step: (Boolean) -> Unit) {
        private val number = look.text(20f, strong = true).apply { gravity = Gravity.CENTER }
        private val less = key(R.drawable.desktop_minus, "$name smaller", false)
        private val more = key(com.newera.launcher.R.drawable.nl_plus, "$name larger", true)
        val view: View = look.row().apply {
            minimumHeight = look.dp(80)
            setPadding(look.dp(20), look.dp(8), look.dp(8), look.dp(8))
            background = look.glass(20f)
            addView(look.column().apply {
                addView(look.text(20f, strong = true).apply { text = title })
                addView(look.text(15f, color = look.colors.textMuted()).apply { text = detail; maxLines = 2; isSingleLine = false })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(less, LinearLayout.LayoutParams(look.dp(64), look.dp(64)))
            addView(number, LinearLayout.LayoutParams(look.dp(104), -2))
            addView(more, LinearLayout.LayoutParams(look.dp(64), look.dp(64)))
        }

        init { show() }

        private fun key(icon: Int, label: String, larger: Boolean): ImageButton = look.button(icon, label, 19) { step(larger); show() }.apply {
            background = look.pressableGlass(16f)
            foreground = look.ring(16f)
        }

        fun show() {
            number.text = value()
            for ((button, larger) in listOf(less to false, more to true)) {
                button.isEnabled = can(larger)
                button.imageAlpha = if (button.isEnabled) 255 else 76
            }
        }
    }

    fun create(): Sheet {
        val body = look.column().apply { setPadding(look.dp(16), look.dp(4), look.dp(16), 0) }
        fun add(view: View) = body.addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(8) })
        lateinit var sheet: Sheet
        val steppers = ArrayList<Stepper>()
        if (app != null) {
            add(look.row().apply {
                minimumHeight = look.dp(72)
                setPadding(look.dp(20), look.dp(8), look.dp(20), look.dp(8))
                background = look.pressableGlass(20f)
                foreground = look.ring(20f)
                isFocusable = true
                addView(look.picture(R.drawable.desktop_whole_screen), LinearLayout.LayoutParams(look.dp(28), look.dp(28)))
                addView(look.column().apply {
                    addView(look.text(20f, strong = true).apply { text = "Full screen" })
                    addView(look.text(15f, color = look.colors.textMuted()).apply { text = "The tab at the left edge brings the bar back" })
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = look.dp(16) })
                contentDescription = "Full screen. The tab at the left edge brings the bar back"
                Ui.asButton(this, null)
                setOnClickListener { sheet.dismiss(); fullscreen() }
            })
            steppers += Stepper(app, "The size of this app", app, { scale?.takeIf { it != AppScale.FINER }?.title ?: "Normal" },
                { SizeSteps.canApp(scale, it) }) { larger -> scale = SizeSteps.app(scale, larger); appScale(scale) }
        }
        steppers += Stepper("Bar", "Its buttons and symbols", "Bar", { barSize.title }, { SizeSteps.canBar(barSize, it) }) { larger ->
            barSize = SizeSteps.bar(barSize, larger); bar(barSize) }
        steppers += Stepper("Everything", "Apps and bar together, in DPI", "Everything", { dpi.toString() },
            { SizeSteps.canDpi(dpi, it) }) { larger -> dpi = SizeSteps.dpi(dpi, larger); everything(dpi) }
        steppers.forEach { add(it.view) }
        sheet = Sheet.Builder(context).setTitle("Screen and size").setBeside().setView(body)
            .setPositiveButton("Done") { dialog, _ -> dialog.dismiss() }
            .setNeutralButton("Automatic sizes", null).create()
        sheet.getButton(Sheet.BUTTON_NEUTRAL)?.setOnClickListener {
            if (scale != null && scale != AppScale.FINER) { scale = null; appScale(null) }
            if (barSize != BarSize.NORMAL) { barSize = BarSize.NORMAL; bar(barSize) }
            dpi = automaticDpi
            everything(null)
            steppers.forEach { it.show() }
        }
        return sheet
    }
}
