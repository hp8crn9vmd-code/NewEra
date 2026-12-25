package com.headswap.desk.aa

import java.util.ArrayDeque
import java.util.Locale

/** Where to take audio for the AA microphone from. */
enum class MicMode(val key: String, val label: String) {
    /** HU microphone only (recording request over CarLife); no data - keep waiting. */
    CAR("car", "car"),

    /** Phone microphone only. */
    PHONE("phone", "phone"),

    /** HU first; if there is no data within HU_TIMEOUT_MS - the phone microphone. */
    AUTO("auto", "auto");

    companion object {
        fun parse(key: String?): MicMode = values().firstOrNull { it.key == key } ?: AUTO
    }
}

/** AA microphone format (MicCaptureFormat in headunit-revived): PCM 16 kHz 16 bit mono, frames of 2048 samples. */
object AaMicFormat {
    const val SAMPLE_RATE = 16000
    const val BITS = 16
    const val CHANNELS = 1
    const val BYTES_PER_SEC = SAMPLE_RATE * 2
    const val CHUNK_FRAMES = 2048
    const val CHUNK_BYTES = CHUNK_FRAMES * 2

    /** Duration of n bytes of PCM in microseconds. */
    fun usForBytes(n: Int): Long = n * 1_000_000L / BYTES_PER_SEC

    /** MEDIA_DATA body on the MIC channel: [timestamp u64 BE, us][PCM]. */
    fun dataPayload(tsUs: Long, pcm: ByteArray): ByteArray {
        val out = ByteArray(8 + pcm.size)
        for (i in 0 until 8) out[i] = (tsUs ushr (56 - 8 * i)).toByte()
        System.arraycopy(pcm, 0, out, 8, pcm.size)
        return out
    }
}

/** The phone asks the HU for the microphone (MicrophoneRequest). Implemented by the bridge core. */
interface AaMicSink {
    /** true = accepted, PCM goes through AaPeer.sendMicPcm. false = refused (the phone gets an error). */
    fun onMicOpen(): Boolean

    fun onMicClose(why: String)
}

/** Audio source on the phone (AudioRecord). */
interface PhoneMic {
    /** Start recording; sink receives PCM16 mono 16 kHz. false = did not start (no permission etc.). */
    fun start(sink: (ByteArray) -> Unit): Boolean

    fun stop()
}

/**
 * Microphone stream to the phone: PCM is cut into frames of 4096 B (2048 samples, exactly 128 ms, as Google's guide
 * requires and headunit-revived does), with the maxUnacked window from MicrophoneRequest and Ack confirmations. Sending
 * does not block: emit only puts the message into the AAP queue. Frames accumulate until activate() (the
 * MicrophoneResponse must go out before the first DATA). A tail < 4096 B is discarded on close (not padded with zeros).
 * Frames beyond the window wait in the queue up to maxPending, then OVERFLOW: we do not buffer for a hung phone, the
 * caller closes the session.
 */
