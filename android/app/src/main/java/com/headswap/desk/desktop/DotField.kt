package com.headswap.desk.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.PowerManager
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.newera.launcher.core.Palette
import com.newera.launcher.ui.ProjectionGlass
import java.util.WeakHashMap
import kotlin.math.hypot

/**
 * The desktop: white dots that drift lightly and without any order, and that are seen again in the glass of the dock and
 * of the apps ([Mirror]). Every frame goes through the encoder to the car, so there are few of them, and none at all while
 * an app covers the desktop, while the phone is hot or saves power, or if the person wants no movement.
 */
internal class DotField(context: Context, private val colors: Palette, private val still: () -> Boolean) : View(context) {
    private val strength = if (colors.id() == Palette.NIGHT.id()) DotDrift.NIGHT else 1f
    private val power = context.getSystemService(PowerManager::class.java)
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = Color.WHITE; strokeCap = Paint.Cap.ROUND }
    private val next = Runnable { step() }
    private val glasses = WeakHashMap<View, Unit>()
    /** How long the dots have moved. While they rest or nobody sees them, no time passes. */
    private var moved = 0L
    private var before = 0L
    private var dots: DotDrift? = null
    /** Where the dots are now, for the field and for every glass: x, y and light of each. */
    private var now = FloatArray(0)
    private var seen = false
    private var touchX = 0f
    private var touchY = 0f
    private var touched = Long.MIN_VALUE / 2
    private val mine = IntArray(2)
    private val its = IntArray(2)
    private val spot = RectF()

    /** Behind the list of apps the dots are quieter: there are names to read. */
    var quiet = false
        set(value) { if (field != value) { field = value; refresh() } }

    /** For pictures of the page: the seconds of the movement. */
    var fixed: Float? = null
        set(value) { field = value; refresh() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        dots = if (width > 0 && height > 0) DotDrift(width.toFloat(), height.toFloat(), STEP_DP * density, SEED) else null
        place()
    }

    override fun onVisibilityAggregated(visible: Boolean) {
        super.onVisibilityAggregated(visible)
        seen = visible
        removeCallbacks(next)
        before = SystemClock.uptimeMillis()
        if (visible) step() else showInGlass()
    }

    private fun step() {
        val time = SystemClock.uptimeMillis()
        val rest = still() || power.isPowerSaveMode || power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        if (!rest) moved += (time - before).coerceIn(0, LONGEST_STEP_MS)
        before = time
        // Dots that rest need no new picture, and the encoder has nothing to do.
        if (!rest || ringing(time)) refresh()
        removeCallbacks(next)
        if (seen && fixed == null) postDelayed(next, if (ringing(time)) RING_FRAME_MS else if (rest) STILL_MS else FRAME_MS)
    }

    private fun ringing(time: Long) = (time - touched) / 1000f in 0f..DotDrift.RING_S + .1f

    private fun refresh() { place(); invalidate(); showInGlass() }

    private fun showInGlass() { for (glass in glasses.keys) if (glass.isShown) glass.invalidate() }

    private fun place() {
        val dots = dots ?: return
        if (now.size != 3 * dots.count) now = FloatArray(3 * dots.count)
        val seconds = fixed ?: (moved / 1000f)
        val sinceTouch = (SystemClock.uptimeMillis() - touched) / 1000f
        for (i in 0 until dots.count) {
            val x = dots.x(i, seconds); val y = dots.y(i, seconds)
            val light = (dots.light(i, seconds) * strength * if (quiet) QUIET else 1f).coerceIn(0f, 1f)
            now[3 * i] = x; now[3 * i + 1] = y
            now[3 * i + 2] = maxOf(light, strength * DotDrift.ring(hypot(x - touchX, y - touchY) / height, sinceTouch))
        }
    }

    private fun size(dot: Int) = (SMALL_DP + (LARGE_DP - SMALL_DP) * dots!!.size(dot)) * density

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(colors.bg())
        for (i in 0 until now.size / 3) {
            val x = now[3 * i]; val y = now[3 * i + 1]; val light = now[3 * i + 2]
            // The nearest ones glow.
            if (dots!!.size(i) > GLOW_FROM) glow(canvas, x, y, size(i) * 3.2f, light * .24f)
            dot(canvas, x, y, size(i), light)
        }
    }

    private fun dot(canvas: Canvas, x: Float, y: Float, size: Float, light: Float) {
        paint.alpha = (255 * light).toInt()
        paint.strokeWidth = size
        canvas.drawPoint(x, y, paint)
    }

    private fun glow(canvas: Canvas, x: Float, y: Float, radius: Float, light: Float) {
        paint.alpha = (255 * light).toInt()
        spot.set(x - radius, y - radius, x + radius, y + radius)
        canvas.drawBitmap(SOFT, null, spot, paint)
    }

    /**
     * What a pane of glass shows of the dots: soft lights, each with a small bright core. An upright wall beside the desktop,
     * as the dock is one, shows them the other way round, so that a dot and its reflection meet at the edge. A plate on the
     * desktop is a little convex and shows what is around it, closer together.
     */
    private fun reflect(canvas: Canvas, glass: Rect, host: View, wall: Boolean) {
        if (!seen || !isShown) return
        getLocationInWindow(mine); host.getLocationInWindow(its)
        val left = glass.left + its[0] - mine[0]; val top = glass.top + its[1] - mine[1]
        val around = AROUND_DP * density
        val reach = DotDrift.Mirror.of(left.toFloat(), top.toFloat(), glass.width().toFloat(), glass.height().toFloat(), around, wall)
        canvas.save()
        canvas.clipRect(glass)
        for (i in 0 until now.size / 3) {
            val x = now[3 * i]; val y = now[3 * i + 1]
            val shown = reach.light(x, y); val seen = shown * now[3 * i + 2]
            if (seen < .03f) continue
            val inX = glass.left + reach.x(x); val inY = glass.top + reach.y(y)
            glow(canvas, inX, inY, size(i) * 2.4f + 4 * density, seen * GLASS_GLOW)
            // Words bear a soft light behind them better than a bright point.
            dot(canvas, inX, inY, size(i) * .6f, seen * shown * GLASS_CORE)
        }
        for (i in 0 until now.size / 3) if (dots!!.size(i) > GLINTS_FROM)
            glints(canvas, glass, now[3 * i] - left + glass.left, now[3 * i + 1] - top + glass.top, now[3 * i + 2], wall)
        canvas.restore()
    }

    /** The bevel of the glass catches the light of a dot that passes it, on both sides of the edge alike. */
    private fun glints(canvas: Canvas, glass: Rect, x: Float, y: Float, light: Float, wall: Boolean) {
        val near = GLINT_DP * density; val round = minOf(glass.width(), glass.height()) * .2f
        if (x < glass.left - near || x > glass.right + near || y < glass.top - near || y > glass.bottom + near) return
        val alongX = x.coerceIn(glass.left + round, glass.right - round); val alongY = y.coerceIn(glass.top + round, glass.bottom - round)
        val half = GLINT_ALONG_DP * density; val thick = 1.8f * density
        fun glint(edgeX: Float, edgeY: Float, upright: Boolean) {
            val nearness = 1 - hypot(x - edgeX, y - edgeY) / near
            if (nearness <= 0) return
            paint.alpha = (255 * light * nearness * nearness * GLASS_EDGE).toInt()
            if (upright) spot.set(edgeX - thick, edgeY - half, edgeX + thick, edgeY + half) else spot.set(edgeX - half, edgeY - thick, edgeX + half, edgeY + thick)
            canvas.drawBitmap(SOFT, null, spot, paint)
        }
        glint(glass.right.toFloat(), alongY, upright = true)
        if (wall) return
        glint(glass.left.toFloat(), alongY, upright = true)
        glint(alongX, glass.top.toFloat(), upright = false)
        glint(alongX, glass.bottom.toFloat(), upright = false)
    }

    /** This glass with the dots in it. [host] is the view that it is the background of. */
    fun mirror(glass: ProjectionGlass, host: View, wall: Boolean = false): Drawable {
        glasses[host] = Unit
        return Mirror(glass, host, wall)
    }

    private inner class Mirror(private val glass: ProjectionGlass, private val host: View, private val wall: Boolean) : Drawable(), Drawable.Callback {
        init { glass.callback = this }
        override fun onBoundsChange(bounds: Rect) { glass.bounds = bounds }
        override fun draw(canvas: Canvas) { glass.draw(canvas); reflect(canvas, bounds, host, wall) }
        override fun getOutline(outline: android.graphics.Outline) = glass.getOutline(outline)
        override fun setAlpha(alpha: Int) { glass.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { glass.colorFilter = filter }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
        override fun invalidateDrawable(who: Drawable) = invalidateSelf()
        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = scheduleSelf(what, `when`)
        override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)
    }

    /** A finger on the free desktop sends one ring of light over the dots. It opens nothing. */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && !still()) {
            touchX = event.x; touchY = event.y; touched = SystemClock.uptimeMillis()
            step()
        }
        return false
    }

    override fun onDetachedFromWindow() { removeCallbacks(next); super.onDetachedFromWindow() }

    private companion object {
        const val STEP_DP = 50f
        const val SMALL_DP = 1.5f
        const val LARGE_DP = 6f
        const val GLOW_FROM = .35f
        const val AROUND_DP = 30f
        /** A dot this near to the edge of a glass shines on it, this far along it. */
        const val GLINT_DP = 26f
        const val GLINT_ALONG_DP = 24f
        const val QUIET = .5f
        /** White text stays readable above the brightest light, see DotDriftTest. */
        const val GLASS_GLOW = DotDrift.GLASS_GLOW
        const val GLASS_CORE = DotDrift.GLASS_CORE
        const val GLASS_EDGE = DotDrift.GLASS_EDGE
        const val GLINTS_FROM = .12f
        /** Always the same sky, so that the desktop does not look different after each app. */
        const val SEED = 68
        const val FRAME_MS = 66L
        const val RING_FRAME_MS = 33L
        /** Soon enough to see a changed setting, and seldom enough to cost nothing. */
        const val STILL_MS = 2_000L
        /** After a pause the dots go on from where they were. */
        const val LONGEST_STEP_MS = 120L

        /** One soft light for all, drawn in every size. */
        val SOFT: Bitmap by lazy {
            val half = 32f
            Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { picture ->
                Canvas(picture).drawCircle(half, half, half, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                    shader = RadialGradient(half, half, half, intArrayOf(-1, 0x8cffffff.toInt(), 0x2effffff, 0x00ffffff),
                        floatArrayOf(0f, .32f, .66f, 1f), Shader.TileMode.CLAMP)
                })
            }
        }
    }
}
