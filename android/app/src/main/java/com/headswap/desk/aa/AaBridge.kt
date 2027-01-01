package com.headswap.desk.aa

import carlife.phone.protocol.*

import carlife.phone.video.AnnexB
import carlife.phone.protocol.Hex
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** What the bridge requires from the CarLife side (implemented by CarLifeSession). */
interface CarlifeLink {
    /** One CarLife video message (0x20001, Annex-B). false = not accepted (queue full, session closed). */
    fun sendVideo(payload: ByteArray): Boolean

    /**
     * The first IDR from AA instead of the placeholder: send it and stop the placeholder frames atomically. Otherwise a
     * placeholder P-frame slipping in between sendVideo and hidePlaceholder lands on the AA IDR and the HU draws
     * stripes until the next IDR. The placeholder must still be stopped through hidePlaceholder.
     */
    fun sendVideoTakeover(payload: ByteArray): Boolean = sendVideo(payload)
    fun sendVideoAt(payload: ByteArray, presentationUs: Long?): Boolean = sendVideo(payload)
    fun sendVideoTakeoverAt(payload: ByteArray, presentationUs: Long?): Boolean = sendVideoTakeover(payload)

    /** Link over the air (6 TCP sockets), not USB / tcp-debug. */
    val isAir: Boolean get() = false

    /** Whether later key frames must carry SPS/PPS too: a decoder that was reset cannot start without them. */
    val repeatAvcParameterSets: Boolean get() = false

    /** The current placeholder frame (null = none): transcoding starts its fade into the AA picture from it. */
    fun placeholderSnapshot(): android.graphics.Bitmap? = null

    /**
     * Show a placeholder with text on the HU (encoded by VideoSource); may be called before CarLife START - it is
     * remembered.
     */
    fun showPlaceholder(text: String)

    /** Stop the placeholder: from now on video comes from AA (sendVideo). */
    fun hidePlaceholder()

    /** CarLife audio message: channel 3 MEDIA / 4 TTS, type (INIT/DATA/STOP), body. false = dropped. */
    fun sendAudio(channel: Int, type: Int, payload: ByteArray): Boolean

    /** Monotonic capture PTS, used by native desktop PCM. Legacy sinks retain their protocol behavior. */
    fun sendAudioAt(channel: Int, type: Int, payload: ByteArray, capturedAtUs: Long): Boolean =
        sendAudio(channel, type, payload)

    /**
     * MODULE_STATUS for one CarLife module (CarlifeAudio.MODULE_NAVI / MODULE_MUSIC / ...), like Baidu
     * ModuleStatusManage. false = not sent.
     */
    fun sendModuleStatus(module: Int, status: Int): Boolean

    /**
     * Create and start the transcoder (AA H.264 -> decoder -> encoder). null = MediaCodec did not come up, run
     * passthrough.
     */
    fun createTranscoder(out: TranscodeOutput): VideoTranscoder? = null

    /** Native desktop surface -> GL pacing -> the same CarLife encoder, without an input decoder. */
    fun createSurfaceEncoder(out: TranscodeOutput): VideoTranscoder? = null

    /**
     * Ask the HU to start (true) / end (false) microphone recording, like Baidu MD (VrManager): CMD
     * MIC_RECORD_RECOG_START / MIC_RECORD_END (+ MODULE_STATUS VR). The data arrives in AaBridgeCore.onCarlifeMicData.
     * false = the message was not sent (session closed).
     */
    fun requestMicRecord(start: Boolean): Boolean = false

    /**
     * An encoder keyframe (size in bytes) went to CarLife; called only on HUs with an IDR size limit (VW ID, h196;
     * Mobis CCNC, h242).
     */
    fun onEncodedKeyFrame(size: Int) {}

    /** Video queue state (drain, backlog, length) for the bridge statistics; null = no data. */
    fun videoStats(): LinkVideoStats? = null

    /**
     * CMD MEDIA_INFO (0x10035); the implementation re-encodes the cover (PNG from AA) without holding up the caller.
     * false = not sent.
     */
    fun sendMediaInfo(info: CarlifeMediaInfo): Boolean = false

    /** CMD MEDIA_PROGRESS_BAR (0x10036). */
    fun sendMediaProgress(progressBar: Int): Boolean = false

    /** CMD NAVI_NEXT_TURN_INFO (0x10030); field 6 (icon / time) per the implementation's setting. */
    fun sendNaviTurn(info: NaviTurnInfo): Boolean = false

    /** CMD GO_TO_DESKTOP (0x10021): the HU goes to its own desktop (the "Exit" tile in AA). */
    fun goToDesktop() {}

    /**
     * Drop MEDIA_DATA not yet written from the transport queue (INIT/PAUSE/STOP, video, TTS and commands stay); returns
     * how many were dropped.
     */
    fun dropQueuedMedia(): Int = 0
}

/** A link to a dead CarLife session (USB broken): drops everything. */
private object NoLink : CarlifeLink {
    override fun sendVideo(payload: ByteArray) = false
    override fun showPlaceholder(text: String) {}
    override fun hidePlaceholder() {}
    override fun sendAudio(channel: Int, type: Int, payload: ByteArray) = false
    override fun sendModuleStatus(module: Int, status: Int) = false
    override fun goToDesktop() {}
}

/** Phone call: IDLE - none, RINGING - incoming is ringing, ACTIVE - in a call (AudioManager MODE_IN_CALL). */
enum class PhoneCall { IDLE, RINGING, ACTIVE }

/**
 * AA -> CarLife bridge logic without Android and sockets: receiving video from AA as AaVideoSink, the rules of the
 * first CarLife message (SPS+PPS+IDR in one), placeholder/AA switching, touch mapping, keyframe requests.
 */
