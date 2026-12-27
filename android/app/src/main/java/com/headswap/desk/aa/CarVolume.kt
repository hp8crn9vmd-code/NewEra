package com.headswap.desk.aa

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Volume with two fingers at the right edge, for a car without a volume knob (Honda Vezel; HeadSwap's ADR 0038). Both
 * fingers in the last [ZONE] of the width make it a volume gesture: the touch already given to the desktop is cancelled
 * and nothing more goes there until the last finger is up. Each [STEP] of the height is one step.
 */
internal class VolumeSwipe(private val onCancel: () -> Unit, private val onStep: (Int) -> Unit) {
    private enum class State { IDLE, ACTIVE, DRAIN }

    private var state = State.IDLE
    private var anchorY = 0
    private var stepPx = 1

    /** true: the event belongs to the gesture. [w] and [h] are the size of the picture. */
    @Synchronized fun onTouch(action: Int, x: Int, y: Int, px: Int, py: Int, w: Int, h: Int): Boolean {
        val act = action and 0xFF
        val second = px != 0 || py != 0
        if (state == State.IDLE) {
            if (act != AapMessages.TOUCH_POINTER_DOWN || w <= 0 || h <= 0) return false
            val edge = w - w * ZONE
            if (x < edge || second && px < edge) return false
            state = State.ACTIVE
            stepPx = (h * STEP).toInt().coerceAtLeast(1)
            anchorY = if (second) (y + py) / 2 else y
            onCancel()
            return true
        }
        when (act) {
            // The end of the gesture got lost: this is a new touch.
            AapMessages.TOUCH_DOWN -> { state = State.IDLE; return false }
            AapMessages.TOUCH_UP, TOUCH_CANCEL -> state = State.IDLE
            AapMessages.TOUCH_POINTER_UP -> state = State.DRAIN
            AapMessages.TOUCH_MOVE -> if (state == State.ACTIVE && second) {
                val steps = (anchorY - (y + py) / 2) / stepPx
                anchorY -= steps * stepPx
                if (steps != 0) onStep(steps)
            }
        }
        return true
    }

    @Synchronized fun reset() { state = State.IDLE }

    private companion object {
        const val ZONE = 0.3f
        const val STEP = 1f / 12
        const val TOUCH_CANCEL = 3
    }
}

/**
 * How loud the sound sent to the car is. The capture gets the sound before the volume of the phone, so that volume
 * would change nothing in the car. Full until somebody uses the gesture; the drive after a silent one starts audible.
 */
class CarVolume(initial: Int = MAX, private val save: (Int) -> Unit = {}) {
    @Volatile var level = initial.coerceIn(AUDIBLE, MAX); private set

    fun change(steps: Int) {
        val next = (level + steps).coerceIn(0, MAX)
        if (next == level) return
        level = next
        save(next)
    }

    /** 16-bit little-endian samples, in place. */
    fun apply(pcm: ByteArray) {
        val gain = gain(level)
        if (gain >= 1f) return
        val factor = (gain * 65536f).roundToInt()
        var i = 0
        while (i + 1 < pcm.size) {
            val sample = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            val out = (sample.toLong() * factor shr 16).toInt()
            pcm[i] = out.toByte()
            pcm[i + 1] = (out shr 8).toByte()
            i += 2
        }
    }

    companion object {
        const val MAX = 15
        private const val AUDIBLE = 3
        private const val RANGE_DB = 40f

        /** Even steps for the ear: 40 dB from the first step to the last, silence below. */
        fun gain(level: Int): Float = when {
            level >= MAX -> 1f
            level <= 0 -> 0f
            else -> 10f.pow(-RANGE_DB * (1f - level.toFloat() / MAX) / 20f)
        }
    }
}
