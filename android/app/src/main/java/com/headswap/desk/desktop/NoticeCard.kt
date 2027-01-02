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

    /** [news]: the driver has not seen it yet. [answer]: what is being spoken stands in the place of the buttons. */
    fun notice(notice: Notice, icon: Bitmap?, picture: Bitmap?, place: Int, count: Int, now: Long, width: Int, news: Boolean, answer: VoiceLine?, on: Notices): View = GivingColumn(context).apply {
        val narrow = width < NARROW_DP; val slim = width < SLIM_DP
        background = pressable(28, look.glass(28f))
        foreground = look.ring(28f)
        setPadding(look.dp(18), look.dp(6), look.dp(6), look.dp(12))
        isFocusable = true
        contentDescription = listOf(notice.app, notice.who, notice.text).filter(String::isNotBlank).distinct().joinToString(". ")
        setOnClickListener { on.open() }
        val listen = on.listen?.let { tap -> listener(on.listening, tap) }
        addView(look.row().apply {
            addView(face(icon, null, 28, notice.app), LinearLayout.LayoutParams(look.dp(28), look.dp(28)))
            addView(look.text(17f).apply { text = origin(notice, now, news, short = narrow) }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = look.dp(12) })
            // On an upright screen this button stands with the others, so that the time has room here.
            if (!narrow && listen != null) addView(listen, LinearLayout.LayoutParams(look.dp(60), look.dp(60)))
            if (on.list != null) addView(pill(if (count <= 1) "All" else if (narrow) "$place/$count" else "$place of $count", "All notifications", "$place of $count".takeIf { count > 1 }, on.list),
                LinearLayout.LayoutParams(-2, look.dp(48)).apply { leftMargin = look.dp(8) })
            addView(look.button(com.newera.launcher.R.drawable.nl_close, "Close the card", 18, 20f, on.hide).apply { background = Ui.pill(context, colors) },
                LinearLayout.LayoutParams(look.dp(if (narrow) 52 else 60), look.dp(60)))
        }, LinearLayout.LayoutParams(-1, -2))
        addView(look.row().apply {
            if (picture != null) addView(face(picture, null, 64, notice.who), LinearLayout.LayoutParams(look.dp(64), look.dp(64)).apply { rightMargin = look.dp(16) })
            addView(look.column().apply {
                // When only the app speaks, its name stands above already.
                if (notice.who != notice.app) addView(words(22f, 1, strong = true).apply { text = notice.who }, LinearLayout.LayoutParams(-1, -2))
                val lines = if (slim) 5 else 3
                addView(words(19f, lines, strong = false).apply { text = notice.text; texts += GivingColumn.Text(lines) { if (maxLines != it) maxLines = it } },
                    LinearLayout.LayoutParams(-1, -2))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = look.dp(12) })
            if (count > 1) addView(Places(count, place - 1), LinearLayout.LayoutParams(look.dp(12), look.dp(64)).apply { rightMargin = look.dp(8) })
        }, LinearLayout.LayoutParams(-1, -2))
        if (answer != null) {
            // What was written to the driver gives way before what they are going to send.
            texts += GivingColumn.Text(VoiceLine.CARD_LINES) { answer.lines = it }
            addView(answer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(8); rightMargin = look.dp(12) })
            return@apply
        }
        val buttons = ArrayList<View>()
        if (notice.answerable && on.speak != null) buttons += action("Reply", com.newera.launcher.R.drawable.nl_mic, main = true) { on.speak.invoke() }
        val room = if (narrow && !slim) 2 else 3
        notice.replies.forEach { said -> if (buttons.size < room) buttons += action(said, 0, main = false) { on.reply(said) } }
        notice.actions.forEachIndexed { i, name -> if (buttons.size < room) buttons += action(name, 0, main = false) { on.act(i) } }
        val beside = listen.takeIf { narrow }
        if (buttons.isNotEmpty() || beside != null) addView(look.row().apply {
            setPadding(0, look.dp(10), look.dp(12), 0)
            // On a slim card the words of two buttons would lose their ends. So the answer stands alone, and the others below it.
            buttons.take(if (slim) 1 else room).forEachIndexed { i, button -> addView(button, LinearLayout.LayoutParams(0, look.dp(60), 1f).apply { if (i > 0) leftMargin = look.dp(10) }) }
            if (beside != null) addView(beside.apply { background = look.pressableGlass(18f) },
                LinearLayout.LayoutParams(look.dp(60), look.dp(60)).apply { if (buttons.isNotEmpty()) leftMargin = look.dp(10) })
        }, LinearLayout.LayoutParams(-1, -2))
        if (slim && buttons.size > 1) addView(look.row().apply {
            setPadding(0, look.dp(10), look.dp(12), 0)
            buttons.drop(1).forEachIndexed { i, button -> addView(button, LinearLayout.LayoutParams(0, look.dp(56), 1f).apply { if (i > 0) leftMargin = look.dp(10) }) }
        }, LinearLayout.LayoutParams(-1, -2))
    }

    /** Nothing waits, or nothing can come: one line that says it, and one that helps. */
    fun note(title: String, detail: String, width: Int, hide: () -> Unit): View = look.row().apply {
        val slim = width < SLIM_DP
        background = pressable(28, look.glass(28f))
        setPadding(look.dp(20), look.dp(14), look.dp(10), look.dp(14))
        contentDescription = "$title. $detail"
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        // A long word would be torn in two on a slim card. There the bell of the bar has to do.
        if (!slim) addView(look.picture(com.newera.launcher.R.drawable.nl_bell, colors.textMuted()), LinearLayout.LayoutParams(look.dp(36), look.dp(36)).apply { rightMargin = look.dp(18) })
        addView(look.column().apply {
            addView(words(if (slim) 18f else 21f, 3, strong = true).apply { text = title }, LinearLayout.LayoutParams(-1, -2))
            addView(words(17f, 8, strong = false).apply { text = detail }, LinearLayout.LayoutParams(-1, -2))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(look.button(com.newera.launcher.R.drawable.nl_close, "Close the card", 18, 20f, hide).apply { background = Ui.pill(context, colors) },
            LinearLayout.LayoutParams(look.dp(60), look.dp(60)))
        setOnClickListener { hide() }
    }

    /**
     * Which app, and when. The time of one that is new shines like the bell. [room]: where there is less, the name of the app
     * loses its end and not the time. Its icon stands beside it anyway.
     */
    fun origin(notice: Notice, now: Long, news: Boolean, short: Boolean, paint: android.text.TextPaint? = null, room: Int = 0): CharSequence {
        val age = NoticeRules.ago(notice.time, now)
        if (age.isEmpty()) return muted(notice.app)
        val said = android.text.SpannableStringBuilder()
        val between = "  ·  "
        val name = if (paint == null) notice.app
            else TextUtils.ellipsize(notice.app, paint, room - Math.ceil(paint.measureText(between + age).toDouble()).toFloat(), TextUtils.TruncateAt.END)
        if (!short && name.isNotEmpty()) said.append(muted("$name$between"))
        val from = said.length
        said.append(age)
        said.setSpan(android.text.style.ForegroundColorSpan(if (news) colors.accent() else colors.textMuted()), from, said.length, 0)
        return said
    }

    private fun muted(words: String) = android.text.SpannableString(words).apply { setSpan(android.text.style.ForegroundColorSpan(colors.textMuted()), 0, length, 0) }

    private fun listener(running: Boolean, tap: () -> Unit) =
        look.button(if (running) R.drawable.ic_stop else R.drawable.ic_listen, if (running) "Stop reading" else "Read it aloud", 17, 20f, tap).apply {
            background = Ui.pill(context, colors)
            if (running) imageTintList = ColorStateList.valueOf(colors.accent())
        }

    /** One dot above the other for the cards of the pile, the newest at the top: the finger goes up and down. */
    private inner class Places(private val count: Int, private val at: Int) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(canvas: Canvas) {
            val shown = minOf(count, MOST)
            // With many cards the dots in the middle stand for more than one.
            val lit = if (count <= MOST) at else Math.round(at * (MOST - 1f) / (count - 1))
            val radius = look.dp(3).toFloat(); val step = look.dp(11).toFloat(); val long = look.dp(4).toFloat()
            var y = height / 2f - ((shown - 1) * step) / 2
            for (i in 0 until shown) {
                paint.color = if (i == lit) colors.accent() else colors.outline()
                val half = if (i == lit) radius + long / 2 else radius
                canvas.drawRoundRect(width / 2f - radius, y - half, width / 2f + radius, y + half, radius, radius, paint)
                y += step
            }
        }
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
                if (elsewhere.isNotEmpty()) addView(look.text(15f, color = Palette.WARNING).apply { text = elsewhere; maxLines = 4; ellipsize = TextUtils.TruncateAt.END },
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

    companion object {
        private const val MOST = 5
        /** Two buttons fit beside each other, not three, and none beside a name. */
        const val NARROW_DP = 480
        /** An upright screen. Here a button needs the whole width for its words. */
        private const val SLIM_DP = 340
    }

    private fun pressable(radius: Int, glass: Drawable): Drawable =
        RippleDrawable(ColorStateList.valueOf(colors.accentDim()), glass, Ui.rounded(-1, look.dp(radius).toFloat()))

    private fun filled(fill: Int, radius: Int) = RippleDrawable(ColorStateList.valueOf(0x55ffffff), Ui.rounded(fill, look.dp(radius).toFloat()), Ui.rounded(-1, look.dp(radius).toFloat()))

    /** The word becomes smaller rather than losing its end: with large letters "Reply" would be "Re…". */
    fun action(name: String, icon: Int, main: Boolean, tap: () -> Unit): TextView = look.text(17f, strong = true).apply {
        text = name
        setAutoSizeTextTypeUniformWithConfiguration(13, maxOf(14, (17 * resources.configuration.fontScale).toInt()), 1, android.util.TypedValue.COMPLEX_UNIT_DIP)
        gravity = Gravity.CENTER
        setPadding(look.dp(14), 0, look.dp(14), 0)
        background = if (main) filled(colors.accent(), 18) else look.pressableGlass(18f)
        foreground = look.ring(18f)
        if (main) setTextColor(colors.onAccent())
        if (icon != 0) {
            val picture = context.getDrawable(icon)!!.mutate().apply { setTint(if (main) colors.onAccent() else colors.text()); setBounds(0, 0, look.dp(24), look.dp(24)) }
            // Beside the word, not at the far edge of a wide button.
            // Never torn apart: a symbol alone on its line would be all that is left of the button.
            val said = android.text.SpannableString("\u00a0\u00a0\u00a0" + name.replace(' ', '\u00a0')).apply { setSpan(Centered(picture), 0, 1, 0) }
            text = said
            contentDescription = name
        }
        Ui.asButton(this, null)
        setOnClickListener { tap() }
    }

    /** The microphone of a row, in the color of the button "Reply" on the card. */
    fun reply(label: String, tap: () -> Unit) = look.button(com.newera.launcher.R.drawable.nl_mic, label, 13, 18f, tap).apply {
        background = filled(colors.accent(), 18)
        imageTintList = ColorStateList.valueOf(colors.onAccent())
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

    private fun pill(value: String, label: String, place: String?, tap: () -> Unit) = look.text(16f, strong = true, color = colors.accent()).apply {
        text = value
        contentDescription = if (place == null) label else "$label, $place"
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
