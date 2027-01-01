package com.headswap.desk.phone

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.headswap.desk.ui.InterfaceDesign
import com.newera.launcher.core.Palette
import com.newera.launcher.ui.Ui

/**
 * The pieces that the phone pages are made of, the same as on the rest of the car screen: smoked glass on black with a lit
 * edge, its corners, letters and targets, and the theme that was chosen for the launcher, Dark or Night.
 */
internal class PhoneLook(val context: Context, val colors: Palette = theme(context)) {
    /** A call that was missed, and what takes something away. */
    val alarm = InterfaceDesign.DANGER
    private val wave = ColorStateList.valueOf(0x33ffffff)
    private val density = context.resources.displayMetrics.density

    fun dp(value: Int) = (value * density + .5f).toInt()
    fun dpOf(px: Int) = (px / density).toInt()

    fun text(size: Float, strong: Boolean = false, color: Int = colors.text()) = TextView(context).apply {
        textSize = size
        typeface = Ui.font(context, strong)
        setTextColor(color)
        includeFontPadding = false
        // Arabic letters come from another font with higher lines. All names stand at the same height, with room for both.
        isFallbackLineSpacing = false
        setPadding(0, dp(3), 0, dp(3))
        ellipsize = TextUtils.TruncateAt.END
        maxLines = 1
        // A name in Arabic reads from the right, but starts at the same edge as all the others. NewEra does not mirror its
        // pages, and then Android looks at the gravity only, not at the alignment of the text.
        @android.annotation.SuppressLint("RtlHardcoded")
        gravity = Gravity.LEFT
    }

    fun picture(icon: Int, tint: Int = colors.text()) = ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(tint)
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** A symbol without a ground of its own. */
    fun button(icon: Int, label: String, inset: Int = 20, action: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(colors.text())
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = label
        tooltipText = label
        setPadding(dp(inset), dp(inset), dp(inset), dp(inset))
        background = Ui.pill(context, colors)
        foreground = Ui.focusRing(context, RADIUS, colors)
        setOnClickListener { action() }
    }

    fun surface(fill: Int, radius: Float = RADIUS): Drawable = RippleDrawable(wave,
        Ui.rounded(fill, dp(radius.toInt()).toFloat()), Ui.rounded(-1, dp(radius.toInt()).toFloat()))

    /** A filled button: a symbol with a word, or one of them. */
    fun action(icon: Int, label: String, fill: Int, size: Float = 20f, action: () -> Unit) = LinearLayout(context).apply {
        val ink = InterfaceDesign.foreground(fill)
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        background = surface(fill, RADIUS)
        foreground = Ui.focusRing(context, RADIUS, colors)
        isFocusable = true
        setPadding(dp(14), 0, dp(14), 0)
        addView(picture(icon, ink), LinearLayout.LayoutParams(dp(26), dp(26)))
        addView(text(size, strong = true, color = ink).apply { text = label; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
        contentDescription = label
        Ui.asButton(this, null)
        setOnClickListener { action() }
    }

    fun glass(radius: Float = RADIUS): Drawable = Ui.projectionPanel(context, colors, radius)
    fun pressableGlass(radius: Float = RADIUS): Drawable = Ui.projectionButton(context, colors, radius)
    /** For what lies above something else, which must not shine through the words. */
    fun raised(radius: Float, light: Drawable = glass(radius)): Drawable =
        android.graphics.drawable.LayerDrawable(arrayOf(Ui.rounded(colors.surface(), dp(radius.toInt()).toFloat()), light))
    fun ring(radius: Float = RADIUS): Drawable = Ui.focusRing(context, radius, colors)

    fun row(vararg views: View, gap: Int = 0) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        gravity = Gravity.CENTER_VERTICAL
        views.forEachIndexed { index, view -> addView(view, LinearLayout.LayoutParams(-2, -2).apply { if (index > 0) marginStart = gap }) }
    }

    fun column() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
    }

    companion object {
        /** As the bar of the launcher. */
        const val RADIUS = Ui.RADIUS_DP.toFloat()
        /** As its search. */
        const val SMALL = 16f
        /** Inside of something with [SMALL] corners. */
        const val INNER = 13f
        fun theme(context: Context): Palette = com.newera.launcher.settings.Prefs(context).palette().forProjection()
        val ANSWER = Palette.SUCCESS_FILL
        val END = InterfaceDesign.DANGER_FILL
    }
}

