package com.headswap.desk.aa

import carlife.phone.protocol.*
import carlife.phone.security.HuAuth
import carlife.phone.session.Handshake
import carlife.phone.session.ProtocolHandshake
import carlife.phone.session.OutCmd

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.os.SystemClock
import android.view.Surface
import carlife.phone.video.AnnexB
import com.headswap.desk.AppLog
import com.headswap.desk.rankLikeTheScreen
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * AA H.264 -> MediaCodec decoder (output to a Surface) -> input Surface of an AVC Baseline encoder -> CarLife. Zero
 * copy through the Surface. The encoder lives from start() to stop() (the whole CarLife session) and repeats the
 * last frame every 100 ms on a static picture (KEY_REPEAT_PREVIOUS_FRAME_AFTER, like Baidu MD:
 * core/screen/video/Recorder.java:1364), so the HU is never left without frames. For the desktop [GlRelay] does that alone. The decoder is created lazily on the
 * first AA IDR and recreated on a new SPS or resetDecoder(). feedFrame/feedConfig/resetDecoder do not block the calling
 * thread (the AA thread under the bridge monitor): they put into [FeedQueue], and createDecoder, dequeueInputBuffer and
 * queueInputBuffer run on the aa-trans-feed thread. The queue holds [FeedQueue.DEFAULT_MAX_FRAMES] frames (~0.5 s at 30
 * fps: while the decoder is created, 80-300 ms, frames pile up instead of being lost); on overflow frames are lost
 * until the next IDR, the bridge gets onNeedAaKeyFrame. The [out] callbacks are not called under lock. "nofeedthread"
 * in tuning - the old synchronous path on the caller's thread.
 */
