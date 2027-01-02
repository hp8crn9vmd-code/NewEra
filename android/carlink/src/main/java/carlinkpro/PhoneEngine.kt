// SPDX-License-Identifier: GPL-3.0-or-later
package carlinkpro

import java.io.IOException
import java.net.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean
import org.aionlink.iccoa.*
import org.aionlink.projection.*
import org.aionlink.wifi.*

enum class CastOffer(internal val mask: Int) {
    DEFAULT(ExperimentalAuthWire.CLIENT_WORK_MODES),
    NORMAL(1),
    NORMAL_AND_MIRROR(ExperimentalAuthWire.OBSERVED_CLIENT_WORK_MODES)
}

data class SessionOptions(
    val offer: CastOffer = CastOffer.DEFAULT,
    val video: WfdFormats.Preference = WfdFormats.Preference.DEFAULT,
    val authTimeoutMillis: Long = 15000,
    val playTimeoutMillis: Long = 35000,
    /** The size to encode for the car's own screen, or null for the size both sides agreed on. */
    val picture: (CarDisplayMode) -> Pair<Int, Int>? = { null }
) {
    init { require(authTimeoutMillis in 100..120000 && playTimeoutMillis in 100..120000) }
}

/** Transfers ownership of both arrays. Supply a fresh, explicitly authorized grant per attempt. */
class Grant(val pin: ByteArray, val clientId: ByteArray, val model: String) : AutoCloseable {
    internal var offer = CastOffer.DEFAULT
    internal var binding: Binding? = null
    internal fun auth(usb: Boolean, offer: CastOffer = this.offer) = ExperimentalNormalAuth(pin, clientId, model,
        offer.mask, usb, binding)
    override fun close() { pin.fill(0); clientId.fill(0) }
}

enum class End { CANCELLED, DENIED, REJECTED, PAIR_AGAIN_REQUIRED, APPROVAL_REQUIRED, INVALID, DISCONNECTED, LOST, TIMEOUT, LOCAL_ERROR }
enum class Phase { CONNECTING, CONFIRMED_SENT, CONTROL, PLAYING }

/** What a car wants to know about the phone while it listens for it. */
data class PhoneCondition(val locked: Boolean = false, val lowBattery: Boolean = false, val hot: Boolean = false)

/** Encoded input only. Calls block on transport backpressure. Discard after the session ends. */
class Stream internal constructor(val mode: WfdVideoMode, val picture: EncodeTarget, val aac: Boolean, val lpcm: Boolean,
                                  private val mux: TsRtpStreamer, private val onSound: () -> Unit,
                                  private val shown: () -> Boolean, private val active: () -> Boolean) {
    val isActive: Boolean get() = active()
    private var whole = true
    private var sounded = false

    /** False when the car doesn't show the picture now; then, until the next key frame, nothing is sent. */
    fun video(annexB: ByteArray, ptsUs: Long, keyframe: Boolean): Boolean {
        check(active())
        if (!shown()) whole = false else if (keyframe) whole = true
        if (!whole) return false
        mux.onAccessUnit(annexB, ptsUs, keyframe)
        return true
    }
    fun pcm16Le(samples: ByteArray, ptsUs: Long) {
        check(active() && lpcm)
        mux.onPcm16Le(samples, ptsUs)
    }
    fun audio(adts: ByteArray, ptsUs: Long) {
        check(active() && aac)
        if (!sounded) { sounded = true; onSound() }
        mux.onAudioFrame(adts, ptsUs)
    }
}

