package com.headswap.desk.desktop

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Canvas
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.headswap.desk.R
import com.headswap.desk.notify.CarCall
import com.headswap.desk.notify.Notice
import com.headswap.desk.notify.NoticeRules
import com.newera.launcher.core.Palette
import com.newera.launcher.ui.Ui

/** The faces of the cards for notifications and calls. They only draw and pass on what was tapped. */
internal class NoticeCards(private val look: CarLook) {
    private val context = look.context
    private val colors get() = look.colors

    /** What a card offers. An empty action leaves its button out. */
    class Notices(val open: () -> Unit, val list: (() -> Unit)?, val hide: () -> Unit, val speak: (() -> Unit)?,
        val reply: (String) -> Unit, val act: (Int) -> Unit, val listen: (() -> Unit)? = null, val listening: Boolean = false)

    fun notice(notice: Notice, icon: Bitmap?, picture: Bitmap?, place: Int, count: Int, now: Long, narrow: Boolean, on: Notices): View = look.column().apply {
        background = pressable(28, look.glass(28f))
        foreground = look.ring(28f)
        setPadding(look.dp(18), look.dp(6), look.dp(6), look.dp(12))
        isFocusable = true
        contentDescription = listOf(notice.app, notice.who, notice.text).filter(String::isNotBlank).distinct().joinToString(". ")
        setOnClickListener { on.open() }
        addView(look.row().apply {
            addView(face(icon, null, 28, notice.app), LinearLayout.LayoutParams(look.dp(28), look.dp(28)))
            val age = if (narrow) "" else NoticeRules.ago(notice.time, now)
            addView(look.text(16f, color = colors.textMuted()).apply { text = if (age.isEmpty()) notice.app else "${notice.app}  ·  $age" },
                LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = look.dp(12) })
            if (on.listen != null) addView(look.button(if (on.listening) R.drawable.ic_stop else R.drawable.ic_listen, if (on.listening) "Stop reading" else "Read it aloud", 17, 20f, on.listen).apply {
                background = Ui.pill(context, colors)
                if (on.listening) imageTintList = ColorStateList.valueOf(colors.accent())
            }, LinearLayout.LayoutParams(look.dp(60), look.dp(60)))
            if (on.list != null) addView(pill(if (count > 1) "$place of $count" else "All", "All notifications", on.list),
                LinearLayout.LayoutParams(-2, look.dp(48)).apply { leftMargin = look.dp(8) })
            addView(look.button(com.newera.launcher.R.drawable.nl_close, "Close the card", 18, 20f, on.hide).apply { background = Ui.pill(context, colors) },
                LinearLayout.LayoutParams(look.dp(60), look.dp(60)))
        }, LinearLayout.LayoutParams(-1, -2))
        addView(look.row().apply {
            setPadding(0, 0, look.dp(12), 0)
            if (picture != null) addView(face(picture, null, 64, notice.who), LinearLayout.LayoutParams(look.dp(64), look.dp(64)).apply { rightMargin = look.dp(16) })
            addView(look.column().apply {
                // When only the app speaks, its name stands above already.
                if (notice.who != notice.app) addView(words(21f, 1, strong = true).apply { text = notice.who }, LinearLayout.LayoutParams(-1, -2))
                addView(words(19f, 3, strong = false).apply { text = notice.text }, LinearLayout.LayoutParams(-1, -2))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2))
        val buttons = ArrayList<View>()
        if (notice.answerable && on.speak != null) buttons += action("Reply", com.newera.launcher.R.drawable.nl_mic, main = true) { on.speak.invoke() }
        val room = if (narrow) 2 else 3
        notice.replies.forEach { said -> if (buttons.size < room) buttons += action(said, 0, main = false) { on.reply(said) } }
        notice.actions.forEachIndexed { i, name -> if (buttons.size < room) buttons += action(name, 0, main = false) { on.act(i) } }
        if (buttons.isNotEmpty()) addView(look.row().apply {
            setPadding(0, look.dp(10), look.dp(12), 0)
            buttons.forEachIndexed { i, button -> addView(button, LinearLayout.LayoutParams(0, look.dp(60), 1f).apply { if (i > 0) leftMargin = look.dp(10) }) }
        }, LinearLayout.LayoutParams(-1, -2))
    }

    class Calls(val open: () -> Unit, val answer: () -> Unit, val end: () -> Unit, val act: (Int) -> Unit, val mute: (() -> Unit)?)

    /** [length]: the view that counts, or what says that it rings. */
    /** [elsewhere]: why the voices are not heard in the car, or empty. */
    fun call(call: CarCall, icon: Bitmap?, picture: Bitmap?, muted: Boolean, narrow: Boolean, length: TextView, elsewhere: String, on: Calls): View {
        val ringing = call.state == CarCall.State.RINGING
        val buttons = ArrayList<View>()
        // As on a phone: what ends the call is red and the first to the left, what takes it is green and the last.
        if (call.canEnd) buttons += plate(R.drawable.call_end, if (ringing) "Decline" else "Hang up", Palette.DANGER_FILL, ringing) { on.end() }
        if (!ringing && on.mute != null) buttons += plate(R.drawable.call_mute, if (muted) "Microphone on" else "Mute", if (muted) colors.accent() else 0, false) { on.mute.invoke() }
        call.actions.forEachIndexed { i, name -> buttons += action(name, 0, main = false) { on.act(i) } }
        if (ringing && call.canAnswer) buttons += plate(R.drawable.call_answer, "Answer", Palette.SUCCESS_FILL, true) { on.answer() }
        val who = look.row().apply {
            if (call.key == CarCall.PHONE) addView(look.picture(R.drawable.call_answer).apply { background = Ui.rounded(colors.surfaceHigh(), look.dp(32).toFloat())
                setPadding(look.dp(18), look.dp(18), look.dp(18), look.dp(18)) }, LinearLayout.LayoutParams(look.dp(64), look.dp(64)).apply { rightMargin = look.dp(16) })
            else addView(face(picture, icon, 64, call.who), LinearLayout.LayoutParams(look.dp(64), look.dp(64)).apply { rightMargin = look.dp(16) })
            addView(look.column().apply {
                addView(words(23f, 1, strong = true).apply { text = call.who }, LinearLayout.LayoutParams(-1, -2))
                addView(length, LinearLayout.LayoutParams(-1, -2))
                if (elsewhere.isNotEmpty()) addView(look.text(15f, color = Palette.WARNING).apply { text = elsewhere; maxLines = 2; ellipsize = TextUtils.TruncateAt.END },
                    LinearLayout.LayoutParams(-1, -2))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val wide = { LinearLayout.LayoutParams(0, look.dp(if (ringing) 72 else 64), 1f) }
        return (if (narrow) look.column() else look.row()).apply {
            background = pressable(28, Ui.projectionPanel(context, colors, 28f, Palette.SUCCESS).apply { setLight(.08f, .5f) })
            foreground = look.ring(28f)
            setPadding(look.dp(16), look.dp(14), look.dp(14), look.dp(14))
            isFocusable = true
            contentDescription = if (ringing) "${call.app}, incoming call, ${call.who}" else "${call.app}, call, ${call.who}"
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setOnClickListener { on.open() }
            addView(who, LinearLayout.LayoutParams(if (narrow) -1 else 0, -2, if (narrow) 0f else 1f))
            if (narrow) addView(look.row().apply { buttons.forEachIndexed { i, b -> addView(b, wide().apply { if (i > 0) leftMargin = look.dp(12) }) } },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(12) })
            else buttons.forEach { b -> addView(b, LinearLayout.LayoutParams(if (b is TextView) look.dp(140) else look.dp(if (ringing) 92 else 72),
                look.dp(if (ringing) 76 else 64)).apply { leftMargin = look.dp(12) }) }
        }
    }

    /** A running call needs little: that it runs, and the way back to its buttons. */
    fun smallCall(call: CarCall, length: TextView, open: () -> Unit): View = look.row().apply {
        background = pressable(28, Ui.projectionPanel(context, colors, 28f, Palette.SUCCESS).apply { setLight(.2f, .5f) })
        foreground = look.ring(28f)
        setPadding(look.dp(18), 0, look.dp(20), 0)
        minimumHeight = look.dp(56)
        contentDescription = "Call with ${call.who}. Show its buttons"
        isFocusable = true
        setOnClickListener { open() }
        addView(look.picture(R.drawable.call_answer, Palette.SUCCESS), LinearLayout.LayoutParams(look.dp(24), look.dp(24)).apply { rightMargin = look.dp(12) })
        addView(length, LinearLayout.LayoutParams(-2, -2))
    }

    /** Follows the letters: Arabic stands at the right edge, also among English pages. */
    fun words(size: Float, lines: Int, strong: Boolean) = look.text(size, strong, if (strong) colors.text() else Ui.mix(colors.textMuted(), colors.text(), .55f)).apply {
        isSingleLine = lines == 1 // First: Android forgets the number of lines with it.
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        gravity = Gravity.NO_GRAVITY
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    }

    /** The picture of a person is round, with the app at its edge. Without one: the icon, or the first letter of the name. */
    fun face(picture: Bitmap?, badge: Bitmap?, size: Int, name: String): ImageView = ImageView(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val round: Drawable = if (picture != null) Round(picture) else Letter(name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•")
        setImageDrawable(if (badge == null) round else LayerDrawable(arrayOf(round, Round(badge))).apply {
            setLayerInset(1, look.dp(size * 5 / 8), look.dp(size * 5 / 8), 0, 0)
        })
        scaleType = ImageView.ScaleType.FIT_XY
    }

    private class Round(private val picture: Bitmap) : Shape() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        override fun onBoundsChange(bounds: android.graphics.Rect) {
            paint.shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(android.graphics.Matrix().apply {
                    setScale(bounds.width() / picture.width.toFloat(), bounds.height() / picture.height.toFloat()); postTranslate(bounds.left.toFloat(), bounds.top.toFloat()) })
            }
        }
        override fun draw(canvas: Canvas) = canvas.drawOval(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), paint)
    }

    private inner class Letter(private val letter: String) : Shape() {
        private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.surfaceHigh() }
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.text(); textAlign = Paint.Align.CENTER; typeface = Ui.font(context, true) }
        override fun draw(canvas: Canvas) {
            val r = minOf(bounds.width(), bounds.height()) / 2f
            canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), r, disc)
            ink.textSize = r
            canvas.drawText(letter, bounds.exactCenterX(), bounds.exactCenterY() - (ink.ascent() + ink.descent()) / 2, ink)
        }
    }

    private abstract class Shape : Drawable() {
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: android.graphics.ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private fun pressable(radius: Int, glass: Drawable): Drawable =
        RippleDrawable(ColorStateList.valueOf(colors.accentDim()), glass, Ui.rounded(-1, look.dp(radius).toFloat()))

    private fun filled(fill: Int, radius: Int) = RippleDrawable(ColorStateList.valueOf(0x55ffffff), Ui.rounded(fill, look.dp(radius).toFloat()), Ui.rounded(-1, look.dp(radius).toFloat()))

    fun action(name: String, icon: Int, main: Boolean, tap: () -> Unit): TextView = look.text(17f, strong = true).apply {
        text = name
        gravity = Gravity.CENTER
        setPadding(look.dp(14), 0, look.dp(14), 0)
        background = if (main) filled(colors.accent(), 18) else look.pressableGlass(18f)
        foreground = look.ring(18f)
        if (main) setTextColor(colors.onAccent())
        if (icon != 0) {
            val picture = context.getDrawable(icon)!!.mutate().apply { setTint(if (main) colors.onAccent() else colors.text()); setBounds(0, 0, look.dp(24), look.dp(24)) }
            // Beside the word, not at the far edge of a wide button.
            val said = android.text.SpannableString("   $name").apply { setSpan(Centered(picture), 0, 1, 0) }
            text = said
            contentDescription = name
        }
        Ui.asButton(this, null)
        setOnClickListener { tap() }
    }

    /** In the middle of the small letters, where the eye sees the line. */
    private class Centered(private val picture: Drawable) : android.text.style.ReplacementSpan() {
        override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, metrics: Paint.FontMetricsInt?) = picture.bounds.width()
        override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val letter = android.graphics.Rect().also { paint.getTextBounds("x", 0, 1, it) }
            canvas.save()
            canvas.translate(x, y + letter.exactCenterY() - picture.bounds.height() / 2f)
            picture.draw(canvas)
            canvas.restore()
        }
    }

    private fun pill(value: String, label: String, tap: () -> Unit) = look.text(16f, strong = true, color = colors.accent()).apply {
        text = value
        contentDescription = "$label, $value"
        gravity = Gravity.CENTER
        setPadding(look.dp(18), 0, look.dp(18), 0)
        background = look.pressableGlass(24f)
        foreground = look.ring(24f)
        Ui.asButton(this, null)
        setOnClickListener { tap() }
    }

    private fun plate(icon: Int, label: String, fill: Int, large: Boolean, tap: () -> Unit) =
        look.button(icon, label, if (large) 22 else 19, 24f, tap).apply {
            if (fill != 0) {
                background = filled(fill, 24)
                imageTintList = ColorStateList.valueOf(if (fill == colors.accent()) colors.onAccent() else -1)
            }
        }
}
