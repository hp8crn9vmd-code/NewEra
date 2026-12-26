package com.headswap.desk.dex

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.headswap.desk.aa.AaPrefs
import com.headswap.desk.aa.EQ_BAND_MAX
import com.headswap.desk.aa.EQ_BAND_MIN
import com.headswap.desk.aa.EQ_FREQS
import com.headswap.desk.aa.EQ_PREAMP_MAX
import com.headswap.desk.aa.EQ_PREAMP_MIN
import com.headswap.desk.aa.EqPreset
import com.headswap.desk.aa.EqSettings

/** The equalizer of the sound that plays in the car. Everything is heard at once, also while driving. */
class EqualizerActivity : Activity() {
    private lateinit var prefs: AaPrefs
    private lateinit var ui: DesktopSetupViews
    private lateinit var preset: DesktopSetupViews.Row
    private lateinit var curve: EqualizerCurve
    private lateinit var bands: List<Slider>
    private lateinit var level: Slider

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        prefs = AaPrefs(this)
        ui = DesktopSetupViews(this)
        val page = ui.page()
        setContentView(ui.phoneScroll(this, page))
        ui.pageHeader(page, "Equalizer") { finish() }
        curve = EqualizerCurve(this)
        ui.section(page).addView(curve, LinearLayout.LayoutParams(-1, ui.dp(120)))
        preset = ui.choice(ui.card(page).rows, "Sound") { choosePreset() }
        val own = ui.card(page, "By hand", "For the sound that NewEra plays in the car. It doesn't change the sound over Bluetooth.").rows
        bands = EQ_FREQS.mapIndexed { index, hz ->
            Slider(ui, own, frequency(hz), EQ_BAND_MIN, EQ_BAND_MAX) { value ->
                val now = prefs.eq
                byHand(now.copy(bands = now.bands.toMutableList().also { it[index] = value }))
            }
        }
        level = Slider(ui, own, "Volume", EQ_PREAMP_MIN, EQ_PREAMP_MAX) { byHand(prefs.eq.copy(preamp = it)) }
        render()
    }

    private fun choosePreset() {
        val values = EqPreset.entries
        ui.choose("Sound", values.map { DesktopSetupViews.Option(title(it), detail(it)) }, values.indexOf(prefs.eqPreset)) { index ->
            prefs.eq = values[index].settings ?: prefs.eqCustom
            prefs.eqPreset = values[index]
            render()
        }
    }

    /** Moving any slider makes the setting the user's own. It is kept while other presets are tried. */
    private fun byHand(settings: EqSettings) {
        prefs.eq = settings
        prefs.eqCustom = settings
        prefs.eqPreset = EqPreset.CUSTOM
        render()
    }

    private fun render() {
        val now = prefs.eq
        preset.summary(title(prefs.eqPreset))
        curve.show(now.bands)
        bands.forEachIndexed { index, slider -> slider.show(now.bands[index]) }
        level.show(now.preamp)
    }

    private class Slider(ui: DesktopSetupViews, parent: LinearLayout, label: String, private val min: Int, max: Int, change: (Int) -> Unit) {
        private val value: TextView
        private val bar: SeekBar

        init {
            val row = LinearLayout(parent.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ui.dp(56)
                setPaddingRelative(ui.dp(16), 0, ui.dp(16), 0)
            }
            fun quiet(view: TextView) = view.apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
            quiet(ui.text(row, label, 15f, true)).layoutParams = LinearLayout.LayoutParams(ui.dp(72), -2)
            bar = SeekBar(parent.context).apply {
                this.max = max - this@Slider.min
                // The middle is the original sound, so nothing is filled from the left.
                progressTintList = ColorStateList.valueOf(NewEraPalette.outline)
                progressBackgroundTintList = ColorStateList.valueOf(NewEraPalette.outline)
                thumbTintList = ColorStateList.valueOf(NewEraPalette.accent)
                contentDescription = label
                minimumHeight = ui.dp(48)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(view: SeekBar, progress: Int, fromUser: Boolean) {
                        if (fromUser) change(progress + this@Slider.min)
                    }
                    override fun onStartTrackingTouch(view: SeekBar) = Unit
                    override fun onStopTrackingTouch(view: SeekBar) = Unit
                })
            }
            row.addView(bar, LinearLayout.LayoutParams(0, -2, 1f))
            value = quiet(ui.text(row, "", 14f)).apply {
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(ui.dp(60), -2)
            }
            parent.addView(row, LinearLayout.LayoutParams(-1, -2))
        }

        fun show(decibels: Int) {
            if (bar.progress != decibels - min) bar.progress = decibels - min
            val text = decibels(decibels)
            value.text = text
            bar.stateDescription = text
        }
    }

    companion object {
        fun title(preset: EqPreset): String = when (preset) {
            EqPreset.FLAT -> "Original sound"
            EqPreset.BASS -> "More bass"
            EqPreset.VOCAL -> "Clear voices"
            EqPreset.ROCK -> "Rock"
            EqPreset.ELECTRONIC -> "Electronic"
            EqPreset.CUSTOM -> "By hand"
        }

        private fun detail(preset: EqPreset): String = when (preset) {
            EqPreset.FLAT -> "Nothing is changed"
            EqPreset.BASS -> "For small speakers"
            EqPreset.VOCAL -> "Songs, podcasts and prompts"
            EqPreset.ROCK -> "Drums and guitars"
            EqPreset.ELECTRONIC -> "Deep bass and bright highs"
            EqPreset.CUSTOM -> "Your last setting of the sliders"
        }

        internal fun frequency(hz: Int): String = when {
            hz < 1000 -> "$hz Hz"
            hz % 1000 == 0 -> "${hz / 1000} kHz"
            else -> "${hz / 1000}.${hz % 1000 / 100} kHz"
        }

        internal fun decibels(value: Int): String = when {
            value > 0 -> "+$value dB"
            value < 0 -> "−${-value} dB"
            else -> "0 dB"
        }
    }
}

