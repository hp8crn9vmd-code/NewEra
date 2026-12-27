package com.headswap.desk.link

import carlife.phone.protocol.*
import carlife.phone.security.HuAuth
import carlife.phone.session.Handshake
import carlife.phone.session.ProtocolHandshake
import carlife.phone.session.OutCmd

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.headswap.desk.AppLog
import com.headswap.desk.Ch
import com.headswap.desk.rankLikeTheScreen
import carlife.phone.protocol.FrameParser
import carlife.phone.protocol.InnerAssembler
import carlife.phone.protocol.Wire
import com.headswap.desk.aa.DrainMeter
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * One byte stream with the outer header [chan u32][len u32]: USB AOA and debug TCP. The read and write code was moved
 * from CarLifeSession without behavior changes: a single writer, the header in a separate write and the body in chunks
 * <= 16384 (Wire.writeSequence), a flush per message. Sound, commands and touch go before waiting pictures and keep their
 * order among each other: sound then waits for the picture being written at most (HeadSwap ADR 0088).
 */
class StreamTransport(
    private val input: InputStream,
    private val output: OutputStream,
    override val caps: TransportCaps,
    override val label: String,
    /** Close the source descriptor (pfd.close); called first in close(), as previously in the session. */
    private val closeFd: () -> Unit = {},
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) : CarTransport {

    private val queue = LinkedBlockingQueue<QueuedTransportPacket>()
    private val pictures = LinkedBlockingQueue<QueuedTransportPacket>()
    /** One for every message ever queued. A message that was removed again leaves its permit behind: the writer looks and waits on. */
    private val ready = Semaphore(0)
    private val videoBytes = AtomicLong()
    private val videoFrames = AtomicInteger()
    private val audioExpired = AtomicLong()
    private val audioOverflow = AtomicLong()
    override val audioOverflowPackets: Long get() = audioOverflow.get()
    override val audioExpiredPackets: Long get() = audioExpired.get()
    @Volatile private var videoWriteStartedMs = -1L
    /** When the write in progress began, on any channel; -1 = the writer is not inside a write. */
    @Volatile private var writeStartedMs = -1L
    private var onClosedCb: ((String) -> Unit)? = null
    private val drain = DrainMeter()
    private val assembler = InnerAssembler()
    /** The parser finds the next frame by itself; a message begun before the gap must not be completed with bytes after it. */
    private val parser = FrameParser(
        onDesync = {
            assembler.reset()
            AppLog.e("STREAM OUT OF SYNC: looking for the next frame")
        },
        onResync = { skipped -> AppLog.i("stream in sync again, skipped $skipped bytes") },
    )
    private val closed = AtomicBoolean(false)
    private var reader: Thread? = null
    private var writer: Thread? = null
    @Volatile private var wholeWrites = false
    @Volatile override var usbEndpointLost = false
        private set

    override fun setWholeWrites(on: Boolean) {
        wholeWrites = on
    }

    @Volatile private var rx = 0L
    @Volatile var lastRxMs = 0L
        private set

    override val rxBytes: Long get() = rx
    override val queuedVideoBytes: Long get() = videoBytes.get()
    override val queuedVideoFrames: Int get() = videoFrames.get()
    override val videoWriteAgeMs: Long get() = videoWriteStartedMs.let { if (it < 0) 0L else (clock() - it).coerceAtLeast(0) }
    override val videoQueueAgeMs: Long get() = maxOf(videoWriteAgeMs, pictures.peek()?.let { clock() - it.queuedAtMs } ?: 0L)
    override val drainBytesPerSec: Double get() = drain.bytesPerSec
    override fun queueSize(chan: Int): Int = queue.size + pictures.size

    override fun dropQueued(chan: Int, pred: (ByteArray) -> Boolean): Int {
        var n = 0
        queue.removeIf { o ->
            val drop = o.chan == chan && o.chan != Ch.VIDEO && pred(o.inner)
            if (drop) n++
            drop
        }
        return n
    }

    override fun start(
        sink: (chan: Int, inner: ByteArray) -> Unit,
        onWritten: (chan: Int, inner: ByteArray) -> Unit,
        onClosed: (reason: String) -> Unit,
    ) {
        lastRxMs = clock()
        onClosedCb = onClosed
        writer = Thread({ rankLikeTheScreen(); writeLoop(onWritten, onClosed) }, "cl-writer").also { it.start() }
        reader = Thread({ rankLikeTheScreen(); readLoop(sink, onClosed) }, "cl-reader").also { it.start() }
        Thread({
            try {
                while (!closed.get()) {
                    Thread.sleep(WRITE_WATCH_MS)
                    checkWriteStall()
                }
            } catch (_: InterruptedException) {
            }
        }, "cl-write-watch").apply { isDaemon = true }.start()
    }

    /**
     * A head unit can stop reading without closing the cable: the write then hangs for minutes over a frozen picture that
     * still says connected (HeadSwap ADR 0085, VW CNS3). A write older than [WRITE_STALL_MS] ends the session, so
     * that it can start again. true = the session was ended.
     */
    internal fun checkWriteStall(): Boolean {
        val since = writeStartedMs
        val age = clock() - since
        if (since < 0 || closed.get() || age < WRITE_STALL_MS) return false
        AppLog.e("the write to the HU has been hanging for ${age / 1000} s: the HU does not read, closing the session")
        // The sound goes back to the phone with the session: the same as a cable that was pulled out.
        usbEndpointLost = caps.nativeDetach
        onClosedCb?.invoke("$STALL_REASON: a write has been hanging for over ${WRITE_STALL_MS / 1000} s")
        close()
        return true
    }

    override fun send(chan: Int, inner: ByteArray) = enqueue(chan, inner, Long.MAX_VALUE)

    override fun sendTimed(chan: Int, inner: ByteArray, maxAgeMs: Long) =
        enqueue(chan, inner, AudioPacketDeadline.deadline(chan, inner, clock(), maxAgeMs))

    override fun sendVideoFragment(inner: ByteArray, frame: VideoWrite, last: Boolean) =
        enqueue(Ch.VIDEO, inner, Long.MAX_VALUE, frame, last)

    private fun enqueue(chan: Int, inner: ByteArray, deadlineMs: Long, frame: VideoWrite? = null, last: Boolean = true) {
        if (closed.get()) return
        if (chan == Ch.VIDEO) {
            videoBytes.addAndGet(inner.size.toLong())
            videoFrames.incrementAndGet()
        }
        AudioQueueAdmission.offer(if (chan == Ch.VIDEO) pictures else queue, QueuedTransportPacket(chan, inner, deadlineMs, frame, last, clock()), clock(),
            { audioExpired.addAndGet(it) }, { audioOverflow.addAndGet(it) })
        ready.release()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            closeFd()
        } catch (_: Exception) {
        }
        writer?.interrupt()
        reader?.interrupt()
        try {
            input.close()
        } catch (_: Exception) {
        }
        try {
            output.close()
        } catch (_: Exception) {
        }
    }

    private fun readLoop(sink: (Int, ByteArray) -> Unit, onClosed: (String) -> Unit) {
        val buf = ByteArray(Wire.CHUNK)
        var reads = 0
        try {
            while (!closed.get()) {
                val n = endpointIo { input.read(buf) }
                if (n < 0) {
                    usbEndpointLost = caps.nativeDetach
                    if (!closed.get()) onClosed("read EOF (the HU disconnected)")
                    return
                }
                lastRxMs = clock()
                rx += n
                // Only the size: a read can start in the middle of sound. The first ones show how the HU cuts its
                // messages; later there is one for every touch and every piece of the microphone.
                if (++reads <= READS_LOGGED) AppLog.detail("RAW rx read=$n bytes")
                parser.feed(buf, 0, n) { chan, inner -> assembler.feed(chan, inner, sink) }
            }
        } catch (e: Exception) {
            if (!closed.get()) {
                AppLog.e("read error", e)
                onClosed("read error: ${e.message}")
            }
        }
    }

    private fun writeLoop(onWritten: (Int, ByteArray) -> Unit, onClosed: (String) -> Unit) {
        try {
            while (!closed.get()) {
                ready.acquire()
                val o = queue.poll() ?: pictures.poll() ?: continue
                if (o.deadlineMs != Long.MAX_VALUE && clock() >= o.deadlineMs) {
                    audioExpired.incrementAndGet()
                    continue
                }
                val video = o.chan == Ch.VIDEO
                if (o.frame?.begin() == false) {
                    videoBytes.addAndGet(-o.inner.size.toLong())
                    videoFrames.decrementAndGet()
                    continue
                }
                if (video) videoWriteStartedMs = clock()
                // the header in a separate write, the body after it in chunks <= 16384 (spec §1.4); Mobis CCNC - the
                // body in one write, as Baidu
                val t0 = System.nanoTime()
                writeStartedMs = clock()
                try {
                    endpointIo { writeMessage(o.chan, o.inner) }
                } finally {
                    writeStartedMs = -1L
                    if (video) {
                        videoWriteStartedMs = -1L
                        videoBytes.addAndGet(-o.inner.size.toLong())
                        videoFrames.decrementAndGet()
                    }
                }
                if (o.lastFragment) o.frame?.written()
                drain.onWrite(clock(), video, o.inner.size, System.nanoTime() - t0)
                onWritten(o.chan, o.inner)
            }
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            if (!closed.get()) {
                AppLog.e("write error", e)
                onClosed("write error: ${e.message}")
            }
        }
    }

    /** The writes of [Wire.writeSequence] or [Wire.writeWhole], but from the message itself: no second copy of a frame. */
    private fun writeMessage(chan: Int, inner: ByteArray) {
        output.write(Wire.outerHeader(chan, inner.size))
        val piece = if (wholeWrites) inner.size else Wire.CHUNK
        var at = 0
        while (at < inner.size) {
            val n = minOf(piece, inner.size - at)
            output.write(inner, at, n)
            at += n
        }
        output.flush()
    }

    // Parser, sink and logging exceptions can also end a session. Only fd I/O is
    // evidence for an early USB unplug; a cancelled/timed-out operation is ambiguous.
    private inline fun <T> endpointIo(action: () -> T): T = try {
        action()
    } catch (error: IOException) {
        if (caps.nativeDetach && error !is InterruptedIOException) usbEndpointLost = true
        throw error
    }

    companion object {
        private const val READS_LOGGED = 20
        private const val WRITE_WATCH_MS = 1_000L

        /** A healthy USB write takes milliseconds. The limit is HeadSwap's: a wide margin, not a measured value. */
        const val WRITE_STALL_MS = 15_000L

        /** The start of the close reason, by which the service knows that the cable is still there. */
        const val STALL_REASON = "the head unit stopped reading"

        /** A USB accessory (AOA) or debug TCP opened as a ParcelFileDescriptor. */
        fun fromPfd(pfd: ParcelFileDescriptor, caps: TransportCaps, label: String) = StreamTransport(
            FileInputStream(pfd.fileDescriptor), FileOutputStream(pfd.fileDescriptor), caps, label,
            closeFd = { pfd.close() },
        )
    }
}
