package com.headswap.desk.aa

import carlife.phone.protocol.*
import carlife.phone.security.HuAuth
import carlife.phone.session.Handshake
import carlife.phone.session.ProtocolHandshake
import carlife.phone.session.OutCmd

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import carlife.phone.video.AnnexB
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * AA H.264 -> MediaCodec without a Surface -> YUV into memory. Frames go to the decoder in their original form (before
 * frame_num is edited). A lost frame (full queue, codec error) breaks the reference picture, so after a loss nothing is
 * fed or delivered until the next IDR from AA. The picture must have the coded size: the rows beyond the SPS crop are
 * reference rows too, but a decoder (Qualcomm, AA 1920x1080 = 1088 rows with a crop of 8) gives only the visible ones.
 * So the decoder gets an SPS without crop, both in CODEC_CONFIG and inside an IDR from AA. If the whole frame could not
 * be copied, splicing is impossible: the bridge gets [RefPictureSink.onRefUnavailable] once and the decoder stops.
 */
class RefDecoder(private val sink: RefPictureSink, private val log: (String) -> Unit) : RefPictureDecoder {
    private sealed class Item {
        class Config(val data: ByteArray) : Item()
        class Frame(val data: ByteArray, val seq: Long) : Item()
        object Stop : Item()
    }

    private val queue = LinkedBlockingQueue<Item>(QUEUE)
    @Volatile private var running = true

    // decoder thread only
    private var codec: MediaCodec? = null
    private var codecCfg: ByteArray? = null
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var needIdr = true
    private var pic: IdrSplice.Picture? = null
    private var codedW = 0
    private var codedH = 0
    private var failed = false
    private var formatLogged = false

    init {
        Thread({ loop() }, "aa-ref-dec").start()      // after the fields: the thread reads them at once
    }

    override fun feedConfig(annexB: ByteArray) {
        if (!queue.offer(Item.Config(annexB))) lose("the queue is full on CODEC_CONFIG")
    }

    override fun feed(annexB: ByteArray, seq: Long) {
        if (!running) return
        if (!queue.offer(Item.Frame(annexB, seq))) lose("the queue is full (the decoder cannot keep up)")
    }

    override fun stop() {
        running = false
        queue.clear()
        queue.offer(Item.Stop)
    }

    /** From another thread: the queue is cleared, the decoder thread will see Lost and wait for an IDR. */
    private fun lose(why: String) {
        queue.clear()
        queue.offer(Item.Frame(LOST, -1))
        log("own IDR: the reference picture decoder lost a frame ($why), waiting for an IDR from AA")
    }

