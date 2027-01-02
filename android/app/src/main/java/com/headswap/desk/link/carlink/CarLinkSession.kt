package com.headswap.desk.link.carlink

import android.graphics.Bitmap
import android.os.SystemClock
import carlife.phone.video.AnnexB
import carlinkpro.Step
import carlinkpro.sdk.Audio
import carlinkpro.sdk.Endpoint
import carlinkpro.sdk.Event
import carlinkpro.sdk.Listener
import carlinkpro.sdk.Output
import carlinkpro.sdk.Phase
import carlinkpro.sdk.ProjectionSession
import carlinkpro.sdk.Reason
import carlinkpro.sdk.Touch
import com.headswap.desk.AppLog
import com.headswap.desk.CarLifeState
import com.headswap.desk.VideoSource
import com.headswap.desk.aa.AaBridgeCore
import com.headswap.desk.aa.AaTranscoder
import com.headswap.desk.aa.BitratePolicy
import com.headswap.desk.aa.BitrateProfile
import com.headswap.desk.aa.CarlifeAudio
import com.headswap.desk.aa.CarlifeLink
import com.headswap.desk.aa.DesktopFrameRatePolicy
import com.headswap.desk.aa.DesktopGeometryPolicy
import com.headswap.desk.aa.DesktopVideoQuality
import com.headswap.desk.aa.IdrThrottle
import com.headswap.desk.aa.NativeDesktopGeometry
import com.headswap.desk.aa.ThermalLevel
import com.headswap.desk.aa.ThermalSource
import com.headswap.desk.aa.ThermalThrottle
import com.headswap.desk.link.CarMicrophone
import com.headswap.desk.aa.TranscodeOutput
import com.headswap.desk.aa.VideoGeometry
import com.headswap.desk.aa.VideoQueueLimit
import com.headswap.desk.aa.VideoTranscoder
import com.headswap.desk.dex.DesktopAudioOutputLease
import com.headswap.desk.dex.DesktopConnectionState
import com.headswap.desk.dex.DesktopVideoDelivery
import com.headswap.desk.diag.ConnectionRecord
import com.headswap.desk.diag.ConnectionRecord.Stage
import com.headswap.desk.link.HeadUnitSession
import com.headswap.desk.Ch
import com.headswap.desk.Msg
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One connection to a CarLink (ICCOA) head unit. The library pairs and negotiates; this class puts NewEra's desktop on
 * the agreed stream. To [AaBridgeCore] it is the same kind of link as a CarLife session, so the desktop, its encoder,
 * audio capture, touch and recovery are shared and CarLife's own code path is not involved.
 *
 * A session carries exactly one stream and is never retried on its own after a loss: BridgeService decides about that and
 * keeps the desktop warm meanwhile. Only the start over a cable is repeated, see [startsOver].
 *
 * Threads: library callbacks only hand work to [sched]; [writer] is the only thread that writes to the head unit.
 */
