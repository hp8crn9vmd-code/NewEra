package com.headswap.desk.aa

import java.util.Locale
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * [BitratePolicy] parameters per transport. [USB] - the old behavior (cable: start at the cap, down to 0.8 of the
 * drain, up +10% every 10 s). [WIFI] - wireless: start at 0.75 of the cap, down by no less than ×0.7, up +20% every 5 s
 * after 10 s of calm, above the start only after 60 s without drops.
 */
data class BitrateProfile(
    val name: String,
    /** Session start: fraction of the cap. */
    val startFraction: Double,
    /** A step down of at least this: target no higher than current * downStep (1.0 = by drain only). */
    val downStep: Double,
    /** Down even without a measured drain (only by [downStep]). */
    val downWithoutDrain: Boolean,
    val upFactor: Double,
    /** Calm after a drop before going up. */
    val upWaitMs: Long,
    /** Between steps up. */
    val upIntervalMs: Long,
    /** Above the starting bitrate only after this many ms without drops (since the session start or the last drop). */
    val aboveStartAfterMs: Long,
) {
    companion object {
        val USB = BitrateProfile("usb", 1.0, 1.0, false, 1.1, 10_000L, 10_000L, 0L)
        val WIFI = BitrateProfile("wifi", 0.75, 0.7, true, 1.2, 10_000L, 5_000L, 60_000L)
    }
}

/**
 * Target encoder bitrate from the CarLife video queue state: the HU accepts video at a limited rate (Kia Seltos ~210
 * KiB/s), an encoder at 6 Mbit/s clogs the queue and latency grows to seconds. Down to 0.8 of the drain rate, up in
 * steps after calm (see [BitrateProfile]). Pure logic: time comes as a parameter, the codec is not touched. [update] is
 * called from one thread, [lowerCeiling] from any; [current] is read from any.
 */
class BitratePolicy(ceilingBps: Int, floorBps: Int = FLOOR_BPS, val profile: BitrateProfile = BitrateProfile.USB) {
    @Volatile var floorBps = min(floorBps, ceilingBps)
        private set

    /** Cap, bit/s. Only down and on the fly - [lowerCeiling] (HUs with a frame size limit). */
    @Volatile var ceilingBps = ceilingBps
        private set

    /**
     * Cap from phone heating, bit/s (Int.MAX_VALUE = none). Unlike [ceilingBps] it comes back when
     * the phone cools down: further rise goes in the usual steps.
     */
    @Volatile var thermalCapBps = Int.MAX_VALUE
        private set

    /** Session start bitrate: the cap (USB) or a fraction of it (wireless). */
    var startBps = max(this.floorBps, (ceilingBps * profile.startFraction).toInt())
        private set

    /** What the head unit takes at most, whatever the person chooses. */
    private var receiverBps = Int.MAX_VALUE

    /** Current target, bit/s. */
    @Volatile var current = startBps
        private set

    /** Smoothed backlog, ms (for the log and tests). */
    var smoothedMs = 0.0
        private set

    /** Description of the last change (for a single log line by the caller). */
    var lastReason = ""
        private set

    var downs = 0
        private set
    var ups = 0
        private set
    var minBps = startBps
        private set

    private var lastSampleMs = NEVER
    private var lastDownMs = NEVER
    private var calmSinceMs = NEVER
    private var upNotBeforeMs = NEVER
    private var cleanSinceMs = NEVER