class AaMicUplink(
    private val emit: (sessionId: Int, tsUs: Long, pcm: ByteArray) -> Unit,
    private val maxPending: Int = MAX_PENDING_CHUNKS,
) {
    enum class Feed { OK, CLOSED, OVERFLOW }

    class Summary(val sessionId: Int, val bytesIn: Long, val chunksSent: Long, val chunksAcked: Long, val discardedBytes: Long) {
        override fun toString() =
            "session $sessionId: received ${bytesIn} B, frames sent $chunksSent, acknowledged $chunksAcked, discarded ${discardedBytes} B"
    }

    private class Chunk(val tsUs: Long, val pcm: ByteArray)

    private val lock = Any()
    private var open = false
    private var ready = false
    private var sid = 0
    private var window = 0
    private var inFlight = 0
    private val pending = ArrayDeque<Chunk>()
    private val partial = ByteArray(AaMicFormat.CHUNK_BYTES)
    private var fill = 0
    private var partialTs = 0L
    private var bytesIn = 0L
    private var sent = 0L
    private var acked = 0L
    private var discarded = 0L

    val isOpen: Boolean get() = synchronized(lock) { open }
    val sessionId: Int get() = synchronized(lock) { sid }

    fun open(sessionId: Int, window: Int) {
        require(window in 1..4096) { "maxUnacked $window is outside 1..4096" }
        synchronized(lock) {
            check(!open) { "a microphone session is already open" }
            open = true
            ready = false
            sid = sessionId
            this.window = window
            inFlight = 0
            pending.clear()
            fill = 0
            bytesIn = 0
            sent = 0
            acked = 0
            discarded = 0
        }
    }

    /** MicrophoneResponse(success) is queued: data may be sent. */
    fun activate() {
        synchronized(lock) {
            if (!open) return
            ready = true
            pump()
        }
    }

    /** pcm = PCM16 LE mono; capturedAtUs = the moment the first byte was captured (us, the phone's clock). */
    fun feed(pcm: ByteArray, capturedAtUs: Long): Feed {
        synchronized(lock) {
            if (!open) return Feed.CLOSED
            bytesIn += pcm.size
            var i = 0
            while (i < pcm.size) {
                if (fill == 0) partialTs = capturedAtUs + AaMicFormat.usForBytes(i)
                val take = minOf(partial.size - fill, pcm.size - i)
                System.arraycopy(pcm, i, partial, fill, take)
                fill += take
                i += take
                if (fill == partial.size) {
                    fill = 0
                    if (pending.size >= maxPending) {
                        discarded += partial.size + (pcm.size - i)
                        return Feed.OVERFLOW
                    }
                    pending.addLast(Chunk(partialTs, partial.copyOf()))
                    pump()
                }
            }
            return Feed.OK
        }
    }

    /** An Ack from the phone: count of accepted messages of session sessionId. false = not our Ack or an extra one. */
    fun ack(sessionId: Int, count: Int): Boolean {
        synchronized(lock) {
            if (!open || sessionId != sid || count <= 0 || count > inFlight) return false
            inFlight -= count
            acked += count
            pump()
            return true
        }
    }

    /** Close the session; null if it was not open. Whatever has not gone out is discarded. */
    fun close(): Summary? {
        synchronized(lock) {
            if (!open) return null
            open = false
            ready = false
            discarded += fill + pending.sumOf { it.pcm.size.toLong() }
            pending.clear()
            fill = 0
            return Summary(sid, bytesIn, sent, acked, discarded)
        }
    }

    private fun pump() {
        while (open && ready && inFlight < window && pending.isNotEmpty()) {
            val c = pending.removeFirst()
            inFlight++
            sent++
            emit(sid, c.tsUs, c.pcm)
        }
    }

    companion object {
        /** Four frames of 128 ms: a stuck phone ends the session instead of growing the delay. */
        const val MAX_PENDING_CHUNKS = 4
    }
}

/** Cancellable delayed task (for the fallback timer). */
fun interface MicTimerHandle {
    fun cancel()
}

/**
 * AA microphone routing: who provides audio and from where.
 *  - open from AA: CAR/AUTO modes ask the HU to record (CarLife MIC_RECORD_RECOG_START), PHONE records from the phone
 *    right away;
 *  - HU data (VR 0x58001) goes to AA; in AUTO with no data within huTimeoutMs - fallback to the phone microphone;
 *  - close from AA or CarLife loss: stop recording on the HU (MIC_RECORD_END) / on the phone. No Android: everything
 *    external comes as lambdas. Log: prefix MIC.
 */
