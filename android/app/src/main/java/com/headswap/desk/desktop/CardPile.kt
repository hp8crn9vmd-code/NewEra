package com.headswap.desk.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import kotlin.math.abs

/**
 * A card that answers to the finger like the ones of a phone: up and down lead to the next one, a swipe to the side takes
 * it away. The edges of the cards below it show that there are more.
 */
@SuppressLint("ViewConstructor")
internal class CardPile(context: Context, private val look: CarLook, private val events: Events) : ViewGroup(context) {
    interface Events {
        /** 1: the finger went up, to the card below. */
        fun turn(by: Int): Boolean
        /** False: this one stays. */
        fun away(): Boolean
        fun touched(down: Boolean)
    }

    /** The cards below, the lowest first. They only look like cards. */
    private val edges = List(2) { View(context).apply { background = look.glass(RADIUS); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO } }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val fast = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 6
    private val step = look.dp(7)
    private var card: View? = null
    private var downX = 0f
    private var downY = 0f
    private var dragging = 0
    private var speed: VelocityTracker? = null
    private var shownAt = 0L
    /** How many edges are seen, 0 to 2. */
    var below = 0
        set(value) { if (field != value) { field = value; requestLayout() } }

    init {
        edges.forEach(::addView)
        clipChildren = false
        clipToPadding = false
    }

    fun show(next: View) {
        if (card === next) return
        card?.let { it.animate().cancel(); removeView(it) }
        card = next
        rest(next)
        addView(next)
    }

    private fun rest(view: View) { view.animate().cancel(); view.translationX = 0f; view.translationY = 0f; view.alpha = 1f }

    /** A tap that was meant for the app must not press what has slid under the finger just then. */
    fun appeared() { shownAt = SystemClock.uptimeMillis() }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        val room = below * step
        val most = (MeasureSpec.getSize(heightSpec) - room).coerceAtLeast(0)
        val front = card
        front?.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(most,
            if (MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED) MeasureSpec.UNSPECIFIED else MeasureSpec.AT_MOST))
        val height = front?.measuredHeight ?: 0
        edges.forEachIndexed { i, view ->
            val depth = edges.size - i
            view.measure(MeasureSpec.makeMeasureSpec((width - 2 * depth * look.dp(18)).coerceAtLeast(0), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(minOf(height, look.dp(72)), MeasureSpec.EXACTLY))
            view.visibility = if (depth <= below) VISIBLE else GONE
        }
        setMeasuredDimension(width, height + room)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val front = card ?: return
        front.layout(0, 0, r - l, front.measuredHeight)
        edges.forEachIndexed { i, view ->
            val depth = edges.size - i
            val bottom = front.measuredHeight + depth * step
            view.layout(depth * look.dp(18), bottom - view.measuredHeight, r - l - depth * look.dp(18), bottom)
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                begin(event)
                return SystemClock.uptimeMillis() - shownAt < SETTLE_MS
            }
            MotionEvent.ACTION_MOVE -> return aim(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> events.touched(false)
        }
        return false
    }

    private fun begin(event: MotionEvent) {
        downX = event.x; downY = event.y
        dragging = 0
        speed?.recycle(); speed = VelocityTracker.obtain().apply { addMovement(event) }
        card?.let(::rest)
        events.touched(true)
    }

    private fun aim(event: MotionEvent): Boolean {
        speed?.addMovement(event)
        if (dragging != 0) return true
        val x = abs(event.x - downX); val y = abs(event.y - downY)
        if (maxOf(x, y) < slop * 1.5f) return false
        dragging = if (x > y * 1.3f) SIDE else if (y > x * 1.3f) UP_DOWN else return false
        return true
    }

    @SuppressLint("ClickableViewAccessibility") // Taps belong to the children; for a screen reader there are actions on the card.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val front = card ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> Unit
            MotionEvent.ACTION_MOVE -> if (aim(event)) {
                if (dragging == SIDE) { front.translationX = event.x - downX; front.alpha = 1f - minOf(.7f, abs(front.translationX) / width) }
                else front.translationY = (event.y - downY) * .45f
            }
            MotionEvent.ACTION_UP -> {
                events.touched(false)
                speed?.computeCurrentVelocity(1000)
                val vx = speed?.xVelocity ?: 0f; val vy = speed?.yVelocity ?: 0f
                val x = event.x - downX; val y = event.y - downY
                when {
                    dragging == SIDE && (abs(x) > width * .3f || abs(vx) > fast && vx * x > 0) -> if (!events.away()) back(front)
                    dragging == UP_DOWN && (abs(y) > look.dp(44) || abs(vy) > fast && vy * y > 0) -> turn(if (y < 0) 1 else -1)
                    dragging != 0 -> back(front)
                }
                end()
            }
            MotionEvent.ACTION_CANCEL -> { events.touched(false); back(front); end() }
        }
        return true
    }

    private fun end() { dragging = 0; speed?.recycle(); speed = null }
    private fun back(view: View) { view.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(MOVE_MS).start() }

    /** To the next card, which comes in from the side that the finger pulled it from. */
    fun turn(by: Int) {
        val old = card ?: return
        if (!events.turn(by)) { if (card === old) back(old); return }
        val next = card ?: return
        next.translationY = by * look.dp(56).toFloat()
        next.alpha = .2f
        next.animate().translationY(0f).alpha(1f).setDuration(MOVE_MS).start()
    }

    private companion object {
        const val RADIUS = 28f
        const val SIDE = 1
        const val UP_DOWN = 2
        const val MOVE_MS = 160L
        const val SETTLE_MS = 350L
    }
}