    /**
     * Next measurement: queue backlog (ms) and drain rate (bytes/s, 0 = not measured yet). Returns the new bitrate
     * if it changed, otherwise null. The backlog is smoothed by a time-based EWMA (tau 1 s), so a single 160 KB IDR
     * does not cause a drop, and the result does not depend on the call frequency.
     */
    @Synchronized
    fun update(nowMs: Long, backlogMs: Double, drainBytesPerSec: Double): Int? {
        smoothedMs = if (lastSampleMs == NEVER) backlogMs else {
            val dt = max(nowMs - lastSampleMs, 0L)
            smoothedMs + (1 - exp(-dt / TAU_MS)) * (backlogMs - smoothedMs)
        }
        lastSampleMs = nowMs
        if (cleanSinceMs == NEVER) cleanSinceMs = nowMs

        if (smoothedMs < UP_BACKLOG_MS) {
            if (calmSinceMs == NEVER) calmSinceMs = nowMs
        } else {
            calmSinceMs = NEVER
        }

        val drainOk = drainBytesPerSec > 0 || profile.downWithoutDrain
        if (smoothedMs > DOWN_BACKLOG_MS && drainOk && (lastDownMs == NEVER || nowMs - lastDownMs >= DOWN_INTERVAL_MS)) {
            var target = current
            if (drainBytesPerSec > 0) target = min(target, (drainBytesPerSec * 8 * DOWN_FACTOR).toInt())
            if (profile.downStep < 1.0) target = min(target, (current * profile.downStep).toInt())
            target = max(floorBps, target)
            if (target < current) {
                lastReason = "backlog %.0f ms (smoothed) > %d ms, drain %.0f KiB/s".format(Locale.ROOT, smoothedMs, DOWN_BACKLOG_MS, drainBytesPerSec / 1024)
                current = target
                lastDownMs = nowMs
                cleanSinceMs = nowMs
                calmSinceMs = NEVER
                upNotBeforeMs = nowMs + profile.upWaitMs
                downs++
                if (target < minBps) minBps = target
                return target
            }
        }

        val limit = min(ceilingBps, thermalCapBps)
        if (calmSinceMs != NEVER && nowMs - calmSinceMs >= profile.upWaitMs && nowMs >= upNotBeforeMs && current < limit) {
            val cap = if (nowMs - cleanSinceMs >= profile.aboveStartAfterMs) limit else min(startBps, limit)
            if (current >= cap) return null
            val target = min(cap, max(current + 1, (current * profile.upFactor).toInt()))
            lastReason = "backlog < %d ms for %d s already".format(Locale.ROOT, UP_BACKLOG_MS, (nowMs - calmSinceMs) / 1000)
            current = target
            upNotBeforeMs = nowMs + profile.upIntervalMs
            ups++
            return target
        }
        return null
    }

    /**
     * Lower the ceiling (not below [floorBps]); it never rises above the current one. If [current] is above the new
     * ceiling, it is cut to it. true = the ceiling changed (the caller checks [current] and applies it to the encoder).
     */
    @Synchronized
    fun lowerCeiling(newCeilingBps: Int): Boolean {
        val c = max(floorBps, newCeilingBps)
        receiverBps = min(receiverBps, c)
        if (c >= ceilingBps) return false
        ceilingBps = c
        if (current > c) {
            current = c
            lastReason = "ceiling lowered to %d kbit/s".format(Locale.ROOT, c / 1000)
            if (c < minBps) minBps = c
        }
        return true
    }

    /**
     * The person chose another quality during the connection. More is there at once, as at a start, and goes back down if
     * the connection cannot carry it. A limit of the head unit stays. true = [current] changed.
     */
    @Synchronized
    fun choose(newCeilingBps: Int): Boolean {
        val before = current
        ceilingBps = max(floorBps, min(newCeilingBps, receiverBps))
        startBps = max(floorBps, (ceilingBps * profile.startFraction).toInt())
        current = min(min(max(current, startBps), ceilingBps), thermalCapBps)
        if (current < minBps) minBps = current
        if (current == before) return false
        lastReason = "the person chose up to %d kbit/s".format(Locale.ROOT, ceilingBps / 1000)
        return true
    }

    /** A head unit that takes less than the usual floor: allow it. The bitrate itself does not change. */
    @Synchronized
    fun lowerFloor(newFloorBps: Int) {
        if (newFloorBps < floorBps) floorBps = newFloorBps
    }

    /**
     * Heat cap (not below [floorBps]; Int.MAX_VALUE removes it). [current] above the cap is cut right away.
     * true = [current] changed (the caller applies it to the encoder).
     */
    @Synchronized
    fun setThermalCap(capBps: Int): Boolean {
        thermalCapBps = if (capBps == Int.MAX_VALUE) capBps else max(floorBps, capBps)
        if (current <= thermalCapBps) return false
        current = thermalCapBps
        lastReason = "heat, ceiling %d kbit/s".format(Locale.ROOT, thermalCapBps / 1000)
        if (current < minBps) minBps = current
        return true
    }

    companion object {
        const val FLOOR_BPS = 800_000
        const val DOWN_BACKLOG_MS = 300L
        const val UP_BACKLOG_MS = 100L
        const val DOWN_INTERVAL_MS = 1000L
        const val UP_WAIT_MS = 10_000L
        const val DOWN_FACTOR = 0.8
        const val UP_FACTOR = 1.1
        private const val TAU_MS = 1000.0
        private const val NEVER = Long.MIN_VALUE
    }
}
