package com.headswap.desk.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import com.headswap.desk.notify.Notice
import com.headswap.desk.notify.NoticeRules
import com.newera.launcher.ui.Sheet
import kotlin.math.abs

/**
 * The whole list, the newest first: groups together, the silent ones below. Everything that can be done stands there to be
 * seen, so that no gesture has to be known: a tap opens, the microphone answers, the cross clears. A swipe to the side
 * clears too, as on the phone.
 */
internal class NoticeShade(private val context: Context, private val events: Events) {
    interface Events {
        fun all(): List<Notice>
        fun icon(key: String): android.graphics.Bitmap?
        fun picture(key: String): android.graphics.Bitmap?
        fun open(notice: Notice)
        /** Null: no microphone. */
        fun speak(): ((Notice) -> Unit)?
        fun clear(keys: List<String>)
        /** It has come since the driver looked the last time. */
        fun isNew(key: String): Boolean
    }

    private val look = CarLook(context)
    private val cards = NoticeCards(look)
    /** A text and two buttons do not fit beside each other. */
    private val narrow = context.resources.configuration.screenWidthDp < NARROW_DP
    private var fingerDown = false
    private var shown: List<Any?>? = null
    private val again = Runnable(::refresh)
    private val list = object : LinearLayout(context) {
        // A row that is replaced below a finger loses its tap or its swipe.
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { fingerDown = true; removeCallbacks(again) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { fingerDown = false; postDelayed(again, AFTER_TAP_MS) }
            }
            return super.dispatchTouchEvent(event)
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        setPadding(look.dp(16), 0, look.dp(16), look.dp(4))
    }
    private lateinit var sheet: Sheet

    fun create(): Sheet {
        sheet = Sheet.Builder(context).setTitle("Notifications").setView(list).setWidth(WIDTH_DP)
            .setHeaderButton("Clear all") { events.clear(events.all().filter { it.clearable }.map { it.key }) }
            .setNegativeButton("Close", null).create()
        refresh()
        return sheet
    }