class AaBridgeCore(
    private val log: (String, Boolean) -> Unit,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val clockUs: () -> Long = { System.nanoTime() / 1_000 },
    micSchedule: ((Long, Runnable) -> MicTimerHandle)? = null,
    audioSchedule: ((Long, Runnable) -> MicTimerHandle)? = null,
    private val connectingText: String = TEXT_CONNECTING,
    private val waitingText: String = TEXT_WAIT_FRAME,
    private val disconnectedText: String = TEXT_AA_LOST,
) : AaVideoSink, AaAudioSink, AaMicSink, AaMetaSink, TranscodeOutput, RefPictureSink {
    enum class Source { PLACEHOLDER, AA }

    @Volatile var peer: AaPeer? = null
        set(v) {
            synchronized(touchLock) {
                if (field !== v) {
                    cancelTouch()                  // the old receiver must not be left with a finger down
                    field = v
                }
            }
            v?.sendNightMode(huTheme == THEME_DARK)
        }
    @Volatile private var link: CarlifeLink = NoLink

    /** The last CHANGE_MD_THEME from the HU (0 light, 1 dark, 2 auto); light until then. */
    @Volatile var huTheme: Int = THEME_LIGHT
        private set

    @Volatile private var carlifeStarted = false
    private var aaConfig: ByteArray? = null
    private var aaVideoSeen = false
    private var gotIdr = false
    private var active = Source.PLACEHOLDER
    private var placeholderText = connectingText
    private var waitSince = 0L
    private var lastKeyframeRequest = NEVER
    private var lastIdrSentMs = NEVER              // when the last passthrough IDR went to CarLife (h295)
    private var h295TouchAt = NEVER                // when a touch requested the keyframe cycle; NEVER = not waiting for an IDR after a touch
    private var h295LastTrigger = NEVER
    private var h295LastTouchAt = NEVER            // the last touch from the HU, any action

    var dropped = 0L
        private set
    var sent = 0L
        private set
    var idrSent = 0L
        private set
    var keyframeRequests = 0
        private set
    private var dropLogged = 0L
    private var touchDown = false

    // --- video: transcoding (the app default) or passthrough ---
    /** Bridge video mode: true = AA -> decoder -> encoder (frames repeat on static content), false = H.264 as is. */
    @Volatile var transcodeEnabled = false

    /**
     * Video resolution taken once when the host is created (passthrough already accounted for): AA (SDR) is built with
     * it, and the CarLife session (INIT_DONE, encoder) and touch mapping use the same one. Prefs are not read from
     * here.
     */
    @Volatile var videoMode: VideoGeometry = VideoMode.DEFAULT
        set(value) = synchronized(touchLock) {
            if (field != value) {
                cancelTouch()                      // a gesture cannot continue in other coordinates
                field = value
            }
        }

    /**
     * Manual AA UI DPI, taken together with videoMode (AaDensity.AUTO = the mode's density). SDR only, does not affect
     * crop or touch.
     */
    @Volatile var densityOverride: Int = AaDensity.AUTO

    /** Desktop sources handle CarLife HOME themselves; AA leaves that key to the head unit. */
    @Volatile var mapHomeKey: Boolean = false

    /** Desktop input accepts explicit CANCEL and releases contacts when CarLife disconnects. */
    @Volatile var desktopInputEnabled: Boolean = false

    /** Desktop source bitrate exceeds CarLife's limit, so encoder failure must never bypass it. */
    @Volatile var desktopVideoError: String? = null
        private set

    @Volatile var desktopSurfaceEnabled: Boolean = false
        private set
    private var desktopSurfaceListener: DesktopSurfaceListener? = null
    private var desktopSurfaceExecutor: ExecutorService? = null
    private var desktopSurfaceSequence = 0L
    private var desktopSurfaceGeneration = 0L
    private var desktopSurfaceReady = false
    private var desktopSurfaceFirstFrame = false
    private var firstFrameWaitSince = 0L
    private var desktopSurfaceCsdVerified = false
    private var desktopSurfaceCreating = false
    private var desktopSurfaceStopped = false
    private var desktopSurfaceStopComplete = false
    private val desktopSurfaceStopCallbacks = ArrayList<() -> Unit>()
    private data class RetiredSurfaceEncoder(val encoder: VideoTranscoder, val listener: DesktopSurfaceListener?)
    private val retiredSurfaceEncoders = LinkedHashMap<Long, RetiredSurfaceEncoder>()
    private val closedSurfaceProducers = HashSet<Long>()

    /** Register before CarLife START. The source receives a new lease after every USB reconnect. */
    @Synchronized
    fun enableDesktopSurface(listener: DesktopSurfaceListener) {
        check(!desktopSurfaceStopped) { "Desktop surface source was already stopped" }
        check(desktopSurfaceListener == null || desktopSurfaceListener === listener) { "Desktop surface source is already registered" }
        check(transcoder == null || desktopSurfaceEnabled) { "Compressed source encoder is already active" }
        desktopSurfaceListener = listener
        desktopSurfaceEnabled = true
        desktopInputEnabled = true
        transcodeEnabled = true
        if (carlifeStarted) startTranscoder()
    }

    /** Call only after the source has created and verified its own native desktop display. */
    @Synchronized
    fun desktopSurfaceReady(generation: Long): Boolean {
        if (!desktopSurfaceEnabled || desktopSurfaceStopped || generation != desktopSurfaceGeneration ||
            generation == 0L || transcoder == null || !carlifeStarted || desktopVideoError != null) return false
        desktopSurfaceReady = true
        firstFrameWaitSince = clockMs()
        aaVideoSeen = true
        gotIdr = true // No compressed source IDR exists in this mode.
        outputEnabled = !carlifePaused
        outGotIdr = false
        waitSince = 0L
        transcoder?.requestSyncFrame()
        return true
    }

    /**
     * The desktop's display is ready, the HU wants a picture and none has come. The time under VIDEO_ENCODER_PAUSE
     * (camera, the HU's own screen) does not count: no frame can go out then.
     */
    @Synchronized
    fun desktopFirstFrameOverdue(): Boolean = desktopSurfaceReady && !desktopSurfaceFirstFrame && carlifeStarted &&
        !carlifePaused && clockMs() - firstFrameWaitSince > FIRST_FRAME_LIMIT_MS

    @Synchronized
    fun desktopSurfaceFailed(generation: Long, message: String) {
        if (generation != 0L && generation == desktopSurfaceGeneration && !desktopSurfaceStopped) stopDesktopVideo(message)
    }

    /** Callback runs after source closure and encoder disposal, outside the bridge monitor. */
    @Synchronized
    fun stopDesktopSurface(onDone: () -> Unit) {
        if (desktopSurfaceStopComplete) {
            Thread(onDone, "dex-surface-stopped").start()
            return
        }
        desktopSurfaceStopCallbacks.add(onDone)
        if (desktopSurfaceStopped) return
        desktopSurfaceStopped = true
        stopTranscoderAsync()
        desktopSurfaceWorker().execute { finishDesktopSurfaceStop() }
    }

    /** Keep the current CarLife handshake, but never reuse a producer/encoder generation.
     * The owner may call this only after its source stop callback has completed. */
    @Synchronized
    fun rearmDesktopSurfaceAfterStop(): Boolean {
        if (!desktopSurfaceEnabled || !desktopSurfaceStopped || !desktopSurfaceStopComplete ||
            desktopSurfaceCreating || transcoder != null || desktopSurfaceGeneration != 0L ||
            retiredSurfaceEncoders.isNotEmpty() || desktopSurfaceStopCallbacks.isNotEmpty() || link === NoLink) return false
        desktopSurfaceEnabled = false
        desktopSurfaceStopped = false
        desktopSurfaceStopComplete = false
        desktopSurfaceListener = null
        desktopSurfaceExecutor = null
        desktopVideoError = null
        closedSurfaceProducers.clear()
        // desktopSurfaceSequence deliberately survives: old codec/death callbacks stay stale.
        return true
    }

    /** Proof from the producer's Binder death recipient. Safe before, during, or after a failed close. */
    @Synchronized
    fun desktopSurfaceProducerClosed(generation: Long) {
        if (generation <= 0L || generation > desktopSurfaceSequence || desktopSurfaceStopComplete) return
        closedSurfaceProducers.add(generation)
        if (generation in retiredSurfaceEncoders) {
            desktopSurfaceWorker().execute { disposeRetiredSurfaceEncoder(generation) }
        }
    }

    /** Lifecycle-worker only. A failed source close never authorizes releasing its consumer surface. */
    private fun disposeRetiredSurfaceEncoder(generation: Long) {
        val retired = synchronized(this) {
            if (generation in closedSurfaceProducers) retiredSurfaceEncoders[generation] else null
        } ?: return
        try { retired.encoder.stop() } finally {
            synchronized(this) { retiredSurfaceEncoders.remove(generation); closedSurfaceProducers.remove(generation) }
            finishDesktopSurfaceStop()
        }
    }

    private fun finishDesktopSurfaceStop() {
        val (callbacks, worker) = synchronized(this) {
            if (!desktopSurfaceStopped || desktopSurfaceStopComplete || retiredSurfaceEncoders.isNotEmpty() || desktopSurfaceCreating) return
            desktopSurfaceStopComplete = true
            desktopSurfaceStopCallbacks.toList().also { desktopSurfaceStopCallbacks.clear() } to desktopSurfaceExecutor
        }
        // Capture/retire the old worker before callbacks can rearm the same live CarLife link.
        worker?.shutdown()
        callbacks.forEach { runCatching { it() } }
    }

    private fun desktopSurfaceWorker(): ExecutorService {
        return desktopSurfaceExecutor ?: Executors.newSingleThreadExecutor { task ->
            Thread(task, "dex-surface-lifecycle").also { it.isDaemon = true }
        }.also { desktopSurfaceExecutor = it }
    }

    /**
     * SDR went out with all margins on the right and bottom (h529, ui_config): the SPS crop cuts only right and bottom.
     * Taken together with videoMode.
     */
    @Volatile var marginsAtBottom = false

    /**
     * Own IDR in passthrough ([IdrSplice]): once every this many ms the HU gets a key frame built from the AA picture
     * decoded on the phone, without transcoding and without the VideoFocus cycle. 0 - off. Set by BridgeService at the
     * start of a CarLife session.
     */
    @Volatile var spliceMs = 0L

    /**
     * How many AA frames before the picture of the own IDR are not sent to the HU (in motion): the IDR takes the place
     * of drop + 1 AA frames, so the queue of an HU with a constant display rate gets shorter by drop frames. The
     * P-frame after the IDR references only its picture. Tests only: 0 - the IDR replaces a single AA frame, nothing is
     * dropped.
     */
    internal var spliceDrop = 1

    /** Reference picture decoder for the own IDR (MediaCodec, set by BridgeService); null - no splicing. */
    @Volatile var refDecoderFactory: ((RefPictureSink) -> RefPictureDecoder?)? = null
    private var transcoder: VideoTranscoder? = null
    private var encCsd: ByteArray? = null
    private var outGotIdr = false
    private var headersOnNextIdr = false
    private val idrThrottle = IdrThrottle()            // IDR requests when the CarLife queue overflows
    private var overflowIdrRequests = 0L
    private var lastStatsIdrRequests = 0L
    private var outputEnabled = false
    private var lastAaFrameAt = 0L
    private var lastStatsAt = 0L
    private var lastStatsSent = 0L
    private var lastStatsAaFrames = 0L
    private var aaFrames = 0L
    private var encDropped = 0L
    val isTranscoding: Boolean @Synchronized get() = transcoder != null

    // --- AA audio -> CarLife ---
    /** The "Audio over USB" UI switch. */
    @Volatile var usbAudioEnabled = true
        @Synchronized set(value) {
            if (field == value) return
            val before = audioViaUsb
            field = value
            if (before != audioViaUsb) onAudioRouteChanged()
        }

    /**
     * Whether to wait for the HU's FEATURE_CONFIG before connecting to AA (to decide whether to announce audio sinks).
     */
    @Volatile var expectFeatureConfig = false
    @Volatile var featureConfigSeen = false
    @Volatile private var btAudio = false
    @Volatile var huDesayG6S = false           // Desay G6S HU (Mazda CX-5): NAVI=1 mutes the factory radio, so no route-long NAVI is sent
        private set
    @Volatile var huHonda = false              // Honda (STATISTIC_INFO channel 2077xxxx/2083xxxx, empty HU_INFO): roadName on the cluster is cut by bytes and cells
        private set
    private var naviRaisedAt = NEVER          // Honda: when MODULE_STATUS NAVI=1 last went out
    private var naviShownSinceRaise = false   // Honda: a SHOW already happened after the last NAVI=1 (the 0->1 transition was "used up" by the cluster)
    @Volatile var huVwBt1420 = false           // VW BT 1420 (channel 20082138): over the air, without a heartbeat during PAUSE, it drops CarLife after ~1 min
    @Volatile private var huVwCns3Calls = false
    val huReportsCalls: Boolean get() = huVwCns2Delphi || huVwCns3Calls
    @Volatile var huVwCns2Delphi = false       // VW CNS2 Delphi 20082114 (h425): AA speech in a voice session is silent in TTS, so it goes to VR
    @Volatile var huIdleVideoHeartbeat = false // 20082114 (h425), Skoda CNS3 21290002 (h625): without video for 5-6 s it drops USB outside PAUSE too
    private var vrReply = false                // the assistant reply stream is open on the VR channel (VR_INIT sent)
    @Volatile var huVw20082120 = false        // VW (STATISTIC_INFO channel 20082120 h93, 20082122 h222): without a heartbeat it drops USB after 3.7-5.6 s of PAUSE
        private set
    @Volatile var huVw20082138 = false         // VW ID (channel 20082138 except "VW BT 1420"; ID.6 Crozz: 20082128 + "VW BT 9491"; ID. UNYX preset): an IDR > ~600 KiB drops USB with EIO
        private set
    @Volatile var huHyundaiCn7 = false         // Hyundai CN7 HU (product wp_cn7cpe_cn, h218): in the "Auto" mode music is 32 kHz with a 48→32 resample
        private set
    @Volatile var huPioneerRm56 = false        // Pioneer RM56E8B HU (Dongfeng DF6, h277): 4-5 Mbit/s drop USB with EIO within 25-30 s, it survives at ~1 Mbit/s and fps ≤ 15
        private set
    @Volatile var huHonda20772121 = false      // Honda Civic 11 (channel 20772121, h295): after the camera/menu the HU silently resets its decoder, passthrough waits for an IDR
        private set
    /** Limits of this head unit's video (frame and message sizes, bitrate); null = none are known. */
    @Volatile internal var huVideoLimits: HeadUnitVideoLimits? = null
        private set
    @Volatile var huToyotaDesay = false        // Toyota Desay G6SA (RAV4, bZ4X, Venza): after a call it sends MUSIC=1 and expects play
        private set
    @Volatile var huHondaVezel = false         // Honda Vezel (channel 20832125): the same after its radio
        private set
    @Volatile var huSemidriveX9 = false        // Honda CR-V 6, SEMIDRIVE X9 (channel 21580005): the cluster takes a new cover only from a repeated MEDIA_INFO, and a full-range picture pulses
        private set
    /** Hyundai CN7: its own sign of a call over Bluetooth, and when that call ended. */
    private var cn7Call = false
    private var cn7CallEndedAt = NEVER
    private val cn7CallTimer = AudioTimer()
    private val cn7HeadersTimer = AudioTimer()
    @Volatile var huMobisNx4c = false          // Hyundai Tucson NX4 (Mobis CCNC, channel 20022188, h242): everything as in Baidu (AOA writes, keepalive, MIC, 20 fps encoder)
        private set
    /** What the person decided about their cars; [BridgeService] sets it for every session. */
    @Volatile var carChoices = CarChoices()
        set(value) { field = value; car = value.of(null).inUse(null) }
    /** The car whose settings count: chosen, or the one known for the channel of STATISTIC_INFO. */
    @Volatile var car: CarPreset? = null
        private set
    @Volatile var huKia20032131 = false        // Kia Seltos (channel 20032131, h672): the wheel's handset button is LAUNCH_MODE_PHONE, and after R it waits for a key frame
        private set
    private var lastLaunchPhoneMs = NEVER
    private var huGear = -1
    @Volatile var carVolume = CarVolume()
    @Volatile var phoneVolume: (Int) -> Unit = {}
    private val volumeByTouch get() = desktopInputEnabled && (huHondaVezel || car == CarPreset.HONDA_VEZEL_2022)
    private val volumeSwipe = VolumeSwipe(
        onCancel = {
            log("BRIDGE touch: two fingers at the right edge, a volume gesture; the touch is cancelled", true)
            touchDecimator.reset()
            touchPacer.reset()
            dispatchTouch(3, 0, 0, 0, 0)
        },
        onStep = { steps -> if (audioViaUsb) carVolume.change(steps) else phoneVolume(steps) },
    )
    @Volatile var musicRateProvider: () -> MusicRate = { car?.settings?.musicRate ?: MusicRate.DEFAULT }
    private var resampler: MusicResampler? = null    // null at 48000: PCM goes as is
    private var mediaRateLogged = MEDIA_RATE
    @Volatile var mediaChunkProvider: () -> MediaChunk = { MediaChunk.DEFAULT }
    private var mediaChunkLogged = CarlifeAudio.MAX_CHUNK
    @Volatile var voiceChunkProvider: () -> VoiceChunk = { VoiceChunk.DEFAULT }
    private var voiceChunkLogged = CarlifeAudio.MAX_CHUNK
    @Volatile var ttsPrerollProvider: () -> TtsPreroll = { TtsPreroll.DEFAULT }
    private val audioInited = HashMap<Int, Boolean>()
    private val audioLogged = HashMap<Int, Long>()

    /** Music equalizer (CarLife MEDIA only); settings are read on every buffer and change from the UI on the fly. */
    private val equalizer = Equalizer(48000, 2)
    var eqProvider: () -> EqSettings = { EqLive.settings }
    private var eqLogged: EqSettings? = null
    var audioBytes = 0L
        private set
    var audioDropped = 0L
        private set

    // Audio sequencing, after Baidu MD: NAVI before TTS, MEDIA released by PAUSE, TTS_STOP delayed.
    private val audioTimer: ScheduledExecutorService by lazy {
        Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "aa-audio-timer").also { it.isDaemon = true } }
    }
    private val audioSched: (Long, Runnable) -> MicTimerHandle = audioSchedule ?: { delayMs, task ->
        val f = audioTimer.schedule(task, delayMs, TimeUnit.MILLISECONDS)
        MicTimerHandle { f.cancel(false) }
    }

    /**
     * One-shot cancellable timer; the task runs under the core lock, a cancelled one (even if already queued) does not
     * run.
     */
    private inner class AudioTimer {
        private var gen = 0
        private var handle: MicTimerHandle? = null
        val pending: Boolean get() = handle != null

        fun start(delayMs: Long, task: () -> Unit) {
            cancel()
            val g = gen
            handle = audioSched(delayMs, Runnable {
                synchronized(this@AaBridgeCore) {
                    if (g == gen && handle != null) {
                        handle = null
                        task()
                    }
                }
            })
        }

        fun cancel(): Boolean {
            val h = handle ?: return false
            handle = null
            gen++
            h.cancel()
            return true
        }
    }

    private val ttsStopTimer = AudioTimer()

    /**
     * h425: Delphi swallows a TTS_INIT in the same millisecond as NAVI=1; speech is buffered, INIT goes out after
     * [TTS_INIT_AFTER_NAVI_MS].
     */
    private val ttsInitTimer = AudioTimer()
    private val ttsPending = ArrayList<ByteArray>()
    private var ttsPendingChan = 0
    private var ttsPendingStop = false          // AA STOP arrived while speech was waiting for INIT: repeat it after the flush

    /**
     * h425: VW CNS2 Delphi buffers MOVE for ~190 ms and sends them in a burst; we spread the burst evenly. Only with
     * [huVwCns2Delphi].
     */
    private val touchPacer = TouchBurstPacer(clockMs, audioSched) { a, x, y, px, py -> dispatchTouch(a, x, y, px, py) }
    @Volatile private var touchPacerLogged = false

    /** MOVE decimation ([TouchDecimation]) sits before the pacer and the direct send. */
    /** How long pictures wait for the sound of a video, and whether one plays (see [VideoHold]). */
    @Volatile var pictureDelayMsProvider: () -> Int = { 0 }
    @Volatile var videoPlaysProvider: () -> Boolean = { false }
    /** The Vezel plays sound about half a second late, however fast it gets it (HeadSwap ADR 0088). */
    val soundBehindMs: Int get() = if (huHondaVezel) 500 else 0
    private val videoHold = VideoHold()
    @Volatile private var lastScreenTouchMs = NEVER
    @Volatile var touchDecimationProvider: () -> TouchDecimation = { TouchDecimation.DEFAULT }
    private val touchDecimator = TouchDecimator { a, x, y, px, py -> routeTouch(a, x, y, px, py) }
    @Volatile private var touchDecimationLogged = 1
    private val mediaReleaseTimer = AudioTimer()
    private val voiceExitTimer = AudioTimer()
    private var carlifePaused = false          // VIDEO_ENCODER_PAUSE after the last START
    private var exitPending = false            // "Exit" in AA: GO_TO_DESKTOP went out, waiting for PAUSE from the HU to give AA NATIVE
    private var huPausedAa = false             // the AA player was paused when the HU switched to its own source; MEDIA is not forwarded until play
    private var callPausedAa = false           // huPausedAa was set by a call (muteMediaOnCall), not by the HU going to the radio: clear it ourselves when the call ends
    private var resumeOnHuMusic = false        // we set the pause (127 while AA was playing): on MUSIC=1 from the HU we may resume play
    private var lastHuResumeMs = NEVER         // when KEYCODE 126 was sent to AA on MUSIC=1 from the HU
    @Volatile private var lastUserInputMs = NEVER   // the last touch DOWN / key / knob / voice from the HU
    @Volatile private var lastVoiceKeyMs = NEVER    // the last KEYCODE_SEARCH to AA (debounce, h425)
    private var lastHfpConnectMs = NEVER       // the HU sent BT_HFP_CONNECTION=connected (AA then starts autoplay over BT by itself)
    private var lastPauseKeyMs = NEVER         // when KEYCODE 127 was last sent to AA
    private var naviSent = false               // MODULE_STATUS NAVI=1 went out (held by TTS and/or the route)
    private var naviSubscriptionControlSeen = false // tells waiting for the first START from an explicit STOP
    private var naviEndPending = false           // the route ended while TTS held NAVI=1: NAVI=0 goes out after TTS STOP
    private var ttsNaviHeld = false            // NAVI=1 is needed for TTS (until stopAllAudio)
    private var routeNaviHeld = false          // NAVI=1 is needed for the route (MetaRelay)
    private var mediaPaused = false            // MEDIA on the HU is on PAUSE (STOP not sent yet)
    private var mediaGuard = false             // TTS_STOP already went out, waiting +300 ms before MEDIA control packets
    private var pendingMediaPause = false      // desired MEDIA state = paused, applied after TTS
    private var voice = false
    private var mediaGateDrops = 0L
    private var ttsPackets = 0

    /**
     * MEDIA is initialized on the HU and playing: the reply to MODULE_CONTROL MUSIC. When the audio does not go through
     * CarLife it is always false: MUSIC=1 would make the HU leave the source the phone is really heard on.
     */
    val isMediaInited: Boolean @Synchronized get() = audioInited[CarlifeAudio.CH_MEDIA] == true

    // --- AA metadata (ch9/ch10) -> CarLife MEDIA_INFO / PROGRESS / NAVI_NEXT_TURN_INFO ---
    private val meta = MetaRelay(
        log = log,
        clockMs = clockMs,
        link = { link },
        ready = { carlifeStarted && link !== NoLink },
        navHold = { on -> routeNavi(on) },
        musicState = { on -> musicByState(on) },
        navRearm = { rearmNavi() },
    )

    val metaRelay: MetaRelay get() = meta

    /**
     * Audio goes over USB: enabled in the UI and the HU does not ask for Bluetooth. Read by AapOptions.sdProvider
     * (which sinks to announce).
     */
    val audioViaUsb: Boolean get() = usbAudioEnabled && !btAudio

    val activeSource: Source @Synchronized get() = active
    val currentPlaceholderText: String @Synchronized get() = placeholderText
    val isCarlifeStarted: Boolean @Synchronized get() = carlifeStarted

    /** There is a live (not closed) CarLife session: USB connected. Read without locking. */
    val hasCarlifeLink: Boolean get() = link !== NoLink

    /**
     * Change the placeholder text on the HU ("Starting server...", "Unlock the phone"); left alone once AA video is
     * running. Also remembered for a future CarLife session.
     */
    @Synchronized
    fun showStatus(text: String) {
        if (active == Source.AA || text == placeholderText) return
        placeholderText = text
        link.showPlaceholder(text)
        log("BRIDGE placeholder: '$text'", true)
    }

    // --- AA microphone: the phone opened the request, audio is taken from the HU (CarLife VR) or the phone's
    // microphone ---
    /** The microphone mode is read on every open: the UI switch takes effect immediately. */
    @Volatile var micModeProvider: () -> MicMode = { MicMode.AUTO }
    /**
     * Call state on the phone (AudioManager.mode): on [huVwCns2Delphi] the wheel seek buttons answer/hang up during a
     * call.
     */
    @Volatile var phoneCallProvider: () -> PhoneCall = { PhoneCall.IDLE }

    /**
     * Call state from TelephonyManager (CarLifeSession.onCallState); null = telephony has not reported (no
     * READ_PHONE_STATE) - then [phoneCallProvider].
     */
    @Volatile private var telephonyCall: PhoneCall? = null

    /** Call: telephony takes precedence over AudioManager.mode (RINGING arrives before mode becomes RINGTONE). */
    private fun currentCall(): PhoneCall = telephonyCall ?: phoneCallProvider()

    /**
     * Phone microphone (AudioRecord); null = none. One instance for the whole time: the router calls start/stop in
     * turn.
     */
    @Volatile var phoneMic: PhoneMic? = null

    private val micTimer: ScheduledExecutorService by lazy {
        Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "aa-mic-timer").also { it.isDaemon = true } }
    }

    private val mic = AaMicRouter(
        log = log,
        mode = { micModeProvider() },
        huLinkUp = { carlifeStarted && link !== NoLink },
        huRecord = { start -> link.requestMicRecord(start) },
        phone = { phoneMic },
        toAa = { pcm, ts -> peer?.sendMicPcm(pcm, ts) },
        schedule = micSchedule ?: { delayMs, task ->
            val f = micTimer.schedule(task, delayMs, TimeUnit.MILLISECONDS)
            MicTimerHandle { f.cancel(false) }
        },
        nowMs = clockMs,
        nowUs = clockUs,
    )

    override fun onMicOpen(): Boolean = mic.open()

    override fun onMicClose(why: String) = mic.close(why)

    /** HU microphone PCM (VR 0x00058001, message body) -> AA. */
    fun onCarlifeMicData(pcm: ByteArray) = mic.onHuData(pcm)

    /**
     * Call when a CarLife session starts: placeholder. If AA is already alive and playing (USB came back within the
     * grace window), the text is "waiting for a frame" instead of "start the server", and the keyframe goes out on
     * CarLife START.
     */
    @Synchronized
    fun attach(link: CarlifeLink) {
        if (desktopSurfaceEnabled && this.link !== link) stopTranscoderAsync()
        this.link = link
        active = Source.PLACEHOLDER
        carlifeStarted = false
        carlifePaused = false
        exitPending = false
        huPausedAa = false
        callPausedAa = false
        telephonyCall = null                   // CarLifeSession.calls will send the current state again
        resumeOnHuMusic = false
        lastHuResumeMs = NEVER
        gotIdr = false
        huDesayG6S = false                    // HU_INFO / STATISTIC_INFO will arrive again in this session
        huVw20082120 = false                   // HU_INFO / STATISTIC_INFO will arrive again in this session
        huHonda = false                        // STATISTIC_INFO will arrive again in this session
        naviSubscriptionControlSeen = false
        huVwBt1420 = false                     // HU_INFO will arrive again in this session
        huVw20082138 = false                   // HU_INFO / STATISTIC_INFO will arrive again in this session
        vwIdName = null
        vwIdChannel = null
        huHyundaiCn7 = false                   // HU_INFO will arrive again in this session
        huPioneerRm56 = false                  // HU_INFO will arrive again in this session
        huHonda20772121 = false                // HU_INFO / STATISTIC_INFO will arrive again in this session
        huVideoLimits = null                   // STATISTIC_INFO will arrive again in this session
        huToyotaDesay = false
        huHondaVezel = false
        huSemidriveX9 = false
        car = carChoices.of(null).inUse(null)
        huKia20032131 = false
        lastLaunchPhoneMs = NEVER
        huGear = -1
        volumeSwipe.reset()
        cn7Call = false
        cn7CallEndedAt = NEVER
        cn7CallTimer.cancel()
        cn7HeadersTimer.cancel()
        huMobisNx4c = false                    // HU_INFO / STATISTIC_INFO will arrive again in this session
        huVwCns3Calls = false
        huVwCns2Delphi = false                 // STATISTIC_INFO will arrive again in this session
        huIdleVideoHeartbeat = false           // STATISTIC_INFO will arrive again in this session
        btAudio = false                        // FEATURE_CONFIG will arrive again in this session
        featureConfigSeen = false
        vrReply = false
        touchDecimator.reset()
        touchDecimationLogged = 1
        touchPacer.reset()
        touchPacerLogged = false
        h295TouchAt = NEVER
        h295LastTrigger = NEVER
        h295LastTouchAt = NEVER
        sessionKickDone = false
        spliceCancel("new CarLife session")
        latStats.resetSession()
        mediaRateLogged = MEDIA_RATE
        mediaChunkLogged = CarlifeAudio.MAX_CHUNK
        voiceChunkLogged = CarlifeAudio.MAX_CHUNK
        resampler?.reset()
        if (aaVideoSeen) placeholderText = waitingText
        meta.onAttach()
        link.showPlaceholder(placeholderText)
        log("BRIDGE CarLife session connected: source = placeholder '$placeholderText' (AA ${if (aaVideoSeen) "alive" else "no video"})", true)
    }

    // --- CarLife events ---
    @Synchronized
    fun onCarlifeStart() {
        // Video START/PAUSE control the picture only: music and prompts keep their own INIT/DATA/STOP, also while the
        // camera or the HU's own screen is shown. A repeated INIT mid-track breaks the audio on the HU (Desay G6S sends
        // START on every NAVI/MEDIA press, log 2026-10-11), so the audio is reset only on the first START.
        val newSession = !carlifeStarted
        val warm = carlifeStarted && !carlifePaused
        // Wireless, resuming after PAUSE: the decoder ate AA frames during the whole pause (the gate dropped only
        // encoder output), its state is alive. Do not wait for an IDR from AA (the VideoFocus cycle, 0.2-2 s of
        // silence), take an IDR from the encoder right away. VW BT 1420 (a tester's log 2026-10-16) closed the socket
        // 0.16-0.42 s after such a START. Only for it: other HUs (Mazda G6S wireless, reverse gear) - as before, via an
        // IDR from AA.
        val resume = AIR_WARM_RESUME_ENABLED && huVwBt1420 && link.isAir && carlifeStarted && carlifePaused &&
            transcodeEnabled && transcoder != null && gotIdr && active == Source.AA
        if (carlifePaused) firstFrameWaitSince = clockMs()
        carlifeStarted = true
        carlifePaused = false
        if (newSession) resetAudio()           // the first START: MEDIA/TTS init again on the first packet
        else log("BRIDGE CarLife START ${if (warm) "without" else "after"} PAUSE: keeping the audio streams and a delayed TTS STOP (h482)", true)
        if (desktopSurfaceEnabled) {
            startTranscoder()
            if (!warm) meta.onCarlifeStart()
            return
        }
        if (resume) {
            lastKeyframeRequest = NEVER
            log("BRIDGE CarLife START after PAUSE (over the air): the decoder is alive, an encoder IDR right away, not waiting for AA", true)
            startTranscoder()
            outputEnabled = true
            if (!warm) meta.onCarlifeStart()
            if (huPausedAa) log("BRIDGE CarLife START: AA is paused after the HU switched to its own source, not starting music", true)
            return
        }
        gotIdr = false
        h295TouchAt = NEVER
        spsCropKickAt = NEVER
        waitSince = if (aaVideoSeen) clockMs() - KEYFRAME_WAIT_MS else 0L
        lastKeyframeRequest = NEVER
        log("BRIDGE CarLife START: source=$active, AA video ${if (aaVideoSeen) "is running, requesting a key frame" else "is not there yet"}", true)
        if (transcodeEnabled) startTranscoder()
        else log("BRIDGE video: passthrough mode (the AA H.264 as is)", true)
        if (aaVideoSeen) {
            // AA is already playing (warm session): do not wait for the tick, run the NATIVE -> PROJECTED cycle right
            // away (the decoder needs an IDR from AA)
            lastKeyframeRequest = clockMs()
            keyframeRequests++
            peer?.requestKeyFrame()
        }
        if (!warm) meta.onCarlifeStart()
        // no play on START: CarLife audio immediately takes the radio away from the HU, and listening to the radio
        // during navigation is a real scenario (h33). Music comes back only on an explicit MUSIC=1 from the HU
        // (onCarlifeMusicControl).
        if (huPausedAa) log("BRIDGE CarLife START: AA is paused after the HU switched to its own source, not starting music", true)
    }

    /**
     * MODULE_CONTROL MUSIC from the HU; the reply is MODULE_STATUS MUSIC. status=0 - the HU switched to its own source
     * (radio): Desay G6S (Mazda) sends it after PAUSE, other HUs without PAUSE. Pause the AA player, do not forward its
     * buffer tail until the next play, reply MUSIC=0 - otherwise the HU sees CarLife music as active and fights with
     * the radio. The tail is held even when AA is already paused (Honda: MUSIC=0 after a pause by the assistant, the
     * buffer tail produced MEDIA INIT 40 ms later), and MUSIC=0 is replied even if MEDIA PAUSE is deferred until the
     * end of TTS (the owner's log 2026-10-13).
     *
     * status=1 - Desay G6S went back to CarLife music (a burst of 10-20 MUSIC=1 around START). After our pause this is
     * the user's choice on the HU: AA KEYCODE 126 and MUSIC=1 for the whole burst (log h214 2026-10-17). A plain return
     * to the map (NAVI) comes without MUSIC=1 - the radio is left alone there. A fresh session also sends MUSIC=1, but
     * there is no pause of ours there.
     */
    @Synchronized
    fun onCarlifeMusicControl(status: Int?): Boolean {
        // MUSIC is about the CarLife input; the same player may be heard over Bluetooth, and must not be paused then
        if (!audioViaUsb) return false
        if (HU_MUSIC_FOLLOW_ENABLED && status == 0 && carlifeStarted) {
            val p = peer
            if (meta.playing && !huPausedAa && p != null) {
                log("BRIDGE the HU switched to its own source (MUSIC=0${if (carlifePaused) " after PAUSE" else ""}): AA KEYCODE $KEYCODE_MEDIA_PAUSE, MEDIA paused", true)
                sendPauseKey(p)
                resumeOnHuMusic = true
            } else if (!huPausedAa) {
                log("BRIDGE the HU switched to its own source (MUSIC=0), AA is not playing: not forwarding the MEDIA tail until play", true)
                resumeOnHuMusic = false
            }
            huPausedAa = true
            requestMediaPause("HU MODULE_CONTROL MUSIC=0")
            return false
        }
        if (status == 1 && huHyundaiCn7) endCn7Call("the HU returned to CarLife music")
        if (HU_MUSIC_RESUME_ENABLED && status == 1 && (huDesayG6S || huToyotaDesay || huHondaVezel)) {
            val now = clockMs()
            val p = peer
            if (huPausedAa && resumeOnHuMusic && p != null) {
                huPausedAa = false
                callPausedAa = false
                resumeOnHuMusic = false
                lastHuResumeMs = now
                lastUserInputMs = now              // choosing the source on the HU is user input, the BT guard does not override it
                log("BRIDGE the HU returned to CarLife music (MUSIC=1) after our pause: AA KEYCODE $KEYCODE_MEDIA_PLAY", true)
                p.sendKey(KEYCODE_MEDIA_PLAY)
                return true
            }
            if (now - lastHuResumeMs < HU_RESUME_ANSWER_MS) return true   // a burst of MUSIC=1 while AA spins up
        }
        if (status == 1 && desktopInputEnabled && huPausedAa) {
            // The driver chose CarLife music again. Without music metadata nothing else would ever tell that, and the
            // sound of the desktop would stay away until the next connection.
            huPausedAa = false
            callPausedAa = false
            resumeOnHuMusic = false
            log("BRIDGE the HU returned to CarLife music (MUSIC=1): forwarding MEDIA again", true)
        }
        return isMediaInited
    }

    /**
     * BT_HFP_INDICATION, read on Hyundai CN7: 1 incoming, 2 outgoing, 3 talking, 4 ended. After a call this head unit
     * goes back to CarLife music by itself. A MEDIA INIT before that leaves it on Bluetooth audio for good, without sound
     * (HeadSwap ADR 0044), so music that plays again waits for the head unit's MUSIC=1, at most [CN7_CALL_HOLD_MS].
     */
    @Synchronized
    fun onHuBtHfpIndication(state: Int?) {
        if (!huHyundaiCn7) return
        when {
            state in 1..3 -> {
                if (!cn7Call) log("BRIDGE CN7: a call (state $state), after it MEDIA waits for the HU", true)
                cn7Call = true
                cn7CallTimer.cancel()
            }
            state == 4 && cn7Call -> {
                cn7Call = false
                cn7CallEndedAt = clockMs()
                log("BRIDGE CN7: the call ended, waiting for MUSIC=1", true)
                cn7CallTimer.start(CN7_CALL_HOLD_MS) { endCn7Call("the HU did not answer") }
            }
        }
    }

    private val cn7CallHold: Boolean get() = cn7Call || cn7CallEndedAt != NEVER

    private fun endCn7Call(why: String) {
        if (!cn7CallHold) return
        cn7Call = false
        cn7CallEndedAt = NEVER
        cn7CallTimer.cancel()
        log("BRIDGE CN7: the call is over, $why", true)
        if (meta.playing) releaseHuPause("music plays again after the call")
    }

    private fun sendPauseKey(p: AaPeer) {
        lastPauseKeyMs = clockMs()
        p.sendKey(KEYCODE_MEDIA_PAUSE)
    }

    /** BT_HFP_CONNECTION from the HU: state=2 - the phone connected to the HU over Bluetooth (0 - disconnected). */
    @Synchronized
    fun onHuBtHfpConnection(state: Int?) {
        if (state == 2) {
            lastHfpConnectMs = clockMs()
            log("BRIDGE HU: BT HFP connected (AA autoplay within the next $BT_AUTOPLAY_WINDOW_MS ms will not lift the pause)", true)
        } else {
            log("BRIDGE HU: BT HFP state=$state", true)
        }
    }

    /**
     * AA started playing again by itself (user play): audio is forwarded again. After BT HFP with no input from the HU
     * this is autoplay - keep the pause.
     */
    private fun releaseHuPause(why: String) {
        if (!huPausedAa || cn7CallHold) return
        val now = clockMs()
        val p = peer
        if (BT_AUTOPLAY_GUARD_ENABLED && p != null && now - lastHfpConnectMs < BT_AUTOPLAY_WINDOW_MS &&
            now - lastUserInputMs > USER_INPUT_WINDOW_MS) {
            if (now - lastPauseKeyMs >= REPAUSE_MIN_MS) {
                log("BRIDGE $why ${now - lastHfpConnectMs} ms after BT HFP without user input: autoplay, KEYCODE $KEYCODE_MEDIA_PAUSE again", true)
                sendPauseKey(p)
            }
            return
        }
        huPausedAa = false
        callPausedAa = false
        resumeOnHuMusic = false
        log("BRIDGE $why: forwarding MEDIA again", true)
    }

    private fun ago(t: Long): String = if (t == NEVER) "never" else "${clockMs() - t} ms ago"

    /** Queue DONE under the same lock as route changes. Honda starts TBT only on a subsequent NAVI=1. */
    @Synchronized
    fun onCarlifeSubscribeDone(from: CarlifeLink, moduleIds: List<Int>, sendDone: () -> Unit) {
        sendDone()
        if (from !== link || !huHonda || MetaRelay.SUB_NAVI !in moduleIds || naviSubscriptionControlSeen) return
        if (carlifeStarted && meta.routeActive && routeNaviHeld && naviSent &&
            from.sendModuleStatus(CarlifeAudio.MODULE_NAVI, 1)) {
            naviRaised()
            log("BRIDGE Honda: repeating NAVI=1 after navigation support was confirmed, waiting for START", false)
        }
    }

    /** CARLIFE_DATA_SUBSCRIBE_START (on=true) / STOP from the HU; subscription moduleID: 0 navigation, 2 music. */
    @Synchronized
    fun onCarlifeSubscribe(moduleIds: List<Int>, on: Boolean, from: CarlifeLink = link) {
        if (from !== link) return
        if (MetaRelay.SUB_NAVI in moduleIds) naviSubscriptionControlSeen = true
        for (id in moduleIds) meta.onSubscribe(id, on)
    }

    /** CHANGE_MD_THEME from the HU (h294): dark -> AA night mode, light -> day; auto (2) and anything else - day. */
    fun onCarlifeTheme(mode: Int?) {
        val m = mode ?: return log("BRIDGE CHANGE_MD_THEME without themeModes, not changing the theme", true)
        val prev = huTheme
        huTheme = m
        val night = m == THEME_DARK
        log("BRIDGE HU theme $prev -> $m (${themeName(m)}): AA night=$night${if (peer == null) ", AA is not connected, will send it on connection" else ""}", true)
        peer?.sendNightMode(night)
    }

    /** VIDEO_ENCODER_PAUSE from the HU: the next START is a full one, with an audio reset. */
    @Synchronized
    fun onCarlifePause() {
        carlifePaused = true
        if (desktopSurfaceEnabled) outputEnabled = false
        if (exitPending) {
            // The HU left CarLife after our GO_TO_DESKTOP: tell AA there is no projection (NATIVE), return is via START
            exitPending = false
            log("BRIDGE the HU left CarLife (PAUSE) after \"Exit\": AA VideoFocus NATIVE", true)
            peer?.sendVideoFocusNative()
        }
    }

    /**
     * The "Exit" tile in AA: VIDEO_FOCUS_REQUEST NATIVE. Ask the HU to go to its desktop; NATIVE for AA - when the HU
     * sends PAUSE.
     */
    @Synchronized
    override fun onAaNativeFocusRequest() {
        if (link === NoLink || !carlifeStarted) {
            log("BRIDGE AA: \"Exit\" (VIDEO_FOCUS NATIVE) ignored: CarLife ${if (link === NoLink) "is not connected" else "has had no START yet"}", true)
            return
        }
        log("BRIDGE AA: \"Exit\" (VIDEO_FOCUS NATIVE) -> CarLife GO_TO_DESKTOP", true)
        exitPending = true
        link.goToDesktop()
        // AA waits for a reply to NATIVE with a black launcher area. Desay G6S (Mazda) sends neither PAUSE on exit nor
        // START on return (log 2026-10-12), so reply right away: the NATIVE -> PROJECTED cycle returns AA to the home
        // screen.
        lastKeyframeRequest = clockMs()
        keyframeRequests++
        peer?.requestKeyFrame()
    }

    /** The audio moved to CarLife or away from it: whatever the old route left behind no longer applies. */
    private fun onAudioRouteChanged() {
        huPausedAa = false
        callPausedAa = false
        resumeOnHuMusic = false
        lastHuResumeMs = NEVER
        if (!carlifeStarted) return
        if (audioViaUsb) {
            meta.replayActiveMusic("audio is back on CarLife")
        } else {
            link.dropQueuedMedia()
            stopAllAudio("the audio no longer goes through CarLife")
        }
    }

    /** The HU's FEATURE_CONFIG parsed; mode = the AUDIO_TRANSMISSION_MODE value (null - no key). */
    @Synchronized
    fun onHuFeatureConfig(audioTransmissionMode: Int?) {
        val before = audioViaUsb
        if (audioTransmissionMode != null) btAudio = audioTransmissionMode == CarlifeAudio.AUDIO_MODE_BT
        if (before != audioViaUsb) onAudioRouteChanged()
        featureConfigSeen = true
        if (btAudio) {
            log("BRIDGE !!!!!! HU: AUDIO_TRANSMISSION_MODE=1 (audio over Bluetooth). NOT sending audio over USB, AA audio stays on the phone (the MEDIA/SPEECH sinks are not announced)", true)
        } else {
            log("BRIDGE AUDIO_TRANSMISSION_MODE=${audioTransmissionMode ?: "not in the list"}: audio over USB ${if (usbAudioEnabled) "on" else "off in the UI"}", true)
        }
    }

    /**
     * The HU's HU_INFO parsed: Desay G6S is recognized by manufacturer and model (other Desay SV HUs are not
     * restricted), Hyundai CN7 by product.
     */
    fun onHuInfo(manufacturer: String?, model: String?, product: String? = null, board: String? = null) {
        if (board == MOBIS_BOARD || model == MOBIS_BOARD) enableMobisNx4c()
        if (manufacturer == DESAY_MANUFACTURER && model == DESAY_G6S_MODEL) huDesayG6S = true
        vwIdName = manufacturer
        if (manufacturer == VW_BT_1420_MANUFACTURER) huVwBt1420 = true
        updateVwId()
        if (product == HYUNDAI_CN7_PRODUCT) huHyundaiCn7 = true
        if (manufacturer == PIONEER_MANUFACTURER && model == PIONEER_RM56_MODEL) {
            if (!huPioneerRm56) log("BRIDGE Pioneer RM56E8B HU: ceiling ${PIONEER_RM56_CEILING_BPS / 1000} kbit/s, fps ≤ $PIONEER_RM56_MAX_FPS", true)
            huPioneerRm56 = true
            // in passthrough the ceiling and fps do not work (h277 test1); BridgeService returns the field to the
            // setting in the next session
            if (!transcodeEnabled) {
                transcodeEnabled = true
                log("BRIDGE Pioneer RM56E8B HU: turning passthrough off, transcoding is forced", true)
            }
        }
    }

    /**
     * Hyundai Tucson NX4 (Mobis CCNC, h242). The flag is set as early as possible (HU_INFO, with the STATISTIC_INFO
     * channel as the fallback sign), because some reactions (AOA writes, auth, BT) are needed before STATISTIC_INFO.
     * Direct passthrough is not used under the flag: the Baidu encoder (20 fps, VBR, 3.84 Mbit/s) exists only in
     * transcoding.
     */
    private fun enableMobisNx4c() {
        if (huMobisNx4c) return
        huMobisNx4c = true
        log("MOBIS CCNC: Baidu mode is on", true)
        if (!transcodeEnabled) {
            transcodeEnabled = true
            log("BRIDGE Mobis CCNC HU: turning passthrough off, transcoding is forced", true)
        }
    }

    private var vwIdName: String? = null       // HU_INFO manufacturer = the HU's BT name ("VW BT NNNN", the digits differ per car)
    private var vwIdChannel: String? = null    // STATISTIC_INFO channel = HU firmware

    /** The chosen car is VW ID. UNYX: a cap by IDR size without asking the HU. */
    private val carVwId get() = car == CarPreset.VW_ID_UNYX

    /**
     * VW ID - firmware 20082138 with any BT name except VW BT 1420 (a tester: 8 Mbit/s wireless and USB without drops,
     * log 2026-10-16); we wait for the name to tell that tester apart. Seen so far: "VW BT 1538" (h196) and "VW BT
     * 4370" (ID. UNYX, 26.10.2026). Other firmware - strictly as a pair from [VW_ID_IDR_LIMIT_HUS]: 20082128 + "VW BT
     * 9491" (ID.6 Crozz, 24.10.2026). The [carVwId] preset turns the cap on by itself.
     */
    private fun updateVwId() {
        val was = huVw20082138
        val name = vwIdName
        val channel = vwIdChannel
        huVw20082138 = carVwId || (name != null && channel != null && name != VW_BT_1420_MANUFACTURER &&
            (channel == VW_20082138_CHANNEL || channel == VW_ID_IDR_LIMIT_HUS[name]))
        if (huVw20082138 && !was) {
            val why = if (carVwId) "VW ID. UNYX preset" else "$channel, $name"
            log("BRIDGE VW ID HU ($why): bitrate ceiling by IDR size", true)
        }
    }

    /**
     * The HU's STATISTIC_INFO parsed: the fallback sign of Desay G6S and the sign of VW 20082120 is the firmware build
     * channel.
     */
    fun onHuStatistic(channel: String?) {
        if (channel == VW_CNS3_20082122_CHANNEL) huVwCns3Calls = true
        if (channel == MOBIS_NX4C_CHANNEL) enableMobisNx4c()
        if (channel == DESAY_G6S_CHANNEL) huDesayG6S = true
        if (channel == HONDA_20772121_CHANNEL || channel == HONDA_20832125_CHANNEL) huHonda20772121 = true
        if (channel == HONDA_20832125_CHANNEL) huHondaVezel = true
        if (channel in TOYOTA_DESAY_CHANNELS) huToyotaDesay = true
        if (channel == SEMIDRIVE_X9_CHANNEL) huSemidriveX9 = true
        if (channel == KIA_20032131_CHANNEL) huKia20032131 = true
        val choice = carChoices.of(channel)
        car = choice.inUse(channel)
        log("CAR: " + (car?.let { (if (choice.automatic) "not chosen, settings by the head unit from " else "chosen: ") + "${it.name} ${it.settings}" }
            ?: if (choice.automatic) "not chosen, nothing known for channel $channel" else "chosen as one without settings"), true)
        if (huVideoLimits == null) huVideoLimits = HeadUnitVideoLimits.of(channel)?.also {
            log("BRIDGE ${it.name} HU: video ceiling ${it.ceilingBps / 1000} kbit/s" +
                (it.messageBytes?.let { max -> ", messages ≤ $max B" } ?: ""), true)
        }
        if (channel == VW_20082120_CHANNEL || channel == VW_CNS3_20082141_CHANNEL || channel == VW_CNS3_20082122_CHANNEL || channel == VW_CNS3_20082134_CHANNEL ||
            channel == VW_CNS2_20082114_CHANNEL || channel == SKODA_CNS3_21290002_CHANNEL) huVw20082120 = true
        if (channel == VW_CNS2_20082114_CHANNEL || channel == SKODA_CNS3_21290002_CHANNEL) huIdleVideoHeartbeat = true
        if (channel == VW_CNS2_20082114_CHANNEL && !huVwCns2Delphi) {
            huVwCns2Delphi = true
            log("BRIDGE VW CNS2 Delphi 20082114 HU: the assistant's reply goes to the VR channel, voice button debounce", true)
        }
        if (isHondaChannel(channel) && !huHonda) {
            huHonda = true
            log("BRIDGE Honda HU (channel $channel): roadName for the cluster, arrows after SUBSCRIBE_START, NAVI re-armed 0->1", true)
        }
        vwIdChannel = channel
        updateVwId()
    }

    /**
     * MODULE_STATUS NAVI=1 went out (route / TTS / re-arm). Honda: the HU replies SUBSCRIBE_START - the arrows wait for
     * it.
     */
    private fun naviRaised() {
        naviRaisedAt = clockMs()
        naviShownSinceRaise = false
        if (huHonda) meta.awaitSubscribe()
    }

    /**
     * Honda: before the first SHOW (new route, rerouting) and a repeated one after silence the cluster needs a
     * MODULE_STATUS NAVI 0->1 transition (h137, 2026-10-16 20:43:45: NAVI=1 was held by TTS, the SHOW of a new route
     * went out without a transition - no arrows until the end of the trip). A fresh NAVI=1 (younger than
     * NAVI_REARM_FRESH_MS, no arrows after it) is left alone: the transition already happened.
     */
    @Synchronized
    private fun rearmNavi() {
        if (!huHonda || huDesayG6S || !ROUTE_NAVI_STATUS_ENABLED) return
        if (naviSent && !naviShownSinceRaise && clockMs() - naviRaisedAt < NAVI_REARM_FRESH_MS) {
            naviShownSinceRaise = true
            return
        }
        if (naviSent) link.sendModuleStatus(CarlifeAudio.MODULE_NAVI, 0)
        if (link.sendModuleStatus(CarlifeAudio.MODULE_NAVI, 1)) {
            naviSent = true
            naviRaised()
            log("BRIDGE CarLife MODULE_STATUS NAVI 0->1 (Honda: re-arming the cluster before SHOW)", true)
        }
    }

    /**
     * CarLife session closed (USB EIO / detach / Stop). AA is left alone; from - the link being closed, someone else's
     * is not detached.
     */
    fun onCarlifeClosed(from: CarlifeLink? = null) {
        if (closeCarlife(from)) mic.onCarlifeLost()      // outside the core lock: the microphone router takes its own
    }

    @Synchronized
    private fun closeCarlife(from: CarlifeLink?): Boolean {
        if (from != null && from !== link) {
            log("BRIDGE closing an old CarLife session, the current one is already different: ignored", false)
            return false
        }
        carlifeStarted = false
        exitPending = false
        gotIdr = false
        telephonyCall = null                   // the telephony subscription is closed together with the session
        callPausedAa = false
        spliceCancel("CarLife closed")
        resetAudio()
        stopTranscoderAsync()
        active = Source.PLACEHOLDER
        link = NoLink
        if (desktopInputEnabled) {
            // A reconnect obtains new Android source snapshots. Do not replay a route which
            // ended or a media session which disappeared while the USB cable was unplugged.
            meta.onAaEnded()
            touchDecimator.reset()
            touchPacer.reset()
        }
        cancelTouch()
        log("BRIDGE CarLife closed (AA ${if (aaVideoSeen) "alive" else "without video"}, keeping it)", true)
        return true
    }

    /** A CarLife touch finger: the id for AA and the last HU frame coordinates. */
    private class Finger(val id: Int, var x: Int, var y: Int) {
        fun set(nx: Int, ny: Int) {
            x = nx
            y = ny
        }
    }

    private val touchLock = Any()

    /**
     * Active fingers in the order of the HU's MotionEvent index: x,y TOUCH_ACTION - index 0, pointerx/pointery - index
     * 1.
     */
    private val fingers = ArrayList<Finger>(2)

    /** What the receiver of the touches has actually been told: one gesture per finger lifetime. */
    private val touchStream = ProjectionTouchStream()

    private fun emitTouch(action: Int, index: Int, points: List<TouchPoint>) {
        val p = peer ?: return
        touchStream.send(action, index, points, p::sendTouch)
    }

    /** The current gesture is over: forget the fingers and, on the desktop, release them with a CANCEL. */
    private fun cancelTouch() = synchronized(touchLock) {
        fingers.clear()
        touchStream.cancel { action, index, points ->
            if (desktopInputEnabled) peer?.sendTouch(action, index, points)
        }
    }

    /**
     * HU TOUCH_ACTION -> AA. action as in MotionEvent: action&255 = 0 DOWN, 1 UP, 2 MOVE, 5 POINTER_DOWN, 6 POINTER_UP,
     * action>>8 = finger index. The second finger is at (px, py); 0,0 = no coordinates (then the last known ones). Up
     * to two fingers; the id of the remaining finger does not change after POINTER_UP. HU frame coordinates -> AA frame
     * via [VideoMode.mapTouch] (1:1 without margins). A single finger goes to AA the same way as before multitouch (id
     * 0, action_index 0).
     */
    fun onCarlifeTouch(action: Int, x: Int, y: Int, px: Int = 0, py: Int = 0) {
        if (desktopInputEnabled && action and 0xFF == 3) {
            // Discard delayed MOVE events instead of replaying them into an already cancelled gesture.
            touchDecimator.reset()
            touchPacer.reset()
            dispatchTouch(action, x, y, px, py)
            return
        }
        lastScreenTouchMs = clockMs()
        // The Vezel has no volume knob, but reports two fingers.
        if (volumeByTouch &&
            volumeSwipe.onTouch(action, x, y, px, py, videoMode.outW, videoMode.outH)) return
        val every = touchDecimationProvider().every
        if (every != touchDecimationLogged) {
            touchDecimationLogged = every
            log("BRIDGE touch: MOVE decimation ${if (every > 1) "×$every" else "off"} (setting)", true)
        }
        touchDecimator.onTouch(action, x, y, px, py, every)
        onHuTouch(action and 0xFF)                                            // outside touchLock: no nested locks
    }

    /** Decimator output: on Delphi through the burst pacer, on other HUs straight to AA. */
    private fun routeTouch(action: Int, x: Int, y: Int, px: Int, py: Int) {
        if (huVwCns2Delphi) {
            touchPacer.onTouch(action, x, y, px, py)
            if (touchPacer.bursts == 1 && !touchPacerLogged) {
                touchPacerLogged = true
                log("BRIDGE touch: the HU sends MOVE in bursts, spreading them evenly (h425)", true)
            }
        } else {
            dispatchTouch(action, x, y, px, py)
        }
    }

    /**
     * h295, Honda Civic 11 (20772121): after the reversing camera / car menu the HU silently resets its decoder and
     * sends nothing (neither PAUSE nor START), while AA in passthrough gives an IDR once every few minutes. The
     * camera/menu is a pause in CarLife touches; in normal use taps come more often. A DOWN after a pause >=
     * [H295_TOUCH_IDLE_MS] with an old IDR probably means a black screen: ask AA for a key frame at once with the full
     * NATIVE -> PROJECTED cycle (the soft PROJECTED gave no IDR on Samsung), do not close the gate, P-frames keep
     * flowing. The IDR that arrives in [onFrame] gets the SPS/PPS from CODEC_CONFIG: after a decoder reset the HU may
     * not accept a bare IDR. The time of the previous touch is read before it is updated, so the HU's second duplicate
     * DOWN (~2 ms) does not repeat the trigger.
     */
    @Synchronized
    private fun onHuTouch(act: Int) {
        val now = clockMs()
        val firstTouch = h295LastTouchAt == NEVER
        val sinceTouch = now - h295LastTouchAt
        h295LastTouchAt = now
        if (act != AapMessages.TOUCH_DOWN) return
        if (!huHonda20772121 || transcoder != null || !carlifeStarted || !gotIdr) return
        if (spliceWorks) return     // the own IDR already goes every 2 s, the NATIVE -> PROJECTED cycle would only jerk the picture under the finger
        val sinceIdr = now - lastIdrSentMs
        if (sinceIdr <= H295_IDR_STALE_MS || sinceTouch < H295_TOUCH_IDLE_MS || now - h295LastTrigger < H295_TRIGGER_MIN_MS) return
        h295LastTrigger = now
        h295TouchAt = now
        lastKeyframeRequest = now
        keyframeRequests++
        log("BRIDGE h295: a touch $sinceIdr ms without an IDR, ${if (firstTouch) "the first touch of the session" else "touch pause $sinceTouch ms"} -> keyframe cycle", true)
        peer?.requestKeyFrame()
    }

    /**
     * h295: no IDR arrived within [H295_WAIT_GIVEUP_MS] after the cycle - do not credit an unrelated IDR to it in the
     * log and the splice.
     */
    private fun h295GiveUp(now: Long) {
        if (h295TouchAt == NEVER || now - h295TouchAt <= H295_WAIT_GIVEUP_MS) return
        log("BRIDGE h295: no IDR arrived within ${H295_WAIT_GIVEUP_MS / 1000} s after the touch", true)
        h295TouchAt = NEVER
    }

    /**
     * h295: the IDR awaited after a touch goes out with SPS/PPS from CODEC_CONFIG if the frame has none. Otherwise the
     * frame goes as is.
     */
    private fun h295Prepare(b: ByteArray, types: List<Int>): ByteArray {
        if (h295TouchAt == NEVER || 5 !in types || (AnnexB.startsWithSps(b) && 8 in types)) return b
        val cfg = aaConfig ?: return b
        return AnnexB.glue(cfg, b)
    }

    private var spsCropKickAt = NEVER              // h529: when to request a repeat IDR after the first one in a CarLife session
    private var spsCropKickBase = NEVER            // when that first IDR went out: an own IDR after it replaces the repeat
    private var spsCropKickDeferred = false        // the repeat has already been postponed once to wait for the own IDR
    private var sessionKickDone = false            // a repeat IDR is already scheduled in this CarLife session; after PAUSE/START the bridge sends a cycle anyway
    private var spsCropSrc: ByteArray? = null      // the last source SPS from AA and its rewritten version (null = failed)
    private var spsCropDst: ByteArray? = null

    /**
     * Passthrough with margins (WIDE*, R1024 with the SPS crop on, h529): AA's margins are added to the crop of every
     * SPS, the HU decoder cuts them off. If the SPS cannot be parsed, the original goes out (the HU shows the frame
     * with margins), the reason is logged once. Called only from the branch without a transcoder, so it also works on a
     * fallback from a transcoder that was not created.
     */
    private fun spsCrop(au: ByteArray): ByteArray {
        if (videoMode.crop.isNone) return au
        return SpsCrop.mapSps(au) { sps ->
            if (!sps.contentEquals(spsCropSrc)) {
                spsCropSrc = sps
                spsCropDst = cropSps(sps, "")
            }
            spsCropDst ?: sps
        }
    }

    /**
     * SPS from the AU to the log: POC, reference frames, VUI (bitstream_restriction decides whether the HU decoder
     * holds frames in the DPB).
     */
    private fun logSps(who: String, au: ByteArray) {
        for (nal in IdrSplicer.nals(au)) {
            if (nal[0].toInt() and 0x1F != 7) continue
            val d = try {
                SpsVui.parse(nal).toString()
            } catch (e: RuntimeException) {
                "could not be parsed: ${e.message}"
            }
            log("BRIDGE SPS $who: $d (${Hex.compact(nal, 48)})", true)
        }
    }

    private fun cropSps(sps: ByteArray, who: String): ByteArray? {
        val g = videoMode
        return try {
            val r = if (marginsAtBottom) SpsCrop.rewrite(sps, 0, g.marginW, 0, g.marginH)
            else SpsCrop.rewrite(sps, g.marginW / 2, g.marginW / 2, g.marginH / 2, g.marginH / 2)
            if (r.after.visibleW != g.outW || r.after.visibleH != g.outH) {
                throw SpsCrop.SpsException("visible part ${r.after.visibleW}x${r.after.visibleH}, the HU expects ${g.outW}x${g.outH}")
            }
            log("BRIDGE SPS crop$who: ${r.before} -> ${r.after}, ${sps.size} -> ${r.sps.size} B", true)
            r.sps
        } catch (e: SpsCrop.SpsException) {
            log("BRIDGE SPS crop$who not applied (${e.message}), SPS ${sps.joinToString("") { "%02x".format(it) }} goes as is", true)
            null
        }
    }

    /**
     * The placeholder in passthrough with SPS crop is encoded in the AA frame (aaW×aaH) and cut by the same crop (h529,
     * Mazda 20622116): the HU configures its decoder by the first SPS after START and cannot handle a frame size change
     * mid-stream, after a 1728x648 placeholder the 1920x1088 AA stream came out as a mess of dots until the next
     * PAUSE/START.
     */
    val stubInAaGeometry: Boolean get() = !transcodeEnabled && !videoMode.crop.isNone

    /**
     * Top-left corner of the visible part of the AA frame with the SPS crop: the placeholder draws its caption there.
     */
    val spsCropOrigin: Pair<Int, Int> get() = if (marginsAtBottom) 0 to 0 else videoMode.marginW / 2 to videoMode.marginH / 2

    private var stubCropSrc: ByteArray? = null     // same as spsCropSrc/Dst, for the placeholder encoder's SPS (the encoder drain thread)
    private var stubCropDst: ByteArray? = null

    /** The placeholder encoder's SPS with the same margins as AA ([stubInAaGeometry]). */
    fun stubSpsCrop(au: ByteArray): ByteArray = SpsCrop.mapSps(au) { sps ->
        if (!sps.contentEquals(stubCropSrc)) {
            stubCropSrc = sps
            stubCropDst = cropSps(sps, " of the placeholder")
        }
        stubCropDst ?: sps
    }

    private fun h295IdrSeen(before: ByteArray, after: ByteArray) {
        if (h295TouchAt == NEVER) return
        log("BRIDGE h295: IDR ${lastIdrSentMs - h295TouchAt} ms after the touch, nal=${AnnexB.nalTypes(before)} -> ${AnnexB.nalTypes(after)}", true)
        h295TouchAt = NEVER
    }

    private fun dispatchTouch(action: Int, x: Int, y: Int, px: Int, py: Int) = synchronized(touchLock) {
        val act = action and 0xFF
        val idx = action ushr 8
        if (act == AapMessages.TOUCH_DOWN || act == AapMessages.TOUCH_POINTER_DOWN) lastUserInputMs = clockMs()
        val name = if (desktopInputEnabled && act == 3) "CANCEL" else TOUCH_NAMES[act]
        if (name == null) {
            log("BRIDGE touch action=$action x=$x y=$y not forwarded (no AA counterpart)", false)
            return@synchronized
        }
        if (peer == null) {
            log("BRIDGE touch $name $x,$y ignored: AA is not connected", false)
            fingers.clear()
            return@synchronized
        }
        val second = px != 0 || py != 0
        when (act) {
            3 -> {
                if (fingers.isNotEmpty()) sendFingers(act, 0, name)
                fingers.clear()
            }
            AapMessages.TOUCH_DOWN -> {
                if (fingers.isNotEmpty()) {
                    // Some HUs repeat DOWN while the finger is still on the screen: a second DOWN would cut the drag
                    val (ax, ay) = videoMode.mapTouch(x, y)
                    emitTouch(act, 0, listOf(TouchPoint(fingers[0].id, ax, ay)))
                    return@synchronized
                }
                fingers.add(Finger(0, x, y))
                sendFingers(act, 0, name)
            }
            AapMessages.TOUCH_MOVE -> {
                if (fingers.isEmpty()) return@synchronized            // no finger is down: nothing to move
                fingers[0].set(x, y)
                if (fingers.size > 1 && second) fingers[1].set(px, py)
                sendFingers(act, 0, name)
            }
            AapMessages.TOUCH_POINTER_DOWN -> {
                if (fingers.size >= 2 || idx > 1) {
                    log("BRIDGE touch $name action=$action: more than two fingers are not forwarded", false)
                    return@synchronized
                }
                if (fingers.isEmpty()) return@synchronized
                val pos = idx.coerceAtMost(fingers.size)
                val fresh = Finger(if (fingers[0].id == 0) 1 else 0, x, y)
                fingers.add(pos, fresh)
                fingers[0].set(x, y)
                if (second) fingers[1].set(px, py) else if (fingers[1] === fresh) fresh.set(x, y)
                sendFingers(act, pos, name)
            }
            AapMessages.TOUCH_POINTER_UP -> {
                if (fingers.size < 2 || idx > 1) {
                    log("BRIDGE touch $name action=$action: fingers ${fingers.size}, not forwarded", false)
                    return@synchronized
                }
                fingers[0].set(x, y)
                if (second) fingers[1].set(px, py)
                sendFingers(act, idx, name)
                fingers.removeAt(idx)
            }
            else -> {                                              // UP of the last finger
                if (fingers.size > 1) {                            // POINTER_UP lost: lift the second finger first
                    sendFingers(AapMessages.TOUCH_POINTER_UP, 1, "POINTER_UP")
                    fingers.removeAt(1)
                }
                if (fingers.isEmpty()) return@synchronized
                fingers[0].set(x, y)
                sendFingers(act, 0, name)
                fingers.clear()
            }
        }
    }

    /** All active fingers -> AA in one event; for a single finger the log is the same as before multi-touch. */
    private fun sendFingers(act: Int, index: Int, name: String) {
        val mode = videoMode
        val points = fingers.map { f ->
            val (ax, ay) = mode.mapTouch(f.x, f.y)
            TouchPoint(f.id, ax, ay)
        }
        val ui = act != AapMessages.TOUCH_MOVE
        if (points.size == 1) {
            val f = fingers[0]
            val a = points[0]
            if (a.x == f.x && a.y == f.y) log("BRIDGE touch $name ${f.x},${f.y} -> AA", ui)
            else log("BRIDGE touch $name HU ${f.x},${f.y} -> AA ${a.x},${a.y} (${mode.label})", ui)
        } else {
            val gu = fingers.joinToString(" ") { "#${it.id} ${it.x},${it.y}" }
            val aa = points.joinToString(" ") { "#${it.id} ${it.x},${it.y}" }
            log("BRIDGE touch $name[$index] fingers ${points.size}: HU $gu -> AA $aa (${mode.label})", ui)
        }
        emitTouch(act, index, points)
    }

    /** HU TOUCH_CAR_HARD_KEY_CODE (wheel buttons) -> AA: an Android KeyEvent press per [HARD_KEY_TO_ANDROID]. */
    fun onCarlifeHardKey(code: Int) {
        lastUserInputMs = clockMs()
        HARD_KEY_TO_ROTARY[code]?.let { delta ->
            val p = peer
            if (p == null) {
                log("BRIDGE knob keycode=$code ignored: AA is not connected", true)
                return
            }
            log("BRIDGE knob keycode=$code -> AA rotary $delta", true)
            p.sendRotary(delta)
            return
        }
        val call = if (huVwCns2Delphi) currentCall() else PhoneCall.IDLE
        if (code == HARD_KEY_MEDIA_STOP) muteMediaOnCall("the HU sent keycode=$code")
        val android = if (mapHomeKey && code == 0x01) 3 else delphiKey(code, call) ?: HARD_KEY_TO_ANDROID[code]
        if (call == PhoneCall.ACTIVE && code == HARD_KEY_SEEK_SUB) {
            log("BRIDGE wheel keycode=$code: a call is active, not sending it back", true)
            return
        }
        if (android == null) {
            log("BRIDGE wheel keycode=$code: no AA counterpart, ignored", true)
            return
        }
        val p = peer
        if (p == null) {
            log("BRIDGE wheel keycode=$code ignored: AA is not connected", true)
            return
        }
        if (android == KEYCODE_SEARCH && voiceKeyBounce("wheel keycode=$code")) return
        val note = if (call != PhoneCall.IDLE) " (call ${call.name})" else ""
        log("BRIDGE wheel keycode=$code -> AA KEYCODE $android$note", true)
        p.sendKey(android)
    }

    /**
     * LAUNCH_MODE_PHONE: the handset button on the wheel of the Kia 20032131 (h672), sent twice within 200 ms. A second
     * CALL would dial. What it means elsewhere is not known, so it is only logged.
     */
    fun onCarlifeLaunchPhone() {
        if (!huKia20032131) return log("BRIDGE LAUNCH_MODE_PHONE: not known for this HU, ignored", false)
        val now = clockMs()
        val again = lastLaunchPhoneMs != NEVER && now - lastLaunchPhoneMs < LAUNCH_PHONE_DEBOUNCE_MS
        lastLaunchPhoneMs = now
        if (!again) onCarlifeHardKey(HARD_KEY_PHONE_CALL)
    }

    /**
     * HU_GEAR_INFO: after the reversing camera the Kia 20032131 (h672) shows its own logo until a key frame comes. true:
     * it has just left R and needs one.
     */
    @Synchronized
    fun onHuGear(gear: Int?): Boolean {
        val before = huGear
        huGear = gear ?: -1
        return huKia20032131 && before == GEAR_REVERSE && gear != GEAR_REVERSE
    }

    /**
     * Newer VW wheels have no handset button: while ringing or during a call, the seek buttons handle the call.
     * As on a phone: green on the left, red on the right. Ringing: back = answer (CALL), forward = reject (ENDCALL).
     * In a call: forward = hang up.
     * There is no pause button either: the HU sends a held seek as keycode 0, outside a call that is pause/play.
     * Only VW CNS2 Delphi 20082114 ([huVwCns2Delphi], a tester); on other HUs everything is as before.
     */
    private fun delphiKey(code: Int, call: PhoneCall): Int? = when {
        !huVwCns2Delphi -> null
        call == PhoneCall.IDLE && code == HARD_KEY_SEEK_HOLD -> KEYCODE_MEDIA_PLAY_PAUSE
        call == PhoneCall.RINGING && code == HARD_KEY_SEEK_SUB -> KEYCODE_CALL
        call != PhoneCall.IDLE && code == HARD_KEY_SEEK_ADD -> KEYCODE_ENDCALL
        else -> null
    }

    /**
     * VW CNS2 Delphi (h425) sends VR_START twice within 1-2 ms: the second KEYCODE_SEARCH closes the assistant
     * that was just opened. Voice button repeats more frequent than [VOICE_KEY_DEBOUNCE_MS] are swallowed.
     */
    private fun voiceKeyBounce(what: String): Boolean {
        val now = clockMs()
        val dup = now - lastVoiceKeyMs < VOICE_KEY_DEBOUNCE_MS
        if (dup) log("BRIDGE $what: voice button repeated after ${now - lastVoiceKeyMs} ms, swallowed", true)
        else lastVoiceKeyMs = now
        return dup
    }

    /**
     * MODULE_CONTROL VR=1 from the HU (voice button) -> AA KEYCODE_SEARCH: AA opens the assistant and asks for the
     * microphone itself.
     */
    fun onCarlifeVoiceKey() {
        lastUserInputMs = clockMs()
        val p = peer
        if (p == null) {
            log("BRIDGE voice button ignored: AA is not connected", true)
            return
        }
        if (voiceKeyBounce("voice button (MODULE_CONTROL VR=1)")) return
        log("BRIDGE voice button (MODULE_CONTROL VR=1) -> AA KEYCODE $KEYCODE_SEARCH", true)
        p.sendKey(KEYCODE_SEARCH)
    }

    // --- AA events ---
    @Synchronized
    fun onAaConnecting() {
        resetTranscodeForAa()
        spliceReset()
        gotIdr = false
        aaConfig = null
        aaVideoSeen = false
    }

    @Synchronized
    fun onAaEnded(established: Boolean) {
        meta.onAaEnded()
        stopAllAudio("AA ended")
        resetTranscodeForAa()
        spliceReset()
        val wasAa = active == Source.AA
        gotIdr = false
        aaConfig = null
        aaVideoSeen = false
        if (established || wasAa) placeholderText = disconnectedText
        if (wasAa || established) {
            active = Source.PLACEHOLDER
            log("BRIDGE AA ended: source -> placeholder '$placeholderText'", true)
            link.showPlaceholder(placeholderText)
        }
    }

    // --- AA audio ---
    private fun carlifeChannel(aaChan: Int): Int? = when (aaChan) {
        AapMessages.CH_AUDIO_MEDIA -> CarlifeAudio.CH_MEDIA
        AapMessages.CH_AUDIO_SPEECH -> CarlifeAudio.CH_TTS      // navigation prompts / voice
        else -> null                                              // SYSTEM (5): AA system sounds are not sent to the HU
    }

    private fun chName(ch: Int) = if (ch == CarlifeAudio.CH_MEDIA) "MEDIA" else "TTS"

    @Synchronized
    override fun onAudioStart(chan: Int) {
        if (!audioViaUsb || desktopInputEnabled && telephonyCall?.let { it != PhoneCall.IDLE } == true) return
        log("BRIDGE AA audio START ch$chan (${AapMessages.channelName(chan)}) -> CarLife ${carlifeChannel(chan)?.let { chName(it) } ?: "not forwarded"}", true)
        if (carlifeChannel(chan) == CarlifeAudio.CH_MEDIA) releaseHuPause("AA MEDIA START")
        if (carlifeChannel(chan) == CarlifeAudio.CH_TTS) ttsPendingStop = false
        if (carlifeChannel(chan) == CarlifeAudio.CH_TTS && ttsStopTimer.cancel()) {
            log("BRIDGE TTS STOP cancelled: SPEECH START before ${TTS_STOP_DELAY_MS} ms passed, not repeating INIT", true)
        }
    }

    @Synchronized
    override fun onAudioData(chan: Int, pcm: ByteArray, ptsUs: Long) {
        val ch = carlifeChannel(chan)
        if (desktopInputEnabled && ch == CarlifeAudio.CH_MEDIA &&
            telephonyCall?.let { it != PhoneCall.IDLE } == true) return
        if (ch == null || !audioViaUsb || !carlifeStarted) {
            audioDropped++
            if (audioDropped <= 2 || audioDropped % 500 == 0L) {
                val why = when {
                    ch == null -> "SYSTEM channel"
                    !audioViaUsb -> "audio over USB is off/BT"
                    else -> "no CarLife START yet"
                }
                log("BRIDGE AA audio ch$chan ${pcm.size} B not forwarded ($why), dropped in total $audioDropped", false)
            }
            return
        }
        if (ch == CarlifeAudio.CH_TTS && (vrReply || (huVwCns2Delphi && voice && micModeProvider() != MicMode.PHONE))) {
            sendVrReply(chan, pcm)
            return
        }
        if (ch == CarlifeAudio.CH_TTS) {
            if (ttsStopTimer.cancel()) log("BRIDGE TTS STOP cancelled: ch$chan data before ${TTS_STOP_DELAY_MS} ms passed, not repeating INIT", true)
        } else if (!admitMedia()) {
            return
        }
        if (ch == CarlifeAudio.CH_MEDIA && volumeByTouch) carVolume.apply(pcm)
        if (audioInited[ch] != true) {
            val setting = if (ch == CarlifeAudio.CH_MEDIA) musicRateProvider() else MusicRate.AUTO
            val rate = when {
                ch != CarlifeAudio.CH_MEDIA -> 16000
                huPioneerRm56 -> MEDIA_RATE_PIONEER_RM56    // regardless of the setting: the HU's USB cannot handle video + music
                else -> setting.hz ?: if (huHyundaiCn7) MEDIA_RATE_CN7 else MEDIA_RATE
            }
            val channels = if (ch == CarlifeAudio.CH_MEDIA) 2 else 1
            if (ch == CarlifeAudio.CH_TTS && NAVI_STATUS_ENABLED) {
                ttsNaviHeld = true
                // like MD: sends MODULE_STATUS NAVI=1 before TTS and holds it
                if (!naviSent && link.sendModuleStatus(CarlifeAudio.MODULE_NAVI, 1)) {
                    naviSent = true
                    naviRaised()
                    log("BRIDGE CarLife MODULE_STATUS NAVI=1 (before TTS INIT)", true)
                }
            }
            if (ch == CarlifeAudio.CH_TTS && huVwCns2Delphi && naviSent) {
                val wait = TTS_INIT_AFTER_NAVI_MS - (clockMs() - naviRaisedAt)
                if (ttsInitTimer.pending || wait > 0) {
                    if (!ttsInitTimer.pending) {
                        log("BRIDGE TTS INIT $wait ms after NAVI=1 (h425), buffering speech", true)
                        ttsInitTimer.start(wait) { flushTtsPending() }
                    }
                    ttsPendingChan = chan
                    ttsPending.add(pcm.copyOf())
                    return
                }
            }
            if (!link.sendAudio(ch, CarlifeAudio.initType(ch), CarlifeAudio.initBody(rate, channels, 16))) {
                audioDropped++
                return
            }
            audioInited[ch] = true
            log("BRIDGE CarLife ${chName(ch)} INIT ${rate}Hz ${channels}ch 16bit (0x%08x)".format(CarlifeAudio.initType(ch)), true)
            if (ch == CarlifeAudio.CH_TTS) {
                val prerollMs = ttsPrerollProvider().ms ?: if (huVw20082120) TTS_PREROLL_MS else 0
                if (prerollMs > 0) sendTtsPreroll(prerollMs)
                ttsPackets = 0
                mediaGuard = false
                mediaReleaseTimer.cancel()
            } else {
                mediaPaused = false
                mediaGateDrops = 0
                // the rate is fixed at MEDIA INIT; every new INIT starts the stream from scratch
                resampler = if (rate == MEDIA_RATE) null else resampler?.takeIf { it.outRate == rate }?.also { it.reset() } ?: MusicResampler(rate)
                if (rate != MEDIA_RATE && rate != mediaRateLogged) {
                    val why = when {
                        huPioneerRm56 -> "auto: Pioneer RM56E8B"
                        setting.hz != null -> "setting"
                        else -> "auto: Hyundai CN7"
                    }
                    log("BRIDGE music $rate Hz, resample $MEDIA_RATE→$rate ($why)", true)
                }
                mediaRateLogged = rate
                musicStatus(1)
            }
        }
        var out = pcm
        if (ch == CarlifeAudio.CH_MEDIA) {
            val eq = eqProvider()
            if (eq != eqLogged) {
                eqLogged = eq
                log("BRIDGE EQ: ${if (eq.isFlat) "no processing" else "bands ${eq.bandsCsv()} dB, preamp ${eq.preamp} dB"}", false)
            }
            equalizer.update(eq)
            equalizer.process(pcm)
            val rs = resampler
            if (rs != null) {
                out = rs.process(pcm)
                if (out.isEmpty()) return
            }
        }
        val chunkMax = when (ch) {
            CarlifeAudio.CH_MEDIA -> mediaChunkProvider().bytes ?: CarlifeAudio.MAX_CHUNK
            CarlifeAudio.CH_TTS -> voiceChunkMax()
            else -> CarlifeAudio.MAX_CHUNK
        }
        if (ch == CarlifeAudio.CH_MEDIA && chunkMax != mediaChunkLogged) {
            mediaChunkLogged = chunkMax
            log("BRIDGE music: packets of $chunkMax B (setting)", true)
        }
        var off = 0
        while (off < out.size) {
            val n = minOf(chunkMax, out.size - off)
            val chunk = if (off == 0 && n == out.size) out else out.copyOfRange(off, off + n)
            val sent = if (desktopInputEnabled && ch == CarlifeAudio.CH_MEDIA)
                link.sendAudioAt(ch, CarlifeAudio.dataType(ch), chunk, ptsUs + off * 1_000_000L / (mediaRateLogged * 4L))
            else link.sendAudio(ch, CarlifeAudio.dataType(ch), chunk)
            if (!sent) {
                audioDropped++
            } else {
                audioBytes += n
            }
            off += n
        }
        val c = (audioLogged[ch] ?: 0L) + 1
        audioLogged[ch] = c
        if (c <= 2 || c % 200 == 0L) log("BRIDGE AA audio ch$chan ${pcm.size} B -> CarLife ${chName(ch)} (#$c, total ${audioBytes / 1024} KiB)", false)
        if (ch == CarlifeAudio.CH_TTS && ++ttsPackets <= TTS_DIAG_PACKETS) {
            val (peak, rms) = CarlifeAudio.pcm16Stats(pcm)
            log("BRIDGE TTS packet #$ttsPackets: ${pcm.size} B, peak=$peak rms=%.1f${if (peak == 0) " (ALL ZEROS)" else ""}".format(Locale.ROOT, rms), false)
        }
    }

    @Synchronized
    fun onCapturedAudioPause() {
        link.dropQueuedMedia()
        pendingMediaPause = false
        if (audioInited[CarlifeAudio.CH_MEDIA] == true) pauseMedia("Android call owns playback output")
    }

    @Synchronized
    override fun onAudioStop(chan: Int) {
        val ch = carlifeChannel(chan) ?: return
        log("BRIDGE AA audio STOP ch$chan", true)
        if (ch == CarlifeAudio.CH_TTS && ttsInitTimer.pending) {
            ttsPendingStop = true
            log("BRIDGE TTS STOP after the buffered speech was sent (${ttsPending.sumOf { it.size }} B)", true)
            return
        }
        if (vrReply && ch == CarlifeAudio.CH_TTS) {
            vrReply = false
            link.sendAudio(CarlifeAudio.CH_VR, CarlifeAudio.VR_STOP, ByteArray(0))
            log("BRIDGE CarLife VR STOP (0x%08x)".format(CarlifeAudio.VR_STOP), true)
            vrModuleOff("the last VR STOP after a voice session")
            return
        }
        if (ch == CarlifeAudio.CH_MEDIA) {
            requestMediaPause("AA STOP ch$chan")
        } else if (TTS_DEBOUNCE_ENABLED) {
            if (audioInited[ch] == true && !ttsStopTimer.pending) {
                log("BRIDGE CarLife TTS STOP delayed by ${TTS_STOP_DELAY_MS} ms", true)
                ttsStopTimer.start(TTS_STOP_DELAY_MS) { ttsStopNow() }
            }
        } else {
            stopAudio(ch)
        }
    }

    /**
     * AA speech during a voice session -> the VR channel (VR_INIT 16 kHz mono, VR_DATA), like a Baidu assistant reply.
     * VW CNS2 Delphi (h425) does not play assistant speech that arrives on TTS right after microphone recording.
     */
    private fun sendVrReply(chan: Int, pcm: ByteArray) {
        if (!vrReply) {
            if (audioInited[CarlifeAudio.CH_TTS] == true) stopAudio(CarlifeAudio.CH_TTS)
            if (!link.sendAudio(CarlifeAudio.CH_VR, CarlifeAudio.VR_INIT, CarlifeAudio.initBody(16000, 1, 16))) {
                audioDropped++
                return
            }
            vrReply = true
            ttsPackets = 0
            log("BRIDGE CarLife VR INIT 16000Hz 1ch 16bit (0x%08x): AA speech ch$chan in a voice session".format(CarlifeAudio.VR_INIT), true)
        }
        val chunkMax = voiceChunkMax()
        var off = 0
        while (off < pcm.size) {
            val n = minOf(chunkMax, pcm.size - off)
            val chunk = if (off == 0 && n == pcm.size) pcm else pcm.copyOfRange(off, off + n)
            if (!link.sendAudio(CarlifeAudio.CH_VR, CarlifeAudio.VR_DATA, chunk)) audioDropped++ else audioBytes += n
            off += n
        }
        if (++ttsPackets <= TTS_DIAG_PACKETS) log("BRIDGE VR packet #$ttsPackets: ${pcm.size} B", false)
    }

    /**
     * h425: after a reply on the VR channel VW CNS2 Delphi leaves the volume buttons on the voice channel until the
     * cable is replugged. MODULE_STATUS VR=0 goes out when the microphone closes, but the VR reply comes after it:
     * repeat VR=0 once both the AA voice session has ended and the VR stream is closed.
     */
    private fun vrModuleOff(why: String) {
        if (!huVwCns2Delphi || voice || vrReply) return
        if (link.sendModuleStatus(CarlifeAudio.MODULE_VR, 0)) log("BRIDGE CarLife MODULE_STATUS VR=0 ($why)", true)
    }

    // --- Assistant voice session: MEDIA paused, data not forwarded; exit with burst smoothing 2/2/1/2/2 ---
    @Synchronized
    override fun onVoiceSession(status: Int) {
        if (!VOICE_SESSION_ENABLED) return
        when (status) {
            1 -> {
                val cancelled = voiceExitTimer.cancel()
                if (!voice) {
                    voice = true
                    log("BRIDGE voice session: start, MEDIA paused, MEDIA data not forwarded", true)
                    requestMediaPause("voice session")
                } else if (cancelled) {
                    log("BRIDGE voice session: exit cancelled (status=1 again)", true)
                }
            }
            2 -> if (voice && !voiceExitTimer.pending) {
                voiceExitTimer.start(VOICE_EXIT_DELAY_MS) {
                    voice = false
                    log("BRIDGE voice session: exit, MEDIA will come back through INIT on the first data", true)
                    vrModuleOff("leaving the voice session")
                }
            }
            else -> log("BRIDGE voice session: unknown status=$status, ignored", false)
        }
    }

    // --- MEDIA control packets (PAUSE) go in turn: not while TTS is initialized or until TTS_STOP+300 ms ---
    private fun mediaBlocked() = TTS_DEBOUNCE_ENABLED && (audioInited[CarlifeAudio.CH_TTS] == true || mediaGuard)

    /** Desired MEDIA state = paused: immediately or, while TTS is busy, after TTS_STOP+300 ms. */
    private fun requestMediaPause(why: String) {
        if (audioInited[CarlifeAudio.CH_MEDIA] != true) {
            pendingMediaPause = false
            return
        }
        if (mediaBlocked()) {
            pendingMediaPause = true
            log("BRIDGE MEDIA pause postponed ($why): TTS is busy, applying it after TTS_STOP+${MEDIA_AFTER_TTS_MS} ms", true)
            return
        }
        pendingMediaPause = false
        pauseMedia(why)
    }

    private fun pauseMedia(why: String) {
        if (!MEDIA_PAUSE_ENABLED) {
            stopAudio(CarlifeAudio.CH_MEDIA)
            return
        }
        audioInited[CarlifeAudio.CH_MEDIA] = false
        mediaPaused = true
        link.sendAudio(CarlifeAudio.CH_MEDIA, CarlifeAudio.MEDIA_PAUSE, ByteArray(0))
        log("BRIDGE CarLife MEDIA PAUSE (0x%08x), $why".format(CarlifeAudio.MEDIA_PAUSE), true)
        musicStatus(0)
    }

    /** The speech packet size, set explicitly or chosen by HU; null = as AA delivers it (Auto on other HUs). */
    private fun voiceChunkOverride(): Int? = voiceChunkProvider().bytes ?: if (huVwCns2Delphi) VOICE_CHUNK_DELPHI else null

    /** The speech packet size (VR reply and TTS) for the current send; a change of value is logged once. */
    private fun voiceChunkMax(): Int {
        val size = voiceChunkOverride() ?: CarlifeAudio.MAX_CHUNK
        if (size != voiceChunkLogged) {
            voiceChunkLogged = size
            log("BRIDGE voice: packets of $size B (${if (voiceChunkProvider().bytes != null) "setting" else "auto for the HU"})", true)
        }
        return size
    }

    /**
     * Silence right after TTS_INIT (VW CNS3 20082122, h222: hiss at the start of a prompt). Baidu buffers the phrase
     * and sends it in 4096 B packets faster than real time (NaviTTSController.splitAndSendTTSData), so the HU has a
     * reserve; AA delivers speech in real time from the first packet, no reserve. Zeros let the HU open the path on
     * silence and keep the buffer [ms] ahead until the end of the phrase. The zero chunks are cut to the voice packet
     * size if it is set (setting or auto-1024 on Delphi), otherwise TTS_PREROLL_CHUNK.
     */
    private fun sendTtsPreroll(ms: Int) {
        val zeros = ByteArray((ms * TTS_BYTES_PER_SEC / 1000) and 1.inv())
        val chunkMax = voiceChunkOverride() ?: TTS_PREROLL_CHUNK
        var off = 0
        while (off < zeros.size) {
            val n = minOf(chunkMax, zeros.size - off)
            if (!link.sendAudio(CarlifeAudio.CH_TTS, CarlifeAudio.TTS_DATA, zeros.copyOfRange(off, off + n))) {
                log("BRIDGE TTS pre-roll: the queue is full, sent ${off * 1000 / TTS_BYTES_PER_SEC} of $ms ms", true)
                return
            }
            off += n
        }
        log("BRIDGE TTS pre-roll $ms ms of silence (${zeros.size} B) after INIT", true)
    }

    /**
     * The [ttsInitTimer] expired: the buffered speech goes the usual way (INIT, pre-roll, data), then the delayed STOP.
     */
    private fun flushTtsPending() {
        val chunks = ttsPending.toList()
        ttsPending.clear()
        val stop = ttsPendingStop
        ttsPendingStop = false
        log("BRIDGE TTS: sending the buffered speech ${chunks.sumOf { it.size }} B (${chunks.size} packets)", true)
        for (c in chunks) onAudioData(ttsPendingChan, c, 0)
        if (stop) onAudioStop(ttsPendingChan)
    }

    private fun dropTtsPending() {
        ttsInitTimer.cancel()
        ttsPending.clear()
        ttsPendingStop = false
    }

    /** The actual TTS_STOP (debounce timer); after it MEDIA packets wait another MEDIA_AFTER_TTS_MS. */
    private fun ttsStopNow() {
        stopAudio(CarlifeAudio.CH_TTS)
        mediaGuard = true
        mediaReleaseTimer.start(MEDIA_AFTER_TTS_MS) {
            mediaGuard = false
            if (pendingMediaPause) {
                pendingMediaPause = false
                if (audioInited[CarlifeAudio.CH_MEDIA] == true) pauseMedia("postponed pause after TTS")
            }
        }
    }

    /**
     * VW CNS2 Delphi (h425): on an incoming call the HU goes to its own call and stops taking MEDIA. The AA music tail
     * (~3 s before MEDIA_STOP) clogged the shared USB stream: video and audio stalled for ~20 s, sometimes EIO. If
     * music is paused beforehand, there is no problem (a tester, log 24.10 22:13). So on a call MEDIA PAUSE right away
     * and the tail is not forwarded until AA play.
     */
    @Synchronized
    private fun muteMediaOnCall(why: String) {
        if (!huVwCns2Delphi || huPausedAa || !carlifeStarted) return
        val call = currentCall()
        if (call == PhoneCall.IDLE) return
        muteMedia(call, why)
    }

    /**
     * The core of [muteMediaOnCall]: the call is already recognized; the MEDIA_DATA tail is thrown out of the USB queue
     * before it clogs the HU.
     */
    private fun muteMedia(call: PhoneCall, why: String) {
        if (!audioViaUsb) return
        huPausedAa = true
        callPausedAa = true
        resumeOnHuMusic = false
        val dropped = link.dropQueuedMedia()
        log("BRIDGE call ${call.name} ($why): MEDIA paused, not forwarding the AA music tail, MEDIA_DATA removed from the USB queue: $dropped (h425)", true)
        requestMediaPause("a call on the phone")
    }

    /**
     * Call state from TelephonyManager (CALL_STATE_*: 0 IDLE, 1 RINGING, 2 OFFHOOK), called by CarLifeSession before it
     * reports the call to the HU. On Delphi RINGING/OFFHOOK mutes MEDIA right away, without waiting for the AA player
     * and AudioManager.mode to change. IDLE after our call pause: if the AA player is playing, we clear the pause
     * ourselves - there may be no play event when the call was dropped before the player stopped.
     */
    @Synchronized
    fun onPhoneCallState(state: Int) {
        val call = when (state) {
            CallStateSource.RINGING -> PhoneCall.RINGING
            CallStateSource.OFFHOOK -> PhoneCall.ACTIVE
            else -> PhoneCall.IDLE
        }
        val prev = telephonyCall
        telephonyCall = call
        if (prev == call) return
        if (desktopInputEnabled) {
            // Telephony can precede the audio-mode callback. Give native HFP the route before telling the HU.
            if (call != PhoneCall.IDLE) onCapturedAudioPause()
            return
        }
        if (call != PhoneCall.IDLE) {
            when {
                !huVwCns2Delphi -> log("BRIDGE call ${call.name} (telephony): not VW CNS2 Delphi, leaving MEDIA alone", true)
                !carlifeStarted -> log("BRIDGE call ${call.name} (telephony): no CarLife START yet, nothing to silence", true)
                huPausedAa -> log("BRIDGE call ${call.name} (telephony): MEDIA is already paused", true)
                else -> muteMedia(call, "telephony")
            }
        } else if (callPausedAa) {
            if (meta.playing) releaseHuPause("the call ended, the AA player is playing")
            else log("BRIDGE the call ended: the AA player is stopped, keeping MEDIA paused until play", true)
        } else if (prev != null) {
            log("BRIDGE the call ended (telephony): the MEDIA pause was not caused by the call, leaving it alone", false)
        }
    }

    /** Whether to let MEDIA_DATA through; no = data dropped (voice / waiting for INIT after TTS). */
    private fun admitMedia(): Boolean {
        val why = when {
            VOICE_SESSION_ENABLED && voice -> "a voice session is running"
            huPausedAa -> "the HU is on its own source, AA is paused (buffer tail)"
            audioInited[CarlifeAudio.CH_MEDIA] != true && mediaBlocked() -> "TTS is busy, MEDIA waits for INIT"
            else -> null
        }
        if (why != null) {
            mediaGateDrops++
            if (mediaGateDrops == 1L || mediaGateDrops % 500 == 0L) log("BRIDGE AA audio MEDIA data dropped: $why (#$mediaGateDrops)", false)
            return false
        }
        if (pendingMediaPause) {
            pendingMediaPause = false
            log("BRIDGE postponed MEDIA pause cancelled: data is flowing again", true)
        }
        return true
    }

    private fun musicStatus(status: Int) {
        if (MODULE_MUSIC_ENABLED) link.sendModuleStatus(CarlifeAudio.MODULE_MUSIC, status)
    }

    /** The AA player changed state (ch9). MODULE_STATUS MUSIC follows MEDIA INIT/PAUSE, not the player. */
    private fun musicByState(playing: Boolean) {
        if (!audioViaUsb) return
        if (playing) releaseHuPause("AA started playing")
        else {
            log("BRIDGE the AA player stopped: our KEYCODE $KEYCODE_MEDIA_PAUSE ${ago(lastPauseKeyMs)}, user input ${ago(lastUserInputMs)}, BT HFP ${ago(lastHfpConnectMs)}", true)
            muteMediaOnCall("the AA player stopped")
        }
    }

    /** The route holds / releases NAVI. NAVI=0 goes out only when TTS does not hold it either. */
    private fun routeNavi(on: Boolean) {
        if (!ROUTE_NAVI_STATUS_ENABLED) {
            routeNaviHeld = false
            if (on) log("BRIDGE route: not sending MODULE_STATUS NAVI=1 (only around TTS)", false)
            return
        }
        if (huDesayG6S) {
            routeNaviHeld = false
            if (on) log("BRIDGE route: not sending MODULE_STATUS NAVI=1 (Desay G6S: it mutes the radio)", false)
            return
        }
        routeNaviHeld = on
        if (on) naviEndPending = false
        if (on && !naviSent) {
            if (link.sendModuleStatus(CarlifeAudio.MODULE_NAVI, 1)) {
                naviSent = true
                naviRaised()
                log("BRIDGE CarLife MODULE_STATUS NAVI=1 (route)", true)
            }
        } else if (!on && naviSent && !ttsNaviHeld) {
            naviSent = false
            link.sendModuleStatus(CarlifeAudio.MODULE_NAVI, 0)
            log("BRIDGE CarLife MODULE_STATUS NAVI=0 (route ended)", true)
        } else if (!on && naviSent) {
            naviEndPending = true
            log("BRIDGE route ended, TTS holds NAVI=1", false)
        }
    }

    private fun stopAudio(ch: Int) {
        if (ch == CarlifeAudio.CH_TTS) {
            ttsStopTimer.cancel()
            dropTtsPending()
        }
        val wasInited = audioInited[ch] == true
        if (wasInited || (ch == CarlifeAudio.CH_MEDIA && mediaPaused)) {
            audioInited[ch] = false
            if (ch == CarlifeAudio.CH_MEDIA) {
                mediaPaused = false
                if (wasInited) musicStatus(0)
            }
            link.sendAudio(ch, CarlifeAudio.stopType(ch), ByteArray(0))
            log("BRIDGE CarLife ${chName(ch)} STOP (0x%08x)".format(CarlifeAudio.stopType(ch)), true)
        }
        if (ch == CarlifeAudio.CH_TTS) releaseTtsNavi()
    }

    /**
     * TTS ended: NAVI is no longer needed for it. If the route has already ended (the last "You have arrived" played
     * after INACTIVE), NAVI=0 goes out here, otherwise the cluster stays in navigation until the end of the session.
     */
    private fun releaseTtsNavi() {
        ttsNaviHeld = false
        if (naviEndPending && naviSent && !routeNaviHeld) {
            naviEndPending = false
            naviSent = false
            link.sendModuleStatus(CarlifeAudio.MODULE_NAVI, 0)
            log("BRIDGE CarLife MODULE_STATUS NAVI=0 (TTS ended, no route)", true)
        }
    }

    /** Reset of the CarLife session's audio state (START / close): the link is already new or dead, nothing is sent. */
    private fun resetAudio() {
        audioInited.clear()
        ttsStopTimer.cancel()
        dropTtsPending()
        mediaReleaseTimer.cancel()
        naviSent = false
        naviEndPending = false
        ttsNaviHeld = false
        mediaPaused = false
        mediaGuard = false
        pendingMediaPause = false
        mediaGateDrops = 0
    }

    private fun stopAllAudio(why: String) {
        dropTtsPending()
        ttsStopTimer.cancel()
        mediaReleaseTimer.cancel()
        voiceExitTimer.cancel()
        voice = false
        mediaGuard = false
        pendingMediaPause = false
        if (audioInited.values.any { it } || mediaPaused) log("BRIDGE stopping CarLife audio: $why", true)
        stopAudio(CarlifeAudio.CH_MEDIA)
        stopAudio(CarlifeAudio.CH_TTS)
        if (vrReply) {
            vrReply = false
            link.sendAudio(CarlifeAudio.CH_VR, CarlifeAudio.VR_STOP, ByteArray(0))
            vrModuleOff(why)
        }
        ttsNaviHeld = false
        if (naviSent && !routeNaviHeld) {
            naviSent = false
            link.sendModuleStatus(CarlifeAudio.MODULE_NAVI, 0)
            log("BRIDGE CarLife MODULE_STATUS NAVI=0", true)
        }
    }

    // --- AA metadata ---
    @Synchronized
    override fun onMediaStatus(s: AaMediaStatus) = meta.onMediaStatus(s)

    @Synchronized
    override fun onMediaMetadata(m: AaMediaMetadata) = meta.onMediaMetadata(m)

    @Synchronized
    override fun onNavCluster(start: Boolean) = meta.onNavCluster(start)

    @Synchronized
    override fun onNavStatus(status: Int) = meta.onNavStatus(status)

    @Synchronized
    override fun onNavTurn(t: AaNavTurn) = meta.onNavTurn(t)

    @Synchronized
    override fun onNavDistance(d: AaNavDistance) = meta.onNavDistance(d)

    @Synchronized fun onMusicSourceSelected(from: CarlifeLink) {
        if (link === from && huHonda && carlifeStarted) meta.replayActiveMusic("music choice on Honda")
    }

    @Synchronized fun onDesktopMedia(from: CarlifeLink, status: AaMediaStatus?, metadata: AaMediaMetadata?) {
        if (link === from) meta.onDesktopMedia(status, metadata)
    }

    @Synchronized fun onDesktopNavigation(from: CarlifeLink, turn: AaNavTurn?, distance: AaNavDistance?) {
        if (link === from) meta.onDesktopNavigation(turn, distance)
    }

    @Synchronized fun onNavigationStreetNames(from: CarlifeLink, enabled: Boolean) {
        if (link === from) meta.setStreetNamesEnabled(enabled)
    }

    @Synchronized fun refreshDesktopNavigation(from: CarlifeLink) {
        if (link === from && carlifeStarted) meta.refreshDesktopNavigation()
    }

    // --- AA video ---
    @Synchronized
    override fun onCodecConfig(annexB: ByteArray) {
        if (desktopSurfaceEnabled) return
        aaVideoSeen = true
        aaConfig = AnnexB.normalize(annexB)
        log("BRIDGE AA CODEC_CONFIG ${annexB.size} B nal=${AnnexB.nalTypes(aaConfig!!)}", true)
        logSps("AA", aaConfig!!)
        if (carlifeStarted) transcoder?.feedConfig(aaConfig!!)
        splicer?.onConfig(aaConfig!!)
        refDecoder?.feedConfig(aaConfig!!)
    }

    @Synchronized
    override fun onFrame(annexB: ByteArray, ptsUs: Long) {
        if (desktopSurfaceEnabled) return
        aaVideoSeen = true
        if (splicePendingSeq != 0L && spliceHold) {
            spliceHeld.add(annexB)              // the own IDR is being built from the last picture: new frames wait for it
            return
        }
        aaFrame(annexB, ptsUs)
    }

    private fun aaFrame(annexB: ByteArray, ptsUs: Long) {
        if (desktopInputEnabled && desktopVideoError != null) {
            drop("desktop video stopped after encoder failure")
            return
        }
        // own IDR: the reference picture decoder and the header parser see every AA frame, before START too
        val spliced = if (spliceOn) spliceTrack(AnnexB.normalize(annexB)) else null
        if (!carlifeStarted) {
            drop("CarLife has not sent START yet")
            return
        }
        val b = spliced ?: AnnexB.normalize(annexB)
        val types = AnnexB.nalTypes(b)
        val frameAt = clockMs()
        aaFrameGapMs = if (lastAaFrameAt > 0) frameAt - lastAaFrameAt else Long.MAX_VALUE
        lastAaFrameAt = frameAt
        aaFrames++
        val t = transcoder
        if (t != null) {
            feedTranscoder(t, b, types, ptsUs)
            return
        }
        if (spliceOn && spliceReplaceNow(b, types)) return
        passthroughFrame(b, types)
        if (spliceOn) spliceRequest(fromFrame = true)
    }

    /**
     * It is time for the own IDR and AA is sending frames: this frame is not sent, the own IDR built from its picture
     * goes instead of it. Otherwise the IDR would be an extra frame after its own picture, and an HU that shows frames
     * at a constant rate accumulates it. In motion, [spliceDrop] more frames before the IDR picture are not sent
     * ([spliceDropped]) and the IDR replaces them all; if it does not work out (static picture, refusal, timeout), they
     * go out as they were, ahead of the rest.
     */
    private fun spliceReplaceNow(b: ByteArray, types: List<Int>): Boolean {
        if (!gotIdr || 5 in types || splicePendingSeq != 0L) {
            spliceFlushDropped()
            return false
        }
        if (spliceDropped.size < spliceDrop) {
            if (spliceDropped.isEmpty()) {
                if (aaFrameGapMs >= SPLICE_QUIET_MS || !spliceDue(clockMs())) return false
                spliceDroppedAt = clockMs()
            } else if (aaFrameGapMs >= SPLICE_QUIET_MS) {
                spliceFlushDropped()
                return false
            }
            spliceDropped.add(b)
            return true
        }
        spliceRequest(fromFrame = true)
        if (splicePendingSeq == 0L || !spliceHold || splicePendingSeq != spliceLastSeq) {
            spliceFlushDropped()
            return false
        }
        spliceReplaced = b
        return true
    }

    /**
     * The AA frames dropped for the own IDR go to the HU after all (there will be no IDR): in order, they have already
     * passed the splicer.
     */
    private fun spliceFlushDropped() {
        if (spliceDropped.isEmpty()) return
        val frames = ArrayList(spliceDropped)
        spliceDropped.clear()
        latStats.dropUndone++
        if (carlifeStarted) for (f in frames) passthroughFrame(f, AnnexB.nalTypes(f))
    }

    private fun passthroughFrame(b: ByteArray, types: List<Int>) {
        if (!gotIdr) {
            if (5 !in types) {
                drop("P-frame before an IDR nal=$types")
                return
            }
            val payload = spsCrop(if (AnnexB.startsWithSps(b) && 8 in types) b else {
                val cfg = aaConfig
                if (cfg == null) {
                    drop("IDR without SPS/PPS and without CODEC_CONFIG")
                    return
                }
                AnnexB.glue(cfg, b)
            })
            val takeover = active != Source.AA
            if (!(if (takeover) link.sendVideoTakeover(payload) else link.sendVideo(payload))) {
                drop("the first IDR was not accepted by CarLife (queue/closed)")
                return
            }
            gotIdr = true
            waitSince = 0
            sent++
            idrSent++
            lastIdrSentMs = clockMs()
            latStats.sent(lastIdrSentMs, own = false)
            // h529 (Vezel): the HU sometimes loses the first AA IDR right after the placeholder IDR, and the screen is
            // black until the next AA IDR (~60 s). Log 211335: same without crop (R1080), so the repeat IDR is in all
            // passthrough modes and on all HUs, but once per CarLife session: after PAUSE/START it would cause an extra
            // jolt (0.9 s of freeze frame). With the own IDR no repeat is needed, but that is decided in tick: here the
            // decoder has not produced a single picture yet
            if (!sessionKickDone) {
                sessionKickDone = true
                spsCropKickAt = lastIdrSentMs + SPS_CROP_KICK_MS
                spsCropKickBase = lastIdrSentMs
                spsCropKickDeferred = false
            }
            h295IdrSeen(b, payload)
            if (active != Source.AA) {
                active = Source.AA
                log("BRIDGE source -> AA (first IDR ${payload.size} B, nal=${AnnexB.nalTypes(payload)})", true)
                link.hidePlaceholder()
            } else {
                log("BRIDGE IDR -> CarLife ${payload.size} B nal=${AnnexB.nalTypes(payload)} (SPS/PPS ${if (payload.size != b.size) "prepended" else "in the frame"})", true)
            }
            return
        }
        val out = h295Prepare(b, types).let { if (5 in types) spsCrop(it) else it }
        if (!link.sendVideo(out)) {
            // frame lost: the HU decoder will drift, waiting for a new IDR
            gotIdr = false
            waitSince = clockMs()
            drop("the frame was not accepted by CarLife, waiting for a new IDR")
            return
        }
        sent++
        latStats.sent(clockMs(), own = false)
        if (5 in types) {
            idrSent++
            lastIdrSentMs = clockMs()
            h295IdrSeen(b, out)
        }
    }

    private fun drop(why: String) {
        dropped++
        dropLogged++
        if (dropLogged <= 3 || dropLogged % 100 == 0L) log("BRIDGE AA frame dropped (#$dropped): $why", false)
    }

    /** Every 0.5 s: a key frame if there has been no IDR for long after START; the own IDR on a static screen. */
    fun tick() {
        tickLocked()
        spliceRun()                                    // the IDR is built outside the core lock
    }

    @Synchronized
    private fun tickLocked() {
        logStats()
        if (!carlifeStarted) return
        if (desktopSurfaceEnabled) return // Direct input has no upstream compressed stream to recover.
        val now = clockMs()
        if (spliceOn) spliceTick(now)
        latStats.logIfDue(now)
        h295GiveUp(now)
        if (spsCropKickAt != NEVER && now >= spsCropKickAt && spliceKickNeeded(now)) {
            spsCropKickAt = NEVER
            lastKeyframeRequest = now
            keyframeRequests++
            log("BRIDGE repeated key frame ${SPS_CROP_KICK_MS} ms after the first one (the HU may have lost it at the placeholder -> AA switch)", true)
            peer?.requestKeyFrame()
        }
        if (gotIdr || !aaVideoSeen) return
        if (waitSince == 0L) waitSince = now
        if (now - waitSince >= KEYFRAME_WAIT_MS && now - lastKeyframeRequest >= KEYFRAME_RETRY_MS) {
            lastKeyframeRequest = now
            keyframeRequests++
            log("BRIDGE waiting for an IDR from AA for ${(now - waitSince) / 1000.0} s: requesting a key frame (VideoFocus NATIVE -> PROJECTED) #$keyframeRequests", true)
            peer?.requestKeyFrame()
        }
    }

    /**
     * The h529 repeat IDR from AA, or the own IDR. If the own one already went out after the first IDR of the session,
     * no repeat is needed. If splicing works (the decoder produces pictures) but the own IDR has not gone out yet, wait
     * for it for another [SPLICE_KICK_GRACE_MS], once. Otherwise repeat as in h529.
     */
    private fun spliceKickNeeded(now: Long): Boolean {
        if (spliceLastSentAt != NEVER && spliceLastSentAt > spsCropKickBase) {
            log("BRIDGE no repeated key frame from AA is needed: the own IDR has already gone out", true)
            spsCropKickAt = NEVER
            return false
        }
        if (spliceWorks && !spsCropKickDeferred) {
            spsCropKickDeferred = true
            spsCropKickAt = now + SPLICE_KICK_GRACE_MS
            return false
        }
        return true
    }

    // --- own IDR in passthrough (IdrSplice) ---
    private var splicer: IdrSplicer? = null
    private var refDecoder: RefPictureDecoder? = null
    private var refDecoderFailed = false
    @Volatile private var spliceLastSeq = 0L           // number of the last AA picture that passed through the splicer
    @Volatile private var refOutSeq = 0L               // the last picture at the decoder output (copied or not)
    @Volatile private var refPic: IdrSplice.Picture? = null
    @Volatile private var refPicSeq = 0L
    @Volatile private var splicePendingSeq = 0L        // picture for the own IDR: waiting for it from the decoder or building it; 0 - none
    private var splicePendingAt = 0L
    private var spliceHold = false                     // AA frames wait for the IDR (AA is sending frames); otherwise it is built in the background
    private var spliceBuilding = false
    private var spliceNotBefore = NEVER                // the next attempt no earlier than this (after a refusal, a miss, a timeout)
    private var spliceBlockLogged: String? = null
    private val spliceHeld = ArrayList<ByteArray>()     // AA frames that arrived while the own IDR is being built (spliceHold)
    private var spliceReplaced: ByteArray? = null       // the AA frame that the own IDR will replace, already through the splicer
    private val spliceDropped = ArrayList<ByteArray>()  // AA frames before the picture of the own IDR that it will replace (spliceDrop), already through the splicer
    private var spliceDroppedAt = 0L
    private val guModel = GuQueueModel()
    private val latStats = LatencyStats()
    private var spliceLastSentAt = NEVER               // when the own IDR last went to the HU
    private var spliceMisses = 0                       // pictures that did not arrive from the decoder, in a row
    private var spliceBackoffUntil = NEVER             // pause after [SPLICE_MAX_MISSES] misses: the own IDR is not tried until this moment
    private var spliceBackoffs = 0                     // how many such pauses in this AA session
    private var refLagSince = NEVER                    // since when the decoder has been more than 2 AA frames behind and not moving
    private var refLagOutSeq = 0L                      // refOutSeq at the start of this lag: if it moved, the decoder is alive
    private var spliceDisabled: String? = null          // splicing is impossible until the end of the AA session (the reason)
    private var aaFrameGapMs = Long.MAX_VALUE          // the pause before the last AA frame
    private var builder: IdrBuilder? = null
    private val spliceStats = SpliceStats()

    /**
     * The thread that builds the own IDR; null - own thread, created on the first build. Tests set an executor on the
     * same thread.
     */
    var spliceExecutor: Executor? = null

    /** Pool for IDR slices; null - own pool of [SPLICE_SLICES] threads. */
    var spliceSlicePool: ExecutorService? = null

    private val spliceOn: Boolean get() = spliceMs > 0 && !transcodeEnabled

    /**
     * The own IDR is really possible: the decoder has already produced a picture, the stream is suitable, the pause
     * after misses is over. Then the repeat IDR from AA (a jolt) is not needed. During a pause or with a stalled
     * decoder it is false: h529 and h295 work as the safety net.
     */
    internal val spliceWorks: Boolean
        get() = spliceOn && spliceDisabled == null && refDecoder != null && refPicSeq > 0 &&
            clockMs() >= spliceBackoffUntil && splicer?.blocker() == null

    /** An AA frame through the splicer (frame_num/POC after the own IDR) and into the reference picture decoder. */
    private fun spliceTrack(b: ByteArray): ByteArray {
        val sp = splicer ?: IdrSplicer().also { s ->
            splicer = s
            aaConfig?.let { s.onConfig(it) }
        }
        val out = sp.process(b)
        spliceLastSeq = sp.seq
        var d = refDecoder
        if (d == null && !refDecoderFailed) {
            d = refDecoderFactory?.invoke(this)
            if (d == null) {
                refDecoderFailed = true
                log("BRIDGE own IDR: there is no reference picture decoder, splicing is off", true)
            } else {
                refDecoder = d
                aaConfig?.let { d.feedConfig(it) }
                log("BRIDGE own IDR: on, every ${spliceMs} ms (passthrough)", true)
            }
        }
        d?.feed(b, sp.seq)
        return out
    }

    /**
     * Whether it is time to replace the last AA picture with the own IDR: by period, and without an IDR on the HU right
     * away (with a pause between attempts). The IDR must directly follow its own picture: otherwise the HU continues AA
     * P-frames from a different frame and the picture smears in motion. So if AA is sending frames (the pause before
     * the frame is shorter than [SPLICE_QUIET_MS]), frames wait for the build (no longer than [SPLICE_HOLD_MAX_MS]); on
     * a static picture the IDR is built in the background, and a frame that arrives meanwhile makes it stale.
     */
    private fun spliceRequest(fromFrame: Boolean) {
        if (spliceDropped.isNotEmpty() && !fromFrame) return     // dropping has started: the IDR will be built from the next AA frame
        val now = clockMs()
        if (!spliceDue(now)) return
        val sp = splicer ?: return
        splicePendingSeq = sp.seq
        splicePendingAt = now
        spliceHold = if (fromFrame) aaFrameGapMs < SPLICE_QUIET_MS else now - lastAaFrameAt < SPLICE_QUIET_MS
    }

    /** Time to build the own IDR: the period has passed, the decoder is not behind, the stream is suitable. */
    private fun spliceDue(now: Long): Boolean {
        if (splicePendingSeq != 0L || spliceDisabled != null || !carlifeStarted || active != Source.AA) return false
        val sp = splicer ?: return false
        if (refDecoder == null || sp.seq == 0L || sp.seq - refOutSeq > 2) return false     // the decoder is behind or waits for an IDR
        if (now < spliceNotBefore || now < spliceBackoffUntil) return false
        if (gotIdr && now - lastIdrSentMs < spliceMs) return false
        val why = sp.blocker()
        if (why != null) {
            if (why != spliceBlockLogged) log("BRIDGE own IDR is impossible: $why", true)
            spliceBlockLogged = why
            spliceNotBefore = now + SPLICE_RETRY_MS
            return false
        }
        return true
    }

    /**
     * Every 0.5 s. Missing pictures from the decoder ([SPLICE_MAX_MISSES] in a row) do not turn splicing off: a pause
     * of [SPLICE_BACKOFF_MS] and a new attempt (the phone may simply have slowed down); during the pause [spliceWorks]
     * is false. A stalled decoder is restarted.
     */
    private fun spliceTick(now: Long) {
        spliceCheckStall(now)
        // dropping has started but there is no next AA frame (the screen stopped): the dropped frames go out, on a
        // static picture the HU queue drains anyway
        if (spliceDropped.isNotEmpty() && now - spliceDroppedAt > SPLICE_QUIET_MS) spliceFlushDropped()
        val seq = splicePendingSeq
        if (seq != 0L && !spliceBuilding && refPicSeq != seq && now - splicePendingAt > SPLICE_WAIT_MS) {
            log("BRIDGE own IDR: picture #$seq did not arrive from the decoder within $SPLICE_WAIT_MS ms, skipping", true)
            spliceStats.noPicture++
            spliceNotBefore = now + SPLICE_RETRY_MS
            spliceCancel(null)
            if (++spliceMisses >= SPLICE_MAX_MISSES) {
                spliceBackoffs++
                log("BRIDGE own IDR: no picture from the decoder $spliceMisses times in a row, a pause of $SPLICE_BACKOFF_MS ms, then again " +
                    "(pauses in this session $spliceBackoffs)", true)
                spliceMisses = 0
                spliceBackoffUntil = now + SPLICE_BACKOFF_MS
                spliceNotBefore = spliceBackoffUntil
            }
        } else if (seq != 0L && spliceHold && now - splicePendingAt > SPLICE_HOLD_MAX_MS) {
            // the build was too slow: AA frames go out, the IDR is discarded when ready (splicePendingSeq is reset)
            spliceStats.holdTimeout++
            spliceNotBefore = now + SPLICE_RETRY_MS
            spliceCancel(null)
        } else {
            spliceRequest(fromFrame = false)
        }
        spliceStats.logIfDue(now, builder?.qp)
    }

    /**
     * The decoder has stalled: AA frames keep coming, but its output does not move and stays more than 2 behind for
     * longer than [SPLICE_STALL_MS]. Without this there is no own IDR, while [spliceWorks] (there was a picture once)
     * would silence h295. The decoder is stopped, [spliceTrack] creates a new one on the next AA frame; it needs an IDR
     * from AA and gives no pictures until then ([refPicSeq] 0, [spliceWorks] false). While the new decoder has had no
     * output ([refOutSeq] 0) it is simply waiting for an IDR, not stalled, and is not restarted again. If AA is silent
     * for longer than [SPLICE_STALL_IDLE_MS] (static picture, the decoder holds the last frames), the countdown starts
     * over.
     */
    private fun spliceCheckStall(now: Long) {
        val sp = splicer
        if (sp == null || refDecoder == null || spliceDisabled != null || refOutSeq == 0L || sp.seq - refOutSeq <= 2) {
            refLagSince = NEVER
            return
        }
        if (refLagSince == NEVER || refOutSeq != refLagOutSeq || now - lastAaFrameAt > SPLICE_STALL_IDLE_MS) {
            refLagSince = now
            refLagOutSeq = refOutSeq
            return
        }
        if (now - refLagSince < SPLICE_STALL_MS) return
        log("BRIDGE own IDR: the decoder has stalled for ${now - refLagSince} ms, restarting it", true)
        refDecoder?.stop()
        refDecoder = null                       // refDecoderFailed is left alone: if the factory returns null, it becomes true, as at the start
        refPicSeq = 0
        refOutSeq = 0
        refPic = null
        refLagSince = NEVER
        spliceCancel(null)
    }

    override fun wantsRefPicture(seq: Long): Boolean {
        refOutSeq = seq
        return seq == spliceLastSeq
    }

    override fun onRefUnavailable(why: String) = synchronized(this) { spliceDisable(why) }

    /**
     * Splicing is impossible until the end of the AA session: the decoder stops, AA frames are no longer held, the
     * repeat IDR from AA (h529) and the h295 cycle work as without the option. The frame_num shift after an own IDR
     * that already went out is kept until an IDR from AA.
     */
    private fun spliceDisable(why: String) {
        if (spliceDisabled != null) return
        spliceDisabled = why
        log("BRIDGE own IDR: !!!!!! off until the end of the AA session: $why", true)
        refDecoder?.stop()
        refDecoder = null
        refDecoderFailed = true
        spliceCancel(null)
    }

    override fun onRefPicture(seq: Long, pic: IdrSplice.Picture) {
        refPic = pic
        refPicSeq = seq
        if (seq == splicePendingSeq) spliceRun()
    }

    /** Hand the build of the own IDR to its thread if the picture is already there. Called outside the core lock. */
    private fun spliceRun() {
        val task = synchronized(this) {
            val seq = splicePendingSeq
            val ready = refPicSeq == seq                // first the number, then the picture: it is no older than the number
            val pic = refPic
            val sp = splicer
            if (seq == 0L || spliceBuilding || !ready || pic == null || sp == null) return
            val job = sp.prepare()
            if (job == null || job.seq != seq) {
                // in the background: AA sent a frame before the decoder gave the picture
                spliceStats.stale++
                spliceNotBefore = clockMs() + SPLICE_RETRY_MS
                spliceCancel(null)
                return
            }
            spliceBuilding = true
            val b = builder ?: IdrBuilder(spliceSlicePool ?: newSlicePool(), SPLICE_SLICES).also { builder = it }
            val exec = spliceExecutor ?: newBuildThread()
            BuildTask(job, b, exec, pic)
        }
        val job = task.job
        val b = task.builder
        // a copy: in the background the decoder may write the next picture into the same buffer (then this IDR goes
        // stale anyway)
        val pic = task.pic.copy()
        val exec = task.exec
        exec.execute {
            val t0 = clockMs()
            val r = try {
                b.build(job, pic)
            } catch (e: RuntimeException) {
                log("BRIDGE own IDR: !!!!!! the build failed: ${e.javaClass.simpleName}: ${e.message}", true)
                null
            }
            spliceComplete(job, r, clockMs() - t0)
        }
    }

    private class BuildTask(val job: IdrSplicer.Job, val builder: IdrBuilder, val exec: Executor, val pic: IdrSplice.Picture)

    private fun newBuildThread(): Executor =
        Executors.newSingleThreadExecutor { r -> Thread(r, "aa-idr-build").also { it.isDaemon = true } }.also { spliceExecutor = it }

    private fun newSlicePool(): ExecutorService =
        Executors.newFixedThreadPool(SPLICE_SLICES) { r -> Thread(r, "aa-idr-slice").also { it.isDaemon = true } }.also { spliceSlicePool = it }

    @Synchronized
    private fun spliceComplete(job: IdrSplicer.Job, r: IdrSplice.Result?, buildMs: Long) {
        spliceBuilding = false
        if (splicePendingSeq != job.seq) return        // cancelled (held longer than the ceiling, a new session): the frames are already released
        val now = clockMs()
        spliceNotBefore = now + SPLICE_RETRY_MS
        spliceMisses = 0
        spliceStats.build(buildMs)
        val sp = splicer
        when {
            r == null || sp == null || !carlifeStarted || active != Source.AA -> {}
            sp.seq != job.seq -> spliceStats.stale++    // in the background: AA sent a frame while it was being built
            r.nal.size > SPLICE_MAX_BYTES -> {
                spliceStats.big++
                if (gotIdr) spliceNotBefore = now + spliceMs      // the same or a similar picture: do not build every second
            }
            else -> spliceSend(sp, job, r, buildMs, now)
        }
        spliceCancel(null)
    }

    private fun spliceSend(sp: IdrSplicer, job: IdrSplicer.Job, r: IdrSplice.Result, buildMs: Long, now: Long) {
        // SPS/PPS every other time: after a reset Honda expects them in the frame (h295), a Java CarLife HU takes only
        // a bare IDR after a reset
        val cfg = aaConfig
        val recovered = !gotIdr
        val glued = cfg != null && sp.spliced % 2 == 0L
        val payload = if (glued) spsCrop(AnnexB.glue(cfg, r.nal)) else r.nal
        if (!link.sendVideo(payload)) {
            log("BRIDGE own IDR ${payload.size} B not accepted by CarLife (queue/closed)", true)
            return
        }
        sp.commit(job)
        spliceStats.sent++
        spliceLastSentAt = now
        val replaced = spliceReplaced != null
        spliceReplaced = null                           // the HU will not get the AA frame of this picture: the IDR took its place
        val dropped = spliceDropped.size
        spliceDropped.clear()                           // nor the frames before it (spliceDrop)
        latStats.sent(now, own = true, replaced = replaced, holdMs = if (spliceHold) now - splicePendingAt else -1, held = spliceHeld.size, dropped = dropped)
        gotIdr = true
        waitSince = 0
        sent++
        idrSent++
        lastIdrSentMs = now
        if (recovered || sp.spliced <= 5 || sp.spliced % 30 == 0L) {
            log("BRIDGE own IDR #${sp.spliced}${if (recovered) " (the HU had no IDR)" else ""}: ${payload.size} B, " +
                (if (r.qp < 0) "lossless (PCM ${r.pcm})" else "QP ${r.qp}") + ", built in $buildMs ms, " +
                (if (spliceHold) "AA frames waited ${now - splicePendingAt} ms" else "in the background") + ", ${if (glued) "with SPS/PPS" else "bare"}" +
                (if (!replaced) "" else if (dropped == 0) ", instead of an AA frame" else ", instead of ${dropped + 1} AA frames"), true)
        }
    }

    /** Stop waiting for the picture: the held AA frames go their own way (they may queue again for a new IDR). */
    private fun spliceCancel(why: String?) {
        if (splicePendingSeq == 0L) {
            spliceFlushDropped()
            return
        }
        if (why != null) log("BRIDGE own IDR cancelled: $why", false)
        splicePendingSeq = 0
        spliceHold = false
        spliceFlushDropped()
        // the frame the IDR was meant to replace has already passed the splicer: it goes to the HU as is, before the
        // held ones
        spliceReplaced?.let { b ->
            spliceReplaced = null
            if (carlifeStarted) passthroughFrame(b, AnnexB.nalTypes(b))
        }
        while (spliceHeld.isNotEmpty() && splicePendingSeq == 0L) aaFrame(spliceHeld.removeAt(0), 0)
    }

    /**
     * New AA session: the stream starts from zero, the decoder is recreated. The held frames of the old stream are
     * discarded.
     */
    private fun spliceReset() {
        splicePendingSeq = 0
        spliceHold = false
        spliceHeld.clear()
        spliceReplaced = null
        spliceDropped.clear()
        splicer = null
        refDecoder?.stop()
        refDecoder = null
        refDecoderFailed = false
        spliceDisabled = null
        spliceMisses = 0
        spliceBackoffUntil = NEVER
        spliceBackoffs = 0
        refLagSince = NEVER
        spliceLastSentAt = NEVER
        spliceLastSeq = 0
        refOutSeq = 0
        refPic = null
        refPicSeq = 0
        spliceBlockLogged = null
    }

    /**
     * Stream to the HU every [SPLICE_STATS_MS] (passthrough): AA frames and own IDRs, how many of them are extra (on
     * top of the AA frames), how long AA frames were held, and the latency of a model of an HU with a constant display
     * rate ([GuQueueModel]). For finding latency buildup.
     */
    private inner class LatencyStats {
        private var aa = 0
        private var own = 0
        private var replaced = 0
        private var holds = 0
        private var holdSum = 0L
        private var holdMax = 0L
        private var heldMax = 0
        private var extraTotal = 0L
        private var dropped = 0
        private var droppedTotal = 0L
        var dropUndone = 0                          // dropping started, but no IDR went out: the frames were sent as they were
        private var since = NEVER

        fun sent(now: Long, own: Boolean, replaced: Boolean = false, holdMs: Long = -1, held: Int = 0, dropped: Int = 0) {
            if (own) {
                this.own++
                if (replaced) this.replaced++ else extraTotal++
                this.dropped += dropped
                droppedTotal += dropped
                if (holdMs >= 0) {
                    holds++
                    holdSum += holdMs
                    holdMax = maxOf(holdMax, holdMs)
                    heldMax = maxOf(heldMax, held)
                }
            } else aa++
            guModel.onFrame(now)                    // an IDR instead of an AA frame takes its place, an extra one adds a frame
        }

        fun logIfDue(now: Long) {
            if (since == NEVER) since = now
            if (now - since < SPLICE_STATS_MS) return
            val sec = (now - since) / 1000.0
            if (aa + own > 0 && transcoder == null) {
                log("BRIDGE stream to the HU in ${sec.toInt()} s: AA frames $aa (${"%.1f".format(Locale.ROOT, aa / sec)} fps), own IDRs $own " +
                    "(instead of an AA frame $replaced, extra ${own - replaced}, extra in the session $extraTotal)" +
                    (if (spliceDrop > 0) "; AA frames dropped $dropped (in the session $droppedTotal), dropping undone $dropUndone times" else "") +
                    (if (holds > 0) "; AA frames waited for an IDR avg ${holdSum / holds} ms, max $holdMax ms, up to $heldMax in a batch" else "") +
                    "; HU model ${guModel.fps} fps without skips: latency now ${guModel.delayMs(now)} ms, max ${guModel.maxMs} ms", true)
            }
            aa = 0; own = 0; replaced = 0; holds = 0; holdSum = 0; holdMax = 0; heldMax = 0; dropped = 0; dropUndone = 0
            guModel.resetMax()
            since = now
        }

        fun resetSession() {
            extraTotal = 0
            droppedTotal = 0
            guModel.reset()
        }
    }

    /** Summary of the own IDR every [SPLICE_STATS_MS]: everything reaches the log, not every Nth line. */
    private inner class SpliceStats {
        var sent = 0
        var stale = 0
        var big = 0
        var holdTimeout = 0
        var noPicture = 0
        private var builds = 0
        private var buildSum = 0L
        private var buildMax = 0L
        private var since = NEVER

        fun build(ms: Long) {
            builds++
            buildSum += ms
            buildMax = maxOf(buildMax, ms)
        }

        fun logIfDue(now: Long, qp: Int?) {
            if (since == NEVER) since = now
            if (now - since < SPLICE_STATS_MS) return
            if (sent + stale + big + holdTimeout + noPicture > 0) {
                log("BRIDGE own IDR in ${(now - since) / 1000} s: sent $sent, stale (AA sent a frame) $stale, over $SPLICE_MAX_BYTES B $big, " +
                    "frames held longer than $SPLICE_HOLD_MAX_MS ms $holdTimeout, no picture $noPicture; build " +
                    (if (builds > 0) "avg ${buildSum / builds} ms, max $buildMax ms" else "-") + (if (qp != null) ", QP $qp" else ""), true)
            }
            sent = 0; stale = 0; big = 0; holdTimeout = 0; noPicture = 0
            builds = 0; buildSum = 0; buildMax = 0
            since = now
        }
    }

    // --- transcoding ---
    private fun startTranscoder() {
        if (desktopSurfaceEnabled) {
            startDesktopSurfaceEncoder()
            return
        }
        if (desktopInputEnabled && desktopVideoError != null) return
        outGotIdr = false
        outputEnabled = false
        var t = transcoder
        if (t == null) {
            t = link.createTranscoder(this)
            transcoder = t
            if (t == null) {
                if (desktopInputEnabled) {
                    stopDesktopVideo("Couldn't create the CarLife encoder")
                    return
                }
                log("BRIDGE !!!!!! the transcoder did not start (MediaCodec), falling back to passthrough", true)
                val g = videoMode
                if (g is CustomVideoMode) {
                    // TODO: fall back to R720 by recreating the host; for now the HU expects an out frame but gets an
                    // AA backing frame with margins
                    log("BRIDGE !!!!!! the custom resolution ${g.outW}x${g.outH} does not work without the transcoder: the HU expects ${g.outW}x${g.outH}, " +
                        "but gets an AA frame ${g.aaResolution} with margins ${g.marginW}x${g.marginH}. Turn \"Custom resolution\" off or set another size", true)
                }
                return
            }
        }
        log("BRIDGE video: transcoding mode (AA -> decoder -> encoder, frame repeat 100 ms)", true)
        aaConfig?.let { t.feedConfig(it) }
        t.requestSyncFrame()        // encoder: keyframe on START, as soon as frames come
    }

    private fun stopTranscoderAsync() {
        val t = transcoder
        if (t == null && !desktopSurfaceCreating) return
        transcoder = null
        encCsd = null
        outGotIdr = false
        outputEnabled = false
        if (desktopSurfaceEnabled) {
            val generation = desktopSurfaceGeneration
            val listener = desktopSurfaceListener
            desktopSurfaceGeneration = 0L // Invalidate late codec callbacks before publishing a new encoder.
            desktopSurfaceReady = false
            desktopSurfaceFirstFrame = false
            desktopSurfaceCsdVerified = false
            desktopSurfaceCreating = false
            if (t != null && generation != 0L) {
                retiredSurfaceEncoders[generation] = RetiredSurfaceEncoder(t, listener)
                desktopSurfaceWorker().execute {
                    try {
                        listener?.onSurfaceClosing(generation)
                        synchronized(this) { closedSurfaceProducers.add(generation) }
                    } catch (e: Exception) {
                        val confirmed = synchronized(this) { generation in closedSurfaceProducers }
                        if (!confirmed) synchronized(this) {
                            stopDesktopVideo("DeX screen closure not confirmed; Surface kept until the service ends")
                        }
                        log("DEX surface close failed: ${e.javaClass.simpleName}; consumer retained until producer death is confirmed", true)
                    }
                    disposeRetiredSurfaceEncoder(generation)
                }
            }
        } else Thread({ t?.stop() }, "aa-transcoder-stop").start()
    }

    /** Called once before START after the previous transport's encoder has been retired. */
    @Synchronized fun configureDesktopVideo(owner: CarlifeLink, mode: VideoGeometry, density: Int) {
        check(link === owner && !carlifeStarted && transcoder == null && !desktopSurfaceCreating) { "Desktop video already started or session retired" }
        require(DesktopVideoGeometry.matchesNative(mode))
        DesktopGeometryPolicy.requireDensity(density)
        videoMode = mode
        densityOverride = density
    }

    /**
     * The head unit wants another shape during its connection. The display and its encoder are made anew in the same order
     * as after a reconnection: the old ones close first. false: the picture has ended, or is not this session's own.
     */
    @Synchronized fun resizeDesktopVideo(owner: CarlifeLink, mode: VideoGeometry, density: Int): Boolean {
        require(DesktopVideoGeometry.matchesNative(mode))
        DesktopGeometryPolicy.requireDensity(density)
        if (link !== owner || desktopVideoError != null || desktopSurfaceStopped) return false
        if (transcoder != null && !desktopSurfaceEnabled) return false
        videoMode = mode
        densityOverride = density
        cancelTouch()
        stopTranscoderAsync()
        if (carlifeStarted && desktopSurfaceEnabled) startTranscoder()
        return true
    }

    /** Caller holds the core monitor; source work is deferred to the ordered lifecycle worker. */
    private fun startDesktopSurfaceEncoder() {
        if (desktopSurfaceStopped || desktopVideoError != null) return
        if (!DesktopVideoGeometry.matchesNative(videoMode)) {
            stopDesktopVideo("The direct DeX screen requires ${DesktopVideoGeometry.outLabel} without crop or scaling")
            return
        }
        val listener = desktopSurfaceListener ?: return
        outGotIdr = false
        outputEnabled = desktopSurfaceReady && !carlifePaused
        transcoder?.let { it.requestSyncFrame(); return }
        if (desktopSurfaceCreating) return
        val generation = ++desktopSurfaceSequence
        val sourceLink = link
        val sourceMode = videoMode
        val sourceDensity = sourceMode.densityFor(densityOverride)
        desktopSurfaceGeneration = generation
        desktopSurfaceCreating = true
        desktopSurfaceReady = false
        desktopSurfaceFirstFrame = false
        desktopSurfaceCsdVerified = false
        outputEnabled = false
        encCsd = null
        desktopSurfaceWorker().execute {
            val valid = synchronized(this) {
                val current = !desktopSurfaceStopped && desktopSurfaceGeneration == generation && link === sourceLink &&
                    desktopVideoError == null && retiredSurfaceEncoders.isEmpty()
                if (!current && desktopSurfaceGeneration == generation) desktopSurfaceCreating = false
                current
            }
            if (!valid) return@execute
            // This runs after the previous source and encoder have both closed. Creating
            // codecs under the core monitor would also block USB while GL initializes.
            val t = try { sourceLink.createSurfaceEncoder(DesktopEncoderOutput(generation)) } catch (e: Exception) {
                log("DEX surface encoder creation failed: ${e.javaClass.simpleName}", true)
                null
            }
            val input = runCatching { t?.surfaceInput }.getOrNull()
            var disposalQueued = false
            val adopted = synchronized(this) {
                if (desktopSurfaceStopped || desktopSurfaceGeneration != generation || link !== sourceLink || desktopVideoError != null) false
                else {
                    desktopSurfaceCreating = false
                    transcoder = t
                    if (input == null) {
                        disposalQueued = t != null
                        stopDesktopVideo("Couldn't create the CarLife encoder Surface")
                    }
                    input != null
                }
            }
            if (!adopted) {
                // A failed/null-input codec already queued by stopDesktopVideo is disposed
                // there; a codec created after cancellation has never been published.
                if (!disposalQueued) t?.stop()
                return@execute
            }
            log("DEX video: native ${videoMode.outW}x${videoMode.outH} Surface -> GL -> H.264 CarLife; one encode, generation=$generation", true)
            try {
                listener.onSurfaceAvailable(generation, object : SurfaceVideoInput {
                    override val surface get() = input!!.surface
                    override val width = sourceMode.outW
                    override val height = sourceMode.outH
                    override val density = sourceDensity
                })
            } catch (e: Exception) {
                log("DEX surface source failed: ${e.javaClass.simpleName}", true)
                desktopSurfaceFailed(generation, "Couldn't attach the DeX screen to the CarLife encoder")
            }
        }
    }

    /** A retired codec may emit a final callback while the next USB session is starting. */
    private inner class DesktopEncoderOutput(private val generation: Long) : TranscodeOutput {
        private inline fun current(block: () -> Unit) = synchronized(this@AaBridgeCore) {
            if (generation == desktopSurfaceGeneration && !desktopSurfaceStopped && desktopVideoError == null) block()
        }
        override fun onEncoderConfig(csd: ByteArray) = current { this@AaBridgeCore.onEncoderConfig(csd) }
        override fun onEncoderFrame(data: ByteArray, key: Boolean) = current { this@AaBridgeCore.onEncoderFrame(data, key) }
        override fun onEncoderFrameAt(data: ByteArray, key: Boolean, presentationUs: Long) = current { this@AaBridgeCore.onEncoderFrameAt(data, key, presentationUs) }
        override fun onTranscodeError(msg: String) = current { this@AaBridgeCore.onTranscodeError(msg) }
        override fun onNeedAaKeyFrame() {} // There is no decoder in direct-surface mode.
    }

    private fun resetTranscodeForAa() {
        outputEnabled = false
        outGotIdr = false
        transcoder?.resetDecoder()
    }

    /**
     * AA frame -> decoder. Until the first IDR after START/recreation frames are dropped (the decoder needs an IDR).
     */
    private fun feedTranscoder(t: VideoTranscoder, b: ByteArray, types: List<Int>, ptsUs: Long) {
        if (!gotIdr) {
            if (5 !in types) {
                drop("P-frame before an IDR (the decoder is waiting) nal=$types")
                return
            }
            val payload = if (AnnexB.startsWithSps(b) && 8 in types) b else {
                val cfg = aaConfig
                if (cfg == null) {
                    drop("IDR without SPS/PPS and without CODEC_CONFIG")
                    return
                }
                AnnexB.glue(cfg, b)
            }
            gotIdr = true
            waitSince = 0
            outputEnabled = true
            log("BRIDGE AA IDR -> decoder (${payload.size} B, nal=${AnnexB.nalTypes(payload)})", true)
            // leaving the placeholder: the encoder starts from its frame and fades it into AA (before feedFrame, so the
            // GL thread arms it before the first frame)
            if (active != Source.AA) link.placeholderSnapshot()?.let { t.startIntro(it) }
            t.feedFrame(payload, ptsUs)
            t.requestSyncFrame()    // the encoder's first frame after the output is enabled is an IDR right away, without waiting up to ~1 s
            return
        }
        t.feedFrame(b, ptsUs)
    }

    @Synchronized
    override fun onEncoderConfig(csd: ByteArray) {
        if (desktopSurfaceEnabled && (desktopSurfaceStopped || desktopVideoError != null)) return
        encCsd = csd
        log("BRIDGE encoder: SPS+PPS ${csd.size} B nal=${AnnexB.nalTypes(csd)}", false)
        if (desktopSurfaceEnabled && !AnnexB.nalTypes(csd).containsAll(listOf(7, 8))) {
            stopDesktopVideo("The CarLife encoder produced no SPS/PPS")
            return
        }
        if (desktopInputEnabled) for (nal in IdrSplicer.nals(csd)) {
            if (nal[0].toInt() and 0x1f != 7) continue
            try {
                val info = SpsCrop.parse(nal)
                val matches = info.visibleW == videoMode.outW && info.visibleH == videoMode.outH
                log("DEX geometry stage=carlife-encoder-sps coded=${info.codedW}x${info.codedH} visible=${info.visibleW}x${info.visibleH} " +
                    "expected=${videoMode.outW}x${videoMode.outH} crop=${info.left},${info.right},${info.top},${info.bottom} matches=$matches", true)
                if (!matches) {
                    stopDesktopVideo("The CarLife encoder produced ${info.visibleW}×${info.visibleH} instead of ${videoMode.outW}×${videoMode.outH}")
                    return
                }
                if (desktopSurfaceEnabled) desktopSurfaceCsdVerified = true
            } catch (e: Exception) {
                log("DEX geometry stage=carlife-encoder-sps unverified=${e.javaClass.simpleName}", true)
                stopDesktopVideo("Couldn't verify the CarLife H.264 size")
                return
            }
        }
    }

    /**
     * Encoder frame -> CarLife. The source's first message = SPS+PPS+IDR (SPS/PPS are glued), P before the IDR are
     * dropped.
     */
    override fun onEncoderFrame(data: ByteArray, key: Boolean) = forwardEncoderFrame(data, key, null)

    override fun onEncoderFrameAt(data: ByteArray, key: Boolean, presentationUs: Long) =
        forwardEncoderFrame(data, key, presentationUs.takeIf { desktopSurfaceEnabled })

    @Synchronized
    private fun forwardEncoderFrame(data: ByteArray, key: Boolean, presentationUs: Long?) {
        if (desktopSurfaceEnabled && (!desktopSurfaceReady || !desktopSurfaceCsdVerified || desktopVideoError != null)) {
            encDropped++
            return
        }
        if (!outputEnabled || !carlifeStarted) {
            encDropped++
            return
        }
        if (desktopSurfaceEnabled) {
            lastAaFrameAt = clockMs()
            aaFrames++
        }
        val idr = AnnexB.isKeyFrame(data)
        // Hyundai CN7 stays black when headers keep coming: it gets them only when it asks (onCarlifeFrameRateChange).
        val repeatHeaders = link.repeatAvcParameterSets && !huHyundaiCn7
        val includeHeaders = idr && (!outGotIdr || (repeatHeaders && headersOnNextIdr))
        val payload = if (!includeHeaders || (AnnexB.startsWithSps(data) && AnnexB.NAL_PPS in AnnexB.nalTypes(data))) data else {
            val cfg = encCsd
            if (cfg != null) AnnexB.glue(cfg, data)
            else if (outGotIdr) data           // the stream is running and its headers came inline
            else {
                encDropped++
                return
            }
        }
        if (!outGotIdr) {
            videoHold.drop() // pictures before the lost one are of no use, and the key frame passes by the line
            if (!idr) {
                encDropped++
                requestFirstIdr()
                return
            }
            val takeover = active != Source.AA
            if (!(if (takeover) link.sendVideoTakeoverAt(payload, presentationUs) else link.sendVideoAt(payload, presentationUs))) {
                encDropped++
                requestIdrOnOverflow()
                return
            }
            outGotIdr = true
            headersOnNextIdr = false
            sent++
            idrSent++
            if (active != Source.AA) {
                active = Source.AA
                log("BRIDGE source -> ${if (desktopSurfaceEnabled) "DeX Surface" else "AA"} (first IDR ${payload.size} B, nal=${AnnexB.nalTypes(payload)})", true)
                link.hidePlaceholder()
            } else {
                log("BRIDGE encoder IDR -> CarLife ${payload.size} B nal=${AnnexB.nalTypes(payload)}", true)
            }
            if (desktopSurfaceEnabled && !desktopSurfaceFirstFrame) {
                desktopSurfaceFirstFrame = true
                val generation = desktopSurfaceGeneration
                val listener = desktopSurfaceListener
                desktopSurfaceWorker().execute {
                    val valid = synchronized(this) {
                        generation != 0L && generation == desktopSurfaceGeneration && !desktopSurfaceStopped
                    }
                    if (valid) listener?.onFirstFrame(generation)
                }
            }
            if (watchKeyFrameSize) link.onEncodedKeyFrame(payload.size)
            return
        }
        // Every second key frame carries SPS/PPS: a decoder that started over needs them in the stream, while some
        // HUs resume only on a bare IDR.
        if (idr && repeatHeaders) headersOnNextIdr = !includeHeaders
        if (desktopSurfaceEnabled) {
            if (!releaseHeldPictures(idr)) return
            if (videoHold.hold(VideoHold.Picture(payload, idr, presentationUs, clockMs()))) return
        }
        sendRunningPicture(payload, idr, presentationUs)
    }

    /** false: the picture that just came cannot be used, a key frame has to come first. */
    private fun releaseHeldPictures(keyFrameCame: Boolean): Boolean {
        val now = clockMs()
        val target = VideoHold.target(pictureDelayMsProvider(), videoPlaysProvider(), now - maxOf(lastScreenTouchMs, lastUserInputMs))
        if (target == 0L && videoHold.delayMs > 0) {
            val dropped = videoHold.drop()
            log("BRIDGE video: the pictures wait no longer, $dropped dropped", false)
            if (dropped > 0) {
                encDropped += dropped
                if (keyFrameCame) return true
                outGotIdr = false
                encDropped++
                transcoder?.requestSyncFrame()
                return false
            }
        } else if (target != videoHold.delayMs) {
            log("BRIDGE video: a video plays, the pictures wait $target ms for its sound", false)
            videoHold.start(target)
        }
        while (true) {
            val held = videoHold.due(now) ?: return true
            // For the timeline of sound and picture the wait did not happen: the sound must not follow it.
            if (!sendRunningPicture(held.data, held.key, held.presentationUs?.plus((now - held.at) * 1000))) return false
        }
    }

    private fun sendRunningPicture(payload: ByteArray, idr: Boolean, presentationUs: Long?): Boolean {
        if (!link.sendVideoAt(payload, presentationUs)) {
            // frame not accepted (CarLife queue full): no P frames from now on, everything is dropped above until the
            // next IDR
            outGotIdr = false
            encDropped++
            requestIdrOnOverflow()
            return false
        }
        sent++
        if (idr) idrSent++
        if (idr && watchKeyFrameSize) link.onEncodedKeyFrame(payload.size)
        return true
    }

    private val watchKeyFrameSize: Boolean get() = huVw20082138 || huMobisNx4c || huVideoLimits?.largeKeyFrameBytes != null

    /**
     * FRAME_RATE_CHANGE from Hyundai CN7. After the reversing camera it resets its decoder and says so only with this
     * message, never with START; a key frame without SPS/PPS leaves the screen green for up to 22 s (HeadSwap ADR 0059).
     * The next key frame carries them, and once more in case the first one was lost in the queue.
     */
    @Synchronized
    fun onCarlifeFrameRateChange() {
        if (!huHyundaiCn7) return
        resendCn7Headers()
        cn7HeadersTimer.start(CN7_HEADERS_REPEAT_MS) { resendCn7Headers() }
    }

    private fun resendCn7Headers() {
        val t = transcoder ?: return
        if (!carlifeStarted || carlifePaused) return
        outGotIdr = false
        t.requestSyncFrame()
        log("BRIDGE CN7: the next key frame carries SPS/PPS", true)
    }

    /**
     * An encoder IDR after a CarLife queue refusal - no more than once every 1.5 s (IdrThrottle). Otherwise large IDRs
     * (30-160 KB) clog the slow channel themselves. After a refusal we wait for the already requested or the nearest
     * natural IDR (1 s interval).
     */
    private fun requestIdrOnOverflow() {
        val t = transcoder ?: return
        if (!idrThrottle.tryRequest(clockMs())) return
        overflowIdrRequests++
        t.requestSyncFrame()
    }

    /** The desktop's first key frame may have come out before its display or SPS/PPS were ready: ask for another one. */
    private fun requestFirstIdr() {
        if (desktopSurfaceEnabled) requestIdrOnOverflow()
    }

    fun takePictureAgeMs(): Long = transcoder?.takePictureAgeMs() ?: 0L

    /** Whether the car still shows something: [GlRelay.look]. */
    fun lookAtPicture(answer: (frames: Long, brightest: Int) -> Unit): Boolean = transcoder?.look(answer) ?: false

    /**
     * Encoder bitrate on the fly (adapting to the HU drain). false = no transcoder (passthrough or not created yet).
     */
    @Synchronized
    fun setEncoderBitrate(bps: Int): Boolean {
        val t = transcoder ?: return false
        t.setBitrate(bps)
        return true
    }

    /**
     * Target transcoder fps on the fly (FRAME_RATE_CHANGE from the HU). false = no transcoder (passthrough or not
     * created yet).
     */
    @Synchronized
    fun setTargetFps(fps: Int): Boolean {
        val t = transcoder ?: return false
        t.setTargetFps(fps)
        return true
    }

    /** Sample current policies only after owning the encoder, and ignore an obsolete link's timer. */
    @Synchronized
    fun applyVideoTuning(owner: CarlifeLink, bitrate: (() -> Int)? = null, fps: (() -> Int)? = null): Boolean {
        if (link !== owner) return false
        val t = transcoder ?: return false
        bitrate?.let { t.setBitrate(it()) }
        fps?.let { t.setTargetFps(it()) }
        return true
    }

    @Synchronized
    override fun onNeedAaKeyFrame() {
        gotIdr = false
        waitSince = clockMs()
        log("BRIDGE the decoder lost a frame: waiting for a new IDR from AA", true)
    }

    @Synchronized
    override fun onTranscodeError(msg: String) {
        if (desktopInputEnabled) {
            stopDesktopVideo("CarLife encoder error: $msg")
            return
        }
        log("BRIDGE !!!!!! transcoder error: $msg. Falling back to passthrough", true)
        stopTranscoderAsync()
        gotIdr = false
        waitSince = clockMs()
    }

    /** Called under the core monitor; block frames before the connector observes the failure. */
    private fun stopDesktopVideo(message: String) {
        if (desktopVideoError != null) return
        desktopVideoError = message
        outputEnabled = false
        gotIdr = false
        stopTranscoderAsync()
        active = Source.PLACEHOLDER
        placeholderText = "DeX: $message"
        link.showPlaceholder(placeholderText)
        log("DEX video stopped: $message; passthrough disabled", true)
    }

    /** The HU asks for a keyframe (VIDEO_ENCODER_RESET etc.). */
    @Synchronized
    fun onCarlifeKeyFrameRequest() {
        val t = transcoder
        if (t != null) {
            if (link.repeatAvcParameterSets) headersOnNextIdr = true
            t.requestSyncFrame()
        } else if (carlifeStarted) {
            gotIdr = false
            waitSince = clockMs() - KEYFRAME_WAIT_MS
        }
        log("BRIDGE the HU asks for a key frame (${if (t != null) "encoder sync frame" else "waiting for an IDR from AA"})", true)
    }

    /** Every 5 s: mode, output fps, transcoder stats; in passthrough - AA idle time (keepalive is not sent). */
    private fun logStats() {
        if (!carlifeStarted) return
        val now = clockMs()
        if (lastStatsAt == 0L) {
            lastStatsAt = now
            lastStatsSent = sent
            lastStatsAaFrames = aaFrames
            return
        }
        if (now - lastStatsAt < 5000) return
        val sec = (now - lastStatsAt) / 1000.0
        val fps = (sent - lastStatsSent) / sec
        val aaFps = (aaFrames - lastStatsAaFrames) / sec
        val t = transcoder
        val idle = if (lastAaFrameAt > 0 && now - lastAaFrameAt > 1000) " AA idle ${(now - lastAaFrameAt) / 1000.0} s" else ""
        val target = if (t != null) "target ${t.targetFps} fps" else "fps is not adjustable"
        val idrReq = overflowIdrRequests - lastStatsIdrRequests
        val ls = link.videoStats()
        val channel = if (ls == null) "" else
            "; link: ${if (t != null) "encoder ${t.currentBitrate / 1000} kbit/s, " else ""}drain %.0f KiB/s, backlog ${ls.backlogMs} ms, queue ${ls.queueFrames} frames/${ls.queueBytes / 1024} KB, IDR requests due to overflow $idrReq in the window"
                .format(Locale.ROOT, ls.drainBytesPerSec / 1024)
        val summary = if (desktopSurfaceEnabled)
            "BRIDGE video[Surface, single encode]: output to CarLife %.1f fps ($target), dropped encoder/gate $encDropped/$dropped".format(Locale.ROOT, fps)
        else
            "BRIDGE video[${if (t != null) "transcoding" else "passthrough"}]: AA input %.1f fps, output to CarLife %.1f fps ($target), dropped encoder/gate $encDropped/$dropped$idle".format(Locale.ROOT, aaFps, fps)
        log(summary + channel + (if (t != null) "; ${t.statsLine()}" else ""), true)
        lastStatsAt = now
        lastStatsSent = sent
        lastStatsAaFrames = aaFrames
        lastStatsIdrRequests = overflowIdrRequests
    }

    companion object {
        /** CarlifeThemeState.themeModes (SkinDisplayModeManager in CarLife 8.6.7). */
        const val THEME_LIGHT = 0
        const val THEME_DARK = 1
        const val THEME_AUTO = 2

        fun themeName(mode: Int) = when (mode) {
            THEME_LIGHT -> "light"; THEME_DARK -> "dark"; THEME_AUTO -> "auto"; else -> "?"
        }

        /** action&255 TOUCH_ACTION values that go to AA (AA uses the same PointerAction codes). */
        private val TOUCH_NAMES = mapOf(
            AapMessages.TOUCH_DOWN to "DOWN", AapMessages.TOUCH_UP to "UP", AapMessages.TOUCH_MOVE to "MOVE",
            AapMessages.TOUCH_POINTER_DOWN to "POINTER_DOWN", AapMessages.TOUCH_POINTER_UP to "POINTER_UP",
        )

        // Flags of the new audio behavior (on by default): in the car they can be turned off one by one.
        /** MODULE_STATUS NAVI=1 before the first TTS_INIT, NAVI=0 when the audio stops. */
        @Volatile @JvmStatic var NAVI_STATUS_ENABLED = true

        /** TTS_STOP debounce (1500 ms) and a queue of MEDIA control packets until TTS_STOP+300 ms. */
        @Volatile @JvmStatic var TTS_DEBOUNCE_ENABLED = true

        /** Assistant voice session: MEDIA is paused, MEDIA_DATA is not forwarded, exit after 500 ms. */
        @Volatile @JvmStatic var VOICE_SESSION_ENABLED = true

        /**
         * MODULE_STATUS MUSIC(3) together with MEDIA INIT/PAUSE/STOP, and the reply to MODULE_CONTROL (CarLifeSession).
         */
        @Volatile @JvmStatic var MODULE_MUSIC_ENABLED = true

        /** onAudioStop(MEDIA) sends MEDIA_PAUSE (like the MD) instead of MEDIA_STOP; off = the old behavior. */
        @Volatile @JvmStatic var MEDIA_PAUSE_ENABLED = true

        /**
         * MODULE_STATUS NAVI=1 for the whole route (MetaRelay): without it the Honda Vezel cluster shows "Turn by turn
         * waiting for your smartphone". Desay G6S (Mazda CX-5) with NAVI=1 mutes the factory radio on entering CarLife
         * (a user log of 2026-10-12), so there NAVI=1 is only around TTS (huDesayG6S). Off = NAVI=1 only around TTS on
         * all HUs.
         */
        @Volatile @JvmStatic var ROUTE_NAVI_STATUS_ENABLED = true

        /** The HU switched to its own source (MODULE_CONTROL MUSIC=0): pause AA; do not send play on START. */
        @Volatile @JvmStatic var HU_MUSIC_FOLLOW_ENABLED = true

        /** Desay G6S: MUSIC=1 after our pause on MUSIC=0 - AA play (KEYCODE 126) and the reply MUSIC=1. */
        @Volatile @JvmStatic var HU_MUSIC_RESUME_ENABLED = true

        /** How long to reply MUSIC=1 to a burst of MUSIC=1 after our play while MEDIA INIT has not arrived yet. */
        const val HU_RESUME_ANSWER_MS = 3_000L

        /**
         * Mazda CX-5: AA starts music by itself 5-9 s after BT_HFP_CONNECTION. While the HU is on its own source, such
         * a play (in the window after HFP, without input from the HU) does not clear the pause but gets KEYCODE 127
         * again.
         */
        @Volatile @JvmStatic var BT_AUTOPLAY_GUARD_ENABLED = true

        /**
         * Over the air, VW BT 1420: START after PAUSE immediately with an encoder IDR (the decoder is alive), without
         * waiting for an IDR from AA.
         */
        @Volatile @JvmStatic var AIR_WARM_RESUME_ENABLED = true

        const val BT_AUTOPLAY_WINDOW_MS = 20_000L
        const val USER_INPUT_WINDOW_MS = 3_000L
        private const val REPAUSE_MIN_MS = 1_000L

        const val TTS_STOP_DELAY_MS = 1500L
        const val MEDIA_AFTER_TTS_MS = 300L
        const val VOICE_EXIT_DELAY_MS = 500L
        private const val TTS_DIAG_PACKETS = 3
        /**
         * Default TTS silence pre-roll (Auto) on VW 20082120/20082122/20082134 (h222); 16 kHz mono 16 bit, chunks as in
         * Baidu. 400 ms was chosen without measurements (hiss at the start of a prompt on CNS3), the duration is tuned
         * by the [TtsPreroll] setting.
         */
        const val TTS_PREROLL_MS = 400
        /**
         * h425 (log 24.10 18:34:09): NAVI=1 and TTS_INIT in the same millisecond - the first prompt of the session is
         * silent. 300 ms without measurements.
         */
        const val TTS_INIT_AFTER_NAVI_MS = 300L
        private const val TTS_BYTES_PER_SEC = 16000 * 2
        private const val TTS_PREROLL_CHUNK = 4096
        /**
         * Auto speech packet size on VW CNS2 Delphi (h425): assistant reply stutter went away at MAX_CHUNK/10; AA
         * delivers speech in 2048 B.
         */
        private const val VOICE_CHUNK_DELPHI = 1024

        /** Android KEYCODE_SEARCH: launches the voice assistant in AA. */
        const val KEYCODE_SEARCH = 84
        const val VOICE_KEY_DEBOUNCE_MS = 500L
        const val KEYCODE_MEDIA_PLAY = 126
        const val KEYCODE_MEDIA_PAUSE = 127
        const val KEYCODE_MEDIA_PLAY_PAUSE = 85
        const val KEYCODE_CALL = 5
        const val KEYCODE_ENDCALL = 6
        const val HARD_KEY_SEEK_SUB = 0x0F
        const val HARD_KEY_PHONE_CALL = 0x02
        const val LAUNCH_PHONE_DEBOUNCE_MS = 1_000L
        const val GEAR_REVERSE = 5
        /** The head unit takes the picture back some time after R; one of these key frames meets it. */
        val GEAR_KEY_FRAME_MS = longArrayOf(0, 500, 1_200)
        const val HARD_KEY_SEEK_ADD = 0x10
        /** VW CNS2 Delphi 20082114: holding forward/back arrives as keycode 0 (a tester, 24.10). */
        const val HARD_KEY_SEEK_HOLD = 0
        /** MEDIA_STOP from the HU; Delphi sends it by itself when it goes to its own call. */
        const val HARD_KEY_MEDIA_STOP = 0x20

        /**
         * CarLife hard key (HUJ/CommonParams) -> Android KeyEvent. Volume, HOME, MEDIA/RADIO/NAVI and digits are not
         * mapped: the HU handles them itself or there is no counterpart.
         */
        val HARD_KEY_TO_ANDROID: Map<Int, Int> = mapOf(
            0x10 to 87,     // SEEK_ADD -> MEDIA_NEXT
            0x0F to 88,     // SEEK_SUB -> MEDIA_PREVIOUS
            0x1F to 126,    // MEDIA_START -> MEDIA_PLAY
            0x20 to 127,    // MEDIA_STOP -> MEDIA_PAUSE
            0x02 to 5,      // PHONE_CALL -> CALL
            0x03 to 6,      // PHONE_END -> ENDCALL
            0x0E to 4,      // BACK
            0x14 to 23,     // OK -> DPAD_CENTER
            0x15 to 21,     // MOVE_LEFT -> DPAD_LEFT
            0x16 to 22,     // MOVE_RIGHT -> DPAD_RIGHT
            0x17 to 19,     // MOVE_UP -> DPAD_UP
            0x18 to 20,     // MOVE_DOWN -> DPAD_DOWN
            0x21 to KEYCODE_SEARCH, // VR_START -> voice assistant
            0x1E to 3,      // MAIN -> HOME (app panel)
            0x09 to 209,    // MEDIA -> MUSIC (media player)
            0x0B to 65538,  // NAVI -> AA NAVIGATION (code from AA's KEY_BINDING_REQUEST)
        )

        /** Knob rotation (Mazda Commander etc.) -> AA rotary: focus through lists, select - OK (DPAD_CENTER). */
        val HARD_KEY_TO_ROTARY: Map<Int, Int> = mapOf(
            0x06 to 1,      // SELECTOR_NEXT -> clockwise
            0x07 to -1,     // SELECTOR_PREVIOUS -> counterclockwise
        )

        const val TEXT_CONNECTING = "Connecting Android Auto..."
        const val TEXT_START_SERVER = "Start the head unit server in Android Auto"
        const val TEXT_WAIT_FRAME = "Android Auto: waiting for frame..."
        const val TEXT_AA_LOST = "Android Auto disconnected, reconnecting..."
        const val DESAY_MANUFACTURER = "Desay SV Automotive"
        const val DESAY_G6S_MODEL = "G6S"
        const val DESAY_G6S_CHANNEL = "20622116"          // STATISTIC_INFO.channel on Mazda CX-5; Vezel - 20832125, another Mazda - 21520001
        /**
         * STATISTIC_INFO.channel prefixes on Honda (CarLife 1.1.0, empty HU_INFO, BT "Honda HFT"): 2077xxxx (Civic 11,
         * UR-V), 2083xxxx (Vezel and others).
         */
        val HONDA_CHANNEL_PREFIXES = listOf("2077", "2083")
        /**
         * Honda: NAVI=1 younger than this and no arrows after it - the 0->1 transition is still fresh, do not re-arm
         * before the first SHOW.
         */
        const val NAVI_REARM_FRESH_MS = 5000L    // the first TURN_EVENT from AA after a route starts arrives after ~2 s

        fun isHondaChannel(channel: String?) =
            channel != null && channel.length == 8 && HONDA_CHANNEL_PREFIXES.any { channel.startsWith(it) }
        private const val FIRST_FRAME_LIMIT_MS = 30_000L
        const val HONDA_20772121_CHANNEL = "20772121"     // Honda Civic 11 2023 (China, h295): no workarounds, in tests - "another Honda without the flag"
        const val HONDA_20832125_CHANNEL = "20832125"     // Honda Vezel: the same after reversing in passthrough, log of 26.10
        /**
         * Mazda Connect 2 (China, CarLife 1.0, HU_INFO from stubs, h238/h359): VIDEO_DATA of 16163 B went through, at
         * 16518 and 19104 B the HU stopped reading USB.
         */
        const val MAZDA_20622111_CHANNEL = "20622111"
        const val SMALL_MESSAGE_ART_BYTES = 12_000        // cover in MEDIA_INFO: the whole message must stay < 15000 B
        const val MAZDA_20622111_CEILING_BPS = 1_500_000  // smaller IDR in case the HU does not glue chunks
        const val VW_20082120_CHANNEL = "20082120"        // VW, protocol 1.0, versionName="RADIO" (h93)
        const val VW_CNS3_20082122_CHANNEL = "20082122"   // VW CNS3 (Tharu and others): drops USB after ~5.6 s of PAUSE without heartbeat (h222)
        const val VW_CNS3_20082134_CHANNEL = "20082134"   // VW CNS3 Tiguan L Pro: drops CarLife over Wi-Fi after ~5.1-5.7 s of PAUSE (h224)
        const val VW_CNS3_20082141_CHANNEL = "20082141"   // VW CNS3 Teramont Pro: USB ends 5-9 s after leaving the CarLife screen (HeadSwap ADR 0085)
        /** Toyota with Desay G6SA: RAV4, bZ4X, Venza. Confirmed on the bZ4X (HeadSwap ADR 0057). */
        val TOYOTA_DESAY_CHANNELS = setOf("21050015", "21050016", "21050023")
        const val KIA_20032131_CHANNEL = "20032131"       // Kia Seltos (h672)
        const val SEMIDRIVE_X9_CHANNEL = "21580005"       // Honda CR-V 6 (HeadSwap ADR 0067)
        const val SEMIDRIVE_X9_ART_BYTES = 16_000         // a cover of 25.8 KB was not shown, 13-16 KB were
        /** Hyundai CN7: how long after a call the head unit is waited for (it answered after 0.8 s). */
        const val CN7_CALL_HOLD_MS = 5_000L
        const val CN7_HEADERS_REPEAT_MS = 2_000L
        const val VW_CNS2_20082114_CHANNEL = "20082114"   // VW CNS2 Delphi (Tharu 2020): drops USB after 6-8 s of PAUSE (h425)
        const val SKODA_CNS3_21290002_CHANNEL = "21290002" // Skoda Octavia Pro CNS3: drops USB after 5-6 s of PAUSE and static AA (h625)
        const val VW_20082138_CHANNEL = "20082138"        // VW ID: HU_INFO manufacturer=model="VW BT 1538" (h196), "VW BT 4370" (ID. UNYX)
        const val VW_BT_1420_MANUFACTURER = "VW BT 1420"  // VW (a tester): HU_INFO manufacturer=model, channel 20082138
        const val VW_20082128_CHANNEL = "20082128"        // VW ID.6 Crozz (24.10.2026): HU_INFO manufacturer=model="VW BT 9491", same IDR limit
        const val VW_20082128_MANUFACTURER = "VW BT 9491"
        /**
         * VW ID HUs with an IDR size limit: BT name (HU_INFO manufacturer) -> firmware channel (STATISTIC_INFO); the
         * pair is required.
         */
        val VW_ID_IDR_LIMIT_HUS = mapOf(VW_20082128_MANUFACTURER to VW_20082128_CHANNEL)
        const val HYUNDAI_CN7_PRODUCT = "wp_cn7cpe_cn"    // HU_INFO.product Hyundai Elantra CN7 (h218): manufacturer QTI, model "sm6150_au for arm64"
        /**
         * Hyundai Tucson NX4 (Mobis CCNC, h242): HU_INFO board or model = "CCNC", fallback sign - STATISTIC_INFO
         * channel 20022188; not enabled by the Mobis manufacturer alone (other Mobis HUs).
         */
        const val MOBIS_BOARD = "CCNC"
        const val MOBIS_NX4C_CHANNEL = "20022188"
        const val MOBIS_FPS = 20                          // Baidu MediaFormatUtils: encoder frame-rate 20 for any INIT_DONE
        const val MOBIS_BITRATE = 3_840_000               // Baidu Recorder.getBitRate: width > 1280
        const val PIONEER_MANUFACTURER = "Pioneer"        // HU_INFO Pioneer RM56E8B (Dongfeng DF6, h277): manufacturer="Pioneer" model="RM56E8B"
        const val PIONEER_RM56_MODEL = "RM56E8B"
        const val PIONEER_RM56_CEILING_BPS = 800_000      // 4-5 Mbit/s drop USB within 25-30 s, 2 Mbit/s - 195 s, 800 kbit/s - 1301 s; test1: 1 Mbit/s + 32 kHz music (~1 Mbit/s PCM) drops within 23-140 s
        const val PIONEER_RM56_MAX_FPS = 10
        const val MEDIA_RATE = 48000
        const val MEDIA_RATE_CN7 = 32000
        const val MEDIA_RATE_PIONEER_RM56 = 22050         // h277: 32 kHz music added ~1 Mbit/s on USB, 22.05 kHz half that
        const val KEYFRAME_WAIT_MS = 1500L
        const val SPS_CROP_KICK_MS = 2000L
        const val KEYFRAME_RETRY_MS = 4000L

        /** Own IDR: no larger than this (the receive buffer of a C++ CarLife HU is 600 KiB). */
        const val SPLICE_MAX_BYTES = 560_000
        const val SPLICE_WAIT_MS = 300L          // wait for the picture from the decoder no longer than this
        const val SPLICE_QUIET_MS = 200L         // a pause in AA frames after which the IDR is built in the background, without holding frames
        const val SPLICE_HOLD_MAX_MS = 250L      // AA frames are not held longer than this: they are released, the IDR is discarded when ready
        const val SPLICE_SLICES = 4              // slices in the compressed IDR: built in parallel
        const val SPLICE_STATS_MS = 30_000L
        const val SPLICE_MAX_MISSES = 3          // this many picture timeouts in a row - a pause of [SPLICE_BACKOFF_MS] and a new attempt
        const val SPLICE_BACKOFF_MS = 5000L      // pause of the own IDR after [SPLICE_MAX_MISSES] misses (spliceWorks is false during it)
        const val SPLICE_STALL_MS = 3000L        // the reference picture decoder has not moved for longer than this while AA frames keep coming - restart
        const val SPLICE_STALL_IDLE_MS = 1000L   // AA silent for longer than this - there are no frames, so the decoder is not considered stalled
        const val SPLICE_KICK_GRACE_MS = 1500L   // the h529 repeat IDR from AA is postponed by this much if the own IDR is about to go out
        const val SPLICE_RETRY_MS = 1000L        // pause between attempts (no IDR on the HU, after a refusal, a miss, a timeout)

        /**
         * h295: a touch on HU 20772121 with an IDR older than this threshold in passthrough - the HU has probably reset
         * its decoder (camera/menu).
         */
        const val H295_IDR_STALE_MS = 2500L
        const val H295_TRIGGER_MIN_MS = 3000L
        const val H295_TOUCH_IDLE_MS = 4000L      // pause in touches from the HU before the trigger (camera/menu)
        const val H295_WAIT_GIVEUP_MS = 10_000L   // after the cycle, wait for the IDR for the log and the SPS/PPS splice no longer than this
        private const val NEVER = Long.MIN_VALUE / 4
    }
}
