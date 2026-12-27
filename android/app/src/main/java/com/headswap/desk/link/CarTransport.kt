package com.headswap.desk.link

import carlife.phone.protocol.*
import carlife.phone.security.HuAuth
import carlife.phone.session.Handshake
import carlife.phone.session.ProtocolHandshake
import carlife.phone.session.OutCmd

/**
 * Properties of a CarLife transport. For USB the values are exactly those from before the abstraction. kind goes to the
 * log as "transport=…" and to the WL log.
 */
class TransportCaps(
    /**
     * usb-aoa, tcp-debug and usb-tcp (one stream with an outer header), tcp6 (6 Baidu sockets without an outer header).
     */
    val kind: String,
    /** A stream with the outer header [chan u32][len u32] (USB AOA, debug TCP). */
    val outerHeader: Boolean,
    /** Each channel has its own socket and a writer per channel. */
    val separateSockets: Boolean,
    /** A drop arrives as a system event (USB_ACCESSORY_DETACHED), not only as EOF. */
    val nativeDetach: Boolean,
) {
    companion object {
        val USB_AOA = TransportCaps("usb-aoa", outerHeader = true, separateSockets = false, nativeDetach = true)
        val TCP_DEBUG = TransportCaps("tcp-debug", outerHeader = true, separateSockets = false, nativeDetach = false)
        val TCP6 = TransportCaps("tcp6", outerHeader = false, separateSockets = true, nativeDetach = false)
    }
}

/**
 * CarLife transport at the "channel + inner message" level (inner = the 8/12-byte inner header + body). The protocol
 * (CarLifeSession) does not know how the channels lie on the wire: one stream with an outer header or a socket per
 * channel.
 */
interface CarTransport {
    val caps: TransportCaps
    /** True only after the USB fd itself returned EOF or a terminal read/write error. */
    val usbEndpointLost: Boolean get() = false
    /** A physical USB endpoint or a wireless channel was lost; explicit Stop is excluded. */
    val outputEndpointLost: Boolean get() = usbEndpointLost

    /** For the log and the screen: the accessory description or the head-unit address. */
    val label: String

    /**
     * Start reading and writing. sink calls are serialised (one thread at a time), onWritten too.
     * onClosed is called at most once and only on a drop from the transport side, not after close().
     */
    fun start(
        sink: (chan: Int, inner: ByteArray) -> Unit,
        onWritten: (chan: Int, inner: ByteArray) -> Unit,
        onClosed: (reason: String) -> Unit,
    )

    /**
     * Writing as Baidu does: 8 bytes of the outer header in one write, the whole inner in one write (h242, Mobis CCNC).
     * Only the stream with an outer header needs it; transports without one ignore it.
     */
    fun setWholeWrites(on: Boolean) {}

    /** Non-blocking enqueue of an inner into the channel queue. */
    fun send(chan: Int, inner: ByteArray)

    /** Desktop frame: decide freshness immediately before writing its first fragment. */
    fun sendVideoFragment(inner: ByteArray, frame: VideoWrite, last: Boolean)

    /** Audio data may expire while waiting; framing/control messages must never be dropped. */
    fun sendTimed(chan: Int, inner: ByteArray, maxAgeMs: Long) = send(chan, inner)
    val audioExpiredPackets: Long get() = 0L
    /** Timed PCM evicted to enforce the waiting queue byte/packet budget. */
    val audioOverflowPackets: Long get() = 0L

    /** Close everything, wake the threads. Idempotent, does not call onClosed. */
    fun close()

    /** Bytes received from the head unit (all channels). */
    val rxBytes: Long

    /** Messages in the queue holding channel chan (the stream has one shared queue for all channels). */
    fun queueSize(chan: Int): Int

    /**
     * Drop from the queue the not-yet-written inners of channel chan for which [pred] holds; returns how many were
     * dropped. Does not touch the video counters (audio is not in them). By default cleans nothing.
     */
    fun dropQueued(chan: Int, pred: (ByteArray) -> Boolean): Int = 0

    /** Pending video includes the frame currently blocked in the transport write. */
    val queuedVideoBytes: Long
    val queuedVideoFrames: Int
    /** Age of the video write currently in progress, or zero when no video is being written. */
    val videoWriteAgeMs: Long get() = 0L

    /** How long the oldest picture waits by now, the one being written included. Measured, unlike bytes divided by the drain. */
    val videoQueueAgeMs: Long get() = videoWriteAgeMs

    /** Video drain rate, bytes/s (0 = not measured yet). */
    val drainBytesPerSec: Double
}

/** Only PCM DATA packets are allowed to expire, independent of a caller's chosen channel. */
internal object AudioPacketDeadline {
    fun deadline(chan: Int, inner: ByteArray, nowMs: Long, maxAgeMs: Long): Long {
        if (maxAgeMs <= 0 || inner.size < 12) return Long.MAX_VALUE
        val expected = when (chan) {
            3 -> 0x00030006
            4 -> 0x00040003
            5 -> 0x00050003
            else -> return Long.MAX_VALUE
        }
        if (carlife.phone.protocol.Wire.u32(inner, 8) != expected) return Long.MAX_VALUE
        return if (nowMs > Long.MAX_VALUE - maxAgeMs) Long.MAX_VALUE else nowMs + maxAgeMs
    }
}
