package com.headswap.desk.qa

import carlife.phone.protocol.*
import carlife.phone.video.AnnexB
import carlife.phone.security.HuAuth
import carlife.phone.session.Handshake
import carlife.phone.session.ProtocolHandshake
import carlife.phone.session.OutCmd

import android.app.Activity
import android.app.Instrumentation
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import com.headswap.desk.*
import com.headswap.desk.aa.*
import com.headswap.desk.link.*
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * A real EGL flash, AVC encoder/decoder and PCM pulse travel through the multiplexed CarLife writer. Every picture and
 * every pulse keeps the time of its capture on the whole way, so a picture lost on a busy machine cannot be taken for
 * another one. This does not model a car's DAC or LCD.
 */
internal object AvPlayoutProbe {
    private const val FLASHES = 6
    private const val FLASH_US = 200_000L
    private const val STEADY_MS = 25L
    private const val TRIES = 12
    private fun us() = System.nanoTime() / 1000
    private fun median(v: List<Long>): Long = v.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
    private fun share(v: List<Long>, percent: Int): Long = v.sorted()[(v.size - 1) * percent / 100]

    /** All in ms after the capture. [videoLag]: every picture on the wire, as time of capture to delay. */
    private class Run(val videoLag: List<Pair<Long, Long>>, val encodeLag: List<Long>, val soundLag: List<Long>,
                      val wireLead: List<Long>, val decodedLead: List<Long>, val drawn: Int, val timeline: String) {
        /** Whether this Android encoded evenly, before NewEra times anything. In the first minute after its start it does not. */
        val steady get() = videoLag.size >= drawn * 8 / 10 && wireLead.size >= FLASHES - 1 && decodedLead.size >= FLASHES - 1 &&
            share(encodeLag, 80) - share(encodeLag, 10) <= STEADY_MS

        override fun toString(): String {
            val start = videoLag.firstOrNull()?.first ?: 0
            val seconds = videoLag.groupBy { (it.first - start) / 1_000_000 }.toSortedMap().values.joinToString(" ") { part ->
                part.map { it.second }.let { "${share(it, 10)}/${share(it, 50)}/${share(it, 90)}" }
            }
            return "pictures=${videoLag.size}/$drawn videoLag=[$seconds] encodeLag=${encodeLag.takeIf { it.isNotEmpty() }?.let { "${share(it, 10)}/${share(it, 50)}/${share(it, 90)}" }} " +
                "soundLag=$soundLag wireLead=$wireLead decodedLead=$decodedLead $timeline"
        }
    }

    @JvmStatic fun run(test: Instrumentation) {
        val report = Bundle()
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish"))
            // The result never decides about another try, only how evenly the encoder ran.
            var tries = 0
            fun steady(name: String, paced: Boolean, trim: Int = 0): Run {
                while (true) {
                    val run = measure(paced, trim)
                    report.putString(name, "trim=$trim try=${++tries} $run")
                    if (run.steady) return run
                    check(tries < TRIES) { "This Android was too busy to measure anything" }
                }
            }
            val before = steady("unpaced", false)
            val after = steady("paced", true)
            val correction = median(after.decodedLead).toInt().coerceIn(0, 2000)
            val calibrated = steady("calibrated", true, correction)
            // Sender alignment has a one-frame resolution.
            check(median(before.wireLead) - median(after.wireLead) > 40 && abs(median(after.wireLead)) <= 45) { "No reliable sender improvement" }
            check(abs(median(calibrated.decodedLead)) <= 45) { "Independent receiver calibration run" }
        } catch (e: Throwable) { report.putString("error", android.util.Log.getStackTraceString(e)) }
        test.finish(if (report.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, report)
    }