class AaMicRouter(
    private val log: (String, Boolean) -> Unit,
    private val mode: () -> MicMode,
    /** There is a live CarLife session (after START), the HU can be asked to record. */
    private val huLinkUp: () -> Boolean,
    /** Recording request to the HU: true = start, false = stop. false in reply = sending failed. */
    private val huRecord: (start: Boolean) -> Boolean,
    private val phone: () -> PhoneMic?,
    /** PCM -> phone (AapSession.sendMicPcm). */
    private val toAa: (pcm: ByteArray, capturedAtUs: Long) -> Unit,
    private val schedule: (delayMs: Long, task: Runnable) -> MicTimerHandle,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val nowUs: () -> Long = { System.nanoTime() / 1_000 },
    private val huTimeoutMs: Long = HU_TIMEOUT_MS,
    /** Baidu MD (ReceiveDataThread.FILTER_PAKCAGE_NUM) drops the first 20 VR packets after recording starts. */
    private val huSkipPackets: Int = HU_SKIP_PACKETS,
) {
    enum class State { IDLE, HU_WAIT, HU, PHONE }

    private val lock = Any()
    private var state = State.IDLE
    private var openMode = MicMode.AUTO
    private var gen = 0
    private var timer: MicTimerHandle? = null
    private var openedAt = 0L
    private var huReqAt = 0L
    private var huBytes = 0L
    private var huPackets = 0L
    private var huSkipped = 0
    private var huIgnoredLogged = false
    private var huLastLogAt = 0L
    private var huLastLogBytes = 0L
    private var phoneBytes = 0L
    private var phoneStarted = false
    private var fellBack = false
    private var huSilentLogged = false

    val current: State get() = synchronized(lock) { state }
    val bytesFromHu: Long get() = synchronized(lock) { huBytes }
    val bytesFromPhone: Long get() = synchronized(lock) { phoneBytes }

    /**
     * The phone opened the microphone. false = refused (in CAR mode no CarLife, in PHONE AudioRecord did not start).
     */
    fun open(): Boolean {
        synchronized(lock) {
            if (state != State.IDLE) {
                log("MIC open while already open (${state}): closing the previous one", true)
                stopLocked("repeated open")
            }
            val m = mode()
            openMode = m
            gen++
            openedAt = nowMs()
            huBytes = 0
            huPackets = 0
            huSkipped = 0
            huIgnoredLogged = false
            huLastLogAt = 0
            huLastLogBytes = 0
            phoneBytes = 0
            phoneStarted = false
            fellBack = false
            huSilentLogged = false
            val link = huLinkUp()
            log("MIC open from AA: mode=${m.label}, CarLife ${if (link) "alive" else "not ready"}", true)
            when (m) {
                MicMode.PHONE -> return startPhoneLocked("\"phone\" mode")
                MicMode.CAR -> {
                    if (!link) {
                        log("MIC refused: \"car\" mode, but there is no CarLife session", true)
                        return false
                    }
                    if (!requestHuLocked()) {
                        log("MIC refused: the recording request to the HU was not sent", true)
                        return false
                    }
                    return true
                }
                MicMode.AUTO -> {
                    if (link && requestHuLocked()) return true
                    return startPhoneLocked("auto: the HU is unavailable")
                }
            }
        }
    }

    fun close(why: String) {
        synchronized(lock) {
            if (state == State.IDLE) return
            stopLocked(why)
        }
    }

    /** CarLife session closed (USB broken): HU recording is gone, in AUTO switch to the phone. */
    fun onCarlifeLost() {
        synchronized(lock) {
            if (state != State.HU_WAIT && state != State.HU) return
            log("MIC: CarLife closed while recording from the HU (received $huBytes B)", true)
            timer?.cancel()
            timer = null
            if (openMode == MicMode.AUTO) {
                fellBack = true
                state = State.IDLE
                startPhoneLocked("the HU disconnected")
            }
        }
    }

    /** PCM from the HU (VR 0x58001, message body). */
    fun onHuData(pcm: ByteArray) {
        val captured: Long
        synchronized(lock) {
            when (state) {
                State.HU_WAIT -> {
                    state = State.HU
                    timer?.cancel()
                    timer = null
                    huLastLogAt = nowMs()
                    log("MIC: the HU sent the first data: ${pcm.size} B, ${nowMs() - huReqAt} ms after the request", true)
                }
                State.HU -> {}
                else -> {
                    if (!huIgnoredLogged) {
                        huIgnoredLogged = true
                        log("MIC: ignoring HU data (${pcm.size} B) in state $state", false)
                    }
                    return
                }
            }
            huPackets++
            if (huSkipped < huSkipPackets) {
                huSkipped++
                return
            }
            huBytes += pcm.size
            val t = nowMs()
            if (t - huLastLogAt >= 1000) {
                val dt = (t - huLastLogAt) / 1000.0
                log("MIC: from the HU ${huBytes} B (+%.0f B/s, expecting ${AaMicFormat.BYTES_PER_SEC}), packets $huPackets, the last one ${pcm.size} B".format(Locale.ROOT, (huBytes - huLastLogBytes) / dt), true)
                huLastLogAt = t
                huLastLogBytes = huBytes
            }
            captured = nowUs() - AaMicFormat.usForBytes(pcm.size)
        }
        toAa(pcm, captured)
    }

    private fun onPhoneData(pcm: ByteArray) {
        val captured: Long
        synchronized(lock) {
            if (state != State.PHONE) return
            phoneBytes += pcm.size
            captured = nowUs() - AaMicFormat.usForBytes(pcm.size)
        }
        toAa(pcm, captured)
    }

    private fun requestHuLocked(): Boolean {
        if (!huRecord(true)) return false
        state = State.HU_WAIT
        huReqAt = nowMs()
        val g = gen
        log("MIC: asked the HU to record (MIC_RECORD_RECOG_START), waiting for data for ${huTimeoutMs} ms", true)
        timer = schedule(huTimeoutMs, Runnable { onHuTimeout(g) })
        return true
    }

    private fun onHuTimeout(g: Int) {
        synchronized(lock) {
            if (g != gen || state != State.HU_WAIT) return
            if (openMode == MicMode.AUTO) {
                log("MIC: the HU has been silent for ${huTimeoutMs} ms (0 B of data, packets $huPackets): falling back to the phone microphone", true)
                huRecord(false)
                fellBack = true
                state = State.IDLE
                startPhoneLocked("fallback: the HU sent no data")
            } else if (!huSilentLogged) {
                huSilentLogged = true
                log("MIC: the HU has been silent for ${huTimeoutMs} ms, \"car\" mode: fallback is off, still waiting", true)
            }
        }
    }

    private fun startPhoneLocked(reason: String): Boolean {
        val p = phone()
        if (p == null) {
            log("MIC: the phone microphone is unavailable ($reason)", true)
            return false
        }
        state = State.PHONE
        phoneStarted = true
        val ok = try {
            p.start { onPhoneData(it) }
        } catch (e: Exception) {
            log("MIC: the phone microphone did not start: ${e.javaClass.simpleName}: ${e.message}", true)
            false
        }
        if (!ok) {
            state = State.IDLE
            phoneStarted = false
            log("MIC: the phone microphone did not start ($reason)", true)
            return false
        }
        log("MIC: source = phone microphone ($reason)", true)
        return true
    }

    private fun stopLocked(why: String) {
        val was = state
        timer?.cancel()
        timer = null
        gen++
        if (was == State.HU_WAIT || was == State.HU) {
            log("MIC: stopping the recording on the HU (MIC_RECORD_END)", true)
            huRecord(false)
        }
        if (phoneStarted) {
            try {
                phone()?.stop()
            } catch (_: Exception) {
            }
            phoneStarted = false
        }
        state = State.IDLE
        log(
            "MIC close ($why): was $was, from the HU ${huBytes} B ($huPackets packets), from the phone ${phoneBytes} B, " +
                "duration ${nowMs() - openedAt} ms${if (fellBack) ", with fallback" else ""}", true
        )
    }

    companion object {
        const val HU_TIMEOUT_MS = 2000L

        /**
         * 0: HU packets are not trimmed. Baidu uses 20, but the Honda HU packet size is unknown (at 4096 B that is 2.5
         * s of speech).
         */
        const val HU_SKIP_PACKETS = 0
    }
}
