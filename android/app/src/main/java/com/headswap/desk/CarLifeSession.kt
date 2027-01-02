package com.headswap.desk

import carlife.phone.protocol.*
import carlife.phone.video.AnnexB
import carlife.phone.security.HuAuth
import carlife.phone.session.Handshake
import carlife.phone.session.ProtocolHandshake

import android.os.Build
import android.os.SystemClock
import android.graphics.Rect
import com.headswap.desk.aa.AaBridgeCore
import com.headswap.desk.aa.HeadUnitVideoLimits
import com.headswap.desk.aa.LearnedCeilings
import com.headswap.desk.aa.AaMediaMetadata
import com.headswap.desk.aa.AaMediaStatus
import com.headswap.desk.aa.AaMeta
import com.headswap.desk.aa.AaNavDistance
import com.headswap.desk.aa.AaNavTurn
import com.headswap.desk.aa.MetaRelay
import com.headswap.desk.cluster.ClusterNavigationHint
import com.headswap.desk.cluster.GuidanceInterest
import com.headswap.desk.cluster.ClusterNowPlaying
import com.headswap.desk.aa.CarlifeAudio
import com.headswap.desk.aa.AaTranscoder
import com.headswap.desk.aa.BitratePolicy
import com.headswap.desk.aa.BitrateProfile
import com.headswap.desk.aa.DesktopVideoQuality
import com.headswap.desk.aa.DesktopVideoSelection
import com.headswap.desk.aa.DesktopVideoGeometry
import com.headswap.desk.aa.CallStateSource
import com.headswap.desk.aa.CarlifeLink
import com.headswap.desk.aa.FpsSetting
import com.headswap.desk.aa.IdrBitrateCeiling
import com.headswap.desk.aa.IdrThrottle
import com.headswap.desk.aa.CarlifeMediaInfo
import com.headswap.desk.aa.LinkVideoStats
import com.headswap.desk.aa.NaviField6
import com.headswap.desk.aa.NaviTurnInfo
import com.headswap.desk.aa.ThermalLevel
import com.headswap.desk.aa.ThermalSource
import com.headswap.desk.aa.ThermalThrottle
import com.headswap.desk.aa.TranscodeOutput
import com.headswap.desk.aa.VideoGeometry
import com.headswap.desk.aa.VideoQueueLimit
import com.headswap.desk.aa.VideoTranscoder
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import com.headswap.desk.dex.DesktopAudioOutputLease
import com.headswap.desk.dex.DesktopConnectionState
import com.headswap.desk.dex.DesktopVideoDelivery
import java.util.concurrent.atomic.AtomicBoolean
import com.headswap.desk.link.CarMicrophone
import com.headswap.desk.link.CarTransport
import com.headswap.desk.link.DataPacket
import com.headswap.desk.link.TransportCaps
import com.headswap.desk.link.bt.CarReachPolicy
import com.headswap.desk.link.bt.CarReachState
import com.headswap.desk.link.diag.WLog

/** Session settings captured at start. */
class SessionConfig(
    val screenOn: Boolean = true,
    /** Send MODULE_STATUS VR 1/0 together with MIC_RECORD_*, like Baidu (prepareShowVr / prepareCloseVr). */
    val micVrStatus: Boolean = true,
    /** Frame rate: Auto (as the HU asks) or fixed. Has no effect in passthrough. */
    val fpsSetting: FpsSetting = FpsSetting.DEFAULT,
    /** Track, artwork and progress from AA (MEDIA_INFO / MEDIA_PROGRESS_BAR). */
    val metaMusic: Boolean = true,
    /** Turn hints from AA (NAVI_NEXT_TURN_INFO on HU subscription moduleID=0). */
    val metaNavi: Boolean = true,
    /** Experimental next-street text, independently switchable during the current route. */
    val metaNaviStreetNames: Boolean = false,
    /** Field 6 of NAVI_NEXT_TURN_INFO: icon and/or time. */
    val naviField6: NaviField6 = NaviField6.BOTH,
    val desktopVideo: DesktopVideoSelection? = null,
    val desktopBitrateBps: Int = DesktopVideoQuality.BITRATE_CEILING_BPS,
    /** The screens of the head units that were connected before, for one that does not say its size this time. */
    val screens: com.headswap.desk.aa.HeadUnitScreens = com.headswap.desk.aa.HeadUnitScreens(),
    val receiverAudio: com.headswap.desk.link.ReceiverAudioCalibration? = null,
    /** Says who this phone is over Bluetooth, for a head unit that wants to pair with it. null: nothing is answered. */
    val phoneBluetooth: ((answer: (address: String, name: String) -> Unit) -> Unit)? = null,
)

/**
 * One session with the HU over a transport (USB stream or 6 sockets): answers as the MD, hands video/audio/touch to the
 * bridge, logs everything. Threads: transport read and write (sink and onWritten are serialized), enc-drain/render
 * (stub VideoSource), scheduler (statistics, silence watchdog, delayed MODULE_STATUS). CarLife 2.0 protocol following
 * the behavior of the Baidu CarLife 8.6.7 MD.
 */
