package com.headswap.desk.desktop

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * The dots of the empty desktop: where each one is, how large and how bright. They stand in no order, and no two go the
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
    private val near = FloatArray(count) { random.nextFloat().pow(2.2f) }
    private val reach = FloatArray(count) { step * (.4f + .7f * near[it]) }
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
    fun light(dot: Int, seconds: Float) = (.30f + .58f * near[dot]) * (1f + .36f * wave(4, dot, seconds)).coerceAtMost(1.14f)

    private companion object {
        const val MOST = 700
        const val CANDIDATES = 8
        const val TURNS = 5
        /** Across, down, and the light. The two parts of a way never end together, so it does not repeat. */
        val SHORTEST_S = floatArrayOf(26f, 12f, 29f, 13f, 7f)
        val LONGEST_S = floatArrayOf(58f, 24f, 61f, 25f, 19f)
    }
}
