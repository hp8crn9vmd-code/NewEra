package com.headswap.desk.desktop

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * The dots of the desktop: where each one is, how large and how bright. They stand in no order, and no two go the
 * same way: each wanders around a place of its own, in its own rhythm. A near dot is larger, brighter and a little
 * faster than a far one. Plain numbers, without Android; all lengths in the unit of [step], the usual distance between two.
 */
internal class DotDrift(width: Float, height: Float, step: Float, seed: Int) {
    private val random = Random(seed)
    // A little more than the screen, so that dots also come in over the edges.
    private val left = -step; private val top = -step
    private val across = width + 2 * step; private val down = height + 2 * step
    val count = (across * down / (step * step)).roundToInt().coerceIn(1, MOST)
    private val homeX = FloatArray(count)
    private val homeY = FloatArray(count)
    /** 0 far away, 1 near. There are many far ones and few near ones. */
    private val near = FloatArray(count) { random.nextFloat().pow(2.6f) }
    private val reach = FloatArray(count) { step * (.35f + .5f * near[it]) }
    private val turns = Array(TURNS) { turn -> FloatArray(count) { (2 * PI / between(SHORTEST_S[turn], LONGEST_S[turn])).toFloat() } }
    private val starts = Array(TURNS) { FloatArray(count) { between(0f, (2 * PI).toFloat()) } }

    init {
        // Of a few places drawn by lot each dot takes the one farthest from the others: no order, and neither holes nor heaps.
        for (i in 0 until count) {
            var best = -1f
            repeat(CANDIDATES) {
                val x = left + random.nextFloat() * across; val y = top + random.nextFloat() * down
                var nearest = Float.MAX_VALUE
                for (other in 0 until i) {
                    val dx = homeX[other] - x; val dy = homeY[other] - y
                    nearest = minOf(nearest, dx * dx + dy * dy)
                }
                if (nearest > best) { best = nearest; homeX[i] = x; homeY[i] = y }
            }
        }
    }

    private fun between(from: Float, to: Float) = from + random.nextFloat() * (to - from)
    private fun wave(turn: Int, dot: Int, seconds: Float) = sin(turns[turn][dot] * seconds + starts[turn][dot])

    fun x(dot: Int, seconds: Float) = homeX[dot] + reach[dot] * (.62f * wave(0, dot, seconds) + .38f * wave(1, dot, seconds))
    fun y(dot: Int, seconds: Float) = homeY[dot] + reach[dot] * (.62f * wave(2, dot, seconds) + .38f * wave(3, dot, seconds))
    fun size(dot: Int) = near[dot]
    /** 0..1. It rises and falls slowly, in another rhythm for each dot. */
    fun light(dot: Int, seconds: Float) = (.26f + .62f * near[dot]) * (1f + .14f * wave(4, dot, seconds))

    /**
     * Where a dot is seen in a pane of glass, in the pixels of that pane. A wall stands at the left edge of the desktop and
     * shows as much of it as it is wide, the other way round. A plate lies on the desktop and shows [around] more than itself.
     */
    class Mirror private constructor(private val width: Float, private val height: Float, private val fromX: Float, private val fromY: Float,
        private val spanX: Float, private val spanY: Float, private val wall: Boolean, private val words: ClosedFloatingPointRange<Float>) {
        private fun acrossOf(x: Float) = ((x - fromX) / spanX).let { if (wall) 1 - it else it }
        fun x(x: Float) = acrossOf(x) * width
        fun y(y: Float) = (y - fromY) / spanY * height

        /** 1 in the middle, 0 outside. At the edges it fades, as the corners of the glass are round. */
        fun light(x: Float, y: Float): Float {
            val inX = x(x); val inY = y(y)
            val edge = minOf(minOf(inX, width - inX), minOf(inY, height - inY)) / (minOf(width, height) * FADE)
            val fade = if (edge <= 0f) 0f else if (edge >= 1f) 1f else edge * edge * (3 - 2 * edge)
            // Weaker where words stand, and no step on the way there.
            val off = maxOf(words.start - inY, inY - words.endInclusive, 0f) / (width * FADE)
            return fade * (WORDS + (1 - WORDS) * off.coerceAtMost(1f))
        }

        companion object {
            private const val FADE = .2f
            /** How much of the light is left behind words. */
            const val WORDS = .32f

            /** The clock stands at the top of the dock, the name of an app in the lower half of its plate. */
            fun of(left: Float, top: Float, width: Float, height: Float, around: Float, wall: Boolean) =
                if (wall) Mirror(width, height, left + width, top, width * 1.4f, height, true, 0f..width * .7f)
                else Mirror(width, height, left - around, top - around, width + 2 * around, height + 2 * around, false, height * .58f..height)
        }
    }

    companion object {
        /** How bright a dot is in the glass: the soft light, the small core in it, and the glint on the edge that it passes. */
        const val GLASS_GLOW = .32f
        const val GLASS_CORE = .45f
        const val GLASS_EDGE = .75f
        /** The theme for the night is dimmer, and so are its dots and their reflections. */
        const val NIGHT = .6f
        const val RING_S = 1.6f

        /** The ring that runs from a finger, 0..1. [distance] in heights of the screen, [seconds] since the touch. */
        fun ring(distance: Float, seconds: Float): Float {
            if (seconds < 0f || seconds >= RING_S) return 0f
            val off = (distance - seconds * .75f) / .09f
            return exp(-off * off) * (1f - seconds / RING_S)
        }

        private const val MOST = 700
        private const val CANDIDATES = 8
        private const val TURNS = 5
        /** Across, down, and the light. The two parts of a way never end together, so it does not repeat. */
        private val SHORTEST_S = floatArrayOf(66f, 36f, 71f, 39f, 16f)
        private val LONGEST_S = floatArrayOf(130f, 64f, 137f, 69f, 38f)
    }
}