/** Single use. Call run on a worker thread. Callbacks may run on different I/O threads. */
class PhoneEngine(
    private val route: () -> Route,
    private val authorize: (Route) -> Grant?,
    private val retries: Int = 2,
    private val onPhase: (Phase) -> Unit = {},
    private val onTouch: (UibcEvent) -> Unit = {},
    private val onIdr: () -> Unit = {},
    private val options: SessionOptions = SessionOptions(),
    /** What the car's microphone hears: PCM16 mono at 16 kHz. Wiped as soon as the receiver returns. */
    private val onMicrophone: (ByteArray) -> Unit = {},
    private val onStep: (Step) -> Unit = {},
    /** For the log. Never names networks, people, PINs or keys. */
    private val onNote: (String) -> Unit = {},
    private val onStream: (Stream) -> Unit
) : AutoCloseable {
    private val started = AtomicBoolean()
    private val cancelled = CountDownLatch(1)
    @Volatile private var current: Attempt? = null
    init { require(retries in 0..8) }

    override fun close() {
        cancelled.countDown()
        current?.cancel()
    }

    /** Switches the car's microphone. False while no car is connected. */
    fun microphone(on: Boolean, phone: PhoneCondition = PhoneCondition()): Boolean = current?.microphone(on, phone) ?: false

    fun run(): End {
        check(started.compareAndSet(false, true))
        for (index in 0..retries) {
            if (cancelled.count == 0L) return End.CANCELLED
            val attempt = Attempt()
            current = attempt
            val result = try {
                if (cancelled.count == 0L) return End.CANCELLED
                attempt.connect()
            } catch (e: RouteFailure) { onNote(e.message!!); e.end }
            catch (_: SecurityException) { End.DENIED }
            catch (_: IOException) { End.LOST }
            catch (_: InterruptedException) { Thread.currentThread().interrupt(); return End.CANCELLED }
            catch (e: Exception) { onNote("Fault: ${e.javaClass.simpleName}"); End.LOCAL_ERROR }
            finally { attempt.close(); current = null }
            if (cancelled.count == 0L) return End.CANCELLED
            if (index == retries || result !in setOf(End.TIMEOUT, End.LOST)) return result
            try {
                if (cancelled.await(minOf(8000L, 250L shl index), TimeUnit.MILLISECONDS)) return End.CANCELLED
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return End.CANCELLED
            }
        }
        error("unreachable")
    }

    private inner class Attempt : AutoCloseable {
        private val end = CompletableFuture<End>()
        private val resources = ArrayDeque<AutoCloseable>()
        private val playing = CountDownLatch(1)
        /** Everything the phone says by itself goes out in order, and never from the caller's thread. */
        private val outbox = Executors.newSingleThreadExecutor { Thread(it, "CarLink-outbox").apply { isDaemon = true } }
        private var binding: Binding? = null
        private var confirmed = false
        @Volatile private var control = false
        private var pending: Stream? = null
        private var announced = false
        private var sound: Int? = null // Only used in the outbox.
        private var listening = false // Only used in the outbox.
        @Volatile private var published = false
        @Volatile private var shown = true
        @Volatile private var commands: SessionControlServer? = null
        @Volatile private lateinit var link: Route
        @Volatile private var pairing: Socket? = null

        private val wireless get() = ::link.isInitialized && link !is UsbRoute

        fun cancel() {
            farewell()
            finish(End.CANCELLED)
            if (::link.isInitialized && link is UsbRoute) link.close()
        }
        fun finish(reason: End): Boolean {
            if (end.complete(reason)) {
                playing.countDown()
                runCatching { pairing?.close() } // Ends a wait for the answer.
                return true
            }
            return false
        }
        /**
         * A connection of the picture has ended. A car that leaves on purpose says so on the control channel and closes
         * the others in the same moment, in any order: its goodbye counts, or the phone would connect again at once.
         */
        private fun gone() {
            if (control && !end.isDone) runCatching { end.get(GOODBYE_MS, TimeUnit.MILLISECONDS) }
            finish(End.LOST)
        }
        override fun close() {
            finish(End.CANCELLED)
            outbox.shutdownNow()
            val closing = synchronized(resources) { resources.toList() }
            closing.forEach { runCatching { it.close() } }
        }
        private fun <T : AutoCloseable> own(item: T): T = synchronized(resources) {
            if (end.isDone) { item.close(); throw IOException("Session ended") }
            resources.addFirst(item)
            item
        }

        private fun say(block: SessionControlServer.() -> Unit): Future<*>? {
            val server = commands ?: return null
            return try { outbox.submit { server.block() } } catch (_: RejectedExecutionException) { null }
        }

        /** Without it a car keeps its network and the last picture until it notices by itself that the phone is gone. */
        private fun farewell() {
            if (!wireless || end.isDone) return
            try { say { send(SessionControlServer.METHOD_DISCONNECT) }?.get(FAREWELL_MS, TimeUnit.MILLISECONDS) }
            catch (_: TimeoutException) { } catch (_: ExecutionException) { } catch (_: CancellationException) { }
            catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }

        fun microphone(on: Boolean, phone: PhoneCondition): Boolean {
            if (!published) return false
            return say {
                if (listening == on) return@say
                listening = on
                // The car is told of the voice before its microphone opens, and after it has closed.
                val messages = listOf(
                    SessionControlServer.METHOD_PHONE_STATE to ControlMessages.phoneState(on, phone),
                    SessionControlServer.METHOD_MICROPHONE_STATE to ControlMessages.microphone(on))
                (if (on) messages else messages.reversed()).forEach { (method, body) -> send(method, body) }
            } != null
        }

        private fun tellSound(playing: Boolean) {
            if (!wireless) return
            say {
                val next = if (!playing) ControlMessages.SOUND_PAUSED else if (sound == null) ControlMessages.SOUND_STARTED else ControlMessages.SOUND_RESUMED
                if (sound == null && !playing || sound == next) return@say
                sound = next
                send(SessionControlServer.METHOD_AUDIO_PLAYER_STATE, ControlMessages.sound(next))
            }
        }

        /** The car covers the picture, for its camera or its own menu, without ending the connection. */
        private fun show(value: Boolean) {
            if (shown != value) {
                shown = value
                onNote(if (value) "The car shows the picture again" else "The car covers the picture")
                if (soundBegan) tellSound(value)
            }
            if (value) onIdr()
        }
        @Volatile private var soundBegan = false

        fun connect(): End {
            onPhase(Phase.CONNECTING)
            if (end.isDone) return end.get()
            link = own(route())
            if (end.isDone) return end.get()
            onStep(Step.PAIRING)
            val result = (authorize(link) ?: return End.DENIED).use { grant ->
                grant.offer = options.offer
                binding = grant.binding
                if (binding?.claim(link, grant.clientId) == false) return End.DENIED
                // Bound the whole exchange, including a peer trickling bytes under SO_TIMEOUT.
                val watchdog = java.util.Timer("CarLinkPro-auth-deadline", true)
                val timeout = object : java.util.TimerTask() {
                    override fun run() {
                        if (finish(End.TIMEOUT) && link is UsbRoute) link.close()
                    }
                }
                watchdog.schedule(timeout, options.authTimeoutMillis)
                try {
                    link.prepare { finish(it) }
                    if (end.isDone) return end.get()
                    link.authenticate({ socket -> own(socket).also { pairing = it; if (end.isDone) it.close() } }, grant, { local, key ->
                        try { listen(local, key) } finally { key.fill(0) }
                    }, { watchdog.cancel(); advance(sent = true) }, onNote)
                } finally { watchdog.cancel() }
            }
            // A final AUTH frame and transport EOF may be delivered concurrently.
            // Never turn a validated denial or malformed reply into an automatic retry.
            if (result != null && result != End.LOST && result != End.TIMEOUT) return result
            if (end.isDone) return end.get()
            if (result != null) return result
            onStep(Step.PICTURE)
            if (!playing.await(options.playTimeoutMillis, TimeUnit.MILLISECONDS)) finish(End.TIMEOUT)
            return end.get()
        }

        @Synchronized private fun advance(sent: Boolean = false, connected: Boolean = false, stream: Stream? = null) {
            if (end.isDone) return
            try {
                if (sent) { confirmed = true; onPhase(Phase.CONFIRMED_SENT) }
                if (connected) control = true
                if (stream != null) pending = stream
                if (!confirmed || !control || published) return
                if (!announced) { announced = true; onPhase(Phase.CONTROL) }
                val output = pending ?: return
                binding?.accept()
                published = true
                playing.countDown()
                onStep(Step.RUNNING)
                onPhase(Phase.PLAYING)
                onStream(output)
            } catch (e: Exception) { onNote("Fault: ${e.javaClass.simpleName}"); finish(End.LOCAL_ERROR) }
        }

        private fun onControl(frame: CarFrame) {
            if (frame.category != UCarFrameWriter.CATEGORY_CONTROL) return
            when (frame.method) {
                SessionControlServer.METHOD_DISCONNECT -> { onNote("The car ended the connection"); finish(End.DISCONNECTED) }
                SessionControlServer.METHOD_CAR_TO_FOREGROUND, SessionControlServer.METHOD_INVOKE_APP -> show(true)
                SessionControlServer.METHOD_CAR_TO_BACKGROUND, SessionControlServer.METHOD_COVERED -> show(false)
                SessionControlServer.METHOD_VOICE_ASSISTANT -> if (published) {
                    for (action in 0..1) onTouch(UibcEvent.Key(action, KEYCODE_SEARCH, 0))
                }
                SessionControlServer.METHOD_GET_PORT_REQUEST -> if (wireless) ControlMessages.port(frame.body)?.let { answer ->
                    say { send(SessionControlServer.METHOD_GET_PORT_RESPONSE, answer) }
                }
                SessionControlServer.METHOD_GET_CONFIG_RESPONSE -> onNote("The car: ${CarConfigSummary.of(frame.body)}")
            }
        }

        private fun onMedia(frame: CarFrame) {
            if (frame.category == SessionControlServer.CATEGORY_MEDIA && frame.method == SessionControlServer.METHOD_MICROPHONE_DATA &&
                published && frame.body.isNotEmpty() && frame.body.size % 2 == 0) onMicrophone(frame.body)
        }

        private fun listen(local: Inet4Address, key: ByteArray) {
            val touchKey = key.copyOf()
            own(AutoCloseable { touchKey.fill(0) })
            for (port in link.optionalLanes) try { channel(local, key, port) { } }
                catch (_: BindException) { onNote("Channel $port is taken") }
            channel(local, key, SessionControlServer.MEDIA_PORT, ::onMedia)
            channel(local, key, SessionControlServer.SENSOR_PORT) { }
            commands = channel(local, key, SessionControlServer.PORT, ::onControl)
            val touch = own(UibcServer(local, link.localPort(UibcServer.PORT), onEvent = {
                if (published && !end.isDone) { if (!shown) show(true); onTouch(it) }
            }, onStatus = {}, decrypt = { runCatching { ExperimentalAuthCrypto.sessionOpen(touchKey, it) }.getOrNull() }))
            touch.expectedPeer = link.peer
            touch.start()
            link.bound(UibcServer.PORT, touch.boundPort)
            var display: String? = null
            val source = own(WfdSource(local, link.localPort(WfdSource.RTSP_PORT), onStatus = {
                onNote("Picture: ${it.stage} ${it.detail}".trim())
                if (display == null && it.stage.startsWith("M3")) {
                    display = it.carDisplayMode
                    onNote("The car's screen: ${it.carDisplayMode}; video ${it.sinkVideoFormats}; sound ${it.sinkAudioCodecs}; touch ${it.sinkUibc}")
                }
                // Nothing would follow, and waiting for it only hides the reason.
                if (it.stage in REFUSED_STAGES) finish(End.INVALID)
            }, onPlay = { play ->
                try { startMedia(local, play) } catch (e: Exception) { onNote("Picture: ${e.javaClass.simpleName}"); finish(End.LOST) }
            }, onIdrRequest = { show(true) }, onStop = {
                if (it == "TEARDOWN") finish(End.DISCONNECTED) else gone()
            }))
            source.preference = options.video
            source.expectedPeer = link.peer
            link.configure(source)
            source.start()
            link.bound(WfdSource.RTSP_PORT, source.boundPort)
        }

        private fun channel(local: Inet4Address, key: ByteArray, port: Int, onFrame: (CarFrame) -> Unit): SessionControlServer {
            val active = port == SessionControlServer.PORT
            val server = own(SessionControlServer(local, key.copyOf(), link.localPort(port), active, onFrame, onStatus = {
                if (active) when (it.stage) {
                    "CONNECTED" -> if (!control) advance(connected = true)
                    "CLOSED" -> finish(End.LOST)
                    "INVALID_FRAME" -> finish(End.INVALID)
                    "NO_CONNECTION_30S" -> finish(End.TIMEOUT)
                    in SessionControlServer.LOST_STAGES -> if (finish(End.LOST)) onNote("Control: ${it.stage}")
                }
            }))
            server.expectedPeer = link.peer
            server.start()
            link.bound(port, server.boundPort)
            return server
        }

        private fun startMedia(local: Inet4Address, play: WfdPlay) {
            val tcp = play.rtpTcp
            if (link is UsbRoute && tcp == null) throw IOException("USB requires TCP RTP")
            val udp = if (tcp == null) own(link.media(local)).apply { connect(play.sink, play.rtpPort) } else null
            val aac = play.audioCodec == WfdFormats.AAC_48K_STEREO
            val lpcm = play.audioCodec == WfdFormats.LPCM_48K_STEREO
            val mux = TsRtpStreamer({ packet ->
                try {
                    if (tcp != null) tcp.getOutputStream().write(TsRtpStreamer.tcpFrame(packet))
                    else udp!!.send(DatagramPacket(packet, packet.size, play.sink, play.rtpPort))
                } catch (e: IOException) { gone(); throw e }
            }, audio = aac, lpcm = lpcm)
            val picture = WfdFormats.encodeTarget(play.mode, play.carDisplay, options.picture)
            onNote("Picture: ${picture.width}x${picture.height} at ${picture.fps}, agreed ${play.mode.width}x${play.mode.height}; sound ${play.audioCodec ?: "none"}")
            advance(stream = Stream(play.mode, picture, aac, lpcm, mux, { soundBegan = true; tellSound(true) }, { shown }, { !end.isDone }))
        }
    }

    private companion object {
        const val FAREWELL_MS = 250L
        const val GOODBYE_MS = 500L
        const val KEYCODE_SEARCH = 84
        val REFUSED_STAGES = setOf("M3_FAILED", "M3_UNSUPPORTED", "M4_REJECTED")
    }
}