/** The seven bands as one line, only to look at: the sliders say the same in words. */
internal class EqualizerCurve(context: Context) : View(context) {
    private var bands: List<Int> = EqSettings.FLAT_BANDS
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val line = Path()
    private val area = Path()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun show(values: List<Int>) { if (values != bands) { bands = values; invalidate() } }

    override fun onDraw(canvas: Canvas) {
        val dp = resources.displayMetrics.density
        val edge = 6 * dp
        val middle = height / 2f
        val step = (width - 2 * edge) / (bands.size - 1)
        fun x(index: Int) = edge + index * step
        fun y(index: Int) = middle - bands[index] * (middle - edge) / EQ_BAND_MAX
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = maxOf(1f, dp)
        paint.color = NewEraPalette.surfaceRaised
        for (index in bands.indices) canvas.drawLine(x(index), edge, x(index), height - edge, paint)
        paint.color = NewEraPalette.outline
        canvas.drawLine(edge, middle, width - edge, middle, paint)
        line.rewind()
        line.moveTo(x(0), y(0))
        for (index in 1 until bands.size) {
            val half = (x(index - 1) + x(index)) / 2
            line.cubicTo(half, y(index - 1), half, y(index), x(index), y(index))
        }
        area.rewind()
        area.addPath(line)
        area.lineTo(x(bands.lastIndex), middle)
        area.lineTo(x(0), middle)
        area.close()
        paint.style = Paint.Style.FILL
        paint.color = NewEraPalette.accent and 0x00FFFFFF or 0x24000000
        canvas.drawPath(area, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f * dp
        paint.color = NewEraPalette.accent
        canvas.drawPath(line, paint)
        paint.style = Paint.Style.FILL
        for (index in bands.indices) canvas.drawCircle(x(index), y(index), 4 * dp, paint)
    }
}