internal class CarLinkSession(
    override val transportKind: String,
    private val label: String,
    private val endpoint: Endpoint,
    private val bridge: AaBridgeCore,
    private val densityFor: (VideoGeometry) -> Int,
    private val bitrateCeilingBps: Int,
    private val onPicture: () -> Unit = {},
    private val thermal: ThermalSource = ThermalSource.NONE,
    private val brandArtwork: Bitmap? = null,
    /** Off in unit tests only: drawing the placeholder needs Android's graphics. */
    private val drawPlaceholder: Boolean = true,
    private val onDesktopOutputLost: (owner: HeadUnitSession, hadPicture: Boolean) -> Unit = { _, _ -> },
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
    private val onClosed: (reason: String) -> Unit,
) : HeadUnitSession, com.headswap.desk.link.LivePicture.Target, CarlifeLink, Listener, VideoSource.Listener {

    private val closed = AtomicBoolean()
    private val t0 = clockMs()
    private val sched: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "carlink-sched").also { it.isDaemon = true } }
    private val queue = CarLinkSendQueue(clockMs)
    private val outputLease = DesktopAudioOutputLease(t0)
    private val delivery = DesktopVideoDelivery()
    private val progress = CarLinkVideoProgress()
    private val touches = CarLinkTouchMapper()

    @Volatile private var session: ProjectionSession? = null
    @Volatile private var port: CarLinkPort? = null
    @Volatile private var geometry: NativeDesktopGeometry? = null
    @Volatile private var audioFailed = false
    @Volatile private var heard = false

    private var pictureReported = false // writer thread only
    private var startsOver = 0 // library thread only

    /** Set before [onClosed] when the connection ended by itself. */
    @Volatile var end: CarLinkEnd? = null
        private set
    @Volatile override var connectionRecord: ConnectionRecord? = null
        private set

    private val profile = if (transportKind == CarLinkKind.WIFI) BitrateProfile.WIFI else BitrateProfile.USB
    private var chosenBps = bitrateCeilingBps // Later on [sched] only.
    @Volatile private var bitratePolicy: BitratePolicy = DesktopVideoQuality.bitratePolicy(profile, bitrateCeilingBps)
    private val frameRate = DesktopFrameRatePolicy()
    private val throttle = ThermalThrottle()

    // The placeholder (NewEra picture with a status line) until the desktop's first key frame replaces it.
    private val videoLock = Any()
    private val sourceLock = Any()
    @Volatile private var source: VideoSource? = null
    private var placeholderCsd: ByteArray? = null
    private var placeholderNeedsKey = true
    private val placeholderIdr = IdrThrottle()
    @Volatile private var acceptPlaceholder = true
    @Volatile private var bannerText: String? = null

    @Volatile private var framesSent = 0L
    @Volatile private var audioSent = 0L
    private var statsAt = 0L
    private var statsFrames = 0L
    private var headroom = Float.NaN
    private var headroomAt = t0 - HEADROOM_MS

    private val writer = Thread({ com.headswap.desk.rankLikeTheScreen(); writeLoop() }, "carlink-writer").also { it.isDaemon = true }

    override val outputConnected: Boolean get() = !closed.get() && port?.active == true
    override val acceptsAudio: Boolean get() = !audioFailed && port?.audio.let { it != null && it != Audio.NONE }
    override fun isWritingOutput(): Boolean = !closed.get() && outputLease.canCapture(clockMs())
    override fun healthyDesktopForIdleTimer(): Boolean = !closed.get() && delivery.hasPicture() && isWritingOutput()
    override fun hasFreshDesktopVideo(): Boolean = !closed.get() && delivery.isFlowing(clockMs())

    /** The size is settled before the first picture, see [CarLinkPictureSize]. Another one counts from the next connection. */
    override val takesSize: Boolean get() = false
    override fun takeSize(selection: com.headswap.desk.aa.DesktopVideoSelection) = Unit
    override fun takeQuality(bps: Int) {
        try {
            sched.execute {
                chosenBps = DesktopVideoQuality.ceiling(bps, profile, steady = false)
                if (!closed.get() && bitratePolicy.choose(minOf(chosenBps, port?.bitrate ?: Int.MAX_VALUE))) applyVideo()
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { /* the session is already closing */ }
    }

    override fun start() {
        com.headswap.desk.link.LivePicture.attach(this)
        DesktopConnectionState.attach(delivery)
        bridge.attach(this)
        CarLifeState.videoMode = null
        AppLog.i("CARLINK session start transport=$transportKind ($label)")
        report("Connecting to the head unit…")
        writer.start()
        sched.scheduleWithFixedDelay(::adaptVideo, 1000, 100, TimeUnit.MILLISECONDS)
        sched.scheduleWithFixedDelay(::tick, 1, 1, TimeUnit.SECONDS)
        connect()
    }

    private fun connect() {
        // Assigned before start: the first callback may already need it to close the session.
        val created = ProjectionSession(endpoint, this, retries = 0)
        session = created
        if (closed.get()) created.close() else created.start()
    }

    private fun report(status: String) { CarLifeState.status = "CarLink: $status" }

    override fun close(reason: String) = close(reason, null)

    private fun close(reason: String, cause: Reason?) {
        if (!closed.compareAndSet(false, true)) return
        com.headswap.desk.link.LivePicture.detach(this)
        val video = progress.snapshot()
        val elapsedMs = (clockMs() - t0).coerceAtLeast(0L)
        val lost = cause == Reason.LOST || cause == Reason.TIMEOUT
        val stage = when {
            video.hasPicture -> Stage.STREAMING
            port != null -> Stage.WAITING_FOR_DESKTOP
            heard -> Stage.NEGOTIATING
            else -> Stage.CONNECTING
        }
        connectionRecord = ConnectionRecord(System.currentTimeMillis(), (elapsedMs / 1000).toInt(),
            heard = stage != Stage.CONNECTING, picture = video.hasPicture, lost = lost, air = isAir,
            protocol = ConnectionRecord.Protocol.CARLINK, stage = stage, endReason = cause?.name)
        end = cause?.let { CarLinkEnd(it, reason, steady = video.steady) }
        // As for CarLife: tell the player before the audio route falls back to the phone speaker.
        if (lost) onDesktopOutputLost(this, video.hasPicture)
        outputLease.close()
        delivery.close()
        DesktopConnectionState.detach(delivery)
        queue.close()
        session?.close()
        CarMicrophone.withdraw(microphone)
        bridge.onCarlifeClosed(this)
        sched.shutdownNow()
        stopPlaceholder()
        AppLog.i("CARLINK session closed ($reason) after ${elapsedMs / 1000} s: frames=$framesSent " +
            "audioPackets=$audioSent overflows=${queue.overflows} audioDropped=${queue.audioDropped}")
        report(reason)
        onClosed(reason)
    }

    // ---------------- callbacks of the library (its I/O threads: return promptly) ----------------

    private fun later(block: () -> Unit) {
        try {
            sched.execute {
                try { if (!closed.get()) block() }
                catch (e: Exception) {
                    AppLog.e("CARLINK session", e)
                    close("The CarLink session failed (${e.javaClass.simpleName})", Reason.ERROR)
                }
            }
        } catch (_: RejectedExecutionException) { /* already closing */ }
    }

    override fun onEvent(event: Event) {
        AppLog.i("CARLINK ${event.phase} ${event.reason ?: ""} +${event.elapsedMs} ms")
        when (event.phase) {
            Phase.NEGOTIATING -> {
                heard = true
                later { report("Paired. Preparing the picture…") }
            }
            Phase.CONNECTED -> {
                heard = true
                later { report("Connected. Preparing the picture…") }
            }
            Phase.CLOSED -> {
                val reason = event.reason ?: Reason.ERROR
                if (!startsOver(reason)) close(CarLinkText.end(reason, event.step, isAir), reason)
            }
            else -> Unit
        }
    }

    override fun onStep(step: Step) {
        when (step) {
            Step.BLUETOOTH -> later { report("Meeting the head unit over Bluetooth…") }
            Step.NETWORK -> later { report("Joining the head unit's Wi-Fi…") }
            Step.PAIRING -> if (isAir) later { report("Pairing…") }
            Step.PICTURE, Step.RUNNING -> Unit
        }
    }

    private val microphone = object : CarMicrophone.Line {
        override fun open() = session?.microphone(true) ?: false
        override fun close() { session?.microphone(false) }
    }

    /** The library wipes the packet as soon as this returns. */
    override fun onMicrophone(pcm: ByteArray) { CarMicrophone.heard(microphone, pcm.copyOf()) }

    override fun onNote(text: String) = AppLog.i("CARLINK $text", false)

    /**
     * The cable stays in when a connection breaks, and the head unit may still have a touch or a heartbeat for the old
     * one on it. The library takes that for a head unit it doesn't know. Each start takes such rests off the cable.
     */
    private fun startsOver(reason: Reason): Boolean {
        if (reason != Reason.INVALID || isAir || heard || closed.get() || startsOver >= MAX_STARTS_OVER) return false
        startsOver++
        AppLog.i("CARLINK something older was still on the cable, starting over ($startsOver/$MAX_STARTS_OVER)")
        return try {
            sched.schedule({ if (!closed.get()) connect() }, START_OVER_MS, TimeUnit.MILLISECONDS)
            true
        } catch (_: RejectedExecutionException) { false }
    }

    override fun onStream(output: Output) = later { begin(SdkCarLinkPort(output)) }

    override fun onKeyFrameRequest() = later {
        bridge.onCarlifeKeyFrameRequest()
        synchronized(sourceLock) { source }?.requestKeyFrame()
    }

    override fun onTouch(touch: Touch) {
        val target = geometry ?: return
        val finger = touches.map(touch, target.outW, target.outH) ?: return
        if (!closed.get()) bridge.onCarlifeTouch(finger.action, finger.x, finger.y, finger.x2, finger.y2)
    }

    override fun onKey(code: Int, action: Int?, modifiers: Int) {
        if (!closed.get() && CarLinkKeys.accept(code, action)) bridge.peer?.sendKey(code)
    }

    /** Runs on [sched]; tests hand in their own port. */
    internal fun begin(next: CarLinkPort) {
        if (closed.get() || port != null || !next.active) return
        heard = true
        AppLog.i("CARLINK stream ${next.width}x${next.height} fps=${next.fps} bitrate=${next.bitrate} audio=${next.audio}")
        if (!DesktopGeometryPolicy.accepts(next.width, next.height)) {
            close("The head unit asked for ${next.width} × ${next.height}, which the desktop doesn't support", Reason.INVALID)
            return
        }
        val mode = NativeDesktopGeometry(next.width, next.height)
        val density = densityFor(mode)
        bridge.configureDesktopVideo(this, mode, density)
        CarLifeState.videoMode = mode
        bitratePolicy = DesktopVideoQuality.bitratePolicy(profile, minOf(chosenBps, next.bitrate))
        capBitrateForHeat()
        frameRate.reset(next.fps)
        geometry = mode
        port = next
        delivery.start(clockMs())
        report("Connected. Starting the desktop…")
        bridge.onCarlifeStart()
        CarMicrophone.offer(microphone)
        if (bannerText != null) startPlaceholder()
    }

    // ---------------- writer ----------------

    private fun writeLoop() {
        var config: ByteArray? = null
        var configured = false
        var aac: CarLinkAac? = null
        try {
            while (true) {
                val packet = queue.take() ?: break
                val started = System.nanoTime()
                val target = port
                var videoBytesSent = 0
                try {
                    if (target != null && target.active) {
                        if (packet.video) {
                            val parts = CarLinkH264.split(packet.bytes)
                            if (parts.config.isNotEmpty() && !parts.config.contentEquals(config)) {
                                config = parts.config
                                configured = false
                            }
                            if (!configured && config != null) configured = target.configure(config)
                            if (configured && parts.frame.isNotEmpty() && target.video(parts.frame, packet.ptsUs, packet.key)) {
                                videoBytesSent = parts.frame.size
                                framesSent++
                            }
                        } else if (!audioFailed) {
                            if (target.audio == Audio.AAC_ADTS) {
                                val encoder = aac ?: CarLinkAac { bytes, pts -> if (target.audio(bytes, pts)) audioSent++ }.also { aac = it }
                                encoder.write(packet.bytes, packet.ptsUs)
                            } else if (target.audio(packet.bytes, packet.ptsUs)) audioSent++
                        }
                    }
                } catch (e: Exception) {
                    if (!closed.get() && target?.active == true) {
                        AppLog.e("CARLINK ${if (packet.video) "video" else "audio"} write", e)
                        // Without audio the drive goes on, and the sound returns to the phone.
                        if (packet.video) later { close("Couldn't send video to the head unit", Reason.LOST) } else audioFailed = true
                    }
                } finally { queue.written(packet, System.nanoTime() - started, videoBytesSent) }
                if (videoBytesSent > 0 && !closed.get()) {
                    val now = clockMs()
                    outputLease.writeCompleted(now)
                    progress.writeCompleted(now, packet.placeholder)
                    // The waiting picture is no desktop: until the next real frame there is none on the car screen.
                    if (packet.placeholder) delivery.start(now)
                    else delivery.writeCompleted(Ch.VIDEO, Msg.VIDEO_DATA, videoBytesSent, now)
                    if (!pictureReported) {
                        pictureReported = true
                        onPicture()
                    }
                }
            }
        } catch (_: InterruptedException) {
        } finally { runCatching { aac?.close() } }
    }

    // ---------------- link of the desktop core ----------------

    private fun writable() = !closed.get() && port?.active == true

    override fun sendVideo(payload: ByteArray): Boolean = sendVideoAt(payload, null)

    override fun sendVideoAt(payload: ByteArray, presentationUs: Long?): Boolean = synchronized(videoLock) {
        writable() && queue.offerVideo(payload, presentationUs ?: nowUs(), AnnexB.isKeyFrame(payload))
    }

    /** The desktop's first key frame: after it no placeholder frame may follow, or the picture would break up. */
    override fun sendVideoTakeoverAt(payload: ByteArray, presentationUs: Long?): Boolean = synchronized(videoLock) {
        if (!sendVideoAt(payload, presentationUs)) return false
        acceptPlaceholder = false
        true
    }

    override fun sendVideoTakeover(payload: ByteArray): Boolean = sendVideoTakeoverAt(payload, null)

    override val isAir: Boolean get() = transportKind == CarLinkKind.WIFI

    /** CarLink has one audio stream and no start or stop messages; only PCM is passed on. */
    override fun sendAudio(channel: Int, type: Int, payload: ByteArray): Boolean = when {
        channel != CarlifeAudio.CH_MEDIA || !writable() || !acceptsAudio -> false
        type == CarlifeAudio.MEDIA_DATA -> queue.offerAudio(payload, nowUs())
        else -> true
    }

    override fun sendAudioAt(channel: Int, type: Int, payload: ByteArray, capturedAtUs: Long): Boolean =
        if (channel == CarlifeAudio.CH_MEDIA && type == CarlifeAudio.MEDIA_DATA)
            writable() && acceptsAudio && queue.offerAudio(payload, capturedAtUs)
        else sendAudio(channel, type, payload)

    override fun dropQueuedMedia(): Int = queue.dropQueuedAudio()

    override fun sendModuleStatus(module: Int, status: Int): Boolean = false

    override fun createSurfaceEncoder(out: TranscodeOutput): VideoTranscoder? {
        val target = port ?: return null
        val mode = geometry ?: return null
        return try {
            AaTranscoder(mode.outW, mode.outH, effectiveFps(), bitratePolicy.current, out, { AppLog.i(it, false) },
                directSurface = true, capabilityFps = target.fps).also { it.start() }
        } catch (e: Exception) {
            AppLog.e("CARLINK desktop encoder", e)
            null
        }
    }

    override fun videoStats() = queue.videoStats()

    // ---------------- placeholder ----------------

    override fun showPlaceholder(text: String) {
        bannerText = text
        synchronized(videoLock) {
            acceptPlaceholder = true
            placeholderNeedsKey = true
        }
        if (port != null && !closed.get()) later(::startPlaceholder)
    }

    /** Runs on [sched]. */
    private fun startPlaceholder() {
        if (!drawPlaceholder) return
        val text = bannerText ?: return
        val mode = geometry ?: return
        val target = port ?: return
        synchronized(sourceLock) {
            source?.let { it.banner = text; it.requestKeyFrame(); return }
            val created = VideoSource(mode.outW, mode.outH, minOf(target.fps, 30), bitratePolicy.current, this, brandArtwork = brandArtwork)
            created.banner = text
            try {
                created.start()
                source = created
            } catch (e: Exception) {
                AppLog.e("CARLINK placeholder encoder", e)
                created.stop()
            }
        }
        // hidePlaceholder may have run while the encoder was starting.
        if (bannerText == null || closed.get()) stopPlaceholder()
    }

    override fun placeholderSnapshot(): Bitmap? = runCatching { synchronized(sourceLock) { source }?.snapshot() }.getOrNull()

    override fun hidePlaceholder() {
        synchronized(videoLock) { acceptPlaceholder = false }
        bannerText = null
        report("Connected")
        stopPlaceholder()
    }

    private fun stopPlaceholder() {
        val old = synchronized(sourceLock) { source.also { source = null } } ?: return
        Thread({ old.stop() }, "carlink-placeholder-stop").start()
    }

    override fun onConfig(csd: ByteArray) { synchronized(videoLock) { placeholderCsd = csd } }

    override fun onFrame(data: ByteArray, key: Boolean): Unit = synchronized(videoLock) {
        if (!acceptPlaceholder || !writable() || (!key && placeholderNeedsKey)) return
        val csd = placeholderCsd
        val payload = if (key && csd != null && !AnnexB.startsWithSps(data)) AnnexB.glue(csd, data) else data
        if (queue.offerVideo(payload, nowUs(), key, placeholder = true)) {
            if (key) placeholderNeedsKey = false
        } else {
            placeholderNeedsKey = true
            if (placeholderIdr.tryRequest(clockMs())) source?.requestKeyFrame()
        }
    }

    override fun onError(msg: String, t: Throwable?) = AppLog.e("CARLINK $msg", t)

    // ---------------- quality ----------------

    private fun effectiveFps(): Int = throttle.capFps(minOf(port?.fps ?: 30, frameRate.current))

    private fun capBitrateForHeat() = bitratePolicy.setThermalCap(
        if (throttle.level == ThermalLevel.NORMAL) Int.MAX_VALUE else throttle.capBitrate(bitratePolicy.ceilingBps))

    private fun applyVideo() { bridge.applyVideoTuning(this, bitrate = { bitratePolicy.current }, fps = ::effectiveFps) }

    private fun adaptVideo() {
        try {
            val target = port ?: return
            if (closed.get() || !bridge.isTranscoding) return
            val now = clockMs()
            val sinceOverflow = queue.lastOverflowMs?.let { now - it } ?: -1L
            val backlog = VideoQueueLimit.policyBacklogMs(queue.backlogMs(), sinceOverflow)
            val fps = frameRate.update(now, backlog, throttle.capFps(target.fps), sinceOverflow in 0..200, bridge.takePictureAgeMs())
            val bitrate = bitratePolicy.update(now, backlog, queue.drainBytesPerSec)
            if (fps == null && bitrate == null) return
            applyVideo()
            AppLog.i("CARLINK video tuned: fps=${effectiveFps()} bitrate=${bitratePolicy.current} backlog=${backlog.toInt()} ms", false)
        } catch (e: Exception) { AppLog.e("CARLINK video tuning", e) }
    }

    private fun tick() {
        try {
            if (closed.get()) return
            bridge.tick()
            val now = clockMs()
            // Android answers NaN when asked for the forecast too often.
            if (now - headroomAt >= HEADROOM_MS) { headroomAt = now; headroom = thermal.headroom() }
            val level = throttle.update(now, thermal.status(), headroom)
            if (level != null) {
                capBitrateForHeat()
                applyVideo()
                AppLog.i("CARLINK phone temperature level ${level.name}: fps=${effectiveFps()} bitrate=${bitratePolicy.current}")
            }
            if (now - statsAt < STATS_MS || port == null) return
            AppLog.i("CARLINK frames=$framesSent (+${framesSent - statsFrames}) audioPackets=$audioSent queued=${queue.videoFrames} " +
                "backlog=${queue.backlogMs()} ms overflows=${queue.overflows} audioDropped=${queue.audioDropped}", false)
            statsAt = now
            statsFrames = framesSent
        } catch (e: Exception) { AppLog.e("CARLINK tick", e) }
    }

    private fun nowUs() = System.nanoTime() / 1000

    private companion object {
        const val STATS_MS = 10_000L
        const val HEADROOM_MS = 10_000L
        const val MAX_STARTS_OVER = 3
        const val START_OVER_MS = 200L
    }
}