internal fun View.shown(visible: Boolean) { visibility = if (visible) View.VISIBLE else View.GONE }

/** The round sign of a person: the picture, the initials, or a symbol for a number without a name. */
internal class Portrait(context: Context, private val look: PhoneLook) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.font(context, true); color = Palette.DARK.text() }
    private val nobody = context.getDrawable(com.headswap.desk.R.drawable.phone_person)!!.mutate().apply { setTint(look.colors.textMuted()) }
    private val group = context.getDrawable(com.headswap.desk.R.drawable.phone_people)!!.mutate().apply { setTint(look.colors.text()) }
    private var initials = ""
    private var tint = 0
    private var several = false
    private var picture: Bitmap? = null
    private var shader: BitmapShader? = null

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    /** [name] is empty for a number that belongs to nobody. */
    fun show(name: String, picture: Bitmap?, conference: Boolean = false) {
        val next = PhoneText.initials(name)
        val color = if (next.isEmpty()) look.colors.surfaceHigh() else TINTS[Math.floorMod(name.hashCode(), TINTS.size)]
        if (next == initials && color == tint && picture === this.picture && conference == several) return
        initials = next
        tint = color
        several = conference
        this.picture = picture
        shader = picture?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        fit()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = fit()

    private fun fit() {
        val bitmap = picture ?: return
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return
        val scale = size / minOf(bitmap.width, bitmap.height)
        shader?.setLocalMatrix(Matrix().apply {
            setScale(scale, scale)
            postTranslate((width - bitmap.width * scale) / 2, (height - bitmap.height * scale) / 2)
        })
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f; val y = height / 2f; val r = minOf(x, y)
        paint.shader = shader
        paint.color = if (shader == null) tint else -1
        canvas.drawCircle(x, y, r, paint)
        if (shader != null) return
        if (several || initials.isEmpty()) {
            val half = (r * .5f).toInt()
            val symbol = if (several) group else nobody
            symbol.setBounds(x.toInt() - half, y.toInt() - half, x.toInt() + half, y.toInt() + half)
            symbol.draw(canvas)
            return
        }
        letters.textSize = r * if (initials.length > 1) .74f else .9f
        canvas.drawText(initials, x, y - (letters.ascent() + letters.descent()) / 2, letters)
    }

    companion object {
        /** Quiet colors, so that a row of people can be told apart. White letters stay readable on each (a test). */
        val TINTS = intArrayOf(0xff2f4a5c.toInt(), 0xff43446b.toInt(), 0xff553f61.toInt(), 0xff633f45.toInt(), 0xff5a4a33.toInt(), 0xff37543f.toInt(), 0xff2c5552.toInt())
    }
}

/** The letters of the contacts along the edge. A finger that slides over them moves through the list. */
internal class LetterBar(context: Context, private val look: PhoneLook, private val go: (String, Boolean) -> Unit) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.font(context, true); color = look.colors.accent() }
    private var letters: List<String> = emptyList()
    private var chosen = ""

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun show(all: List<String>) { if (all != letters) { letters = all; invalidate() } }

    private fun step() = look.dp(20)
    /** On a low screen only some of the letters are written, but every one can be reached. */
    private fun written(): List<String> {
        val room = (height / step()).coerceAtLeast(1)
        if (letters.size <= room) return letters
        return (0 until room).map { letters[it * (letters.size - 1) / (room - 1).coerceAtLeast(1)] }.distinct()
    }

    override fun onDraw(canvas: Canvas) {
        val shown = written()
        if (shown.isEmpty()) return
        paint.textSize = look.dp(13).toFloat()
        val each = height.toFloat() / shown.size
        shown.forEachIndexed { index, letter -> canvas.drawText(letter, width / 2f, each * (index + .5f) - (paint.ascent() + paint.descent()) / 2, paint) }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        if (letters.isEmpty()) return false
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val letter = letters[(event.y / height * letters.size).toInt().coerceIn(0, letters.size - 1)]
                if (letter != chosen) { chosen = letter; go(letter, true) }
            }
            else -> { go(chosen, false); chosen = "" }
        }
        return true
    }
}

/**
 * The twelve keys, and the green one for the call. The keys divide the room that there is. [hold] also hears whether the
 * key was typed already when the finger landed.
 */
internal class KeypadView(context: Context, private val look: PhoneLook, arabic: Boolean, private val press: (Char) -> Unit, private val hold: (Char, Boolean) -> Boolean) : ViewGroup(context) {
    private val keys = KEYS.map { key(it, arabic) }
    /** A symbol with a word. Beside the keys the word stands below the symbol. */
    var call: LinearLayout? = null
        set(value) { field?.let(::removeView); field = value; value?.let(::addView) }

