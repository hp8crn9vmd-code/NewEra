package com.headswap.desk.aa

import carlife.phone.protocol.*
import carlife.phone.security.HuAuth
import carlife.phone.session.Handshake
import carlife.phone.session.ProtocolHandshake
import carlife.phone.session.OutCmd

import android.content.Context
import android.os.SystemClock
import carlife.phone.video.AnnexB
import com.headswap.desk.AppLog
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Transcoder self-check without AA and USB: `--es cmd transcode_test`. Takes the largest aa-*.h264 (raw Annex-B from
 * AA, put into getExternalFilesDir with adb push), runs it through decoder -> encoder for ~10 s (30 fps, with a 3 s
 * pause without input frames in the middle: the encoder must repeat the frame) and logs input/output frames, fps, the
 * first output NALs and the latency. The settings line comes as the extra `opts` (passed to AaTranscoder as tuning) and
 * is matched by substrings. Tokens of the check itself (not passed to the transcoder): `slowout=NN`, `resetevery=NN`,
 * `burst`, `nopause`, `placeholder`, `phonly`. The rest (`nogl`, `nobase`, `cbr`, `norealtime`, `nolowlat`) goes to the
 * transcoder as is. Like the bridge, after a lost frame (onNeedAaKeyFrame) and after resetDecoder() the check stops
 * feeding P-frames and feeds the nearest IDR from the file with SPS/PPS. Running it (log in AppLog, `adb logcat -s
 * NewEra` or the app's log file; look for `transcode_test`):
 * ```
 * adb shell am start -n com.newera.app/com.headswap.desk.MainActivity --es cmd transcode_test
 * # slow drain to the HU / a busy bridge monitor: onEncoderFrame sleeps 20 ms (the encoder -> GL -> decoder -> input loop).
 * # Expected: no stop, output frames keep coming (less often), there are losses and IDR requests
 * adb shell am start -n com.newera.app/com.headswap.desk.MainActivity --es cmd transcode_test --es opts "slowout=20"
 * adb shell am start -n com.newera.app/com.headswap.desk.MainActivity --es cmd transcode_test --es opts "slowout=80"
 * # resetDecoder() from another thread every 700 ms (like START after PAUSE). Expected: the decoder is recreated on the next IDR, output resumes
 * adb shell am start -n com.newera.app/com.headswap.desk.MainActivity --es cmd transcode_test --es opts "resetevery=700"
 * # bursts: 10 frames without a delay, a 330 ms pause (overflow of the feed queue). Expected: losses and recovery on an IDR, no hang
 * adb shell am start -n com.newera.app/com.headswap.desk.MainActivity --es cmd transcode_test --es opts "burst"
 * # everything together
 * adb shell am start -n com.newera.app/com.headswap.desk.MainActivity --es cmd transcode_test --es opts "slowout=30 resetevery=900 burst"
 * ```
 * Watchdog: the encoder output is silent for > 3 s outside the planned pause -> `!!!!!! encoder output silent for N s`.
 * At the end there is SUMMARY2 and a check of the `aa-trans-*` / `aa-gl-relay` threads 2 s after stop().
 */
object TranscodeSelfCheck {
    private const val TOTAL_MS = 10_000L
    private const val PAUSE_AT_FRAME = 90          // after 3 s at 30 fps
    private const val PAUSE_MS = 3_000L
    private const val FRAME_MS = 33L
    private const val BURST_FRAMES = 10
    private const val BURST_PAUSE_MS = 330L
    private const val SILENCE_MS = 3_000L
    private const val THREAD_CHECK_DELAY_MS = 2_000L

    fun run(ctx: Context, tuning: String = "") {
        Thread({ runBlocking(ctx, tuning) }, "transcode-test").start()
    }

    private fun runBlocking(ctx: Context, tuning: String) {
        val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        val file = dir.listFiles { f -> f.name.startsWith("aa-") && f.name.endsWith(".h264") }?.maxByOrNull { it.length() }
        if (file == null) {
            AppLog.i("transcode_test: no aa-*.h264 in $dir")
            return
        }
        val (cfg, aus) = H264Stream.split(file.readBytes())
        AppLog.i("transcode_test: file ${file.name} ${file.length() / 1024} KiB, access units ${aus.size} (IDR ${aus.count { it.idr }}), config ${cfg?.size ?: 0} B")
        if (cfg == null || aus.isEmpty()) {
            AppLog.i("transcode_test: no SPS/PPS or no frames")
            return
        }
        val firstIdr = aus.indexOfFirst { it.idr }
        if (firstIdr < 0) {
            AppLog.i("transcode_test: the file has no IDR")
            return
        }

        // the test's own tokens; the transcoder gets the string without them
        val slowOutMs = Regex("""slowout=(\d+)""").find(tuning)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val resetEveryMs = Regex("""resetevery=(\d+)""").find(tuning)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val burst = Regex("""\bburst\b""").containsMatchIn(tuning)
        val tcTuning = tuning.replace(Regex("""\s*\b(?:slowout|resetevery)=\d+|\s*\bburst\b"""), "").trim()
        if (slowOutMs > 0 || resetEveryMs > 0 || burst) {
            AppLog.i("transcode_test: mode: slowout=$slowOutMs ms, resetevery=$resetEveryMs ms, burst=$burst; the transcoder gets tuning='$tcTuning'")
        }

        // encoder output as it goes to the HU (SPS/PPS glued only to the first IDR, as in AaBridge.onEncoderFrame):
        // enc-out.h264 alongside, view with ffmpeg on a PC
        val dump = File(dir, "enc-out.h264").outputStream().buffered()
        var dumpGotIdr = false

        class Out : TranscodeOutput {
            val frames = AtomicLong()
            val keys = AtomicLong()
            val needKeys = AtomicLong()
            @Volatile var firstNals: List<Int>? = null
            @Volatile var csd: ByteArray? = null
            @Volatile var pauseStartFrames = -1L
            @Volatile var pauseEndFrames = -1L
            @Volatile var errors = 0
            @Volatile var gotIdr = false               // like AaBridge.gotIdr: false -> P-frames are not fed, waiting for an IDR from the file
            @Volatile var lastFrameMs = 0L             // time of the last output frame (0 - none yet)
            @Volatile var maxGapMs = 0L
            @Volatile var silentReported = false

            override fun onEncoderConfig(csd: ByteArray) {
                this.csd = csd
            }

            override fun onEncoderFrame(data: ByteArray, key: Boolean) {
                val now = SystemClock.elapsedRealtime()
                val prev = lastFrameMs
                if (prev > 0 && now - prev > maxGapMs) maxGapMs = now - prev
                lastFrameMs = now
                silentReported = false
                if (slowOutMs > 0) Thread.sleep(slowOutMs)      // slow drain to the HU / busy bridge monitor
                if (frames.getAndIncrement() == 0L) {
                    val c = csd
                    firstNals = AnnexB.nalTypes(if (c != null) AnnexB.glue(c, data) else data)
                }
                if (key) keys.incrementAndGet()
                val c = csd
                synchronized(dump) {
                    if (!dumpGotIdr && !key) return
                    dump.write(if (!dumpGotIdr && c != null && !AnnexB.startsWithSps(data)) AnnexB.glue(c, data) else data)
                    dumpGotIdr = true
                }
            }

            override fun onTranscodeError(msg: String) {
                errors++
                AppLog.i("transcode_test: ERROR $msg")
            }

            override fun onNeedAaKeyFrame() {
                gotIdr = false
                needKeys.incrementAndGet()
                AppLog.i("transcode_test: the decoder lost a frame")
            }
        }

        val out = Out()
        // "placeholder": a second placeholder encoder in parallel, as in a live session (VideoSource + transcoder)
        val ph = if (tuning.contains("placeholder")) try {
            com.headswap.desk.VideoSource(1280, 720, 30, 4_000_000, object : com.headswap.desk.VideoSource.Listener {
                override fun onConfig(csd: ByteArray) {}
                override fun onFrame(data: ByteArray, key: Boolean) {}
                override fun onError(msg: String, t: Throwable?) {
                    AppLog.e("transcode_test: placeholder ERROR $msg", t)
                }
            }, brandArtwork = com.headswap.desk.BrandArtwork.bitmap(ctx.resources)).also {
                it.banner = "test"; it.start(); AppLog.i("transcode_test: placeholder ${it.encoderName} started")
            }
        } catch (e: Exception) {
            AppLog.e("transcode_test: placeholder not created", e)
            null
        } else null
        if (tuning.contains("phonly")) {
            Thread.sleep(TOTAL_MS)
            ph?.let { AppLog.i("transcode_test: placeholder only, it drew ${it.framesRendered} frames"); it.stop() }
            return
        }
        val t = try {
            AaTranscoder(1280, 720, 30, 4_000_000, out, { AppLog.i("transcode_test: $it") }, tcTuning).also { it.start() }
        } catch (e: Exception) {
            AppLog.e("transcode_test: transcoder not created", e)
            return
        }
        var dropSum = 0L                                // "lost" from statsLine (the windows are reset on every call)
        fun stats(): String {
            val s = t.statsLine()
            dropSum += Regex("""lost (\d+)""").find(s)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            return s
        }
        t.feedConfig(cfg)
        t.requestSyncFrame()
        val t0 = SystemClock.elapsedRealtime()
        var fed = 0
        var skippedP = 0                                // P-frames of the file not fed because of waiting for an IDR
        var idx = firstIdr
        var pauseStartMs = -1L
        val pauseEndMs = AtomicLong(-1L)
        var lastStats = t0
        val inPause = AtomicBoolean(false)
        val active = AtomicBoolean(true)                // helper threads run while feeding is going on
        val resets = AtomicInteger()
        val resetGen = AtomicInteger()                  // reset counter: the feeding thread learns from it that it must wait for an IDR
        val silentEpisodes = AtomicInteger()
        val maxSilentMs = AtomicLong()

        // watchdog: encoder output silent > 3 s outside the planned pause
        val watch = Thread({
            try {
                while (active.get()) {
                    Thread.sleep(200)
                    if (inPause.get()) continue
                    val now = SystemClock.elapsedRealtime()
                    val ref = maxOf(out.lastFrameMs, t0, pauseEndMs.get())
                    val silent = now - ref
                    if (silent > SILENCE_MS && !out.silentReported) {
                        out.silentReported = true
                        silentEpisodes.incrementAndGet()
                        AppLog.i("transcode_test: !!!!!! encoder output silent for ${silent / 1000.0} s")
                    }
                    if (silent > SILENCE_MS && silent > maxSilentMs.get()) maxSilentMs.set(silent)
                }
            } catch (_: InterruptedException) {
            }
        }, "transcode-test-watch").also { it.isDaemon = true; it.start() }

        // resetevery: resetDecoder() from another thread, like the bridge on START after PAUSE
        val resetter = if (resetEveryMs > 0) Thread({
            try {
                while (active.get()) {
                    Thread.sleep(resetEveryMs)
                    if (!active.get()) break
                    t.resetDecoder()
                    resetGen.incrementAndGet()
                    AppLog.i("transcode_test: resetDecoder #${resets.incrementAndGet()}")
                }
            } catch (_: InterruptedException) {
            }
        }, "transcode-test-reset").also { it.isDaemon = true; it.start() } else null

        var seenGen = 0
        var inBurst = 0
        while (SystemClock.elapsedRealtime() - t0 < TOTAL_MS) {
            if (fed == PAUSE_AT_FRAME && pauseStartMs < 0 && !tuning.contains("nopause")) {
                pauseStartMs = SystemClock.elapsedRealtime()
                out.pauseStartFrames = out.frames.get()
                AppLog.i("transcode_test: input pause ${PAUSE_MS / 1000} s (output frames before the pause ${out.pauseStartFrames})")
                inPause.set(true)
                Thread.sleep(PAUSE_MS)
                val pauseEnd = SystemClock.elapsedRealtime()
                pauseEndMs.set(pauseEnd)
                inPause.set(false)
                out.pauseEndFrames = out.frames.get()
                AppLog.i("transcode_test: the pause is over: in ${(pauseEnd - pauseStartMs) / 1000.0} s the encoder produced ${out.pauseEndFrames - out.pauseStartFrames} frames = %.1f fps".format(Locale.ROOT, (out.pauseEndFrames - out.pauseStartFrames) * 1000.0 / (pauseEnd - pauseStartMs)))
            }
            val gen = resetGen.get()
            if (gen != seenGen) {                       // there was a reset: no P until the nearest IDR from the file
                seenGen = gen
                out.gotIdr = false
            }
            if (idx >= aus.size) idx = firstIdr          // end of file: loop around from an IDR
            val au = aus[idx++]
            if (out.gotIdr) {
                t.feedFrame(au.data, fed * 33_333L)
                fed++
            } else if (au.idr) {
                // the first IDR after start/frame loss/reset: SPS/PPS from the config if the frame itself does not have
                // them (after a reset the transcoder forgot them)
                val types = AnnexB.nalTypes(au.data)
                val payload = if (AnnexB.startsWithSps(au.data) && 8 in types) au.data else AnnexB.glue(cfg, au.data)
                out.gotIdr = true                        // before feedFrame: it may call onNeedAaKeyFrame itself
                t.feedFrame(payload, fed * 33_333L)
                fed++
                t.requestSyncFrame()
            } else {
                skippedP++
                continue                                 // an IDR in the AA dump about once a minute: step to it without delay, like the bridge over the socket
            }
            if (SystemClock.elapsedRealtime() - lastStats >= 5000) {
                AppLog.i("transcode_test: ${stats()}")
                lastStats = SystemClock.elapsedRealtime()
            }
            if (burst) {
                if (++inBurst >= BURST_FRAMES) {
                    inBurst = 0
                    Thread.sleep(BURST_PAUSE_MS)
                }
            } else {
                Thread.sleep(FRAME_MS)
            }
        }
        Thread.sleep(500)
        val totalMs = SystemClock.elapsedRealtime() - t0
        AppLog.i("transcode_test: ${stats()}")
        val frames = out.frames.get()
        AppLog.i(
            "transcode_test SUMMARY: AA input=$fed frames, encoder output=$frames frames (key ${out.keys.get()}), %.1f fps in %.1f s, ".format(Locale.ROOT, frames * 1000.0 / totalMs, totalMs / 1000.0) +
                "decoded=${t.totalDecoded.get()}, first output NALs (SPS+PPS joined with the first frame)=${out.firstNals}, errors=${out.errors}, encoder=${t.encoderName}"
        )
        active.set(false)
        watch.interrupt()
        resetter?.interrupt()
        try {
            watch.join(1000)
            resetter?.join(2000)
        } catch (_: InterruptedException) {
        }
        AppLog.i(
            "transcode_test SUMMARY2: input=$fed (P skipped until an IDR $skippedP), output=$frames, lost by the transcoder=$dropSum, IDR requests (onNeedAaKeyFrame)=${out.needKeys.get()}, " +
                "max gap between output frames=${out.maxGapMs} ms, episodes of silence>${SILENCE_MS / 1000} s=${silentEpisodes.get()}" +
                (if (silentEpisodes.get() > 0) " (!!!!!! max ${maxSilentMs.get() / 1000.0} s)" else "") + ", resets=${resets.get()}"
        )
        t.stop()
        synchronized(dump) { dump.close() }
        AppLog.i("transcode_test: encoder output written to ${File(dir, "enc-out.h264")}")
        Thread.sleep(THREAD_CHECK_DELAY_MS)
        val leaked = Thread.getAllStackTraces().keys
            .filter { it.isAlive && (it.name.startsWith("aa-trans-") || it.name.startsWith("aa-gl-relay")) }
            .map { it.name }
        if (leaked.isEmpty()) AppLog.i("transcode_test: the aa-trans-*/aa-gl-relay threads have finished")
        else AppLog.i("transcode_test: !!!!!! threads have not finished: ${leaked.joinToString(", ")}")
        ph?.let { AppLog.i("transcode_test: the placeholder drew ${it.framesRendered} frames"); it.stop() }
    }
}