    private fun measure(paced: Boolean, trimMs: Int = 0): Run {
        val input = PipedInputStream(); val keepOpen = PipedOutputStream(input)
        val frames = LinkedBlockingQueue<Pair<Long, ByteArray>>()
        /** Time of capture to time on the wire or on the screen. */
        val sent = ConcurrentHashMap<Long, Long>(); val shown = ConcurrentHashMap<Long, Pair<Long, Boolean>>()
        val encoded = ConcurrentHashMap<Long, Long>()
        val tones = ConcurrentHashMap<Int, Long>()
        var writing = 0L // the capture of the picture in the writer, only used on its thread
        val errors = AtomicReference<Throwable?>()
        val output = object : ByteArrayOutputStream() {
            override fun flush() {
                val raw = toByteArray(); reset()
                check(raw.size >= 20)
                val chan = Wire.u32(raw, 0); val inner = raw.copyOfRange(8, raw.size)
                val packet = checkNotNull(Wire.parseData(inner))
                if (chan == Ch.VIDEO) { sent[writing] = us(); frames.offer(writing to packet.data) }
                if (chan == Ch.MEDIA && packet.data[0].toInt() != 0) tones[packet.data[0].toInt() - 1] = us()
            }
        }
        val wire = StreamTransport(input, output, TransportCaps.TCP_DEBUG, "av-fixture", { keepOpen.close() })
        val timeline = DesktopAvTimeline(::us, { trimMs }, wire::sendTimed)
        val scheduler = Executors.newSingleThreadScheduledExecutor()
        val config = AtomicReference<ByteArray>()
        // Inspect decoded luma in a CPU-readable image. Guest goldfish host-accelerated
        // decoders may accept YUV420Flexible yet only implement output to a Surface.
        val software = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.first {
            !it.isEncoder && it.isSoftwareOnly && it.supportedTypes.any { t -> t.equals("video/avc", true) }
        }
        val receiver = MediaCodec.createByCodecName(software.name)
        val fmt = MediaFormat.createVideoFormat("video/avc", 640, 480).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        }
        receiver.configure(fmt, null, null, 0); receiver.start()
        val codecRef = AtomicReference<AaTranscoder?>()
        var requestedAt = 0L
        val callback = object : TranscodeOutput {
            override fun onEncoderConfig(csd: ByteArray) { config.set(csd) }
            override fun onEncoderFrame(data: ByteArray, key: Boolean) = Unit
            override fun onEncoderFrameAt(data: ByteArray, key: Boolean, presentationUs: Long) {
                encoded[presentationUs] = us() - presentationUs
                val bytes = if (key && !AnnexB.startsWithSps(data)) AnnexB.glue(config.get() ?: return, data) else data
                // Identical repeatable video-path delay in both arms; never set an audio delay in the test.
                if (scheduler.isShutdown) return
                scheduler.schedule({
                    val inner = Wire.dataInner(Msg.VIDEO_DATA, 0, bytes)
                    val ticket = if (paced) timeline.frame(presentationUs, key, 25) else object : VideoWrite {
                        override fun begin() = true
                        override fun written() = Unit
                    }
                    if (ticket != null) wire.sendVideoFragment(inner, object : VideoWrite {
                        override fun begin() = ticket.begin().also { if (it) writing = presentationUs }
                        override fun written() = ticket.written()
                    }, true)
                    else if (us() - requestedAt > 250_000) { requestedAt = us(); codecRef.get()?.requestSyncFrame() }
                }, 85, TimeUnit.MILLISECONDS)
            }
            override fun onNeedAaKeyFrame() = Unit
            override fun onTranscodeError(msg: String) { errors.set(IllegalStateException(msg)) }
        }
        val encoder = AaTranscoder(640, 480, 25, 700_000, callback, directSurface = true)
        codecRef.set(encoder)
        val decoding = Thread {
            try {
                var pending: Pair<Long, ByteArray>? = null
                val info = MediaCodec.BufferInfo()
                while (!Thread.currentThread().isInterrupted) {
                    val packet = pending ?: frames.poll(3, TimeUnit.MILLISECONDS)
                    if (packet != null) {
                        val i = receiver.dequeueInputBuffer(1000)
                        if (i < 0) pending = packet else {
                        pending = null
                        receiver.getInputBuffer(i)!!.apply { clear(); put(packet.second) }
                        receiver.queueInputBuffer(i, 0, packet.second.size, packet.first, 0)
                        }
                    }
                    while (true) {
                        val o = receiver.dequeueOutputBuffer(info, 0)
                        if (o < 0) break
                        val at = us()
                        val y = receiver.getOutputImage(o)!!.use { it.planes[0].buffer.get(0).toInt() and 255 }
                        shown[info.presentationTimeUs] = at to (y > 160)
                        receiver.releaseOutputBuffer(o, false)
                    }
                }
            } catch (_: InterruptedException) {} catch (e: Throwable) { errors.set(e) }
        }
        var egl: SurfaceTimingProbe.Producer? = null
        try {
            wire.start({ _, _ -> }, { _, _ -> }, { errors.set(IllegalStateException(it)) })
            timeline.reset(true)
            decoding.start(); encoder.start()
            val source = SurfaceTimingProbe.Producer(checkNotNull(encoder.surfaceInput).surface); egl = source
            // Start measurements only after reference pictures have reached the decoder.
            val warmUntil = us() + 6_000_000
            while (shown.size < 12 && us() < warmUntil) {
                errors.get()?.let { throw it }
                source.draw(us() * 1000, 0f, 0f, 0f)
                val packet = Wire.dataInner(CarlifeAudio.MEDIA_DATA, 0, ByteArray(3840))
                if (paced) timeline.pcm(Ch.MEDIA, packet, us()) else wire.sendTimed(Ch.MEDIA, packet, 150)
                SystemClock.sleep(20)
            }
            check(shown.size >= 12) { "No decodable warm-up: ${timeline.diagnostics()}" }
            var due = us()
            // 600ms warm-up, six 200ms-wide flashes spaced by 600ms. PCM capture block = 20ms.
            val drawn = LinkedHashMap<Long, Boolean>(); val pulses = mutableListOf<Long>()
            for (i in 0 until 220) {
                while (us() < due) SystemClock.sleep(1)
                val capture = us()
                due = capture + 20_000L // never replay missed display vsyncs in a burst after guest preemption
                val n = i - 30
                val bright = if (n in 0 until 180 && n % 30 < 10) 1f else 0f
                if (i % 2 == 0) { drawn[capture] = bright == 1f; source.draw(capture * 1000, bright, bright, bright) }
                val pcm = ByteArray(3840)
                if (n in 0 until 180 && n % 30 == 0) { pulses += capture; pcm[0] = pulses.size.toByte() }
                val data = Wire.dataInner(CarlifeAudio.MEDIA_DATA, 0, pcm)
                if (paced) timeline.pcm(Ch.MEDIA, data, capture) else wire.sendTimed(Ch.MEDIA, data, 150)
            }
            // A slow receiver shows the last pictures late. Wait for them, a little longer than for the sound.
            val shownUntil = us() + 3_000_000
            while ((tones.size < FLASHES || shown.size < sent.size) && us() < shownUntil) SystemClock.sleep(20)
            errors.get()?.let { throw it }
            // The time a picture carries has to belong to what is on it.
            val wrong = drawn.filter { (at, bright) -> shown[at]?.let { it.second != bright } == true }
            check(wrong.isEmpty()) { "${wrong.size} pictures of ${shown.size} carry the time of another one" }
            fun lead(times: (Long) -> Long?) = pulses.withIndex().mapNotNull { (i, start) ->
                val picture = drawn.keys.filter { it in start until start + FLASH_US }.mapNotNull(times).minOrNull()
                val tone = tones[i]
                if (picture == null || tone == null) null else (picture - tone) / 1000
            }
            return Run(drawn.keys.mapNotNull { at -> sent[at]?.let { at to (it - at) / 1000 } }, drawn.keys.mapNotNull { encoded[it]?.div(1000) },
                pulses.mapIndexedNotNull { i, start -> tones[i]?.let { (it - start) / 1000 } }, lead { sent[it] }, lead { shown[it]?.first },
                drawn.size, timeline.diagnostics())
        } finally {
            egl?.close(); encoder.stop()
            scheduler.shutdownNow(); timeline.close(); wire.close()
            decoding.interrupt(); decoding.join(1500)
            receiver.stop(); receiver.release()
        }
    }
}