    fun refresh() {
        if (fingerDown) return
        val all = events.all()
        val now = System.currentTimeMillis()
        val next = all.map { listOf(it, events.isNew(it.key), NoticeRules.ago(it.time, now), events.icon(it.key), events.picture(it.key)) }
        if (next == shown) return
        shown = next
        sheet.headerButton?.visibility = if (all.any { it.clearable }) View.VISIBLE else View.GONE
        list.removeAllViews()
        if (all.isEmpty()) list.addView(empty())
        var silent = false
        for (group in NoticeRules.groups(all)) {
            if (group.first().silent && !silent) {
                silent = true
                list.addView(look.text(16f, strong = true, color = look.colors.textMuted()).apply { text = "Silent"; setPadding(look.dp(8), look.dp(18), 0, look.dp(2)) })
            }
            list.addView(look.column().apply {
                background = look.glass(22f)
                group.forEachIndexed { i, notice ->
                    if (i > 0) addView(com.newera.launcher.ui.Ui.separator(context, look.colors, false), LinearLayout.LayoutParams(-1, maxOf(1, look.dp(1))))
                    addView(row(notice, now), LinearLayout.LayoutParams(-1, -2))
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(8) })
        }
    }

    private fun empty() = look.column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(look.dp(16), look.dp(28), look.dp(16), look.dp(28))
        addView(look.picture(com.newera.launcher.R.drawable.nl_bell, look.colors.textMuted()), LinearLayout.LayoutParams(look.dp(44), look.dp(44)))
        addView(look.text(21f, strong = true).apply { text = "No notifications" }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = look.dp(12) })
        addView(look.text(17f, color = look.colors.textMuted()).apply { text = "New ones come in here" }, LinearLayout.LayoutParams(-2, -2))
    }

    @SuppressLint("ClickableViewAccessibility") // The swipe is an addition; taps go through performClick.
    private fun row(notice: Notice, now: Long): View = look.row().apply {
        minimumHeight = look.dp(92)
        setPadding(look.dp(14), look.dp(10), look.dp(8), look.dp(10))
        background = com.newera.launcher.ui.Ui.pill(context, look.colors)
        foreground = look.ring(20f)
        isFocusable = true
        contentDescription = listOf(notice.app, notice.who, notice.text).filter(String::isNotBlank).distinct().joinToString(". ")
        val picture = events.picture(notice.key)
        val icon = events.icon(notice.key)
        addView(cards.face(picture ?: icon, if (picture != null) icon else null, 56, notice.app),
            LinearLayout.LayoutParams(look.dp(56), look.dp(56)).apply { rightMargin = look.dp(16); if (narrow) gravity = Gravity.TOP })
        val origin = look.text(16f).apply {
            // In a row of its own it has what the picture, the edges and the sheet around it leave.
            maxWidth = look.dp(if (narrow) (context.resources.configuration.screenWidthDp - 150).coerceAtLeast(120) else 200)
            text = cards.origin(notice, now, events.isNew(notice.key), short = false, paint, maxWidth)
        }
        val speak = events.speak()
        val answer = if (notice.answerable && speak != null) ({ sheet.dismiss(); speak(notice) }) else null
        val clear = if (notice.clearable) ({ events.clear(listOf(notice.key)) }) else null
        addView(look.column().apply {
            if (narrow) addView(origin, LinearLayout.LayoutParams(-1, -2))
            addView(cards.words(21f, 1, strong = true).apply { text = notice.who }, LinearLayout.LayoutParams(-1, -2))
            if (notice.text.isNotBlank()) addView(cards.words(18f, if (narrow) 3 else 2, strong = false).apply { text = notice.text }, LinearLayout.LayoutParams(-1, -2))
            if (notice.progress != Notice.NONE) addView(android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = notice.progress == Notice.ENDLESS
                progress = notice.progress.coerceAtLeast(0)
                progressTintList = android.content.res.ColorStateList.valueOf(look.colors.accent())
            }, LinearLayout.LayoutParams(-1, look.dp(12)))
            if (narrow && (answer != null || clear != null)) addView(look.row().apply {
                if (answer != null) addView(cards.action("Reply", com.newera.launcher.R.drawable.nl_mic, main = true, tap = answer), LinearLayout.LayoutParams(0, look.dp(52), 1f).apply { rightMargin = look.dp(8) })
                if (clear != null) addView(cards.action("Clear", 0, main = false, tap = clear), LinearLayout.LayoutParams(0, look.dp(52), 1f))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(8) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (!narrow) addView(look.column().apply {
            gravity = Gravity.END
            addView(origin, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = look.dp(8) })
            if (answer != null || clear != null) addView(look.row().apply {
                if (answer != null) addView(cards.reply("Reply to ${notice.who}", answer), LinearLayout.LayoutParams(look.dp(68), look.dp(52)))
                if (clear != null) addView(look.button(com.newera.launcher.R.drawable.nl_close, "Clear ${notice.who}", 17, 18f, clear).apply {
                    imageTintList = android.content.res.ColorStateList.valueOf(look.colors.textMuted())
                }, LinearLayout.LayoutParams(look.dp(60), look.dp(52)).apply { leftMargin = look.dp(8) })
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = look.dp(4); rightMargin = look.dp(4) })
        }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = look.dp(12) })
        setOnClickListener { sheet.dismiss(); events.open(notice) }
        if (clear != null) setOnTouchListener(Swipe(this, clear))
    }

    /** A swipe to the side takes the row away; anything else stays a tap or the movement of the list. */
    private class Swipe(private val view: View, private val away: () -> Unit) : View.OnTouchListener {
        private var side = false
        private var startX = 0f
        private val gestures = GestureDetector(view.context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean { side = false; startX = e.rawX; return false }
            override fun onScroll(first: MotionEvent?, e: MotionEvent, dx: Float, dy: Float): Boolean {
                if (!side && abs(e.rawX - startX) > abs(e.rawY - (first?.rawY ?: e.rawY)) * 1.5f) {
                    side = true
                    view.isPressed = false
                    view.parent.requestDisallowInterceptTouchEvent(true)
                }
                if (side) { view.translationX = e.rawX - startX; view.alpha = 1f - minOf(.7f, abs(view.translationX) / view.width.coerceAtLeast(1)) }
                return side
            }
        })

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            gestures.onTouchEvent(event)
            if (!side) return false
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                side = false
                v.cancelPendingInputEvents()
                if (event.actionMasked == MotionEvent.ACTION_UP && abs(v.translationX) > v.width * .3f) away()
                else v.animate().translationX(0f).alpha(1f).setDuration(160).start()
            }
            return true
        }
    }

    private companion object {
        const val WIDTH_DP = 820
        const val NARROW_DP = 560
        const val AFTER_TAP_MS = 120L
    }
}