    init { layoutDirection = LAYOUT_DIRECTION_LTR }

    private inner class Key(val sign: Char, val letters: String) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.font(context, true) }
        /** A finger types when it lands, as on every phone. Nothing that happens until it leaves can take a digit out of a number. */
        private var byFinger = false

        init {
            // The knob, a keyboard and a screen reader press without a finger.
            setOnClickListener { if (!byFinger) press(sign) }
            setOnLongClickListener { hold(sign, byFinger) }
        }

        @SuppressLint("ClickableViewAccessibility") // The click stays what it is for everybody who has no finger on the key.
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val taken = super.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { byFinger = true; press(sign) }
                // The click of this finger is in the queue by now.
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> post { byFinger = false }
            }
            return taken
        }

        override fun onDraw(canvas: Canvas) {
            val low = height < look.dp(54)
            paint.color = look.colors.text()
            paint.textSize = minOf(height * (if (low || letters.isEmpty()) .52f else .44f), look.dp(34).toFloat())
            val digit = -paint.ascent() - paint.descent()
            val small = minOf(height * .2f, look.dp(13).toFloat())
            val together = if (low || letters.isEmpty()) digit else digit + look.dp(6) + small
            val top = (height - together) / 2
            canvas.drawText(sign.toString(), width / 2f, top + digit, paint)
            if (low || letters.isEmpty()) return
            paint.color = look.colors.textMuted()
            paint.textSize = small
            canvas.drawText(letters, width / 2f, top + digit + look.dp(6) + small * .8f, paint)
        }
    }

    private fun key(sign: Char, arabic: Boolean) = Key(sign, when {
        sign == '0' -> "+"
        else -> listOfNotNull(LATIN[sign], PhoneText.ARABIC_KEYS[sign]?.takeIf { arabic }).joinToString("  ")
    }).apply {
        background = look.pressableGlass(PhoneLook.SMALL)
        foreground = look.ring(PhoneLook.SMALL)
        isFocusable = true
        contentDescription = when (sign) { '*' -> "Star"; '#' -> "Pound"; else -> sign.toString() }
        Ui.asButton(this, null)
        this@KeypadView.addView(this)
    }

    /** The call button lies below the keys, or beside them on a low screen. */
    private fun beside(height: Int) = call != null && (height - 4 * gap()) / 5 < look.dp(56)
    private fun gap() = look.dp(8)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec); val height = MeasureSpec.getSize(heightSpec)
        place(width, height) { view, _, _, w, h -> view.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)) }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) =
        place(r - l, b - t) { view, x, y, w, h -> view.layout(x, y, x + w, y + h) }

    private fun place(width: Int, height: Int, put: (View, Int, Int, Int, Int) -> Unit) {
        val gap = gap()
        val side = beside(height)
        call?.let {
            val stacked = if (side) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            if (it.orientation != stacked) {
                it.orientation = stacked
                it.getChildAt(1).layoutParams = LinearLayout.LayoutParams(-2, -2).apply { if (side) topMargin = gap else marginStart = look.dp(10) }
                it.setPadding(if (side) 0 else look.dp(14), 0, if (side) 0 else look.dp(14), 0)
            }
        }
        val rows = if (call != null && !side) 5 else 4
        val columns = if (side) 4 else 3
        val w = ((width - (columns - 1) * gap) / columns).coerceAtLeast(1)
        // Keys as high as a hand are no easier to hit. What is left stays above them.
        val h = ((height - (rows - 1) * gap) / rows).coerceIn(1, look.dp(104))
        val top = ((height - rows * h - (rows - 1) * gap) / 2).coerceAtLeast(0)
        keys.forEachIndexed { index, key -> put(key, index % 3 * (w + gap), top + index / 3 * (h + gap), w, h) }
        call?.let { if (side) put(it, 3 * (w + gap), top, w, 4 * h + 3 * gap) else put(it, 0, top + 4 * (h + gap), width, h) }
    }

    private companion object {
        const val KEYS = "123456789*0#"
        val LATIN = mapOf('2' to "ABC", '3' to "DEF", '4' to "GHI", '5' to "JKL", '6' to "MNO", '7' to "PQRS", '8' to "TUV", '9' to "WXYZ")
    }
}