class CarLifeSession(
    private val transport: CarTransport,
    private val cfg: SessionConfig,
    private val bridge: AaBridgeCore,
    /** Phone heating: based on it transcoding lowers fps and bitrate. */
    private val thermal: ThermalSource = ThermalSource.NONE,
    /** Phone call state: reported to the HU, like Baidu (h428). */
    private val calls: CallStateSource = CallStateSource.NONE,
    /** What the driver has chosen for it, as it is now. */
    private val callsToCar: () -> com.headswap.desk.aa.CallsToCar = { com.headswap.desk.aa.CallsToCar.AUTOMATIC },
    /** Frame size from the HU's VIDEO_ENCODER_INIT (for the "As the HU asks" hint in the developer section). */
    private val onNavigationInterestChanged: () -> Unit = {},
    private val onDesktopOutputLost: (owner: CarLifeSession, hadPicture: Boolean) -> Unit = { _, _ -> },
    private val brandArtwork: android.graphics.Bitmap? = null,
    private val encodes: (Int, Int) -> Boolean = com.headswap.desk.aa.DesktopEncoderSupport::encodes,
    /** The firmware channel of the head unit, once per session. */
    private val onHeadUnit: (channel: String?) -> Unit = {},
    private val onScreen: (channel: String?, screen: com.headswap.desk.aa.HeadUnitScreen) -> Unit = { _, _ -> },
    deviceInfoProvider: (() -> DeviceInfo)? = null,
    private val onClosed: (String) -> Unit,
) : com.headswap.desk.link.HeadUnitSession, com.headswap.desk.link.LivePicture.Target, VideoSource.Listener, CarlifeLink {

    /** Host video mode captured at connection: the same for INIT_DONE, the encoder and touch for the whole session. */
    @Volatile private var mode: VideoGeometry = bridge.videoMode

    /** Session transport: usb-aoa, tcp-debug or tcp6. */
    override val transportKind: String get() = transport.caps.kind
    /** A source restart must never revive a closed session or a failed channel. */
    override val outputConnected: Boolean get() = !closed.get() && !transport.outputEndpointLost

    /**
     * Air (6 sockets): its own bitrate ladder, more frequent PAUSE keepalive, WL video lines. USB and tcp-debug - as
     * before.
     */
    private val air = transport.caps == TransportCaps.TCP6
    private val bitrateProfile = if (air) BitrateProfile.WIFI else BitrateProfile.USB
    private val legacyBitratePolicy = BitratePolicy(mode.bitrate, profile = bitrateProfile)
    private val surfaceBitratePolicy: BitratePolicy by lazy { DesktopVideoQuality.bitratePolicy(bitrateProfile, cfg.desktopBitrateBps,
        steady = bridge.car?.settings?.steadyPace == true) }
    @Volatile private var encodingSurface = false
    // The source starts after this session is constructed. Select its independent policy
    // only when the direct Surface encoder is requested, never from an early source flag.
    private val bitratePolicy: BitratePolicy get() = if (encodingSurface) surfaceBitratePolicy else legacyBitratePolicy
    @Volatile private var vwIdrCutMs = NEVER_MS
    private val thermalThrottle = ThermalThrottle()
    private var mobisKeepaliveOn = false                // cl-sched thread only
    private var thermalStatus = 0                       // cl-sched thread only
    private var thermalHeadroom = Float.NaN
    private var headroomAtMs = NEVER_MS
    private var thermalPassthroughLogged = false
    private val pauseKeepaliveMs = if (air) PAUSE_KEEPALIVE_AIR_MS else PAUSE_KEEPALIVE_MS
    private var overflows = 0
    private var maxQueueFrames = 0
    private val placeholderIdr = IdrThrottle()
    @Volatile private var lastOverflowMs = NEVER_MS
    private var passthroughBitrateLogged = false
    private var spsFixLogged = false
    private var splitLogged = false
    private val closed = AtomicBoolean(false)
    private val sched: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "cl-sched") }
    private val metaExec = Executors.newSingleThreadExecutor { r -> Thread(r, "cl-meta").also { it.isDaemon = true } }
    private var lastArtSrc: ByteArray? = null          // cl-meta thread only
    private var lastArtJpeg = ByteArray(0)
    private val turnIcons = HashMap<Int, ByteArray>()
    @Volatile private var metaMusicOffLogged = false
    /** How often the head unit has been told that the phone is ready to pair. Read thread only. */
    private var btAnswers = 0
    private class HudSubscription(val on: Boolean)
    @Volatile private var musicHud = HudSubscription(true) // CarLife's music subscription starts enabled.
    @Volatile private var naviHud = HudSubscription(false)
    @Volatile private var navigationEnabled = cfg.metaNavi
    @Volatile internal var guidanceInterest = GuidanceInterest(GuidanceInterest.Mode.NONE)
        private set
    private var naviExplicitlyStopped = false
    private var lastNavigationRequest: ByteArray? = null // guarded by the bridge
    private var clearingNavigation = false // only while ending a route under the bridge lock
    private val navigationStreetPresentation = NavigationStreetPresentation(cfg.metaNaviStreetNames)

    private val t0 = SystemClock.elapsedRealtime()
    private val desktopAudioOutputLease = DesktopAudioOutputLease(t0)
    private val desktopVideoDelivery = DesktopVideoDelivery()

    /** No enqueue/capture counter can substitute for successful transport writes. */
    override val acceptsAudio: Boolean get() = true
    override fun isWritingOutput(): Boolean = !closed.get() &&
        desktopAudioOutputLease.canCapture(SystemClock.elapsedRealtime())
    override fun healthyDesktopForIdleTimer(): Boolean = !closed.get() && desktopVideoDelivery.hasPicture() &&
        canCaptureDesktopAudio()
    override fun hasFreshDesktopVideo(): Boolean = !closed.get() &&
        desktopVideoDelivery.isFlowing(SystemClock.elapsedRealtime())

    // protocol
    private val protocolHandshake = ProtocolHandshake({ cfg.screenOn }, deviceInfoProvider ?: ::deviceInfo)
    private val moduleStatus = SessionModuleStatus(::sendCmd)
    private var pendingW = 0
    private var pendingH = 0
    private var pendingFps = FPS

    /**
     * Transcoder target fps: from INIT (per setting), in Auto changes on FRAME_RATE_CHANGE; a new transcoder starts
     * from it.
     */
    @Volatile private var targetFps = FPS
    private val desktopFrameRate = com.headswap.desk.aa.DesktopFrameRatePolicy()
    private val mediaClock = com.headswap.desk.aa.DesktopMediaClock(System.currentTimeMillis(), System.nanoTime() / 1000)
    private val desktopAv = com.headswap.desk.link.DesktopAvTimeline({ System.nanoTime() / 1000 },
        { cfg.receiverAudio?.own()?.coerceAtLeast(0) ?: 0 }, transport::sendTimed)
    private val soundPump = WhilePending(sched, SOUND_MS, { desktopAv.audioPending }, GuardedTask("session: sound") { desktopAv.drainDueAudio() })
    private var videoInited = false
    private var source: VideoSource? = null
    @Volatile private var csd: ByteArray? = null
    @Volatile private var stubCropped = false      // stub in the AA frame, its SPS is cut like AA's (h529)
    @Volatile private var csdPending = true
    @Volatile private var paused = false

    // Mobis CCNC (h242)
    private var mobisApplied = false                    // read thread: flag reactions already enabled
    private var mobisMicScheduled = false
    @Volatile private var huFeatureItems: List<Pair<String, Int>>? = null
    private var mobisBeatLogged = false
    private var mobisAdaptLogged = false
    // IDR size ceiling (h242): the transcoder and the stub each have their own, each drives its encoder's bitrate
    private val mobisAaCeiling = IdrBitrateCeiling(AaBridgeCore.MOBIS_BITRATE)
    private val mobisStubCeiling = IdrBitrateCeiling(AaBridgeCore.MOBIS_BITRATE)

    // findings for the final summary
    private var huVersion = "-"
    private var sawAuthRequest = false
    private var authRandom: String? = null
    /** brand + model + sdk from the sent MD_INFO: key of the 2.0 authorization branch. */
    private var mdInfoKey = ""
    private var huAuthResult: String? = null
    @Volatile private var refused = false
    private var touchMode = "no touches received"
    private var touchCount = 0
    private var maxFingers = 0
    private var lastMoveFingers = 0
    /** Written by the read thread, listed by close() on any thread. */
    private val rxByType = java.util.concurrent.ConcurrentSkipListMap<Int, Int>()
    private var huInfo: String? = null
    private var huStatistic: String? = null
    private var huFeature: String? = null
    private var encryptionNeeded: Boolean? = null
    private var requested = "-"
    private var chosen = "-"

    // video statistics
    @Volatile private var lastVideoTx = 0L
    private var idleBeatLogged = false
    private var vFrames = 0L
    private var vBytes = 0L
    private var vKeys = 0L
    private var vBeats = 0L
    private var vDropped = 0L
    private var audioTx = 0L
    private var ttsTxSinceInit = 0       // TTS_DATA after the last TTS_INIT: the first TTS_TX_LOGGED with send time
    @Volatile private var micRxPackets = 0L
    @Volatile private var micRxBytes = 0L
    /** When we sent MODULE_STATUS VR=1 ourselves: a MODULE_CONTROL VR=1 reply right after it is treated as an echo. */
    @Volatile private var lastOwnVrOnMs = 0L

    // stub (VideoSource with text) or AA video; switched by the bridge core
    private val videoLock = Any()
    private val srcLock = Any()
    private val waitingPictures = NewestSource(videoLock, this)
    @Volatile private var bannerText: String? = null
    @Volatile private var acceptEncoder = true
    @Volatile private var carlifeStarted = false
    private val vrReassembler = DataReassembler()  // h425: Delphi cuts VR MIC_DATA into 256 B frames

    override fun start() {
        HeadUnitKey.install()
        com.headswap.desk.link.LivePicture.attach(this)
        DesktopConnectionState.attach(desktopVideoDelivery)
        bridge.attach(this)
        bridge.onNavigationStreetNames(this, cfg.metaNaviStreetNames)
        AppLog.i("session: start")
        CarLifeState.videoMode = mode
        AppLog.i(mode.describe(bridge.densityOverride))
        AppLog.i("session: transport=${transport.caps.kind} (${transport.label})")
        WLog.ev(WLog.LINK, "session", "transport" to transport.caps.kind)
        if (air) {
            WLog.ev(WLog.VIDEO, "policy", "profile" to bitratePolicy.profile.name, "startKbps" to bitratePolicy.startBps / 1000,
                "ceilingKbps" to bitratePolicy.ceilingBps / 1000, "mode" to mode.label, "transcode" to bridge.transcodeEnabled)
        }
        CarLifeState.status = "connected, waiting for HU_PROTOCOL_VERSION"
        // Tasks with the same period share one wake-up of the processor.
        every(1000, GuardedTask("session: statistics") { tick() },
            GuardedTask("session: navigation refresh") { if (navigationEnabled) bridge.refreshDesktopNavigation(this) },
            GuardedTask("session: calls") { reportCallState() }) // The choice may change during a call.
        every(PULSE_MS, GuardedTask("session: PAUSE heartbeat") { pauseHeartbeat() }, GuardedTask("session: bitrate") { adaptBitrate() },
            GuardedTask("session: Mobis") { startMobisKeepalive() })
        val callsOn = calls.start { state -> queueCallUpdate { onCallState(state) } }
        AppLog.i("Phone status: " + if (callsOn) "watching" else "not yet")
        // Last: a cable that is already gone closes the session from the reader thread at once, and close() must find
        // everything it retires (timers, call listener) already installed.
        transport.start(::dispatch, ::logTx) { reason -> close(reason, transportLost = transport.outputEndpointLost) }
    }

    /** Periodic tasks on cl-sched. */
    private fun every(periodMs: Long, vararg tasks: GuardedTask) {
        sched.scheduleWithFixedDelay({ for (task in tasks) task.run() }, periodMs, periodMs, TimeUnit.MILLISECONDS)
    }

    /** The other head units need none of these 20 wake-ups a second. */
    private fun startMobisKeepalive() {
        if (mobisKeepaliveOn || !bridge.huMobisNx4c) return
        mobisKeepaliveOn = true
        every(MOBIS_KEEPALIVE_POLL_MS, GuardedTask("session: Mobis keepalive") { mobisKeepalive() })
    }

    /** [own]: what the person set for this head unit, below 0 for a later picture. null = what is known for it. */
    fun keepPicturesForSound(own: () -> Int?, videoPlays: () -> Boolean) {
        bridge.pictureDelayMsProvider = { own()?.let { (-it).coerceAtLeast(0) } ?: bridge.soundBehindMs }
        bridge.videoPlaysProvider = videoPlays
    }

    /** Only the active link may update the shared core (it survives a short USB reconnect). */
    fun onClusterMedia(value: ClusterNowPlaying?) {
        if (closed.get() || !cfg.metaMusic) return
        if (value == null) {
            bridge.onDesktopMedia(this, null, null)
        } else {
            val status = AaMediaStatus(if (value.playing) AaMeta.STATE_PLAYING else 3, value.source.take(128),
                value.positionSeconds, null, null, null)
            val metadata = AaMediaMetadata(value.title.take(256), value.artist.take(256), value.album.take(256),
                value.artwork?.copyBytes(), null, value.durationSeconds?.coerceAtLeast(0), null)
            bridge.onDesktopMedia(this, status, metadata)
        }
    }

    internal fun setNavigationHints(enabled: Boolean) = synchronized(bridge) {
        if (closed.get() || enabled == navigationEnabled) return@synchronized
        if (!enabled) {
            // Retire pending SHOW/UPDATE first, then let the relay end any maneuver
            // that actually reached the cluster while the subscription is still valid.
            naviHud = HudSubscription(naviHud.on)
            clearingNavigation = true
            try {
                bridge.onDesktopNavigation(this, null, null)
            } finally {
                clearingNavigation = false
            }
            if (naviHud.on) bridge.onCarlifeSubscribe(listOf(SUB_NAVI), false, this)
            navigationStreetPresentation.clear()
        }
        navigationEnabled = enabled
        lastNavigationRequest?.let(::replyToSubscribe)
        if (enabled && naviHud.on) bridge.onCarlifeSubscribe(listOf(SUB_NAVI), true, this)
        updateGuidanceInterest()
    }

    internal fun setNavigationStreetNames(enabled: Boolean) = synchronized(bridge) {
        if (closed.get()) return@synchronized
        bridge.onNavigationStreetNames(this, enabled)
        val refreshed = navigationStreetPresentation.change(enabled) ?: return@synchronized
        if (navigationEnabled && naviHud.on) sendNavigationDelivery(refreshed, naviHud)
    }

    private fun updateGuidanceInterest() {
        val mode = when {
            closed.get() || !navigationEnabled -> GuidanceInterest.Mode.NONE
            naviHud.on -> GuidanceInterest.Mode.ACTIVE
            lastNavigationRequest != null && !naviExplicitlyStopped -> GuidanceInterest.Mode.REQUESTED
            else -> GuidanceInterest.Mode.NONE
        }
        if (mode != guidanceInterest.mode) {
            guidanceInterest = GuidanceInterest(mode)
            AppLog.i("CLUSTER navigation subscription=$mode", false)
            onNavigationInterestChanged()
        }
    }

    private fun replyToSubscribe(request: ByteArray) {
        val done = Msgs.subscribeDone(request, navigation = navigationEnabled, music = cfg.metaMusic)
        if (done == null) {
            AppLog.i("== CARLIFE_DATA_SUBSCRIBE could not be parsed, not answering (like Baidu)")
            return
        }
        val ids = Msgs.subscribeIds(request)
        if (SUB_NAVI in ids) lastNavigationRequest = request
        bridge.onCarlifeSubscribeDone(this, if (navigationEnabled) ids else emptyList()) {
            sendCmd(Msg.CARLIFE_DATA_SUBSCRIBE_DONE, done)
        }
        updateGuidanceInterest()
    }

    internal fun onClusterNavigation(hint: ClusterNavigationHint?) {
        if (closed.get() || !navigationEnabled) return
        if (hint == null) {
            bridge.onDesktopNavigation(this, null, null)
        } else {
            val turn = AaNavTurn(hint.nextTurn, hint.road.take(256), "Android", null, null)
            val distance = hint.distanceMeters?.takeIf { it >= 0 }?.let { AaNavDistance(it, hint.timeSeconds?.coerceAtLeast(0)) }
            bridge.onDesktopNavigation(this, turn, distance)
        }
    }

    // Observed state is retained while the receiver's handshake and identification are pending.
    private var callState = CallStateSource.IDLE
    private var reportedCallState = CallStateSource.IDLE
    private var initialModuleStatusSent = false

    private fun queueCallUpdate(update: () -> Unit) {
        try {
            sched.execute { if (!closed.get()) update() }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // The session has already closed.
        }
    }

    private fun onCallState(state: Int) {
        bridge.onPhoneCallState(state)
        callState = state
        reportCallState()
    }

    private fun reportCallState() {
        // A call that the head unit has been told about ends there too, whatever was chosen in the meantime.
        val state = if (callsToCar().tells(bridge.huReportsCalls)) callState else CallStateSource.IDLE
        if (!initialModuleStatusSent || state == reportedCallState) return
        reportedCallState = state
        // The receiver gets state only. The Android Telecom/HFP path owns call audio and its microphone.
        when (state) {
            CallStateSource.RINGING -> {
                AppLog.i("-> HU: incoming call: MODULE_STATUS PHONE=1 + TELE_STATE_CHANGE_INCOMING", true)
                sendModuleStatus(MODULE_PHONE, 1)
                sendCmd(Msg.TELE_STATE_CHANGE_INCOMING, null)
            }
            CallStateSource.OFFHOOK -> {
                AppLog.i("-> HU: call active/outgoing: MODULE_STATUS PHONE=2 + TELE_STATE_CHANGE_OUTGOING", true)
                sendModuleStatus(MODULE_PHONE, 2)
                sendCmd(Msg.TELE_STATE_CHANGE_OUTGOING, null)
            }
            else -> {
                AppLog.i("-> HU: call ended: MODULE_STATUS PHONE=0 + TELE_STATE_CHANGE_IDLE + FOREGROUND", true)
                sendModuleStatus(MODULE_PHONE, 0)
                sendCmd(Msg.TELE_STATE_CHANGE_IDLE, null)
                sendCmd(Msg.FOREGROUND, null)
            }
        }
    }

    override fun close(reason: String) = close(reason, transportLost = false)

    /** How the connection went, for the check of the help page. Set when it closes. */
    @Volatile override var connectionRecord: com.headswap.desk.diag.ConnectionRecord? = null
        private set

    private fun close(reason: String, transportLost: Boolean) {
        if (!closed.compareAndSet(false, true)) return
        connectionRecord = com.headswap.desk.diag.ConnectionRecord(System.currentTimeMillis(), ((SystemClock.elapsedRealtime() - t0) / 1000).toInt(),
            heard = transport.rxBytes > 0, picture = desktopVideoDelivery.hasPicture() || vFrames >= PICTURE_FRAMES, lost = transportLost, paused = paused,
            refused = refused, air = air)
        // A USB fd or wireless channel can fail before a lifecycle event arrives. Notify before
        // stopping the encoder and releasing the audio route back to the handset speaker.
        if (transportLost) onDesktopOutputLost(this, desktopVideoDelivery.hasPicture())
        synchronized(bridge) { updateGuidanceInterest() }
        desktopAv.close()
        desktopVideoDelivery.close()
        DesktopConnectionState.detach(desktopVideoDelivery)
        desktopAudioOutputLease.close()
        AppLog.i("session: closing, reason: $reason")
        CarMicrophone.withdraw(microphone)
        bridge.onCarlifeClosed(this)
        if (air) {
            WLog.ev(WLog.VIDEO, "summary", "frames" to vFrames, "dropped" to vDropped, "overflows" to overflows, "maxQueue" to maxQueueFrames,
                "downs" to bitratePolicy.downs, "ups" to bitratePolicy.ups, "minKbps" to bitratePolicy.minBps / 1000,
                "lastKbps" to bitratePolicy.current / 1000)
        }
        WLog.ev(WLog.LINK, "session-end", "transport" to transport.caps.kind, "aliveS" to (SystemClock.elapsedRealtime() - t0) / 1000, "why" to reason)
        logSummary(reason)
        calls.stop()
        CarLifeState.status = "closed: $reason"
        try {
            sched.shutdownNow()
            metaExec.shutdownNow()
        } catch (_: Exception) {
        }
        try {
            source?.stop()
        } catch (e: Exception) {
            AppLog.e("stopping video", e)
        }
        source = null
        com.headswap.desk.link.LivePicture.detach(this)
        transport.close()
        AppLog.i("session: closed")
        onClosed(reason)
    }

    // ---------------- reading ----------------

    private fun dispatch(chan: Int, inner: ByteArray) {
        if (Ch.isCmdStyle(chan)) {
            val m = Wire.parseCmd(inner)
            if (m == null) {
                AppLog.i("RX ${Ch.name(chan)} inner is too short (${inner.size} bytes)")
                return
            }
            rxByType.merge(m.type, 1, Int::plus)
            // A finger on the glass sends dozens of moves a second: the first ones are enough for the log
            val move = m.type == Msg.TOUCH_ACTION_MOVE || (m.type == Msg.TOUCH_ACTION && isMove(m.body))
            if (!move || touchCount <= TOUCH_LOGGED) AppLog.msg("RX", chan, m.type, m.declaredLength, inner, ui = !move)
            if (chan == Ch.CMD) onCmd(m) else onTouch(m)
        } else {
            val whole = if (chan == Ch.VR) vrReassembler.feed(inner) ?: return else inner
            if (chan == Ch.VR && vrReassembler.assembled == 1 && whole !== inner) {
                AppLog.i("RX VR: the HU cuts a message into frames of ${vrReassembler.firstFragment} B, reassembling (${whole.size} B)")
            }
            val m = Wire.parseData(whole)
            if (m == null) {
                AppLog.i("RX ${Ch.name(chan)} inner is too short (${inner.size} bytes)")
                return
            }
            rxByType.merge(m.type, 1, Int::plus)
            if (chan == Ch.VR && m.type == Msg.VR_MIC_DATA) {
                onMicData(m)
                return
            }
            AppLog.msg("RX", chan, m.type, m.declaredLength, inner)
        }
    }

    /**
     * HU microphone (VR 0x58001): body = PCM16 mono 16 kHz, no encryption. Logged: the first packet and every 200th.
     */
    private val microphone = object : CarMicrophone.Line {
        /** VOICE_MIC other than 0: this head unit leaves the listening to the phone (Baidu, VoiceManager of the vehicle side). */
        override fun open() = (huFeatureItems?.firstOrNull { it.first == "VOICE_MIC" }?.second ?: 0) == 0 && requestMicRecord(true)
        override fun close() { requestMicRecord(false) }
    }

    private fun onMicData(m: DataMsg) {
        micRxPackets++
        micRxBytes += m.data.size
        if (micRxPackets == 1L || micRxPackets % 200 == 0L) {
            AppLog.i("RX VR MIC_DATA len=${m.data.size} time=${m.timestamp}${if (m.truncated) " [TRUNCATED declared=${m.declaredLength}]" else ""} #$micRxPackets, total $micRxBytes B", ui = micRxPackets == 1L)
        }
        if (m.truncated || m.data.isEmpty()) return
        if (!CarMicrophone.heard(microphone, m.data)) bridge.onCarlifeMicData(m.data)
    }

    private fun isMove(body: ByteArray): Boolean {
        val f = PbReader.parse(body) ?: return false
        return ((PbReader.int(f, 1) ?: -1) and 0xFF) == 2
    }

    // ---------------- CMD ----------------

    private fun onCmd(m: CmdMsg) {
        when (m.type) {
            Msg.HU_PROTOCOL_VERSION -> {
                val reply = protocolHandshake.accept(m)
                if (reply == null) {
                    AppLog.i("== HU_PROTOCOL_VERSION is invalid or differs from the accepted version $huVersion; ignored")
                    return
                }
                if (reply.repeated) {
                    // Software reconnect can leave AOA open. Replay our greeting, preserving
                    // the active display/encoder; the following START requests a fresh IDR.
                    AppLog.i("== REPEATED HU_PROTOCOL_VERSION $huVersion: repeating the start batch without restarting the desktop")
                    for (c in reply.commands) sendCmd(c.type, c.body)
                    return
                }
                huVersion = "${reply.major}.${reply.minor}"
                AppLog.i("== HU PROTOCOL VERSION: major=${reply.major} minor=${reply.minor}")
                WLog.ev(WLog.HS, "HU_PROTOCOL_VERSION", "version" to huVersion)
                // initial batch right away, nothing awaited from the HU: MATCH, FOREGROUND, SCREEN_ON, MD_INFO
                mdInfoKey = reply.mdInfoKey
                for (c in reply.commands) sendCmd(c.type, c.body)
                try {
                    sched.schedule({
                        if (!closed.get()) {
                            moduleStatus.sendList(reply.major)
                            initialModuleStatusSent = true
                            reportCallState()
                        }
                    }, Handshake.MODULE_STATUS_DELAY_MS, TimeUnit.MILLISECONDS)
                } catch (_: java.util.concurrent.RejectedExecutionException) {
                    // the session is already closing
                }
                CarLifeState.status = "handshake: initial batch sent"
            }
            Msg.HU_INFO -> {
                huInfo = ProtocolLogPolicy.protobuf(m.body, Schemas.deviceInfo) ?: "<omitted>"
                AppLog.i("== HU_INFO: $huInfo")
                PbReader.parse(m.body)?.let {
                    WLog.ev(WLog.HS, "HU_INFO", "manufacturer" to PbReader.str(it, 13), "model" to PbReader.str(it, 14))
                    cfg.receiverAudio?.identify(PbReader.str(it, 13), PbReader.str(it, 14))
                    bridge.onHuInfo(PbReader.str(it, 13), PbReader.str(it, 14), PbReader.str(it, 15), PbReader.str(it, 2))
                }
                applyMobis()
                logDesay()
                // no reply: Baidu only stores it (CarlifeDeviceInfoManager.setCarDeviceInfo)
            }
            Msg.STATISTIC_INFO -> {
                huStatistic = ProtocolLogPolicy.protobuf(m.body, Schemas.statisticsInfo) ?: "<omitted>"
                AppLog.i("== STATISTIC_INFO: $huStatistic")
                PbReader.parse(m.body)?.let {
                    WLog.ev(WLog.HS, "STATISTIC_INFO", "channel" to PbReader.str(it, 4))
                    bridge.onHuStatistic(PbReader.str(it, 4))
                    reportHeadUnit(PbReader.str(it, 4)?.ifEmpty { null })
                    queueCallUpdate(::reportCallState)
                }
                applyMobis()
                scheduleMobisMic()
                logDesay()
                for (c in Handshake.onStatisticInfo(sendFeatureConfigRequest = true)) sendCmd(c.type, c.body)
            }
            Msg.HU_AUTHEN_REQUEST -> {
                sawAuthRequest = true
                val f = PbReader.parse(m.body)
                val rnd = f?.firstOrNull { it.number == 1 && it.wire == 2 }?.data
                val rndStr = rnd?.toString(Charsets.UTF_8)
                authRandom = rnd?.let { "<${it.size} bytes>" }
                val v2 = HeadSwapHandshake.isAuthV2(rndStr)
                AppLog.i("== HU SENDS HU_AUTHEN_REQUEST randomValue=$authRandom")
                AppLog.i("== AUTHEN randomValue ${if (v2) "starts with \"2.0;\"" else "does not start with \"2.0;\""}")
                // like Baidu 8.6.7 (PrivateKeyManager.encryptContentProcess): signed with the Baidu private key right
                // on request, for "2.0;" an md5 code from MD_INFO; MD_AUTHEN_RESULT{true} still goes out after
                // STATISTIC_INFO Mobis CCNC (h242) sends "1": in Baidu versionVerify fails on substring(-1), no reply
                // at all - we do the same
                val baiduSilent = bridge.huMobisNx4c && rndStr != null && !HuAuth.isV2Branch(rndStr) && !rndStr.contains('_')
                val enc = if (rndStr == null || baiduSilent) null else try {
                    HuAuth.encryptValue(rndStr, mdInfoKey)
                } catch (e: Exception) {
                    AppLog.e("signing HU_AUTHEN_REQUEST", e)
                    null
                }
                if (enc == null) {
                    AppLog.i("not answering HU_AUTHEN_REQUEST (${when {
                        rndStr == null -> "no randomValue"
                        baiduSilent -> "Mobis CCNC: randomValue without \"2.0;\" and \"_\", Baidu is silent here"
                        else -> "signing failed"
                    }})")
                } else {
                    if (rndStr != null && HuAuth.isV2Branch(rndStr)) AppLog.i("== AUTHEN 2.0: md5 of \"CARLIFE\" + \"$mdInfoKey\" + date")
                    AppLog.i("== answering MD_AUTHEN_RESPONSE encryptValue=$enc")
                    sendCmd(Msg.MD_AUTHEN_RESPONSE, Msgs.authenResponse(enc))
                }
            }
            Msg.HU_FEATURE_CONFIG_RESPONSE -> onFeatureConfig(m)
            Msg.BT_START_IDENTIFY_REQ -> {
                // Baidu BtDeviceManager :436-457: without HFP with the HU and BLUETOOTH_AUTO_CONNECT - status=0 with
                // the HU address. Other HUs get no reply, as before (they work without one)
                val addr = PbReader.parse(m.body)?.let { PbReader.str(it, 1) }
                CarReachState.told(addr)
                if (bridge.huMobisNx4c && !addr.isNullOrEmpty()) {
                    AppLog.i("== BT_START_IDENTIFY_REQ ${WLog.maskMac(addr)}: Mobis CCNC, answering BT_IDENTIFY_RESULT_IND status=0")
                    sendCmd(Msg.BT_IDENTIFY_RESULT_IND, Msgs.btIdentifyResult(0, addr))
                }
            }
            Msg.LAUNCH_MODE_PHONE -> bridge.onCarlifeLaunchPhone()
            Msg.HU_GEAR_INFO -> if (bridge.onHuGear(PbReader.parse(m.body)?.let { PbReader.int(it, 1) })) {
                AppLog.i("== out of reverse: key frames for the head unit", true)
                for (delay in AaBridgeCore.GEAR_KEY_FRAME_MS) try {
                    sched.schedule({ if (!closed.get()) bridge.onCarlifeKeyFrameRequest() }, delay, TimeUnit.MILLISECONDS)
                } catch (_: java.util.concurrent.RejectedExecutionException) {
                    // the session is already closing
                }
            }
            Msg.CARLIFE_DATA_SUBSCRIBE -> synchronized(bridge) { replyToSubscribe(m.body) }
            Msg.CARLIFE_DATA_SUBSCRIBE_START, Msg.CARLIFE_DATA_SUBSCRIBE_STOP -> synchronized(bridge) {
                val on = m.type == Msg.CARLIFE_DATA_SUBSCRIBE_START
                val ids = Msgs.subscribeIds(m.body)
                // navigation disabled in settings: the HU subscription is not passed on, NAVI_NEXT_TURN_INFO will not
                // go out
                if (SUB_NAVI in ids) {
                    naviHud = HudSubscription(on)
                    naviExplicitlyStopped = !on
                    if (!on) navigationStreetPresentation.clear()
                }
                if (MetaRelay.SUB_MUSIC in ids) musicHud = HudSubscription(on && cfg.metaMusic)
                val pass = ids.filter { (it != SUB_NAVI || navigationEnabled) && (it != MetaRelay.SUB_MUSIC || cfg.metaMusic) }
                AppLog.i("== SUBSCRIBE_${if (on) "START" else "STOP"} moduleID=$ids" +
                    (if (pass.size != ids.size) ", navigation is off in settings" else ""))
                bridge.onCarlifeSubscribe(pass, on, this)
                updateGuidanceInterest()
            }
            Msg.VIDEO_ENCODER_JPEG -> {
                AppLog.i("== the HU asks for JPEG video mode: answering ACK, but sending only H.264")
                sendCmd(Msg.VIDEO_ENCODER_JPEG_ACK, null)
            }
            Msg.REQUEST_MD_THEME_STATE -> {
                // our theme = the last one the HU sent (AA shows it too); light until CHANGE_MD_THEME
                val mode = bridge.huTheme
                AppLog.i("== REQUEST_MD_THEME_STATE: answering themeModes=$mode (${AaBridgeCore.themeName(mode)})")
                sendCmd(Msg.RESPONSE_MD_THEME_STATE, Msgs.themeState(mode))
            }
            Msg.CHANGE_MD_THEME -> {
                AppLog.i("== CHANGE_MD_THEME ${ProtocolLogPolicy.protobuf(m.body, Schemas.themeState) ?: "<omitted>"}")
                bridge.onCarlifeTheme(PbReader.parse(m.body)?.let { PbReader.int(it, 1) })
            }
            Msg.HU_AUTHEN_RESULT -> {
                val f = PbReader.parse(m.body)
                val ok = f?.let { PbReader.int(it, 1) }
                huAuthResult = "authenResult=$ok"
                refused = ok == 0
                AppLog.i("== HU_AUTHEN_RESULT: $ok")
            }
            Msg.VIDEO_ENCODER_INIT -> onVideoInit(m)
            Msg.VIDEO_ENCODER_START -> onVideoStart()
            Msg.VIDEO_ENCODER_PAUSE -> {
                paused = true
                desktopAv.videoActive(false)
                desktopVideoDelivery.pause()
                if (pauseHeartbeatHu) { // first heartbeat right away; Desay over USB - as before, after 2 s
                    lastVideoTx = 0L
                    pauseHeartbeat()
                }
                bridge.onCarlifePause()
                AppLog.i("video: PAUSE, not sending frames")
            }
            Msg.VIDEO_ENCODER_RESET -> {
                AppLog.i("video: RESET, requesting a key frame")
                source?.requestKeyFrame()
                bridge.onCarlifeKeyFrameRequest()
            }
            Msg.VIDEO_ENCODER_FRAME_RATE_CHANGE -> {
                // Legacy AA accepts 3..30; the direct desktop also supports requests through 60 fps.
                val fps = PbReader.parse(m.body)?.let { PbReader.int(it, 1) } ?: -1
                val allowed = if (cfg.desktopVideo != null) DesktopVideoQuality.frameRateChangeAllowed(fps)
                    else HeadSwapHandshake.frameRateChangeAllowed(fps)
                if (allowed) {
                    onFrameRateChange(fps)
                    bridge.onCarlifeFrameRateChange()
                    sendCmd(Msg.VIDEO_ENCODER_FRAME_RATE_CHANGE_DONE, Msgs.frameRate(fps))
                } else {
                    AppLog.i("video: FRAME_RATE_CHANGE fps=$fps outside 3..${if (cfg.desktopVideo != null) 60 else 30}, ignored")
                }
            }
            Msg.MODULE_CONTROL -> {
                // the HU asks for a module state (moduleID=3 MUSIC; Desay G6S sends a batch of status=1 after the
                // handshake and on return to CarLife music): answer with the facts, whether MEDIA is playing, or per
                // the bridge's decision
                val f = PbReader.parse(m.body)
                val module = f?.let { PbReader.int(it, 1) }
                val status = f?.let { PbReader.int(it, 2) }
                if (module == CarlifeAudio.MODULE_MUSIC && AaBridgeCore.MODULE_MUSIC_ENABLED) {
                    val on = bridge.onCarlifeMusicControl(status)
                    AppLog.i("== MODULE_CONTROL MUSIC status=$status, answering MODULE_STATUS MUSIC=${if (on) 1 else 0}", ui = false)
                    sendModuleStatus(CarlifeAudio.MODULE_MUSIC, if (on) 1 else 0)
                    if (status == 1 && on) bridge.onMusicSourceSelected(this)
                } else if (module == MODULE_VR) {
                    // Voice button on the HU/wheel: Baidu opens voice input on VR=1 (openVrAndDialog), 0/3 closes it
                    val sinceOwn = SystemClock.elapsedRealtime() - lastOwnVrOnMs
                    when {
                        status != 1 -> AppLog.i("== MODULE_CONTROL VR status=$status: ignored")
                        sinceOwn < VR_ECHO_MS -> AppLog.i("== MODULE_CONTROL VR=1 $sinceOwn ms after our VR=1: an echo, ignored")
                        else -> bridge.onCarlifeVoiceKey()
                    }
                }
            }
            // The head unit says under which address its Bluetooth is found, and whether it waits for the phone. In Baidu's own
            // head unit (BtPairStateMachine) nothing can be paired before this answer.
            Msg.HU_BT_PAIR_INFO -> {
                val told = PbReader.parse(m.body)
                val status = told?.let { PbReader.int(it, 7) }
                CarReachState.told(told?.let { PbReader.str(it, 1) }, status)
                if (CarReachPolicy.Talk.answers(status, btAnswers)) {
                    btAnswers++
                    cfg.phoneBluetooth?.invoke { address, name -> sendCmd(Msg.MD_BT_PAIR_INFO, Msgs.btPairInfo(address, name, CarReachPolicy.Talk.READY)) }
                }
            }
            Msg.BT_HFP_CONNECTION -> {
                // field 1: 2 = phone connected to the HU over BT, 0 = disconnected; after connecting AA starts autoplay
                // itself
                val state = PbReader.parse(m.body)?.let { PbReader.int(it, 1) }
                bridge.onHuBtHfpConnection(state)
            }
            Msg.BT_HFP_INDICATION -> bridge.onHuBtHfpIndication(PbReader.parse(m.body)?.let { PbReader.int(it, 1) })
            Msg.MD_EXIT -> close("head unit sent MD_EXIT")
            else -> Unit // everything else only in the log
        }
    }

    /** Native desktop honors the HU ceiling, including 3..9 FPS. Legacy AA retains its 10 FPS floor and fixed modes. */
    private fun onFrameRateChange(fps: Int) {
        if (bridge.huMobisNx4c && cfg.desktopVideo == null) {
            AppLog.i("video: FRAME_RATE_CHANGE fps=$fps, Mobis CCNC: answering DONE, the encoder stays at ${AaBridgeCore.MOBIS_FPS} fps, like Baidu")
            return
        }
        if (!bridge.transcodeEnabled) {
            AppLog.i("video: FRAME_RATE_CHANGE fps=$fps, passthrough: the rate is not adjustable, leaving the AA encoder alone")
            return
        }
        val fixed = if (cfg.desktopVideo == null) cfg.fpsSetting.fixed else null
        if (fixed != null) {
            AppLog.i("video: FRAME_RATE_CHANGE fps=$fps, the setting is fixed at $fixed: answering DONE, not changing the rate")
            return
        }
        val wanted = if (cfg.desktopVideo != null) fps else maxOf(fps, HeadSwapHandshake.MIN_APPLIED_FPS)
        val applied = if (cfg.desktopVideo != null) DesktopVideoQuality.frameRateChangeTarget(fps, huMaxFps())
            else HeadSwapHandshake.capFps(wanted, huMaxFps())
        val old = targetFps
        targetFps = applied
        val capped = thermalThrottle.capFps(if (cfg.desktopVideo != null) minOf(applied, desktopFrameRate.current) else applied)
        val live = applyEncoderFps()
        val hu = if (applied != wanted) ", head unit cap $applied" else ""
        val heat = if (capped != applied) ", thermal cap $capped" else ""
        AppLog.i("video: FRAME_RATE_CHANGE fps=$fps, target fps $old -> $applied$hu$heat${if (live) "" else " (no transcoder yet, applied when it starts)"}")
    }

    /** The person's choice of a size. They can change it during the connection. */
    private var picture = cfg.desktopVideo
    /** What the head unit asked for when the present size was chosen. A question that changed nothing is not in it. */
    private var askedWidth = 0
    private var askedHeight = 0

    private fun resolveDesktopGeometry(width: Int = 0, height: Int = 0) {
        val selection = picture ?: return
        mode = selection.resolve(width, height, bridge.car?.settings?.picture, cfg.screens.of(headUnitChannel), encodes)
        bridge.configureDesktopVideo(this, mode, selection.densityFor(mode))
        CarLifeState.videoMode = mode
    }

    private fun chooseVideoFps(requested: Int): Int = if (cfg.desktopVideo != null)
        DesktopVideoQuality.chooseFps(FpsSetting.AUTO, requested, huMaxFps())
        else HeadSwapHandshake.chooseFps(cfg.fpsSetting, requested, huMaxFps())

    @Synchronized private fun onVideoInit(m: CmdMsg) {
        val f = PbReader.parse(m.body)
        val rw = f?.let { PbReader.int(it, 1) } ?: 0
        val rh = f?.let { PbReader.int(it, 2) } ?: 0
        val rf = f?.let { PbReader.int(it, 3) } ?: 0
        requested = "${rw}x$rh fps=$rf"
        AppLog.i("== HU REQUESTS RESOLUTION: ${rw}x$rh fps=$rf")
        reportHeadUnit(null)
        com.headswap.desk.aa.HeadUnitScreen.of(rw, rh, rf)?.let { onScreen(headUnitChannel, it) }
        WLog.ev(WLog.HS, "VIDEO_ENCODER_INIT", "size" to "${rw}x$rh", "fps" to rf)
        if (videoInited && pendingW > 0) {
            if (followScreen(rw, rh)) return
            // like VideoMsgHandler (:84-88): a repeated INIT -> only INIT_DONE with the previous size
            AppLog.i("== repeated INIT, answering INIT_DONE ${pendingW}x$pendingH fps=$pendingFps")
            sendCmd(Msg.VIDEO_ENCODER_INIT_DONE, Msgs.videoEncoderInfo(pendingW, pendingH, pendingFps))
            return
        }
        askedWidth = rw
        askedHeight = rh
        resolveDesktopGeometry(rw, rh)
        // the size is set by the video mode (default 1280x720 fps 30: the Honda HU accepts and shows it whole, verified
        // in the car)
        val (w, h, why) = Triple(mode.outW, mode.outH, "bridge: mode ${mode.label}")
        // Mobis CCNC (h242): INIT_DONE with the fps the HU asked for, while the Baidu encoder runs at 20 fps
        val mobis = bridge.huMobisNx4c
        val fps = if (mobis) (if (rf in 1..30) rf else HeadSwapHandshake.DEFAULT_FPS) else chooseVideoFps(rf)
        pendingW = w
        pendingH = h
        pendingFps = fps
        targetFps = if (mobis && cfg.desktopVideo == null) AaBridgeCore.MOBIS_FPS
            else if (cfg.desktopVideo != null) DesktopVideoQuality.chooseFps(FpsSetting.AUTO, fps, huMaxFps()) else fps
        desktopFrameRate.reset(targetFps)
        if (mobis) AppLog.i("video: Mobis CCNC, INIT_DONE fps=$fps, encoder $targetFps fps, ceiling ${AaBridgeCore.MOBIS_BITRATE / 1000} kbit/s VBR")
        videoInited = true
        chosen = "${w}x$h ($why)"
        AppLog.i("== ANSWERING INIT_DONE ${w}x$h fps=$fps ($why; the HU asks for fps=$rf, setting ${cfg.fpsSetting.name}${if (bridge.transcodeEnabled) "" else ", passthrough: the rate is not adjustable"})")
        sendCmd(Msg.VIDEO_ENCODER_INIT_DONE, Msgs.videoEncoderInfo(w, h, fps))
        sendCmd(Msg.FOREGROUND, null)
        // VW Tharu XR 2026 (CarLife 2.1) does not send START after INIT_DONE, waits for video and drops USB after ~5.5
        // s
        try {
            sched.schedule({
                if (!closed.get() && !carlifeStarted) {
                    AppLog.i("== START did not arrive within ${Handshake.START_FALLBACK_MS} ms after INIT_DONE: starting video ourselves")
                    onVideoStart()
                }
            }, Handshake.START_FALLBACK_MS, TimeUnit.MILLISECONDS)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // the session is already closing
        }
    }

    private var followed = 0

    /**
     * The head unit asks again, now for another shape: CarLife has gone from a window to the whole screen or back. The
     * desktop gets the new size and fills it, as after a new connection. A head unit that keeps asking is not followed
     * for ever, and the same shape in another size changes nothing: it only repeats its question.
     */
    private fun followScreen(width: Int, height: Int): Boolean {
        val selection = picture ?: return false
        if (followed >= MAX_FOLLOWED) return false
        val next = selection.follow(width, height, encodes) ?: return false
        followed++
        askedWidth = width
        askedHeight = height
        changeSize(selection, next, "the HU asked for another shape than ${pendingW}x$pendingH")
        return true
    }

    override val takesSize: Boolean get() = picture != null && carlifeStarted && !closed.get()

    /** Another size from the settings on the phone, during the connection. */
    override fun takeSize(selection: DesktopVideoSelection) = later {
        synchronized(this) {
            val last = picture
            if (!takesSize || last == null) return@synchronized
            if (selection.continues(last)) { picture = selection; return@synchronized }
            val next = selection.resolve(askedWidth, askedHeight, bridge.car?.settings?.picture, cfg.screens.of(headUnitChannel), encodes)
            picture = selection
            if (next.outW != pendingW || next.outH != pendingH) changeSize(selection, next, "chosen by the person instead of ${pendingW}x$pendingH")
        }
    }

    override fun takeQuality(bps: Int) = later {
        if (cfg.desktopVideo == null || !surfaceBitratePolicy.choose(DesktopVideoQuality.ceiling(bps, bitrateProfile,
                steady = bridge.car?.settings?.steadyPace == true))) return@later
        AppLog.i("video: ${surfaceBitratePolicy.lastReason}, now ${surfaceBitratePolicy.current / 1000} kbit/s")
        if (encodingSurface) applyEncoderBitrate()
    }

    private fun later(work: () -> Unit) {
        try { sched.execute { if (!closed.get()) work() } } catch (_: java.util.concurrent.RejectedExecutionException) { /* the session is already closing */ }
    }

    private fun changeSize(selection: DesktopVideoSelection, next: com.headswap.desk.aa.NativeDesktopGeometry, why: String) {
        mode = next
        if (!bridge.resizeDesktopVideo(this, next, selection.densityFor(next))) AppLog.i("== the desktop cannot change its size now", false)
        CarLifeState.videoMode = next
        synchronized(videoLock) {
            pendingW = next.outW
            pendingH = next.outH
            csdPending = true
            waitingPictures.none() // It has the old size.
        }
        chosen = "${next.outW}x${next.outH} ($why)"
        AppLog.i("== THE PICTURE CHANGES: $chosen")
        val waiting = synchronized(srcLock) { source.also { source = null } }
        if (waiting != null) Thread({ waiting.stop() }, "cl-placeholder-stop").start()
        sendCmd(Msg.VIDEO_ENCODER_INIT_DONE, Msgs.videoEncoderInfo(pendingW, pendingH, pendingFps))
        if (carlifeStarted && bannerText != null) startOrUpdatePlaceholder()
    }

    private var desayLogged = false

    private fun logDesay() {
        if (!bridge.huDesayG6S || desayLogged) return
        desayLogged = true
        AppLog.i("== Desay G6S HU: route NAVI=1 is off")
    }

    /**
     * Mobis CCNC (h242): Baidu-mode reactions that need the flag even before STATISTIC_INFO. The flag comes via HU_INFO
     * (fallback sign - the channel in STATISTIC_INFO), so this is called after both. Once per session.
     */
    private fun applyMobis() {
        if (!bridge.huMobisNx4c || mobisApplied) return
        mobisApplied = true
        transport.setWholeWrites(true)
        AppLog.i("== Mobis CCNC: writing to AOA like Baidu (8 header bytes and the whole inner in one write each), an empty VIDEO_DATA after ${MOBIS_KEEPALIVE_MS} ms of silence")
    }

    /**
     * [Handshake.MIC_INIT_DELAY_MS] after STATISTIC_INFO Baidu initializes voice (CarlifeConnectHsgHandler :490-495).
     */
    private fun scheduleMobisMic() {
        if (!bridge.huMobisNx4c || mobisMicScheduled) return
        mobisMicScheduled = true
        try {
            sched.schedule({ sendMobisMic() }, Handshake.MIC_INIT_DELAY_MS, TimeUnit.MILLISECONDS)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // the session is already closing
        }
    }

    private fun sendMobisMic() {
        if (closed.get()) return
        val items = huFeatureItems
        val what = Handshake.baiduMicStart(items ?: emptyList())
        val src = if (items == null) "FEATURE_CONFIG not received yet, using Baidu defaults" else "FEATURE_CONFIG: ${huFeature ?: "empty"}"
        when (what) {
            Handshake.MicStart.END -> {
                AppLog.i("MIC -> HU: Mobis CCNC, MIC_RECORD_END like Baidu ($src)")
                sendCmd(Msg.MIC_RECORD_END, null)
            }
            Handshake.MicStart.WAKEUP_START -> {
                AppLog.i("MIC -> HU: Mobis CCNC, MIC_RECORD_WAKEUP_START like Baidu ($src)")
                sendCmd(Msg.MIC_RECORD_WAKEUP_START, null)
            }
            Handshake.MicStart.NONE -> AppLog.i("MIC: Mobis CCNC, Baidu sends nothing to the HU here ($src)")
        }
    }

    private fun onFeatureConfig(m: CmdMsg) {
        val fc = FeatureConfig.parse(m.body)
        if (fc == null) {
            AppLog.i("== FEATURE_CONFIG could not be parsed (${m.body.size} bytes)")
            return
        }
        huFeature = fc.items.joinToString(" ") { "${it.first}=${it.second}" }
        huFeatureItems = fc.items
        bridge.onHuFeatureConfig(fc.value("AUDIO_TRANSMISSION_MODE"))
        // It can begin to pair with the phone by itself. Without an address it does not know with whom.
        if (fc.value("BLUETOOTH_AUTO_PAIR") == 1) cfg.phoneBluetooth?.let { phone ->
            CarReachState.invite = { phone { address, _ -> if (address.isNotEmpty())
                sendCmd(Msg.START_BT_AUTOPAIR_REQUEST, PbWriter().int32(1, OS_ANDROID).string(2, address).toByteArray()) } }
        }
        // Baidu FeatureConfigManager.excute :241-243: VOICE_MIC -> MODULE_STATUS{moduleID=6, statusID=value} right away
        val voiceMic = fc.value("VOICE_MIC")
        if (bridge.huMobisNx4c && voiceMic != null) {
            AppLog.i("== VOICE_MIC=$voiceMic: Mobis CCNC, sending MODULE_STATUS moduleID=$MODULE_MIC statusID=$voiceMic, like Baidu")
            sendModuleStatus(MODULE_MIC, voiceMic)
        }
        AppLog.i("== HU FEATURE_CONFIG (${fc.items.size} keys), btAudio=${fc.huBtAudioSupport} btName=${fc.huBtName} btMAC=${fc.huBtMac}")
        for ((k, v) in fc.items) AppLog.i("   feature $k = $v")
        val enc = fc.value(FEATURE_CONTENT_ENCRYPTION)
        encryptionNeeded = enc?.let { it == 1 }
        AppLog.i("== CONTENT_ENCRYPTION=${enc ?: "not in the list"}, CONNECT_TYPE=${fc.value("CONNECT_TYPE") ?: "none"}")
        WLog.ev(WLog.HS, "FEATURE_CONFIG", "keys" to fc.items.size, "CONNECT_TYPE" to fc.value("CONNECT_TYPE"), "CONTENT_ENCRYPTION" to enc)
        if (enc == 1) {
            AppLog.i("== !!! THE HU REQUIRES CHANNEL ENCRYPTION (CONTENT_ENCRYPTION=1): it needs the RSA/AES exchange (0x1006A..0x1006E), which is not implemented yet")
        }
    }

    /** START: the AA gate is reset, the stub (if active) starts with SPS+PPS+IDR. */
    @Synchronized private fun onVideoStart() {
        if (!carlifeStarted || paused) desktopAv.videoActive(true)
        paused = false
        desktopVideoDelivery.start(SystemClock.elapsedRealtime())
        if (pendingW <= 0) {
            resolveDesktopGeometry()
            if (cfg.desktopVideo != null) {
                pendingFps = chooseVideoFps(0)
                targetFps = pendingFps
                desktopFrameRate.reset(targetFps)
                videoInited = true // A late INIT must not resize a running Surface.
            }
            pendingW = mode.outW
            pendingH = mode.outH
            chosen = "${mode.outW}x${mode.outH} (START without INIT, bridge, mode ${mode.label})"
        }
        carlifeStarted = true
        synchronized(videoLock) {
            csdPending = true
            lastVideoTx = SystemClock.elapsedRealtime()
        }
        CarLifeState.status = "video: bridge"
        bridge.onCarlifeStart()
        if (!closed.get()) CarMicrophone.offer(microphone)
        if (bannerText != null) startOrUpdatePlaceholder()
    }

    private fun startOrUpdatePlaceholder() {
        synchronized(srcLock) {
            val text = bannerText ?: return
            val cur = source
            if (cur != null) {
                cur.banner = text
                cur.requestKeyFrame()
                return
            }
            // The stub on USB also stays under the HU ceiling (without setEncoderBitrate: srcLock is held here)
            val stubBps = when {
                bridge.huPioneerRm56 -> minOf(mode.bitrate, AaBridgeCore.PIONEER_RM56_CEILING_BPS)
                else -> minOf(mode.bitrate, bridge.huVideoLimits?.ceilingBps ?: mode.bitrate)
            }
            // h529: in passthrough with SPS cropping the stub is in the AA frame with the same margins, the HU sees no
            // size change on AA. On air too: with the "Also over Wi-Fi" checkbox it is passthrough there
            // (stubInAaGeometry checks transcoding itself)
            val mobis = bridge.huMobisNx4c
            stubCropped = !mobis && bridge.stubInAaGeometry
            val s = if (mobis) {
                VideoSource(pendingW, pendingH, AaBridgeCore.MOBIS_FPS, mobisStubCeiling.current, waitingPictures.next(), baidu = true, brandArtwork = brandArtwork)
            } else if (stubCropped) {
                val (x, y) = bridge.spsCropOrigin
                VideoSource(mode.aaW, mode.aaH, pendingFps, stubBps, waitingPictures.next(), Rect(x, y, x + mode.outW, y + mode.outH), brandArtwork = brandArtwork)
            } else {
                VideoSource(pendingW, pendingH, pendingFps, if (air) bitratePolicy.current else stubBps, waitingPictures.next(), brandArtwork = brandArtwork)
            }
            s.banner = text
            try {
                s.start()
                source = s
                AppLog.i("BRIDGE placeholder: encoder ${s.encoderName} ${s.width}x${s.height}" +
                    (if (stubCropped) " (AA frame, SPS crop to ${mode.outW}x${mode.outH})" else "") + ", text '$text'")
            } catch (e: Exception) {
                AppLog.e("could not start the placeholder encoder", e)
                s.stop()
            }
        }
    }

    override fun sendVideo(payload: ByteArray): Boolean = sendVideoAt(payload, null)

    override fun sendVideoAt(payload: ByteArray, presentationUs: Long?): Boolean {
        if (closed.get() || paused) return false
        synchronized(videoLock) {
            val data = withFixedSps(payload)
            if (!admitDesktopFrame(data) || videoOverflow()) return false
            lastVideoTx = SystemClock.elapsedRealtime()
            return sendVideoData(data, presentationUs)
        }
    }

    override val isAir: Boolean get() = air
    override val repeatAvcParameterSets: Boolean get() = cfg.desktopVideo != null

    override fun sendVideoTakeover(payload: ByteArray): Boolean = sendVideoTakeoverAt(payload, null)

    override fun sendVideoTakeoverAt(payload: ByteArray, presentationUs: Long?): Boolean {
        if (closed.get() || paused) return false
        synchronized(videoLock) {
            val data = withFixedSps(payload)
            if (!admitDesktopFrame(data) || videoOverflow()) return false
            lastVideoTx = SystemClock.elapsedRealtime()
            if (!sendVideoData(data, presentationUs)) return false   // refused: the placeholder stays until a frame is accepted
            // under the same lock as the stub's onFrame: after an AA IDR none of its frames will go out
            acceptEncoder = false
            return true
        }
    }

    /** Reject an oversize access unit before any of its bytes enter the receiver's decoder. */
    private fun admitDesktopFrame(payload: ByteArray): Boolean {
        if (cfg.desktopVideo == null) return true
        val limits = bridge.huVideoLimits
        limits?.rejects(payload.size, AnnexB.isKeyFrame(payload), effectiveEncoderBitrate())?.let { bps ->
            if (bitratePolicy.lowerCeiling(bps)) {
                if (limits.keyFrameBytes != null) LearnedCeilings.remember(limits, bitratePolicy.ceilingBps)
                applyEncoderBitrate()
                AppLog.i("video: ${limits.name} would not take a frame of ${payload.size} B; bitrate=${bitratePolicy.current / 1000} kbit/s", false)
            }
            vDropped++
            return false
        }
        val reduced = com.headswap.desk.aa.DesktopFrameBudget.reducedBitrate(payload.size, effectiveEncoderBitrate()) ?: return true
        if (bitratePolicy.lowerCeiling(reduced)) {
            applyEncoderBitrate()
            AppLog.i("DESKTOP VIDEO: access unit ${payload.size} exceeds compatibility budget; bitrate=${bitratePolicy.current}", false)
        }
        vDropped++
        return false // The bridge retires dependent P-frames and requests a fresh IDR at the lower rate.
    }

    private fun videoTime(presentationUs: Long? = null): Int = if (cfg.desktopVideo != null)
        mediaClock.wireVideoSeconds(presentationUs, System.nanoTime() / 1000) else unixSeconds()

    private fun effectiveEncoderBitrate(): Int {
        val receiverLimit = mobisAaCeiling.current.takeIf { bridge.huMobisNx4c }
        return if (cfg.desktopVideo != null) DesktopVideoQuality.encoderBitrate(bitratePolicy, receiverLimit)
            else receiverLimit ?: bitratePolicy.current
    }
    private fun applyEncoderBitrate(): Boolean = bridge.applyVideoTuning(this, bitrate = ::effectiveEncoderBitrate)
    private fun effectiveEncoderFps(): Int {
        val desired = if (cfg.desktopVideo != null) minOf(targetFps, desktopFrameRate.current) else targetFps
        return thermalThrottle.capFps(if (bridge.huMobisNx4c) minOf(desired, AaBridgeCore.MOBIS_FPS) else desired)
    }
    private fun applyEncoderFps(): Boolean = bridge.applyVideoTuning(this, fps = ::effectiveEncoderFps)

    /** A frame for a head unit with small messages goes in pieces, all with the timestamp of the frame. */
    private fun sendVideoData(data: ByteArray, presentationUs: Long? = null): Boolean {
        val frame = if (cfg.desktopVideo != null && presentationUs != null)
            desktopAv.frame(presentationUs, AnnexB.isKeyFrame(data), effectiveEncoderFps()) ?: return false else null
        fun fragment(bytes: ByteArray, last: Boolean) {
            if (frame != null) transport.sendVideoFragment(bytes, frame, last) else send(Ch.VIDEO, bytes)
        }
        val max = bridge.huVideoLimits?.takeIf { it.joinsPieces }?.messageBytes ?: Int.MAX_VALUE
        if (data.size <= max) {
            fragment(Wire.dataInner(Msg.VIDEO_DATA, videoTime(presentationUs), data), true)
            return true
        }
        if (!splitLogged) {
            splitLogged = true
            AppLog.i("video: ${bridge.huVideoLimits?.name}, cutting a frame of ${data.size} B into ${(data.size + max - 1) / max} VIDEO_DATA of ≤ $max B")
        }
        val ts = videoTime(presentationUs)
        var off = 0
        while (off < data.size) {
            val end = minOf(off + max, data.size)
            fragment(Wire.dataInner(Msg.VIDEO_DATA, ts, data.copyOfRange(off, end)), end == data.size)
            off = end
        }
        return true
    }

    /**
     * All H.264 to the HU (bridge, interception, stub) goes through AnnexB.fixSps: the HU does not accept the Exynos
     * SPS signature.
     */
    private fun withFixedSps(payload: ByteArray): ByteArray {
        val out = AnnexB.fixSps(payload, pendingW, pendingH)
        if (out !== payload && !spsFixLogged) {
            spsFixLogged = true
            val i = payload.indices.firstOrNull { payload[it] != out[it] } ?: return out
            val from = maxOf(0, i - 4)
            AppLog.i("video: SPS for the HU adjusted to ${pendingW}x$pendingH: ${Hex.compact(payload.copyOfRange(from, i + 4), 8)}" +
                " -> ${Hex.compact(out.copyOfRange(from, i + 4), 8)}")
        }
        return out
    }

    /**
     * Video queue overflow: more than 30 frames already queued or their bytes exceed ~500 ms of drain (512 KB until the
     * drain is measured). Checked before adding a new frame: an IDR is always accepted into an empty queue. Rejection =
     * the caller drops the frame and waits for an IDR (bridge: outGotIdr=false; stub: csdPending=true); a P-frame after
     * a lost frame must not be sent.
     */
    private fun videoOverflow(): Boolean {
        val over = VideoQueueLimit.overflow(transport.queuedVideoFrames, transport.queuedVideoBytes, transport.drainBytesPerSec)
        if (over) {
            lastOverflowMs = SystemClock.elapsedRealtime()
            overflows++
        }
        return over
    }

    override fun videoStats(): LinkVideoStats {
        val bytes = transport.queuedVideoBytes
        val rate = transport.drainBytesPerSec
        return LinkVideoStats(rate, VideoQueueLimit.backlogMs(bytes, rate), transport.queuedVideoFrames, bytes)
    }

    /**
     * Encoder bitrate adaptation (every 100 ms): backlog and drain -> BitratePolicy -> MediaCodec.setParameters on the
     * fly. Transcoding only: in passthrough AA H.264 goes as is, the bitrate would not change.
     */
    private fun adaptBitrate() {
        try {
            if (closed.get() || !carlifeStarted) return
            if (bridge.huMobisNx4c && cfg.desktopVideo == null) {
                if (!mobisAdaptLogged) {
                    mobisAdaptLogged = true
                    AppLog.i("video: Mobis CCNC, backlog adaptation is off: encoder ${AaBridgeCore.MOBIS_BITRATE / 1000} kbit/s VBR, like Baidu, lowered only by IDR size > ${IdrBitrateCeiling.LIMIT_BYTES / 1024} KB")
                }
                return
            }
            if (!bridge.transcodeEnabled) {
                if (!passthroughBitrateLogged) {
                    passthroughBitrateLogged = true
                    AppLog.i("video: passthrough, bitrate adaptation is unavailable (the AA H.264 goes as is)")
                }
                return
            }
            // on air the policy also drives the stub (CBR at the ceiling while AA starts); on USB the stub is not
            // touched
            val placeholder = if (air && !bridge.isTranscoding) source else null
            if (!bridge.isTranscoding && placeholder == null) return
            val now = SystemClock.elapsedRealtime()
            val rate = transport.drainBytesPerSec
            val qf = transport.queuedVideoFrames
            if (qf > maxQueueFrames) maxQueueFrames = qf
            val real = maxOf(transport.videoQueueAgeMs, VideoQueueLimit.backlogMs(transport.queuedVideoBytes, rate))
            val sinceOverflow = lastOverflowMs.let { if (it == NEVER_MS) -1L else now - it }
            applyHuCeilings()
            val old = bitratePolicy.current
            val backlog = VideoQueueLimit.policyBacklogMs(real, sinceOverflow)
            if (cfg.desktopVideo != null && encodingSurface) {
                val age = bridge.takePictureAgeMs()
                desktopFrameRate.update(now, backlog, thermalThrottle.capFps(targetFps), sinceOverflow in 0..200, age)
                    ?.let { fps ->
                        applyEncoderFps()
                        AppLog.i("DESKTOP VIDEO: dynamic fps=$fps max=$targetFps backlog=${backlog.toInt()}ms encoder=${age}ms", false)
                    }
            }
            val bps = bitratePolicy.update(now, backlog, rate) ?: return
            if (placeholder?.setBitrate(bitratePolicy.current) ?: applyEncoderBitrate()) {
                val who = if (placeholder != null) "placeholder" else "encoder"
                AppLog.i("video: bitrate $who ${old / 1000} -> ${bps / 1000} kbit/s (${bitratePolicy.lastReason}; ceiling ${bitratePolicy.ceilingBps / 1000})")
                if (air) WLog.ev(WLog.VIDEO, "bitrate", "fromKbps" to old / 1000, "toKbps" to bps / 1000,
                    "src" to if (placeholder != null) "placeholder" else "aa", "why" to bitratePolicy.lastReason)
            }
        } catch (e: Exception) {
            AppLog.e("bitrate adaptation", e)
        }
    }

    /**
     * VW ID (h196): the HU drops USB with EIO on an IDR > ~600 KiB. A transcoding ceiling of 2 Mbit/s under the HU flag
     * (the flag may arrive after the encoder starts - the bitrate is lowered on the fly). From 4 Mbit/s the session
     * dropped within the first 10-15 s while the safeguard was lowering the ceiling; over a trip it settled at 1.7
     * Mbit/s by itself. Other HUs are not affected.
     */
    private fun applyVwCeiling() {
        if (!bridge.huVw20082138) return
        val old = bitratePolicy.current
        if (!bitratePolicy.lowerCeiling(VW_20082138_CEILING_BPS)) return
        AppLog.i("VW ID: bitrate ceiling ${bitratePolicy.ceilingBps / 1000} kbit/s (IDR size limit)")
        if (bitratePolicy.current != old) applyEncoderBitrate()
    }

    /**
     * Pioneer RM56E8B (h277): the HU drops USB with EIO within 25-30 s at 4-5 Mbit/s, lasted 195 s at ~2 Mbit/s, and is
     * stable only at 800 kbit/s. A ceiling of 1 Mbit/s under the HU flag (HU_INFO arrives before INIT, but the ceiling
     * also applies on the fly). The thermal ceiling ([BitratePolicy.thermalCapBps]) is separate and taken through min
     * in update(), so they do not conflict.
     */
    private fun applyPioneerCeiling() {
        if (!bridge.huPioneerRm56) return
        val old = bitratePolicy.current
        if (!bitratePolicy.lowerCeiling(AaBridgeCore.PIONEER_RM56_CEILING_BPS)) return
        AppLog.i("Pioneer RM56E8B: bitrate ceiling ${bitratePolicy.ceilingBps / 1000} kbit/s")
        if (bitratePolicy.current != old) applyEncoderBitrate()
    }

    /** The ceiling of [HeadUnitVideoLimits]; after a reconnection, the lower one that this head unit already needed. */
    private fun applyVideoLimits() {
        val limits = bridge.huVideoLimits ?: return
        val old = bitratePolicy.current
        bitratePolicy.lowerFloor(limits.floorBps)
        if (!bitratePolicy.lowerCeiling(LearnedCeilings.of(limits))) return
        AppLog.i("${limits.name}: bitrate ceiling ${bitratePolicy.ceilingBps / 1000} kbit/s")
        if (bitratePolicy.current != old) applyEncoderBitrate()
    }

    private fun applyHuCeilings() {
        applyVwCeiling()
        applyPioneerCeiling()
        applyVideoLimits()
        if (cfg.desktopVideo != null && bridge.huMobisNx4c && bitratePolicy.lowerCeiling(AaBridgeCore.MOBIS_BITRATE))
            applyEncoderBitrate()
    }

    /** Native Mobis keeps its compatibility maximum, but an explicit lower HU request still wins. */
    private fun huMaxFps(): Int? = when {
        bridge.huPioneerRm56 -> AaBridgeCore.PIONEER_RM56_MAX_FPS
        cfg.desktopVideo != null && bridge.huMobisNx4c -> AaBridgeCore.MOBIS_FPS
        cfg.desktopVideo != null -> bridge.car?.settings?.maxFps
        else -> null
    }

    private var headUnitReported = false
    @Volatile private var headUnitChannel: String? = null

    /** With the channel as soon as it comes; without it when the head unit asks for video, for the few that send none. */
    private fun reportHeadUnit(channel: String?) {
        if (headUnitReported) return
        headUnitReported = true
        headUnitChannel = channel
        onHeadUnit(channel)
    }

    /**
     * Mobis CCNC (h242): the HU goes into a START -> EIO loop on an IDR > ~600 KB, and a qti VBR IDR in motion grows
     * every second (200 -> 712 KB at 3.84 Mbit/s). Every IDR > 300 KB cuts the encoder bitrate ×0.7 (floor 1 Mbit/s),
     * several small ones in a row bring it back ×1.15 ([IdrBitrateCeiling]). [apply] applies the new bitrate to the
     * source encoder.
     */
    private fun mobisKeyFrame(size: Int, ceiling: IdrBitrateCeiling, who: String, apply: (Int) -> Unit) {
        val old = ceiling.current
        val bps = ceiling.onKeyFrame(size)
        if (bps == null) {
            if (ceiling.stuckAtFloor == 1) {
                AppLog.i("Mobis: IDR ${size / 1024} KB > ${IdrBitrateCeiling.LIMIT_BYTES / 1024}, bitrate $who ${old / 1000} kbit/s is already at the floor")
            }
            return
        }
        try {
            apply(bps)
        } catch (e: Exception) {
            AppLog.e("Mobis: bitrate $who", e)
        }
        if (bps < old) {
            AppLog.i("Mobis: IDR ${size / 1024} KB > ${IdrBitrateCeiling.LIMIT_BYTES / 1024}, bitrate $who ${old / 1000} -> ${bps / 1000} kbit/s")
        } else {
            AppLog.i("Mobis: ${IdrBitrateCeiling.CALM_COUNT} IDRs in a row < ${IdrBitrateCeiling.CALM_BYTES / 1024} KB, bitrate $who ${old / 1000} -> ${bps / 1000} kbit/s")
        }
    }

    /**
     * VW ID safeguard: an IDR > 450 KB lowers the ceiling ×0.75 (not below 1.5 Mbit/s), no more than once a second; the
     * frame has already gone.
     */
    override fun onEncodedKeyFrame(size: Int) {
        if (bridge.huMobisNx4c) {
            mobisKeyFrame(size, mobisAaCeiling, "encoder") { applyEncoderBitrate() }
            return
        }
        val limits = bridge.huVideoLimits
        if (limits != null && !bridge.huVw20082138) {
            onLimitedKeyFrame(limits, size)
            return
        }
        if (size <= VW_20082138_IDR_LIMIT) return
        val now = SystemClock.elapsedRealtime()
        if (vwIdrCutMs != NEVER_MS && now - vwIdrCutMs < VW_20082138_CUT_INTERVAL_MS) return
        applyVwCeiling()
        val old = bitratePolicy.current
        if (!bitratePolicy.lowerCeiling(maxOf(VW_20082138_MIN_BPS, (bitratePolicy.ceilingBps * 0.75).toInt()))) return
        vwIdrCutMs = now
        AppLog.i("VW ID: IDR $size B > $VW_20082138_IDR_LIMIT, bitrate ceiling -> ${bitratePolicy.ceilingBps}")
        if (bitratePolicy.current != old) applyEncoderBitrate()
    }

    /** A key frame close to what the head unit takes: smaller ones from now on, at most one step a second. */
    private fun onLimitedKeyFrame(limits: HeadUnitVideoLimits, size: Int) {
        val now = SystemClock.elapsedRealtime()
        if (vwIdrCutMs != NEVER_MS && now - vwIdrCutMs < VW_20082138_CUT_INTERVAL_MS) return
        val bps = limits.afterKeyFrame(size, effectiveEncoderBitrate()) ?: return
        if (!bitratePolicy.lowerCeiling(bps)) return
        vwIdrCutMs = now
        LearnedCeilings.remember(limits, bitratePolicy.ceilingBps)
        AppLog.i("${limits.name}: key frame $size B, bitrate ceiling -> ${bitratePolicy.ceilingBps / 1000} kbit/s")
        applyEncoderBitrate()
    }

    /**
     * Bridge audio: MEDIA/TTS channel, 12-byte header; time = millis & 0xFFFFFFFF in DATA, 0 in INIT/STOP (like Baidu).
     */
    override fun sendAudio(channel: Int, type: Int, payload: ByteArray): Boolean {
        if (closed.get()) return false
        if (payload.isNotEmpty() && transport.queueSize(channel) > MAX_AUDIO_QUEUE) return false   // audio must not choke video in the queue
        if (cfg.desktopVideo != null && channel == Ch.MEDIA && type != CarlifeAudio.MEDIA_DATA) desktopAv.clearAudio()
        val isData = type == CarlifeAudio.MEDIA_DATA || type == CarlifeAudio.TTS_DATA || type == CarlifeAudio.VR_DATA
        val time = if (isData) (System.currentTimeMillis() and 0xFFFFFFFFL).toInt() else 0
        send(channel, Wire.dataInner(type, time, payload))
        return true
    }

    override fun sendAudioAt(channel: Int, type: Int, payload: ByteArray, capturedAtUs: Long): Boolean {
        if (cfg.desktopVideo == null) return sendAudio(channel, type, payload)
        if (closed.get()) return false
        val nowUs = System.nanoTime() / 1000
        val time = mediaClock.wireAudioMillis(capturedAtUs, nowUs)
        val taken = desktopAv.pcm(channel, Wire.dataInner(type, time, payload), capturedAtUs)
        soundPump.wake()
        return taken
    }

    /**
     * h425: the MEDIA_DATA tail not yet written to USB is dropped (the HU went into a call and does not read). The
     * queue is shared: other channels are not touched.
     */
    override fun dropQueuedMedia(): Int {
        if (closed.get()) return 0
        desktopAv.clearAudio()
        return transport.dropQueued(Ch.MEDIA) { it.size >= 12 && Wire.u32(it, 8) == CarlifeAudio.MEDIA_DATA }
    }

    /** MODULE_STATUS about one module (NAVI before TTS, MUSIC on MEDIA INIT/PAUSE), like Baidu ModuleStatusManage. */
    override fun sendModuleStatus(module: Int, status: Int): Boolean {
        if (closed.get()) return false
        moduleStatus.sendSingle(module, status)
        return true
    }

    /** CMD GO_TO_DESKTOP (MD -> HU, empty body): the HU shows its own desktop. */
    override fun goToDesktop() {
        if (closed.get()) return
        AppLog.i("-> HU: GO_TO_DESKTOP")
        sendCmd(Msg.GO_TO_DESKTOP, null)
    }

    /**
     * Microphone recording on the HU like the Baidu MD: start = MIC_RECORD_RECOG_START
     * (VrManager.sendStartRecogMsgToVehicle) and MODULE_STATUS VR=1 (prepareShowVr); stop = MIC_RECORD_END
     * (sendRecordEndMsgToVehicle) and VR=0 (prepareCloseVr).
     */
    override fun requestMicRecord(start: Boolean): Boolean {
        if (closed.get()) return false
        if (start) {
            micRxPackets = 0
            micRxBytes = 0
            AppLog.i("MIC -> HU: MIC_RECORD_RECOG_START${if (cfg.micVrStatus) " + MODULE_STATUS VR=1" else ""}")
            sendCmd(Msg.MIC_RECORD_RECOG_START, null)
            if (cfg.micVrStatus) {
                lastOwnVrOnMs = SystemClock.elapsedRealtime()
                sendModuleStatus(MODULE_VR, 1)
            }
        } else {
            AppLog.i("MIC -> HU: MIC_RECORD_END${if (cfg.micVrStatus) " + MODULE_STATUS VR=0" else ""}; received $micRxPackets packets from the HU, $micRxBytes B")
            sendCmd(Msg.MIC_RECORD_END, null)
            if (cfg.micVrStatus) sendModuleStatus(MODULE_VR, 0)
        }
        return true
    }

    // ---------------- AA metadata -> CarLife ---------------- All three messages go through one thread, metaExec: the
    // order MEDIA_INFO -> PROGRESS is kept, and re-encoding the cover art and drawing the arrow do not hold the bridge
    // monitor (they are called from the AA session thread under it).

    private fun metaSubmit(what: String, task: () -> Unit): Boolean {
        if (closed.get()) return false
        return try {
            metaExec.execute {
                try {
                    if (!closed.get()) task()
                } catch (e: Throwable) {
                    AppLog.e("metadata: $what", e)
                }
            }
            true
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            false
        }
    }

    override fun sendMediaInfo(info: CarlifeMediaInfo): Boolean {
        if (!cfg.metaMusic) {
            if (!metaMusicOffLogged) AppLog.i("metadata: music is off in settings, not sending MEDIA_INFO")
            metaMusicOffLogged = true
            return false
        }
        val subscription = musicHud
        if (!subscription.on) return false
        return metaSubmit("MEDIA_INFO") {
            val art = info.art
            val jpeg = when {
                art == null || art.isEmpty() -> ByteArray(0)
                art.contentEquals(lastArtSrc) -> lastArtJpeg
                else -> {
                    val t = SystemClock.elapsedRealtime()
                    // Mazda 20622111 (h359): a packet > ~16 KiB hangs USB, a 24 KB cover killed the session 3 s after
                    // the picture
                    val limit = when {
                        bridge.huVideoLimits?.messageBytes != null -> AaBridgeCore.SMALL_MESSAGE_ART_BYTES
                        bridge.huSemidriveX9 -> AaBridgeCore.SEMIDRIVE_X9_ART_BYTES
                        else -> MetaImages.MAX_BYTES
                    }
                    val j = MetaImages.albumJpeg(art, limit) ?: ByteArray(0)
                    AppLog.i("metadata: cover ${PbText.blob(art)} -> ${PbText.blob(j)} in ${SystemClock.elapsedRealtime() - t} ms", ui = false)
                    lastArtSrc = art
                    lastArtJpeg = j
                    j
                }
            }
            if (musicHud !== subscription) return@metaSubmit
            val body = Msgs.mediaInfo(info.toEngine(), jpeg)
            sendCmd(Msg.MEDIA_INFO, body)
            val number = ++mediaInfoNumber
            if (bridge.huSemidriveX9) repeatMediaInfo(number, subscription, body)
        }
    }

    /** Only on cl-meta: a repeat must never put an older track over a newer one. */
    private var mediaInfoNumber = 0L

    private fun repeatMediaInfo(number: Long, subscription: HudSubscription, body: ByteArray) {
        try {
            sched.schedule({
                metaSubmit("MEDIA_INFO again") {
                    if (number == mediaInfoNumber && musicHud === subscription) sendCmd(Msg.MEDIA_INFO, body)
                }
            }, MEDIA_INFO_REPEAT_MS, TimeUnit.MILLISECONDS)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // the session is already closing
        }
    }

    override fun sendMediaProgress(progressBar: Int): Boolean {
        val subscription = musicHud
        if (!cfg.metaMusic || !subscription.on) return false
        return metaSubmit("MEDIA_PROGRESS_BAR") {
            if (musicHud === subscription) sendCmd(Msg.MEDIA_PROGRESS_BAR, Msgs.mediaProgress(progressBar))
        }
    }

    override fun sendNaviTurn(info: NaviTurnInfo): Boolean = synchronized(bridge) {
        val subscription = naviHud
        if (closed.get() || !navigationEnabled || !subscription.on) return@synchronized false
        sendNavigationDelivery(navigationStreetPresentation.accept(info), subscription)
    }

    /** Presentation changes use the same metadata queue and never rearm navigation or change its distance. */
    private fun sendNavigationDelivery(delivery: NavigationStreetPresentation.Delivery, subscription: HudSubscription): Boolean {
        val info = delivery.info
        val honda = bridge.huHonda
        val sent = NavigationStreetNames.format(info, delivery.enabled, honda)
        // Honda requires bytes field6 even if an older installation has disabled bitmap icons.
        val field6 = NavigationStreetNames.field6(cfg.naviField6, honda)
        if (clearingNavigation && info.action == 3) {
            // Queue the final HIDE before changing the advertised capability. A HU
            // can send STOP immediately on seeing DONE(false).
            sendCmd(Msg.NAVI_NEXT_TURN_INFO, Msgs.naviNextTurn(sent.toEngine(), field6.toEngine(), ByteArray(0)))
            return true
        }
        return metaSubmit("NAVI_NEXT_TURN_INFO") {
            // end of the route (action 3) - an empty icon, like Baidu onNaviStateChange(false)
            val icon = if (!cfg.naviField6.icon || info.action == 3) ByteArray(0) else turnIcons.getOrPut(info.nextTurn) {
                MetaImages.turnIcon(info.nextTurn).also {
                    AppLog.i("metadata: arrow nextTurn=${info.nextTurn} ${PbText.blob(it)}", ui = false)
                }
            }
            val body = Msgs.naviNextTurn(sent.toEngine(), field6.toEngine(), icon)
            synchronized(bridge) {
                if (naviHud === subscription && navigationStreetPresentation.current(delivery)) {
                    sendCmd(Msg.NAVI_NEXT_TURN_INFO, body)
                    navigationStreetPresentation.submitted(delivery)
                }
            }
        }
    }

    /**
     * The bridge transcoder: AA decoder (a frame of the mode) -> crop -> encoder Surface (the mode's output). null if
     * MediaCodec did not start.
     */
    override fun createTranscoder(out: TranscodeOutput): VideoTranscoder? = createBridgeEncoder(out, false)

    override fun createSurfaceEncoder(out: TranscodeOutput): VideoTranscoder? = createBridgeEncoder(out, true)

    private fun createBridgeEncoder(out: TranscodeOutput, directSurface: Boolean): VideoTranscoder? = try {
        if (directSurface) {
            require(DesktopVideoGeometry.matchesNative(mode)) { "Desktop encoder requires native ${DesktopVideoGeometry.outLabel} geometry" }
            encodingSurface = true
        }
        applyHuCeilings()
        val mobis = bridge.huMobisNx4c   // Baidu: 20 fps, VBR up to 3.84 Mbit/s, bitrate driven only by the IDR ceiling (mobisKeyFrame)
        if (directSurface) {
            // A thermal transition may have happened while the lower-bitrate placeholder
            // was active. Apply that same level to the newly selected Surface policy.
            bitratePolicy.setThermalCap(if (thermalThrottle.level == ThermalLevel.NORMAL) Int.MAX_VALUE
                else thermalThrottle.capBitrate(bitratePolicy.ceilingBps))
            val actualBps = effectiveEncoderBitrate()
            AppLog.i("DEX video quality native=${mode.outW}x${mode.outH} singleEncode=true " +
                "targetKbps=${actualBps / 1000} ceilingKbps=${bitratePolicy.ceilingBps / 1000} " +
                "profile=${bitratePolicy.profile.name} adaptive=true", false)
        }
        AaTranscoder(
            mode.outW, mode.outH, if (directSurface) effectiveEncoderFps()
                else thermalThrottle.capFps(if (mobis) AaBridgeCore.MOBIS_FPS else targetFps),
            effectiveEncoderBitrate(), out, { AppLog.i(it, false) },
            srcWidth = if (directSurface) mode.outW else mode.aaW,
            srcHeight = if (directSurface) mode.outH else mode.aaH,
            crop = if (directSurface) com.headswap.desk.aa.VideoCrop.NONE else mode.cropFor(bridge.marginsAtBottom),
            baidu = mobis, directSurface = directSurface,
            capabilityFps = if (mobis) AaBridgeCore.MOBIS_FPS else targetFps,
            keyFrameQpMin = bridge.huVideoLimits?.keyFrameQpMin,
            limitedRange = bridge.huSemidriveX9 || bridge.car?.settings?.limitedRange == true,
            steadyPace = bridge.car?.settings?.steadyPace == true,
        ).also { it.start() }
    } catch (e: Exception) {
        AppLog.e("BRIDGE transcoder was not created", e)
        null
    }

    override fun showPlaceholder(text: String) {
        bannerText = text
        synchronized(videoLock) {
            if (!acceptEncoder) csdPending = true
            acceptEncoder = true
        }
        if (carlifeStarted && !closed.get()) {
            synchronized(videoLock) { csdPending = true }
            startOrUpdatePlaceholder()
        }
    }

    override fun placeholderSnapshot(): android.graphics.Bitmap? = try {
        synchronized(srcLock) { source }?.snapshot()
    } catch (e: Exception) {
        AppLog.e("placeholder snapshot for the transition", e)
        null
    }

    override fun hidePlaceholder() {
        synchronized(videoLock) { acceptEncoder = false; waitingPictures.none() }
        bannerText = null
        val old = synchronized(srcLock) {
            val o = source
            source = null
            o
        }
        if (old != null) Thread({ old.stop() }, "cl-placeholder-stop").start()
    }

    // ---------------- TOUCH ----------------

    private fun onTouch(m: CmdMsg) {
        if (m.type == Msg.TOUCH_CAR_HARD_KEY_CODE) {
            val code = PbReader.parse(m.body)?.let { PbReader.int(it, 1) }
            AppLog.i("== HARD KEY keycode=$code")
            if (code != null) bridge.onCarlifeHardKey(code)
            return
        }
        val t = TouchEvent.parse(m.type, m.body) ?: return
        setTouchMode(
            if (m.type == Msg.TOUCH_ACTION) "TOUCH_ACTION (transparent, TRANSPARENT_SEND_TOUCH_EVENT=true)"
            else "gesture-based (separate codes 0x68002..0x6800D)"
        )
        touchCount++
        val n = t.fingers
        if (n > 1 && maxFingers < 2) AppLog.i("== MULTI-TOUCH: the HU sends a second finger (action=${t.action} body=${m.body.size} bytes)")
        maxFingers = maxOf(maxFingers, n)
        // for the pinch checklist: raw action, fingers, body length; MOVE only when the finger count changes, otherwise
        // the log bloats
        if (t.masked != 2 || n != lastMoveFingers) {
            AppLog.i("TOUCH action=${t.action} fingers=$n body=${m.body.size} bytes", false)
            lastMoveFingers = if (t.masked == 2) n else 0
        }
        // Gesture opcodes also normalize to action 3; only raw TOUCH_ACTION means CANCEL.
        val desktopCancel = bridge.desktopInputEnabled && m.type == Msg.TOUCH_ACTION && t.masked == 3
        if (t.masked in TOUCH_TO_AA || desktopCancel) bridge.onCarlifeTouch(t.action, t.x, t.y, t.px, t.py)
    }

    private fun setTouchMode(mode: String) {
        if (touchMode != mode) {
            touchMode = mode
            AppLog.i("== TOUCH MODE: $mode")
        }
    }

    // ---------------- writing ----------------

    private fun sendCmd(type: Int, body: ByteArray?) = send(Ch.CMD, Wire.cmdInner(type, body))

    private fun send(chan: Int, inner: ByteArray) {
        if (closed.get()) return
        val limits = bridge.huVideoLimits
        if (limits?.messageBytes != null && inner.size > limits.messageBytes + 12) {
            // h359 safeguard: VIDEO_DATA is already sliced, anything else larger than the HU limit is not sent -
            // otherwise the HU stops reading USB
            AppLog.i("${limits.name}: packet ch$chan ${inner.size} B is over the HU limit, not sending it")
            return
        }
        transport.send(chan, inner)
    }

    /** After writing to the transport (writer thread). */
    private fun logTx(chan: Int, inner: ByteArray) {
        desktopAudioOutputLease.writeCompleted(SystemClock.elapsedRealtime())
        if (Ch.isCmdStyle(chan)) {
            val m = Wire.parseCmd(inner) ?: return
            // track progress - once a second, distance update (action 2) - too: to the file, not the UI
            val quiet = m.type == Msg.MEDIA_PROGRESS_BAR ||
                (m.type == Msg.NAVI_NEXT_TURN_INFO && PbReader.parse(m.body)?.let { PbReader.int(it, 1) } == 2)
            AppLog.msg("TX", chan, m.type, m.declaredLength, inner, ui = !quiet)
        } else {
            if (inner.size < DataPacket.HEADER) return
            val type = DataPacket.type(inner)
            val size = DataPacket.dataSize(inner)
            desktopVideoDelivery.writeCompleted(chan, type, size, SystemClock.elapsedRealtime())
            if (chan != Ch.VIDEO) { // bridge audio: INIT/STOP always, DATA - the first ones and every 200th
                audioTx++
                if (type == CarlifeAudio.TTS_INIT) ttsTxSinceInit = 0
                val ttsHead = type == CarlifeAudio.TTS_DATA && ++ttsTxSinceInit <= TTS_TX_LOGGED
                if (size <= 16 || audioTx <= 3 || audioTx % 200 == 0L || ttsHead) {
                    AppLog.msg("TX", chan, type, size, inner, ui = false)
                }
                return
            }
            val declared = DataPacket.declaredLength(inner)
            if (size == 0) { // keepalive on PAUSE: empty VIDEO_DATA (Desay) or VIDEO_HEARTBEAT (VW 20082120)
                vBeats++
                if (vBeats <= 3) AppLog.msg("TX", chan, type, declared, inner)
                return
            }
            vFrames++
            vBytes += size
            if (vFrames == 1L) WLog.ev(WLog.HS, "first-video", "bytes" to size)
            val key = DataPacket.isKeyFrame(inner)
            if (key) vKeys++
            if (vFrames <= 5 || key) AppLog.msg("TX", chan, type, declared, inner, ui = vFrames <= 5)
        }
    }

    // ---------------- video from the encoder ----------------

    override fun onConfig(csd: ByteArray) {
        this.csd = csd
        val types = AnnexB.nalTypes(csd)
        var prof = ""
        if (csd.size > 8 && types.firstOrNull() == 7) {
            // [00 00 00 01][SPS header][profile_idc][constraints][level_idc]
            prof = " profile_idc=${csd[5].toInt() and 0xFF} constraints=0x%02X level_idc=${csd[7].toInt() and 0xFF}".format(csd[6].toInt() and 0xFF)
        }
        AppLog.i("encoder: codec config ${csd.size} bytes nal=$types$prof")
        AppLog.detail(Hex.dump(csd, 128))
    }

    override fun onFrame(data: ByteArray, key: Boolean) {
        if (closed.get() || paused) return
        synchronized(videoLock) {
            if (!acceptEncoder) return   // stub hidden (AA video running): the remaining encoder frames are not needed
            onEncoderFrame(data, key)
        }
    }

    private fun onEncoderFrame(data: ByteArray, key: Boolean) {
        if (key && bridge.huMobisNx4c) mobisKeyFrame(data.size, mobisStubCeiling, "placeholder") { source?.setBitrate(it) }
        if (!key && csdPending) {
            vDropped++
            return // nothing is sent before the first IDR (the first packet must start with SPS)
        }
        if (videoOverflow()) {
            // frame lost: no P-frame may follow it, wait for an IDR again (csdPending), IDR requested no more than once
            // per 1.5 s
            vDropped++
            csdPending = true
            if (placeholderIdr.tryRequest(SystemClock.elapsedRealtime())) source?.requestKeyFrame()
            return
        }
        var payload = data
        if (key) {
            val c = csd
            if (csdPending && c != null && !AnnexB.startsWithSps(data)) payload = AnnexB.glue(c, data)
            csdPending = false
            if (stubCropped) payload = bridge.stubSpsCrop(payload)
        }
        lastVideoTx = SystemClock.elapsedRealtime()
        sendVideoData(withFixedSps(payload))
    }

    override fun onError(msg: String, t: Throwable?) {
        AppLog.e(msg, t)
        CarLifeState.status = "ERROR: $msg: ${t?.message}"
    }

    // ---------------- timer ----------------

    private var lastStatsAt = 0L
    private var lastStatsFrames = 0L

    // There are NO empty keepalives while video is running: frames are provided by the encoder
    // (repeat-previous-frame-after 100 ms). On PAUSE (the HU is in its menu/on its own source) the channel is otherwise
    // silent:
    // - Desay G6S (Mazda CX-5) drops USB after ~22 s of silence (EIO, a user log of 2026-10-12): an empty VIDEO_DATA
    // 0x20001, like Baidu sendEmptyPacketBackground, every 2 s over USB and every ~1 s over the air (HUs on Wi-Fi drop
    // the video socket sooner);
    // - VW channel 20082120 drops the channel 3.6-4 s after PAUSE even with 0x20001 every 1-2 s (h93, logs of
    // 2026-10-15 USB and 2026-10-16 Wi-Fi), and the FOREGROUND reconnect pulled the user from the HU menu into CarLife:
    // VIDEO_HEARTBEAT 0x20002 at once and every 100 ms, like Baidu Recorder.sendEmptyPacketBackground (~50 ms). VW CNS3
    // channel 20082122 the same, after ~5.6 s (h222, 2026-10-17 USB).
    // - Desay G6S over the air (h211, reversing): an empty VIDEO_DATA every 900 ms does not hold it, after 24-28 s the
    // HU tears down Wi-Fi Direct; only pauses up to 25 s survived. On pause Baidu sends exactly VIDEO_HEARTBEAT
    // (Recorder:906-926), so we send it every 100 ms; over USB Desay keeps VIDEO_DATA.
    /**
     * HUs that need VIDEO_HEARTBEAT every 100 ms on PAUSE: VW 20082120/20082122 (h93, h222), VW BT 1420 on air (a
     * tester 2026-10-18: without keepalive on PAUSE the HU closed the socket after ~1 min, with empty VIDEO_DATA it
     * dropped on START) and Desay G6S on air (h211).
     */
    private val pauseHeartbeatHu: Boolean
        get() = bridge.huVw20082120 || (air && (bridge.huVwBt1420 || bridge.huDesayG6S))

    private fun pauseHeartbeat() {
        if (closed.get() || !PAUSE_KEEPALIVE_ENABLED) return
        if (!paused) {
            idleHeartbeat()
            return
        }
        val (type, period) =
            if (pauseHeartbeatHu) Msg.VIDEO_HEARTBEAT to PAUSE_HEARTBEAT_MS else Msg.VIDEO_DATA to pauseKeepaliveMs
        val now = SystemClock.elapsedRealtime()
        if (now - lastVideoTx < period) return
        if (vBeats == 0L) AppLog.i("video: PAUSE, sending an empty ${Msg.name(type)} every $period ms so that the HU does not drop USB")
        lastVideoTx = now
        send(Ch.VIDEO, Wire.dataInner(type, videoTime(), ByteArray(0)))
    }

    /**
     * VW CNS2 Delphi 20082114 (h425, log 2026-10-24): AA sends no frames on a static screen, after 6.4 s without video
     * the HU dropped USB (EIO), pauses up to 5.1 s passed. Outside PAUSE, after [IDLE_HEARTBEAT_MS] without frames send
     * VIDEO_HEARTBEAT, as on PAUSE, and then with the same step while AA is silent. Skoda CNS3 21290002 the same (h625,
     * 2026-10-30: EIO after
     * 5.7 s of AA idle).
     */
    private fun idleHeartbeat() {
        if (!bridge.huIdleVideoHeartbeat || !carlifeStarted || vFrames == 0L) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastVideoTx < IDLE_HEARTBEAT_MS) return
        if (!idleBeatLogged) {
            idleBeatLogged = true
            AppLog.i("video: AA has been silent for ${now - lastVideoTx} ms, sending an empty VIDEO_HEARTBEAT every $IDLE_HEARTBEAT_MS ms so that the HU does not drop USB")
        }
        lastVideoTx = now
        send(Ch.VIDEO, Wire.dataInner(Msg.VIDEO_HEARTBEAT, videoTime(), ByteArray(0)))
    }

    /**
     * Mobis CCNC (h242): like Baidu (Recorder.sendEmptyPacketForeground, VideoOutputThread :404-410, :545-581) - after
     * START and until PAUSE, if no VIDEO_DATA went out for >= 200 ms, send an empty VIDEO_DATA (length 0, time = unix
     * seconds) and repeat every 200 ms of silence. Including the gap between START and the first IDR (lastVideoTx is
     * set by onVideoStart). Not VIDEO_HEARTBEAT 0x20002. On PAUSE the existing [pauseHeartbeat] works.
     */
    private fun mobisKeepalive() {
        if (closed.get() || !bridge.huMobisNx4c || !carlifeStarted || paused) return
        synchronized(videoLock) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastVideoTx < MOBIS_KEEPALIVE_MS) return
            if (!mobisBeatLogged) {
                mobisBeatLogged = true
                AppLog.i("video: Mobis CCNC, ${now - lastVideoTx} ms without VIDEO_DATA, sending an empty VIDEO_DATA 0x20001 every $MOBIS_KEEPALIVE_MS ms of silence, like Baidu")
            }
            lastVideoTx = now
            send(Ch.VIDEO, Wire.dataInner(Msg.VIDEO_DATA, videoTime(), ByteArray(0)))
        }
    }

    private fun tick() {
        if (closed.get()) return
        val now = SystemClock.elapsedRealtime()
        checkThermal(now)
        if (transport.rxBytes == 0L && now - t0 > SILENCE_MS && (now - t0) % 10_000 < 1000) {
            AppLog.i("the HU has not sent a single byte in ${(now - t0) / 1000} s (waiting for HU_PROTOCOL_VERSION)")
            CarLifeState.status = "head unit is silent, no bytes received"
        }
        if (now - lastStatsAt >= 5000 && (vFrames > 0 || vBeats > 0)) {
            if (cfg.desktopVideo != null) AppLog.i("DESKTOP AV: videoWriteMs=${transport.videoWriteAgeMs} videoWaitMs=${transport.videoQueueAgeMs} " +
                "videoPendingBytes=${transport.queuedVideoBytes} expiredAudio=${transport.audioExpiredPackets} " +
                "overflowAudio=${transport.audioOverflowPackets} ${desktopAv.diagnostics()}", false)
            AppLog.i("video: sent frames=$vFrames (key=$vKeys) bytes=$vBytes heartbeat=$vBeats dropped=$vDropped queue=${transport.queueSize(Ch.VIDEO)} (+${vFrames - lastStatsFrames} in ${(now - lastStatsAt) / 1000}s)")
            lastStatsAt = now
            lastStatsFrames = vFrames
        }
    }

    /**
     * Once a second: the thermal status (the headroom forecast every 10 s, more often PowerManager returns NaN) ->
     * ThermalThrottle. When the step changes, the fps and bitrate ceiling of transcoding changes on the fly. In
     * passthrough there is nothing to relieve, only the log.
     */
    private fun checkThermal(now: Long) {
        try {
            val status = thermal.status()
            if (headroomAtMs == NEVER_MS || now - headroomAtMs >= HEADROOM_POLL_MS) {
                headroomAtMs = now
                thermalHeadroom = thermal.headroom()
            }
            if (status != thermalStatus) {
                AppLog.i("heat: phone status ${thermalName(thermalStatus)} -> ${thermalName(status)} (headroom ${headroomText()})")
                thermalStatus = status
            }
            val level = thermalThrottle.update(now, status, thermalHeadroom) ?: return
            applyThermal(level)
        } catch (e: Exception) {
            AppLog.e("heat", e)
        }
    }

    private fun applyThermal(level: ThermalLevel) {
        val why = "status ${thermalName(thermalStatus)}, headroom ${headroomText()}"
        if (!bridge.transcodeEnabled) {
            if (level != ThermalLevel.NORMAL && !thermalPassthroughLogged) {
                thermalPassthroughLogged = true
                AppLog.i("heat: step ${level.name} ($why), but the video is passthrough: fps and bitrate are not adjustable")
            }
            return
        }
        val fps = thermalThrottle.capFps(if (cfg.desktopVideo != null) minOf(targetFps, desktopFrameRate.current) else targetFps)
        val live = applyEncoderFps()
        if (bridge.huMobisNx4c && cfg.desktopVideo == null) {
            // Mobis CCNC: the encoder bitrate is left alone (Baidu keeps it fixed), heat only lowers the fps ceiling
            AppLog.i("heat: step ${level.name} ($why): Mobis CCNC, fps $fps (target $targetFps), not changing the bitrate")
            return
        }
        val old = bitratePolicy.current
        val cap = if (level == ThermalLevel.NORMAL) Int.MAX_VALUE else thermalThrottle.capBitrate(bitratePolicy.ceilingBps)
        if (bitratePolicy.setThermalCap(cap)) applyEncoderBitrate()
        val capText = if (cap == Int.MAX_VALUE) "lifted" else "${bitratePolicy.thermalCapBps / 1000} kbps"
        AppLog.i("heat: step ${level.name} ($why): fps $fps (HU/setting $targetFps), bitrate ceiling $capText, " +
            "bitrate ${old / 1000} -> ${bitratePolicy.current / 1000} kbit/s${if (live) "" else " (no transcoder, applied when it starts)"}")
        if (air) WLog.ev(WLog.VIDEO, "thermal", "level" to level.name, "status" to thermalStatus, "fps" to fps,
            "capKbps" to if (cap == Int.MAX_VALUE) 0 else bitratePolicy.thermalCapBps / 1000)
    }

    private fun headroomText(): String = if (thermalHeadroom.isNaN()) "n/a" else "%.2f".format(Locale.ROOT, thermalHeadroom)

    private fun thermalName(status: Int): String = THERMAL_NAMES.getOrElse(status) { "$status" }

    private fun logSummary(reason: String) {
        val sb = StringBuilder("== SESSION SUMMARY (${(SystemClock.elapsedRealtime() - t0) / 1000} s, reason: $reason)\n")
        sb.append("  bytes received: ${transport.rxBytes}\n")
        sb.append("  HU protocol version: $huVersion\n")
        sb.append("  HU_AUTHEN_REQUEST: ${if (sawAuthRequest) "RECEIVED randomValue=$authRandom" else "not received"}\n")
        sb.append("  HU_AUTHEN_RESULT: ${huAuthResult ?: "not received"}\n")
        sb.append("  requested resolution: $requested; answer: $chosen\n")
        sb.append("  touch: $touchMode, events=$touchCount\n")
        sb.append("  video: frames=$vFrames key=$vKeys heartbeat=$vBeats dropped=$vDropped\n")
        sb.append("  heat: status ${thermalName(thermalStatus)}, max step ${thermalThrottle.maxLevel.name}, relief ${thermalThrottle.throttledMs / 1000} s\n")
        sb.append("  HU_INFO: ${huInfo ?: "not received"}\n")
        sb.append("  received types: ")
        for ((t, c) in rxByType) sb.append("${Msg.hex(t)} ${Msg.name(t)} x$c; ")
        AppLog.i(sb.toString().trimEnd(), ui = false)
        AppLog.i("summary written to the log (session ${reason})")
    }

    private fun deviceInfo(): DeviceInfo {
        // SDK_INT >= 33: like 8.6.7, claim "29"/29
        val (sdk, sdkInt) = DeviceInfo.reportedSdk(Build.VERSION.SDK_INT)
        return DeviceInfo(
            os = "Android",
            board = Build.BOARD,
            bootloader = Build.BOOTLOADER,
            brand = Build.BRAND,
            cpuAbi = Build.SUPPORTED_ABIS.getOrElse(0) { "" },
            cpuAbi2 = Build.SUPPORTED_ABIS.getOrElse(1) { "" },
            device = Build.DEVICE,
            display = Build.DISPLAY,
            fingerprint = Build.FINGERPRINT,
            hardware = Build.HARDWARE,
            host = Build.HOST,
            cid = Build.ID,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            product = Build.PRODUCT,
            serial = "unknown",
            codename = Build.VERSION.CODENAME,
            incremental = Build.VERSION.INCREMENTAL,
            release = Build.VERSION.RELEASE,
            sdk = sdk,
            sdkInt = sdkInt,
            btAddress = "unknown", // the BT address is not available to us; Baidu sends "unknown" if it did not get one
            carlifeVersion = DeviceInfo.MD_VERSION,
            carlifeType = DeviceInfo.MD_TYPE_CARLIFE_APP,
        )
    }

    companion object {
        /** Changes of the shape of the screen in one connection. More is a head unit that does not settle. */
        private const val MAX_FOLLOWED = 8
        /** CarlifeBTStartPairReq.ostype. Baidu's head unit reads only the address. */
        private const val OS_ANDROID = 0
        const val FPS = HeadSwapHandshake.DEFAULT_FPS

        /** action&255 touch values that the bridge translates to AA: DOWN, UP, MOVE, POINTER_DOWN, POINTER_UP. */
        private val TOUCH_TO_AA = setOf(0, 1, 2, 5, 6)
        private const val TOUCH_LOGGED = 20           // moves of a finger that go to the log, per session
        private const val TTS_TX_LOGGED = 8           // TTS_DATA after INIT with the transport write time (h222)
        private const val MAX_AUDIO_QUEUE = 180       // Legacy AA queue limit; desktop PCM uses capture deadlines.
        private const val PULSE_MS = 100L
        private const val PICTURE_FRAMES = 30L
        private const val SOUND_MS = 20L
        private const val MEDIA_INFO_REPEAT_MS = 700L
        private const val VW_20082138_CEILING_BPS = 2_000_000
        private const val VW_20082138_MIN_BPS = 1_500_000
        private const val VW_20082138_IDR_LIMIT = 450_000
        private const val VW_20082138_CUT_INTERVAL_MS = 1000L
        private const val NEVER_MS = Long.MIN_VALUE

        /**
         * getThermalHeadroom returns NaN when called more than once a second; for a 10 s forecast once every 10 s is
         * enough.
         */
        private const val HEADROOM_POLL_MS = 10_000L

        /** PowerManager.THERMAL_STATUS_* in order. */
        private val THERMAL_NAMES = listOf("NONE", "LIGHT", "MODERATE", "SEVERE", "CRITICAL", "EMERGENCY", "SHUTDOWN")
        private const val SILENCE_MS = 10_000L
        private const val PAUSE_KEEPALIVE_MS = 2_000L  // Desay G6S: empty VIDEO_DATA
        private const val PAUSE_HEARTBEAT_MS = PULSE_MS    // VW 20082120: empty VIDEO_HEARTBEAT
        private const val IDLE_HEARTBEAT_MS = 1_000L   // Delphi 20082114: AA without frames for longer than a second

        /** On air every ~1 s: HUs on Wi-Fi drop the video socket sooner (plan 5.2 item 4). */
        private const val PAUSE_KEEPALIVE_AIR_MS = 900L

        /** Keepalive on PAUSE: an empty VIDEO_DATA, for VW 20082120 VIDEO_HEARTBEAT. */
        @Volatile @JvmStatic var PAUSE_KEEPALIVE_ENABLED = true

        private const val FEATURE_CONTENT_ENCRYPTION = "CONTENT_ENCRYPTION"

        /**
         * moduleID of the CARLIFE_DATA_SUBSCRIBE subscription for navigation (CarlifeDataSubscribe: 0 navigation, 2
         * music).
         */
        private const val SUB_NAVI = 0

        /** moduleID of the voice assistant in MODULE_STATUS (ModuleStatusManage: 4 = VR). */
        private const val MODULE_VR = 4

        /**
         * moduleID of the phone in MODULE_STATUS (ModuleStatusManage: 1 = PHONE; 0 idle, 1 incoming, 2 outgoing/in
         * call).
         */
        private const val MODULE_PHONE = 1
        private const val VR_ECHO_MS = 1500L

        /** moduleID of the HU microphone in MODULE_STATUS (ModuleStatusManage.setCarlifeModuleStatus(6, VOICE_MIC)). */
        private const val MODULE_MIC = 6

        /**
         * Mobis CCNC: empty VIDEO_DATA after >= 200 ms without video (Baidu Recorder/VideoOutputThread), polled more
         * often than the step.
         */
        private const val MOBIS_KEEPALIVE_MS = 200L
        private const val MOBIS_KEEPALIVE_POLL_MS = 50L

        /** The time field of a video packet: unix seconds (Recorder.sendVideoData :930-962). */
        private fun unixSeconds() = (System.currentTimeMillis() / 1000).toInt()
    }
}
