package com.headswap.desk.aa

import kotlin.math.roundToInt

/**
 * What the video of one head unit must keep to, found by its firmware channel (STATISTIC_INFO.channel). A head unit that
 * is not here gets the full quality. The numbers come from logs of real cars: Mazda from HeadSwap Desktop, the others
 * from HeadSwap (ADR 0047, 0056, 0069 and 0092). NewEra has not been driven in these cars.
 */
internal class HeadUnitVideoLimits(
    val name: String,
    /** The bitrate a connection starts from, bit/s; it is never exceeded. */
    val ceilingBps: Int,
    /** How far the bitrate may go down while the frames are still too large. */
    val floorBps: Int = BitratePolicy.FLOOR_BPS,
    /** A message above this size makes the head unit stop reading USB; null = it takes any. */
    val messageBytes: Int? = null,
    /** Frames above [messageBytes] go in pieces. false = the head unit does not join pieces, so such a frame is not sent. */
    val joinsPieces: Boolean = true,
    /** A key frame above this size breaks the connection, so it is not sent. */
    val keyFrameBytes: Int? = null,
    /** A key frame above this size went out, but the next ones must be smaller. */
    val largeKeyFrameBytes: Int? = null,
    /** Each step down of the bitrate for a frame that is too large. */
    private val step: Double = 0.75,
    /** The finest quantiser of key frames: a bitrate alone does not hold the size of a complicated picture. */
    val keyFrameQpMin: Int? = null,
) {
    /** The bitrate for the next frames when this one must not be sent; null = send it. */
    fun rejects(bytes: Int, keyFrame: Boolean, currentBps: Int): Int? {
        val limit = listOfNotNull(messageBytes.takeIf { !joinsPieces }, keyFrameBytes.takeIf { keyFrame }).minOrNull()
        return if (limit == null || bytes <= limit) null else lower(currentBps)
    }

    /** The bitrate after a key frame that was sent; null = no change. */
    fun afterKeyFrame(bytes: Int, currentBps: Int): Int? =
        if (largeKeyFrameBytes == null || bytes <= largeKeyFrameBytes) null else lower(currentBps)

    private fun lower(currentBps: Int): Int = (currentBps * step).roundToInt().coerceAtLeast(floorBps).coerceAtMost(currentBps)

    companion object {
        /** The largest message with a margin: 16163 B went through a Mazda, 16518 B hung it. */
        const val SMALL_MESSAGE_BYTES = 15_000

        private val BY_CHANNEL = mapOf(
            AaBridgeCore.MAZDA_20622111_CHANNEL to HeadUnitVideoLimits("Mazda 20622111",
                ceilingBps = AaBridgeCore.MAZDA_20622111_CEILING_BPS, messageBytes = SMALL_MESSAGE_BYTES),
            // Mitsubishi Outlander: the bottom of the picture breaks into blocks.
            "20362105" to HeadUnitVideoLimits("Bon-Auto 20362105",
                ceilingBps = 1_000_000, messageBytes = SMALL_MESSAGE_BYTES),
            // Range Rover Evoque: shows pieces as blocks, and leaves after about 12 s without a picture.
            "21110001" to HeadUnitVideoLimits("LGE Pivi 21110001",
                ceilingBps = 500_000, floorBps = 150_000, messageBytes = SMALL_MESSAGE_BYTES, joinsPieces = false,
                step = 0.7, keyFrameQpMin = 46),
            // Honda XR-V: key frames of 605 KiB and more reset its USB within seconds, 597 KiB did not.
            "20772122" to HeadUnitVideoLimits("Honda 20772122",
                ceilingBps = 6_000_000, keyFrameBytes = 580_000, largeKeyFrameBytes = 450_000, keyFrameQpMin = 30),
        )

        fun of(channel: String?): HeadUnitVideoLimits? = BY_CHANNEL[channel]
    }
}

/**
 * A head unit that dropped the connection once must not get the same large frames right after it. What it needed is kept
 * until the app ends.
 */
internal object LearnedCeilings {
    private val bps = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun of(limits: HeadUnitVideoLimits): Int = minOf(limits.ceilingBps, bps[limits.name] ?: Int.MAX_VALUE)

    fun remember(limits: HeadUnitVideoLimits, ceilingBps: Int) {
        bps.merge(limits.name, ceilingBps, ::minOf)
    }
}