    private fun loop() {
        val info = MediaCodec.BufferInfo()
        try {
            while (running) {
                when (val item = queue.poll(5, TimeUnit.MILLISECONDS)) {
                    is Item.Config -> onConfig(item.data)
                    is Item.Frame -> onFrame(item, info)
                    Item.Stop -> break
                    null -> {}
                }
                drain(info)
            }
        } catch (e: Exception) {
            log("own IDR: !!!!!! decoder thread: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            release()
        }
    }

    private fun onConfig(data: ByteArray) {
        val (s, p) = H264Stream.spsPps(uncropped(data))
        if (s != null) sps = s
        if (p != null) pps = p
    }

    private fun onFrame(f: Item.Frame, info: MediaCodec.BufferInfo) {
        if (f.data === LOST) {
            needIdr = true
            return
        }
        val idr = 5 in AnnexB.nalTypes(f.data)
        if (needIdr && !idr) return
        val data = if (idr) uncropped(f.data) else f.data
        if (idr) {
            val (s, p) = H264Stream.spsPps(data)
            if (s != null) sps = s
            if (p != null) pps = p
            val cfg = (sps ?: return) + (pps ?: return)
            if (codec == null || !cfg.contentEquals(codecCfg)) {
                if (!create(sps!!, pps!!)) return
                codecCfg = cfg
            }
            needIdr = false
        }
        val c = codec ?: return
        // The decoder sometimes freezes for tens to hundreds of ms (realme h588). A reset until an IDR from AA means up
        // to a minute without an own IDR, so wait for a buffer while draining the output; meanwhile AA frames
        // accumulate in the queue
        val t0 = System.nanoTime()
        var idx = c.dequeueInputBuffer(INPUT_WAIT_US)
        while (idx < 0 && running && System.nanoTime() - t0 < INPUT_GIVEUP_NS) {
            drain(info)
            idx = c.dequeueInputBuffer(INPUT_WAIT_US)
        }
        val waitedMs = (System.nanoTime() - t0) / 1_000_000
        if (idx < 0) {
            needIdr = true
            log("own IDR: no decoder input buffer for $waitedMs ms, waiting for an IDR from AA")
            return
        }
        if (waitedMs >= INPUT_SLOW_LOG_MS) log("own IDR: waited $waitedMs ms for a decoder input buffer")
        val buf = c.getInputBuffer(idx)!!
        if (data.size > buf.capacity()) {
            c.queueInputBuffer(idx, 0, 0, 0, 0)
            needIdr = true
            log("own IDR: a frame of ${data.size} B is larger than the input buffer of ${buf.capacity()} B, waiting for an IDR from AA")
            return
        }
        buf.clear()
        buf.put(data)
        c.queueInputBuffer(idx, 0, data.size, f.seq, 0)
    }

    /**
     * The SPS in a frame or config - without crop (AA P-frames carry no SPS). If it could not be parsed - as is: then
     * the frame copy will not work.
     */
    private fun uncropped(au: ByteArray): ByteArray = SpsCrop.mapSps(AnnexB.normalize(au)) { sps ->
        try {
            SpsCrop.uncrop(sps)
        } catch (e: SpsCrop.SpsException) {
            log("own IDR: the crop was not removed from the SPS (${e.message})")
            sps
        }
    }

    private fun create(s: ByteArray, p: ByteArray): Boolean {
        release()
        val nal = IdrSplicer.nals(s).firstOrNull() ?: return false
        val info = try {
            IdrSplice.parseSps(nal)
        } catch (e: RuntimeException) {
            log("own IDR: SPS not parsed (${e.message})")
            return false
        }
        codedW = info.codedW
        codedH = info.codedH
        return try {
            val f = MediaFormat.createVideoFormat(MIME, codedW, codedH)
            f.setByteBuffer("csd-0", ByteBuffer.wrap(s))
            f.setByteBuffer("csd-1", ByteBuffer.wrap(p))
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1024 * 1024)
            if (Build.VERSION.SDK_INT >= 30) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            // Without them Qualcomm holds the last frame until the next input (realme h588): on a static screen AA is
            // silent and there is no picture. Another vendor's decoder ignores unknown keys
            for (k in QTI_LOW_LATENCY) f.setInteger(k, 1)
            val c = MediaCodec.createDecoderByType(MIME)
            try {
                c.configure(f, null, null, 0)
                c.start()
            } catch (e: Exception) {
                c.release()
                throw e
            }
            codec = c
            formatLogged = false
            val vendor = if (Build.VERSION.SDK_INT >= 31) {
                try {
                    c.supportedVendorParameters.filter { it in QTI_LOW_LATENCY }.ifEmpty { listOf("none") }.joinToString()
                } catch (_: Exception) {
                    "?"
                }
            } else "?"
            log("own IDR: reference picture decoder ${c.name} ${codedW}x$codedH, Qualcomm low latency: $vendor")
            true
        } catch (e: Exception) {
            log("own IDR: !!!!!! decoder not created: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    private fun drain(info: MediaCodec.BufferInfo) {
        val c = codec ?: return
        while (true) {
            val idx = c.dequeueOutputBuffer(info, 0)
            if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!formatLogged) log("own IDR: decoder output format ${c.outputFormat}")
                formatLogged = true
                continue
            }
            if (idx < 0) return
            val seq = info.presentationTimeUs
            if (info.size > 0 && !needIdr && !failed && sink.wantsRefPicture(seq)) {
                val img = c.getOutputImage(idx)
                val p = if (img != null) copy(img) else null
                img?.close()
                c.releaseOutputBuffer(idx, false)
                if (p != null) sink.onRefPicture(seq, p)
            } else {
                c.releaseOutputBuffer(idx, false)
            }
        }
    }

    /** Image YUV_420_888 -> I420 of the coded size; null - the buffer has fewer rows than the coded frame. */
    private fun copy(img: Image): IdrSplice.Picture? {
        val p = pic?.takeIf { it.width == codedW && it.height == codedH }
            ?: IdrSplice.Picture(codedW, codedH, ByteArray(codedW * codedH), ByteArray(codedW * codedH / 4), ByteArray(codedW * codedH / 4)).also { pic = it }
        val pl = img.planes
        val ok = pl.size == 3 &&
            copyPlane(pl[0], codedW, codedH, p.y) &&
            copyPlane(pl[1], codedW / 2, codedH / 2, p.u) &&
            copyPlane(pl[2], codedW / 2, codedH / 2, p.v)
        if (!ok) {
            // splicing is impossible until the end of the AA session: the bridge stops waiting for pictures, the
            // decoder is no longer needed
            failed = true
            running = false
            sink.onRefUnavailable("decoder output ${img.width}x${img.height} (format ${img.format}) does not cover the coded frame ${codedW}x$codedH")
            return null
        }
        return p
    }

    private fun copyPlane(plane: Image.Plane, w: Int, h: Int, dst: ByteArray): Boolean {
        val buf = plane.buffer
        val rs = plane.rowStride
        val ps = plane.pixelStride
        val base = buf.position()
        if (buf.limit() - base < (h - 1) * rs + (w - 1) * ps + 1) return false
        if (ps == 1) {
            for (y in 0 until h) {
                buf.position(base + y * rs)
                buf.get(dst, y * w, w)
            }
        } else {
            for (y in 0 until h) {
                val row = base + y * rs
                for (x in 0 until w) dst[y * w + x] = buf.get(row + x * ps)
            }
        }
        buf.position(base)
        return true
    }

    private fun release() {
        val c = codec ?: return
        codec = null
        try {
            c.stop()
        } catch (_: Exception) {
        }
        try {
            c.release()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val MIME = "video/avc"
        private val QTI_LOW_LATENCY = listOf("vendor.qti-ext-dec-low-latency.enable", "vendor.qti-ext-dec-picture-order.enable")
        private const val QUEUE = 120
        private const val INPUT_WAIT_US = 50_000L
        private const val INPUT_GIVEUP_NS = 2_000_000_000L   // any longer and the queue (120 frames, ~4 s) would overflow anyway
        private const val INPUT_SLOW_LOG_MS = 200L
        private val LOST = ByteArray(0)
    }
}
