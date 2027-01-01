package com.headswap.desk.desktop

import kotlin.math.exp
import kotlin.math.roundToInt

/** The colors of the dots on the empty desktop, and the light that runs from a finger. Plain numbers, without Android. */
internal object DotSky {
    /** Hue in degrees, saturation and brightness. */
    private class Tone(val hue: Float, val saturation: Float, val value: Float)
    private class Hour(val minute: Int, val first: Tone, val second: Tone)

    /**
     * Two colors for the sky of each part of the day, from one corner to the other. Between two entries each color takes the
     * shorter way around the color circle, so it never fades to grey.
     */
    private val day = listOf(
        Hour(0, Tone(233f, .62f, .88f), Tone(265f, .66f, .86f)), // night
        Hour(5 * 60, Tone(262f, .58f, .86f), Tone(318f, .54f, .82f)), // first light
        Hour(6 * 60 + 30, Tone(17f, .64f, 1f), Tone(335f, .60f, .94f)), // sunrise
        Hour(8 * 60, Tone(41f, .60f, 1f), Tone(212f, .60f, .97f)), // morning
        Hour(10 * 60 + 30, Tone(165f, .70f, .86f), Tone(203f, .74f, .96f)),
        Hour(13 * 60 + 30, Tone(140f, .56f, .89f), Tone(190f, .78f, .94f)), // noon
        Hour(16 * 60 + 30, Tone(43f, .70f, .98f), Tone(172f, .66f, .82f)), // afternoon
        Hour(18 * 60 + 30, Tone(16f, .72f, 1f), Tone(330f, .66f, .90f)), // sunset
        Hour(20 * 60 + 30, Tone(285f, .56f, .91f), Tone(225f, .68f, .92f)), // evening
        Hour(24 * 60, Tone(233f, .62f, .88f), Tone(265f, .66f, .86f)))

    /** The two opaque colors at this minute of the day. */
    fun colors(minuteOfDay: Int): IntArray {
        val minute = minuteOfDay.mod(24 * 60)
        val next = day.indexOfFirst { it.minute > minute }
        val from = day[next - 1]; val to = day[next]
        val part = (minute - from.minute).toFloat() / (to.minute - from.minute)
        return intArrayOf(mix(from.first, to.first, part), mix(from.second, to.second, part))
    }

    private fun mix(from: Tone, to: Tone, part: Float): Int {
        val turn = ((to.hue - from.hue + 540f) % 360f) - 180f
        return rgb((from.hue + turn * part + 360f) % 360f, from.saturation + (to.saturation - from.saturation) * part,
            from.value + (to.value - from.value) * part)
    }

    private fun rgb(hue: Float, saturation: Float, value: Float): Int {
        fun part(n: Int): Int {
            val k = (n + hue / 60f) % 6f
            return ((value - value * saturation * minOf(k, 4f - k, 1f).coerceAtLeast(0f)) * 255).roundToInt()
        }
        return (0xff shl 24) or (part(5) shl 16) or (part(3) shl 8) or part(1)
    }

    /** The ring that runs from a finger, 0..1. [distance] in heights of the screen, [seconds] since the touch. */
    fun ring(distance: Float, seconds: Float): Float {
        if (seconds < 0f || seconds >= RING_S) return 0f
        val off = (distance - seconds * .75f) / .09f
        return exp(-off * off) * (1f - seconds / RING_S)
    }

    const val RING_S = 1.6f
}
