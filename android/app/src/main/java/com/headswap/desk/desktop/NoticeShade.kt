package com.headswap.desk.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import com.headswap.desk.notify.Notice
import com.headswap.desk.notify.NoticeRules
import com.newera.launcher.ui.Sheet
import kotlin.math.abs

/** The whole list, as on the phone: groups together, the silent ones below, a swipe to the side clears. */
internal class NoticeShade(private val context: Context, private val events: Events) {
    interface Events {
        fun all(): List<Notice>
        fun icon(key: String): android.graphics.Bitmap?
        fun picture(key: String): android.graphics.Bitmap?
        fun open(notice: Notice)
        /** Null: no microphone. */
        fun speak(): ((Notice) -> Unit)?
        fun clear(keys: List<String>)
    }

    private val look = CarLook(context)
    private val cards = NoticeCards(look)
    private val list = look.column().apply { setPadding(look.dp(16), 0, look.dp(16), look.dp(4)) }
    private lateinit var sheet: Sheet

    fun create(): Sheet {
        sheet = Sheet.Builder(context).setTitle("Notifications").setView(list).setNegativeButton("Close", null).create()
        refresh()
        return sheet
    }

    fun refresh() {
        val all = events.all()
        list.removeAllViews()
        if (all.isEmpty()) list.addView(look.text(19f, color = look.colors.textMuted()).apply { text = "No notifications"; setPadding(look.dp(8), look.dp(24), 0, look.dp(24)) })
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
                    addView(row(notice), LinearLayout.LayoutParams(-1, -2))
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(8) })
        }
        // At the end of the list, as on the phone: on a low car screen the rows need every line above it.
        val clearable = all.filter { it.clearable }.map { it.key }
        if (clearable.isNotEmpty()) list.addView(cards.action("Clear all", 0, main = false) { events.clear(clearable) },
            LinearLayout.LayoutParams(-1, look.dp(60)).apply { topMargin = look.dp(12) })
    }

    @SuppressLint("ClickableViewAccessibility") // The swipe is an addition; taps go through performClick.
    private fun row(notice: Notice): View = look.row().apply {
        minimumHeight = look.dp(84)
        setPadding(look.dp(14), look.dp(8), look.dp(8), look.dp(8))
        background = com.newera.launcher.ui.Ui.pill(context, look.colors)
        foreground = look.ring(20f)
        isFocusable = true
        contentDescription = listOf(notice.app, notice.who, notice.text).filter(String::isNotBlank).distinct().joinToString(". ")
        val picture = events.picture(notice.key)
        val icon = events.icon(notice.key)
        addView(cards.face(picture ?: icon, if (picture != null) icon else null, 52, notice.app),
            LinearLayout.LayoutParams(look.dp(52), look.dp(52)).apply { rightMargin = look.dp(14) })
        addView(look.column().apply {
            val age = NoticeRules.ago(notice.time, System.currentTimeMillis())
            addView(look.text(15f, color = look.colors.textMuted()).apply { text = if (age.isEmpty()) notice.app else "${notice.app}  ·  $age" })
            if (notice.who != notice.app) addView(cards.words(19f, 1, strong = true).apply { text = notice.who }, LinearLayout.LayoutParams(-1, -2))
            if (notice.text.isNotBlank()) addView(cards.words(17f, 2, strong = false).apply { text = notice.text }, LinearLayout.LayoutParams(-1, -2))
            if (notice.progress != Notice.NONE) addView(android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = notice.progress == Notice.ENDLESS
                progress = notice.progress.coerceAtLeast(0)
                progressTintList = android.content.res.ColorStateList.valueOf(look.colors.accent())
            }, LinearLayout.LayoutParams(-1, look.dp(12)))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val speak = events.speak()
        if (notice.answerable && speak != null) addView(look.button(com.newera.launcher.R.drawable.nl_mic, "Reply to ${notice.who}", 20, 20f) {
            sheet.dismiss(); speak(notice) }, LinearLayout.LayoutParams(look.dp(64), look.dp(64)).apply { leftMargin = look.dp(8) })
        setOnClickListener { sheet.dismiss(); events.open(notice) }
        if (notice.clearable) setOnTouchListener(Swipe(this) { events.clear(listOf(notice.key)) })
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
}