class AaTranscoder(
    private val width: Int,
    private val height: Int,
    /** Initial target rate: the encoder's KEY_FRAME_RATE and the GL relay gate; later changed via [setTargetFps]. */
    private val fps: Int,
    private val bitrate: Int,
    private val out: TranscodeOutput,
    private val log: (String) -> Unit = { AppLog.i(it, false) },
    /** Experiments: "vbr", "repeat=NNN" (us), "norealtime", "nolowlat", "nobase", "nofeedthread". */
    private val tuning: String = "",
    /** Input AA frame size (a hint to the decoder) and the part cut from it; by default input = output, no crop. */
    private val srcWidth: Int = width,
    private val srcHeight: Int = height,
    private val crop: VideoCrop = VideoCrop.NONE,
    /**
     * Encoder as in Baidu (MediaFormatUtils :41-60): Baseline, level 256 (AVCLevel3), VBR, I-frame 1 s, frame repeat
     * 100 ms; fps and bitrate set by the caller.
     */
    private val baidu: Boolean = false,
    /** Virtual display -> GL -> one encoder. No decoder or compressed-input thread is created. */
    private val directSurface: Boolean = false,
    /** Validate the requested ceiling even when thermal protection starts the encoder at a lower rate. */
    private val capabilityFps: Int = fps,
    /** The finest quantiser of key frames, for a head unit with a limit on their size; null = the encoder decides. */
    private val keyFrameQpMin: Int? = null,
    /**
     * Ask for the limited colour range. Only the range: with a forced BT.709 matrix too, strong colours flickered on the
     * head unit that needs this (HeadSwap, h264-color-range-headunit.md).
     */
    private val limitedRange: Boolean = false,
    /** [CarSettings.steadyPace], only for the direct desktop input. */
    private val steadyPace: Boolean = false,
) : VideoTranscoder {
    private var encoder: MediaCodec? = null
    private var surface: Surface? = null
    private var relay: GlRelay? = null
    private var lastRedraws = 0L
    private var lastGated = 0L
    @Volatile private var target = fps
    @Volatile private var curBitrate = bitrate
    private var bitrateMode = -1                       // the mode the encoder is configured with (-1 = not set/unknown)
    @Volatile private var bitrateFailed = false
    private var encThread: Thread? = null
    @Volatile private var running = false
    private var encoderNote = ""
    var encoderName = "?"
        private set

    private val lock = Any()
    private var decoder: Dec? = null
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var decoderCfg: ByteArray? = null          // SPS+PPS the current decoder was created with
    private var cfgStale = false
    private var needIdr = true

    // feed thread: all decoder work moves here from the AA thread
    private val threaded = !directSurface && !tuning.contains("nofeedthread")
    private val queue = FeedQueue()
    private var feedThread: Thread? = null

    /** Result of processing a frame under lock; the caller calls the [out] callbacks after leaving the lock. */
    private sealed class Outcome {
        object None : Outcome()
        object Skip : Outcome()                      // frame skipped, no callback needed
        object NeedIdr : Outcome()
        class Error(val msg: String) : Outcome()
    }

    // window statistics
    private val inTimes = ConcurrentHashMap<Long, Long>()
    private val winIn = AtomicLong()
    private val winDecoded = AtomicLong()
    private val winOut = AtomicLong()
    private val winDrop = AtomicLong()
    private val winDecLatUs = AtomicLong()
    private val winEncLatUs = AtomicLong()
    private val winEncLatN = AtomicLong()
    private val oldestPictureUs = AtomicLong()
    override fun takePictureAgeMs(): Long = oldestPictureUs.getAndSet(0) / 1000
    override fun look(answer: (frames: Long, brightest: Int) -> Unit): Boolean = relay?.let { it.look(answer); true } ?: false
    private var winStartMs = SystemClock.elapsedRealtime()
    val totalIn = AtomicLong()
    val totalDecoded = AtomicLong()
    val totalOut = AtomicLong()

    @Synchronized
    fun start() {
        if (running) return
        require(!directSurface || (srcWidth == width && srcHeight == height && crop.isNone)) {
            "Direct desktop input must use native output geometry without crop"
        }
        val c = if (directSurface) MediaCodec.createByCodecName(
            DesktopEncoderSupport.encoderName(width, height, maxOf(fps, capabilityFps), bitrate))
            else MediaCodec.createEncoderByType(MIME)
        encoderName = c.name
        var configured = false
        var lastErr: Exception? = null
        // Baidu format: first with level 256, on refusal without it (with a log entry), then the usual ladder
        val ladder = if (baidu) listOf(BAIDU_WITH_LEVEL, BAIDU_NO_LEVEL, 0, 1, 2) else listOf(0, 1, 2)
        val levels = if (keyFrameQpMin == null) ladder else listOf(ladder.first()) + ladder
        for ((attempt, level) in levels.withIndex()) {
            try {
                if (attempt > 0) c.reset()
                // An encoder may refuse the quantiser, so only the first attempt asks for it.
                c.configure(format(level, keyFrameQpMin.takeIf { attempt == 0 }), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                val still = if (directSurface) "relay repeats" else "repeat100ms"
                encoderNote = when (level) {
                    BAIDU_WITH_LEVEL -> "baidu: baseline+level256+VBR+$still"
                    BAIDU_NO_LEVEL -> "baidu: baseline+VBR+$still, no level"
                    0 -> "baseline+CBR+noB+$still+realtime"
                    1 -> "baseline+CBR+noB+$still"
                    else -> "minimal format+$still"
                }
                configured = true
                break
            } catch (e: Exception) {
                lastErr = e
                log("transcoder: configure of level $level failed: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        if (!configured) {
            try {
                c.release()
            } catch (_: Exception) {
            }
            throw lastErr ?: IllegalStateException("encoder configure")
        }
        var inSurface: Surface? = null
        try {
            inSurface = c.createInputSurface()
            c.start()
        } catch (e: Exception) {
            // the codec and Surface are not in the fields yet: stop() will not see them, the hardware encoder is
            // released here
            try {
                inSurface?.release()
            } catch (_: Exception) {
            }
            try {
                c.release()
            } catch (_: Exception) {
            }
            throw e
        }
        surface = inSurface
        encoder = c
        // bitrate mode: CBR/VBR accept PARAMETER_KEY_VIDEO_BITRATE on the fly, CQ does not; on level 2 the mode was not
        // set
        bitrateMode = try {
            c.inputFormat.getInteger(MediaFormat.KEY_BITRATE_MODE)
        } catch (_: Exception) {
            -1
        }
        if (directSurface || !tuning.contains("nogl")) {
            // decoder -> GL relay -> encoder Surface: the relay redraws the last frame on static content (>= 10 fps)
            try {
                relay = GlRelay(surface!!, width, height, REDRAW_IDLE_MS, log, srcWidth, srcHeight, crop, target,
                    limitHighFps = directSurface, preserveSourceTimestamps = directSurface,
                    steady = directSurface && steadyPace).also { it.start() }
                relay?.let { askSourceFor(it, target) }
            } catch (e: Exception) {
                if (directSurface) {
                    // Direct input depends on GL for pacing and idle redraw. Never silently
                    // switch to an unpaced surface or leave a configured codec allocated.
                    stop()
                    throw IllegalStateException("Desktop GL input could not be created", e)
                }
                log("transcoder: the GL relay did not start (${e.message}), the decoder writes straight to the encoder")
                relay = null
            }
        }
        if (relay == null && !crop.isNone) log("transcoder: !!!!!! no crop is possible without the GL relay, the whole AA frame will be squeezed")
        running = true
        encThread = Thread({ rankLikeTheScreen(); encodeLoop(c) }, "aa-trans-enc").also { it.start() }
        if (threaded) {
            queue.clear()
            feedThread = Thread({ feedLoop() }, "aa-trans-feed").also { it.start() }
        }
        log("transcoder: encoder $encoderName ${width}x$height (input ${if (directSurface) "Surface DeX, single encode" else "AA"} ${srcWidth}x$srcHeight${if (crop.isNone) "" else ", crop $crop"}) ${fps}fps ${bitrate / 1000}kbps ($encoderNote)")
    }

    override val surfaceInput: SurfaceVideoInput?
        @Synchronized get() {
            if (!directSurface || !running) return null
            val input = relay?.inputSurface ?: return null
            return object : SurfaceVideoInput { override val surface: Surface = input }
        }

    override val targetFps: Int get() = target

    /**
     * Target rate on the fly: only the GL relay gate, the codec is not recreated (KEY_FRAME_RATE stays the initial
     * one).
     */
    override fun setTargetFps(fps: Int) {
        if (directSurface && fps > maxOf(capabilityFps, target)) DesktopEncoderSupport.requireSupported(
            checkNotNull(encoder) { "The desktop encoder has not been created yet" }.codecInfo, width, height, fps, curBitrate)
        val old = target
        target = fps
        val r = relay
        if (r != null) { r.setTargetFps(fps); askSourceFor(r, fps) } else log("transcoder: the rate cannot be limited without the GL relay, target fps $fps is only in the statistics")
        log("transcoder: target fps $old -> $fps")
    }

    /** Tells the compositor the rate, so that it does not draw 60 pictures of which every second one is thrown away. */
    private fun askSourceFor(relay: GlRelay, fps: Int) {
        if (!directSurface || !steadyPace || fps <= 0) return
        runCatching { relay.inputSurface.setFrameRate(fps.toFloat(), Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE) }
            .onFailure { log("transcoder: the source does not take a rate of $fps: ${it.message}") }
    }

    override val currentBitrate: Int get() = curBitrate

    /** Bitrate on the fly via setParameters (no recreation). CQ or a codec exception: logged once, not tried again. */
    override fun setBitrate(bps: Int) {
        if (bitrateFailed || bps == curBitrate) return
        val c = encoder ?: return
        if (bitrateMode == MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CQ) {
            bitrateFailed = true
            log("transcoder: the encoder is in BITRATE_MODE_CQ, the bitrate does not change on the fly")
            return
        }
        try {
            c.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bps) })
            curBitrate = bps
        } catch (e: Exception) {
            bitrateFailed = true
            log("transcoder: setParameters(VIDEO_BITRATE=$bps) failed, not changing the bitrate any more: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun format(level: Int, qpMin: Int? = null): MediaFormat {
        val f = MediaFormat.createVideoFormat(MIME, width, height)
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        f.setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
        f.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        if (limitedRange) f.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        qpMin?.let { f.setInteger(MediaFormat.KEY_VIDEO_QP_I_MIN, it) }
        // Encoder lookahead is expressed in frames. Keep the existing capability fallback
        // (levels 1 and 2) for encoders that reject the optional zero-latency request.
        if (directSurface && (level == 0 || level == BAIDU_WITH_LEVEL || level == BAIDU_NO_LEVEL))
            f.setInteger(MediaFormat.KEY_LATENCY, 0)
        // as in Baidu (Recorder.java:1364, MediaFormatUtils.java:48): on a static screen the frame is repeated every
        // 100 ms
        val repeat = Regex("""repeat=(\d+)""").find(tuning)?.groupValues?.get(1)?.toLong() ?: REPEAT_AFTER_US.takeIf { !directSurface }
        // The relay of the desktop already repeats a still picture. With both, a still picture was encoded and sent twice (HSD).
        repeat?.let { f.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, it) }
        if (level == BAIDU_WITH_LEVEL || level == BAIDU_NO_LEVEL) {
            f.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            f.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            if (level == BAIDU_WITH_LEVEL) f.setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel3)
            f.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            f.setInteger(MediaFormat.KEY_PRIORITY, 0)
            f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            return f
        }
        if (level <= 1 && !tuning.contains("nobase")) {
            f.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            // VBR: while the AA logo dissolved into the map, CBR c2.qti produced P-frames up to 129 KB (~4x the AA
            // source, ~850 KB in 0.3 s) and the HU drew stripes; VBR on the same stream keeps peaks to ~40 KB with the
            // same picture (transcode_test, 12.10.2026)
            f.setInteger(
                MediaFormat.KEY_BITRATE_MODE,
                if (tuning.contains("cbr")) MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR else MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
            )
            f.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        }
        if (level == 0) {
            if (!tuning.contains("norealtime")) f.setInteger(MediaFormat.KEY_PRIORITY, 0)   // realtime
            if (!tuning.contains("nolowlat")) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        }
        return f
    }

    // ---------------- AA input ----------------

    /** Does not block: in thread mode it queues, SPS/PPS parsing is done by the feed thread. */
    override fun feedConfig(annexB: ByteArray) {
        if (directSurface) return
        if (threaded) queue.post(FeedItem.Config(annexB)) else processConfig(annexB)
    }

    private fun processConfig(annexB: ByteArray) {
        val (s, p) = H264Stream.spsPps(annexB)
        if (s == null || p == null) return
        synchronized(lock) {
            val changed = sps?.contentEquals(s) != true || pps?.contentEquals(p) != true
            sps = s
            pps = p
            if (changed && decoder != null) cfgStale = true     // the decoder will be recreated on the next IDR
        }
    }

    /**
     * Does not block (O(1)): in thread mode it queues. Queue full -> the frame is lost until an IDR arrives,
     * the bridge gets onNeedAaKeyFrame once per episode. The callback is called on the caller's thread, not under lock.
     */
    override fun feedFrame(annexB: ByteArray, ptsUs: Long) {
        if (directSurface) return
        if (!running) return
        winIn.incrementAndGet()
        totalIn.incrementAndGet()
        val idr = 5 in AnnexB.nalTypes(annexB)
        val f = FeedItem.Frame(annexB, ptsUs, idr, SystemClock.elapsedRealtimeNanos())
        if (!threaded) {
            report(processFrame(f))
            return
        }
        when (queue.offerFrame(f)) {
            Offer.ACCEPTED -> {}
            Offer.DROPPED_FULL -> {
                winDrop.incrementAndGet()
                log("transcoder: the feed queue is full (the decoder cannot keep up), frames are lost until the next IDR")
                out.onNeedAaKeyFrame()
            }
            Offer.DROPPED_GATED -> winDrop.incrementAndGet()
        }
    }

    /** Callbacks for the processing result; only outside the lock. */
    private fun report(o: Outcome) {
        when (o) {
            Outcome.NeedIdr -> out.onNeedAaKeyFrame()
            is Outcome.Error -> out.onTranscodeError(o.msg)
            Outcome.None, Outcome.Skip -> {}
        }
    }

    /**
     * Feeds one frame to the decoder (creates it on an IDR). Under lock, does not call the [out] callbacks - returns
     * the result.
     */
    private fun processFrame(f: FeedItem.Frame): Outcome = synchronized(lock) {
        val annexB = f.annexB
        val ptsUs = f.ptsUs
        val idr = f.idr
        if (decoder == null || (cfgStale && idr)) {
            if (!idr) {
                winDrop.incrementAndGet()
                return Outcome.Skip                  // the decoder needs an IDR to start
            }
            val created = createDecoder(annexB)
            if (created !== Outcome.None) return created
        }
        if (needIdr && !idr) {
            winDrop.incrementAndGet()
            return Outcome.Skip
        }
        val d = decoder ?: return Outcome.Skip
        val idx = try {
            d.codec.dequeueInputBuffer(15_000)
        } catch (e: Exception) {
            return Outcome.Error("decoder: dequeueInputBuffer: ${e.message}")
        }
        if (idx < 0) {
            // the decoder cannot keep up: frame lost, no P from now on - waiting for an IDR from AA
            winDrop.incrementAndGet()
            needIdr = true
            return Outcome.NeedIdr
        }
        val buf = d.codec.getInputBuffer(idx)
        if (buf == null || buf.capacity() < annexB.size) {
            d.codec.queueInputBuffer(idx, 0, 0, ptsUs, 0)
            // frame lost, same as without an input buffer: P after it would corrupt the decoder - waiting for an IDR
            // from AA
            winDrop.incrementAndGet()
            needIdr = true
            return Outcome.NeedIdr
        }
        buf.clear()
        buf.put(annexB)
        inTimes[ptsUs] = f.atNs                      // since arrival from AA: waiting in the feed queue counts toward decoder latency
        if (inTimes.size > 256) inTimes.keys.take(128).forEach { inTimes.remove(it) }
        try {
            d.codec.queueInputBuffer(idx, 0, annexB.size, ptsUs, 0)
            if (idr) needIdr = false
            Outcome.None
        } catch (e: Exception) {
            Outcome.Error("decoder: queueInputBuffer: ${e.message}")
        }
    }

    /** Feed thread: takes frames and commands from the queue and does all decoder work here. */
    private fun feedLoop() {
        try {
            while (true) {
                val item = queue.take(500) ?: if (running) continue else break
                if (item is FeedItem.Stop) break
                if (!running) continue               // stopping: the decoder is no longer touched, exit on Stop or timeout
                try {
                    when (item) {
                        is FeedItem.Frame -> report(processFrame(item))
                        is FeedItem.Config -> processConfig(item.annexB)
                        FeedItem.Reset -> processReset()
                        FeedItem.Stop -> {}
                    }
                } catch (e: Exception) {
                    out.onTranscodeError("feed thread: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
        } finally {
            // any exit (Stop, timeout after running=false, unhandled exception): the thread that owned the decoder
            // releases it
            synchronized(lock) { releaseDecoderLocked() }
        }
    }

    /** Creates the decoder from SPS/PPS (from CODEC_CONFIG or from the IDR itself). Under lock. None = created. */
    private fun createDecoder(idrFrame: ByteArray): Outcome {
        releaseDecoderLocked()
        var s = sps
        var p = pps
        if (s == null || p == null) {
            val (s2, p2) = H264Stream.spsPps(idrFrame)
            s = s2
            p = p2
        }
        if (s == null || p == null) {
            log("transcoder: no SPS/PPS for the decoder, waiting")
            return Outcome.Skip
        }
        val surf = relay?.inputSurface ?: surface ?: return Outcome.Skip
        return try {
            val f = MediaFormat.createVideoFormat(MIME, srcWidth, srcHeight)
            f.setByteBuffer("csd-0", ByteBuffer.wrap(s))
            f.setByteBuffer("csd-1", ByteBuffer.wrap(p))
            f.setInteger(MediaFormat.KEY_PRIORITY, 0)
            f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 512 * 1024)
            val c = MediaCodec.createDecoderByType(MIME)
            try {
                try {
                    c.configure(f, surf, null, 0)
                } catch (e: Exception) {
                    // without low-latency/priority (not all decoders accept them)
                    c.reset()
                    val f2 = MediaFormat.createVideoFormat(MIME, srcWidth, srcHeight)
                    f2.setByteBuffer("csd-0", ByteBuffer.wrap(s))
                    f2.setByteBuffer("csd-1", ByteBuffer.wrap(p))
                    c.configure(f2, surf, null, 0)
                }
                c.start()
            } catch (e: Exception) {
                // the decoder is not in the decoder field yet: releaseDecoderLocked() will not release it
                try {
                    c.release()
                } catch (_: Exception) {
                }
                throw e
            }
            val d = Dec(c)
            d.thread = Thread({ decodeLoop(d) }, "aa-trans-dec").also { it.start() }
            decoder = d
            decoderCfg = s + p
            cfgStale = false
            needIdr = true
            log("transcoder: decoder ${c.name} created (SPS ${s.size} B, PPS ${p.size} B)")
            Outcome.None
        } catch (e: Exception) {
            Outcome.Error("decoder not created: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private class Dec(val codec: MediaCodec) {
        @Volatile var alive = true
        var thread: Thread? = null
    }

    private fun decodeLoop(d: Dec) {
        val info = MediaCodec.BufferInfo()
        try {
            while (d.alive && running) {
                val idx = d.codec.dequeueOutputBuffer(info, 20_000)
                if (idx >= 0) {
                    val render = info.size > 0
                    val inAt = inTimes.remove(info.presentationTimeUs)
                    d.codec.releaseOutputBuffer(idx, render)
                    if (render) {
                        winDecoded.incrementAndGet()
                        totalDecoded.incrementAndGet()
                        if (inAt != null) winDecLatUs.addAndGet((SystemClock.elapsedRealtimeNanos() - inAt) / 1000)
                    }
                } else if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    log("transcoder: decoder output format ${d.codec.outputFormat}")
                }
            }
        } catch (e: Exception) {
            if (d.alive && running) out.onTranscodeError("decoder loop: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * Does not block: in thread mode the command queues after already accepted frames, which are processed before the
     * reset.
     */
    override fun resetDecoder() {
        if (directSurface) return
        if (threaded) queue.post(FeedItem.Reset) else processReset()
    }

    private fun processReset() {
        synchronized(lock) {
            releaseDecoderLocked()
            relay?.clear()
            sps = null
            pps = null
            needIdr = true
        }
    }

    private fun releaseDecoderLocked() {
        val d = decoder ?: return
        decoder = null
        d.alive = false
        try {
            d.thread?.join(500)
        } catch (_: InterruptedException) {
        }
        try {
            d.codec.stop()
        } catch (_: Exception) {
        }
        try {
            d.codec.release()
        } catch (_: Exception) {
        }
        inTimes.clear()
    }

    // ---------------- encoder output ----------------

    private fun encodeLoop(c: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        try {
            while (running) {
                val idx = c.dequeueOutputBuffer(info, 50_000)
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    // Some encoders publish SPS/PPS only here, without a CODEC_CONFIG buffer
                    val csd = listOf("csd-0", "csd-1").mapNotNull { c.outputFormat.getByteBuffer(it) }.map { b ->
                        val copy = b.duplicate()
                        ByteArray(copy.remaining()).also(copy::get)
                    }
                    if (csd.size == 2) out.onEncoderConfig(AnnexB.normalize(AnnexB.glue(csd[0], csd[1])))
                }
                if (idx >= 0) {
                    val buf = c.getOutputBuffer(idx)
                    if (buf != null && info.size > 0) {
                        val arr = ByteArray(info.size)
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        buf.get(arr)
                        val data = AnnexB.normalize(arr)
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            out.onEncoderConfig(data)
                        } else {
                            val lat = System.nanoTime() - info.presentationTimeUs * 1000
                            if (lat in 0..2_000_000_000L) {
                                winEncLatUs.addAndGet(lat / 1000)
                                winEncLatN.incrementAndGet()
                                oldestPictureUs.accumulateAndGet(lat / 1000, ::maxOf)
                            }
                            winOut.incrementAndGet()
                            totalOut.incrementAndGet()
                            out.onEncoderFrameAt(data, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0, info.presentationTimeUs)
                        }
                    }
                    c.releaseOutputBuffer(idx, false)
                }
            }
        } catch (e: Exception) {
            if (running) out.onTranscodeError("encoder loop: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    override fun startIntro(banner: android.graphics.Bitmap) {
        relay?.startIntro(banner)
    }

    override fun requestSyncFrame() {
        try {
            encoder?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        } catch (e: Exception) {
            log("transcoder: requestSyncFrame: ${e.message}")
        }
    }

    override fun statsLine(): String {
        val now = SystemClock.elapsedRealtime()
        val sec = maxOf((now - winStartMs) / 1000.0, 0.001)
        winStartMs = now
        val inN = winIn.getAndSet(0)
        val dec = winDecoded.getAndSet(0)
        val outN = winOut.getAndSet(0)
        val drop = winDrop.getAndSet(0)
        val decLat = winDecLatUs.getAndSet(0)
        val encLat = winEncLatUs.getAndSet(0)
        val encN = winEncLatN.getAndSet(0)
        val decMs = if (dec > 0) decLat / dec / 1000.0 else 0.0
        val encMs = if (encN > 0) encLat / encN / 1000.0 else 0.0
        val r = relay
        val redrawsNow = r?.redraws?.get() ?: 0L
        val repeats = if (r != null) redrawsNow - lastRedraws else maxOf(outN - dec, 0)
        lastRedraws = redrawsNow
        val gatedNow = r?.gated?.get() ?: 0L
        val gatedWin = gatedNow - lastGated
        lastGated = gatedNow
        val queueNote = if (threaded) ", feed queue max ${queue.resetMaxPending()}" else ""
        if (directSurface) return "Surface: single encode in %.1f s, encoder output %d (%.1f fps), GL repeats %d, held by the fps gate %d, lost %d; frame age at the output %.1f ms"
            .format(Locale.ROOT, sec, outN, outN / sec, repeats, gatedWin, drop, encMs) +
            "; sourcePTS fallback=${r?.sourceTimeFallbacks ?: 0} rejected=${r?.sourceTimeRejected ?: 0} monotonic=${r?.sourceTimeClamps ?: 0}"
        return ("transcode in %.1f s: AA input %d, decoded %d, encoder output %d (%.1f fps), repeats (GL redraws) %d, held by the fps gate %d, lost %d; latency decoder %.1f ms + encoder %.1f ms = %.1f ms"
            .format(Locale.ROOT, sec, inN, dec, outN, outN / sec, repeats, gatedWin, drop, decMs, encMs, decMs + encMs)) + queueNote
    }

    @Synchronized
    override fun stop() {
        if (!running && encoder == null) return
        running = false
        var decoderReleased = false
        val ft = feedThread
        feedThread = null
        if (ft != null) {
            queue.post(FeedItem.Stop)
            if (ft !== Thread.currentThread()) {
                try {
                    ft.join(1500)
                } catch (_: InterruptedException) {
                }
            }
            decoderReleased = !ft.isAlive
            if (ft.isAlive) log("transcoder: !!!!!! the feed thread did not finish within 1.5 s, releasing the decoder here")
        }
        if (!decoderReleased) synchronized(lock) { releaseDecoderLocked() }
        try {
            relay?.stop()
        } catch (_: Exception) {
        }
        relay = null
        try {
            encThread?.join(1000)
        } catch (_: InterruptedException) {
        }
        try {
            encoder?.stop()
        } catch (_: Exception) {
        }
        try {
            encoder?.release()
        } catch (_: Exception) {
        }
        try {
            surface?.release()
        } catch (_: Exception) {
        }
        encoder = null
        surface = null
    }

    companion object {
        const val MIME = "video/avc"
        const val REPEAT_AFTER_US = 100_000L

        /** configure attempts in Baidu format: with KEY_LEVEL=AVCLevel3 (256) and without it. */
        private const val BAIDU_WITH_LEVEL = -2
        private const val BAIDU_NO_LEVEL = -1

        /**
         * The relay redraws the last frame if there are no new ones for this many ms (like Baidu's
         * repeat-previous-frame-after).
         */
        const val REDRAW_IDLE_MS = 100L
    }
}
