package org.aionlink.wifi

import org.aionlink.iccoa.ExperimentalAuthCrypto
import org.aionlink.iccoa.UCarFrameReader
import org.aionlink.iccoa.UCarFrameWriter
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class ControlChannelStatus(
    val stage: String = "IDLE", val received: Int = 0, val heartbeatsReceived: Int = 0,
    val heartbeatsSent: Int = 0, val acksSent: Int = 0, val lastMethods: List<Int> = emptyList(),
    val decryptFailures: Int = 0, val carConfig: String = "no answer"
)

/** A message from the car. [body] is wiped as soon as the receiver returns. */
class CarFrame(val category: Int, val method: Int, val messageType: Int, val body: ByteArray)

/**
 * Phone-side CONTROL listener observed in Samsung (r5/f.java: SocketChannel(CONTROL, server=true, encrypted=true),
 * bound to the phone's group address on port 57219). Headers are clear; bodies use the AUTH session envelope.
 * Sends the observed 2 s heartbeat (method 1), an empty BluetoothMacInfo (method 22, SEND_SYNC) on connect and one
 * GetUCarConfigRequest (method 24, REQ, as in Samsung lb/g.d), acknowledges SEND_SYNC frames and answers the
 * fusion cast app requests with [CarAppMessages]. Payloads go to [onFrame] only, and to no log except the allowlisted
 * fields of [CarConfigSummary].
 */
class SessionControlServer(
    private val local: InetAddress, sessionKey: ByteArray, private val port: Int = PORT,
    /**
     * false = passive encrypted listener (Samsung MEDIA 57229 / SENSOR 57239 server channels): ACK only. The car opens
     * these when it needs them, some of them more than once, so they wait without a limit and take the next connection.
     */
    private val active: Boolean = true,
    private val onFrame: (CarFrame) -> Unit = {},
    private val onSent: (String) -> Unit = {},
    /** Decrypted CustomKeyEvent body (method 12, a car key); a copy the receiver may keep. */
    private val onCustomKey: (ByteArray) -> Unit = {},
    /** Silence after which the active channel reports CAR_SILENT; shorter only in tests. */
    private val carSilenceMs: Int = CAR_SILENCE_MS,
    private val onStatus: (ControlChannelStatus) -> Unit
) : AutoCloseable {
    companion object {
        const val PORT = 57219
        const val MEDIA_PORT = 57229
        const val SENSOR_PORT = 57239
        const val METHOD_HEARTBEAT = 1
        const val METHOD_GET_PORT_REQUEST = 2
        const val METHOD_GET_PORT_RESPONSE = 3
        const val METHOD_CAR_TO_FOREGROUND = 4
        const val METHOD_CAR_TO_BACKGROUND = 5
        const val METHOD_MICROPHONE_STATE = 6
        const val METHOD_AUDIO_PLAYER_STATE = 8
        const val METHOD_PHONE_STATE = 9
        const val METHOD_CUSTOM_KEY_EVENT = 12
        const val METHOD_VOICE_ASSISTANT = 16
        const val METHOD_DISCONNECT = 23
        const val METHOD_GET_CONFIG_REQUEST = 24
        const val METHOD_GET_CONFIG_RESPONSE = 25
        const val METHOD_GET_APP_LIST_REQUEST = 26
        const val METHOD_GET_APP_LIST_RESPONSE = 27
        const val METHOD_GET_APP_DETAIL_REQUEST = 28
        const val METHOD_GET_APP_DETAIL_RESPONSE = 29
        const val METHOD_INVOKE_APP = 30
        const val METHOD_APP_STATE_CHANGED = 31
        /** FT found that cars send this too when they cover the picture. */
        const val METHOD_COVERED = 41
        /** On the media channel: what the car's microphone hears, PCM16 mono at 16 kHz. */
        const val CATEGORY_MEDIA = 4
        const val METHOD_MICROPHONE_DATA = 9

        /**
         * The car sends a heartbeat about every 2 s (66 received for 67 sent in the 2026-11-06 session). Twenty seconds
         * (about ten missed heartbeats) without any frame means the link is gone, which otherwise only TCP keepalive
         * (hours) would notice. Generous on purpose: whether the car keeps sending while CarLink is in its background
         * is not verified, and leaving the car is caught sooner by the Wi-Fi Direct network loss. Only the active
         * CONTROL channel uses it; MEDIA and SENSOR may be quiet.
         */
        const val CAR_SILENCE_MS = 20_000

        /** Stages after which the car is no longer reachable on this channel. */
        val LOST_STAGES = setOf("CLOSED_BY_RECEIVER", "IO_FAILURE", "INVALID_FRAME", "CAR_SILENT")

        /** UCarControlProtocol names in MiAuto, matching xa/s in Samsung; for diagnostics only. */
        private val METHOD_NAMES = listOf("heartbeat", "get_port_request", "get_port_response", "notify_car_to_foreground",
            "notify_car_to_background", "notify_microphone_state", "notify_mirror_state", "notify_audio_player_state",
            "notify_phone_state", "notify_music_info", "notify_navigation_info", "custom_key_event", "vr_cmd_to_phone",
            "notify_call_hung_up", "notify_switch_day_or_night", "awaken_voice_assistant", "audio_player_control",
            "notify_add_camera", "notify_remove_camera", "set_camera_state", "camera_state", "bluetooth_mac_info",
            "disconnect", "get_ucar_config_request", "get_ucar_config_response", "get_app_list_request",
            "get_app_list_response", "get_app_detail_info_request", "get_app_detail_info_response", "invoke_app",
            "app_state_changed", "app_list_changed", "poi_address", "call_info", "pick_up_call")

        fun methodName(method: Int): String = if (method == 0) "ack" else METHOD_NAMES.getOrNull(method - 1) ?: "unknown"
    }
    private val key = sessionKey.copyOf().also { sessionKey.fill(0) }
    private val sequence = AtomicLong(1)
    private val received = AtomicInteger(); private val heartbeatsIn = AtomicInteger()
    private val heartbeatsOut = AtomicInteger(); private val acks = AtomicInteger(); private val failures = AtomicInteger()
    private val methods = java.util.Collections.synchronizedList(mutableListOf<Int>())
    @Volatile private var server: ServerSocket? = null
    @Volatile private var heartbeat: Thread? = null
    @Volatile private var client: Socket? = null
    @Volatile private var closed = false
    @Volatile private var stage = "IDLE"
    @Volatile private var carConfig = "no answer"
    @Volatile private var outgoing: OutputStream? = null

    private fun publish(next: String? = null) {
        if (next != null) stage = next
        onStatus(ControlChannelStatus(stage, received.get(), heartbeatsIn.get(), heartbeatsOut.get(), acks.get(),
            synchronized(methods) { methods.takeLast(8) }, failures.get(), carConfig))
    }

    /** Binds synchronously so the listener exists before AuthConfirm is sent. */
    internal var expectedPeer: InetAddress? = null
    fun start() {
        val socket = ServerSocket()
        server = socket
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(local, port), 1)
        publish("LISTENING")
        Thread({ acceptLoop(socket) }, "CarLink-$port").apply { isDaemon = true; start() }
    }

    val boundPort: Int get() = server?.localPort ?: -1

    private fun acceptLoop(listener: ServerSocket) {
        try {
            if (active) listener.soTimeout = 30000
            while (!closed) {
                val peer = listener.accept()
                client = peer
                if (closed) { peer.close(); return }
                // Something else in the same network. It doesn't take the car's place.
                if (expectedPeer != null && peer.inetAddress != expectedPeer) { peer.close(); continue }
                if (active) { serve(peer); return }
                try { serve(peer) } catch (_: IOException) { } catch (_: IllegalArgumentException) { } finally { peer.close() }
                if (!closed) publish("LISTENING")
            }
        } catch (_: java.net.SocketTimeoutException) { if (!closed) publish(if (stage == "CONNECTED") "CAR_SILENT" else "NO_CONNECTION_30S") }
        catch (_: EOFException) { if (!closed) publish("CLOSED_BY_RECEIVER") }
        catch (_: IOException) { if (!closed) publish("IO_FAILURE") }
        catch (_: IllegalArgumentException) { if (!closed) publish("INVALID_FRAME") }
        finally { close() }
    }

    private fun serve(peer: Socket) {
        peer.tcpNoDelay = true; peer.keepAlive = true
        if (active) peer.soTimeout = carSilenceMs
        val output = peer.getOutputStream()
        outgoing = output
        publish("CONNECTED")
        if (active) {
            // Samsung r5/f.onConnect: BluetoothMacInfo{op=ADD(0), mac=""} when no adapter address is available.
            send(output, UCarFrameWriter.flags(1, UCarFrameWriter.FORMAT_PB3, UCarFrameWriter.TYPE_SEND_SYNC), 22, ByteArray(0))
            val worker = Thread({ heartbeatLoop(output) }, "CarLink-heartbeat")
            worker.isDaemon = true
            heartbeat = worker
            if (!closed) worker.start()
        }
        readLoop(DataInputStream(peer.getInputStream()), output)
    }

    /** Sends a control message. May wait for the network, so never on the main thread. False when there is no car. */
    fun send(method: Int, plain: ByteArray = ByteArray(0)): Boolean = try {
        val output = outgoing
        if (closed || output == null) false else {
            send(output, UCarFrameWriter.flags(1, UCarFrameWriter.FORMAT_PB3, UCarFrameWriter.TYPE_SEND), method, plain)
            true
        }
    } catch (_: IOException) { false }

    private fun readLoop(input: DataInputStream, output: OutputStream) {
        val header = ByteArray(UCarFrameReader.HEADER_BYTES)
        while (!closed) {
            input.readFully(header)
            val parsed = UCarFrameReader.header(header, 1 shl 20)
            val body = ByteArray(parsed.totalBytes - UCarFrameReader.HEADER_BYTES)
            input.readFully(body)
            received.incrementAndGet()
            synchronized(methods) { if (methods.size == 8) methods.removeAt(0); methods += parsed.category * 1000 + parsed.method }
            // Proto3 omits defaults, so InvokeApp{id=0, START, displayMode=0} legitimately arrives with an empty body.
            val plain = if (body.isEmpty()) ByteArray(0) else try { ExperimentalAuthCrypto.sessionOpen(key, body) }
                catch (_: Exception) { failures.incrementAndGet(); null }
            body.fill(0)
            if (plain == null && expectedPeer != null) throw IllegalArgumentException("Invalid envelope")
            val control = parsed.category == UCarFrameWriter.CATEGORY_CONTROL
            if (control && parsed.method == METHOD_GET_CONFIG_RESPONSE && plain != null) carConfig = CarConfigSummary.of(plain)
            if (control && parsed.method == METHOD_HEARTBEAT) heartbeatsIn.incrementAndGet()
            if (control && parsed.method == METHOD_CUSTOM_KEY_EVENT && plain != null) onCustomKey(plain.copyOf())
            if (parsed.messageType == UCarFrameWriter.TYPE_SEND_SYNC) {
                // SocketChannel.onMessage → UCarMessage.obtainAckMessage(seq): RAW, RES, category ACK, method 0.
                val ack = UCarFrameWriter.frame(UCarFrameWriter.flags(1, UCarFrameWriter.FORMAT_RAW, UCarFrameWriter.TYPE_RES),
                    UCarFrameWriter.CATEGORY_ACK, 0, ByteArray(0), parsed.sequence, System.currentTimeMillis() / 1000)
                synchronized(output) { output.write(ack); output.flush() }
                acks.incrementAndGet()
            }
            if (active && control && plain != null) answerCarApp(parsed.method, parsed.messageType, parsed.sequence, plain, output)
            publish()
            if (plain != null) try { onFrame(CarFrame(parsed.category, parsed.method, parsed.messageType, plain)) } finally { plain.fill(0) }
        }
    }

    /** Requests MiAuto's ControlManager sends in fusion cast. Its getAppList/getAppDetailInfo time out after 3 s. */
    private fun answerCarApp(method: Int, type: Int, sequence: Long, plain: ByteArray, output: OutputStream) {
        val pbResponse = UCarFrameWriter.flags(1, UCarFrameWriter.FORMAT_PB3, UCarFrameWriter.TYPE_RES)
        when {
            method == METHOD_GET_APP_LIST_REQUEST && type == UCarFrameWriter.TYPE_REQ ->
                send(output, pbResponse, METHOD_GET_APP_LIST_RESPONSE, CarAppMessages.appList(), sequence)
            // Without the mark of a request the same number only asks whether the phone is there, as FT found.
            method == METHOD_GET_APP_LIST_REQUEST -> send(METHOD_GET_APP_LIST_RESPONSE)
            method == METHOD_GET_APP_DETAIL_REQUEST && type == UCarFrameWriter.TYPE_REQ ->
                send(output, pbResponse, METHOD_GET_APP_DETAIL_RESPONSE, CarAppMessages.appDetail(), sequence)
            // UCarAdapter.startApp pauses the cast unless STARTED or RESUMED arrives within 3 s. The car's parser only
            // accepts SEND_SYNC here and acknowledges it, so a later ACK shows that its handler took the message.
            method == METHOD_INVOKE_APP -> CarAppMessages.appState(plain)?.let {
                val fields = mutableListOf<String>()
                ProtoScan.walk(it, onVarint = { field, value -> fields += "$field=$value" })
                send(output, UCarFrameWriter.flags(1, UCarFrameWriter.FORMAT_PB3, UCarFrameWriter.TYPE_SEND_SYNC), METHOD_APP_STATE_CHANGED, it)
                onSent("app_state_changed; type=3; fields=$fields")
            }
        }
    }

    private fun heartbeatLoop(output: OutputStream) {
        var configRequested = false
        try {
            while (!closed) {
                // Heartbeat{timestamp(1) = epoch milliseconds}, CONTROL method 1, PB3 SEND.
                send(output, UCarFrameWriter.flags(1, UCarFrameWriter.FORMAT_PB3, UCarFrameWriter.TYPE_SEND), METHOD_HEARTBEAT,
                    UCarFrameWriter.varintField(1, System.currentTimeMillis()))
                heartbeatsOut.incrementAndGet(); publish()
                if (!configRequested) {
                    configRequested = true
                    send(output, UCarFrameWriter.flags(1, UCarFrameWriter.FORMAT_PB3, UCarFrameWriter.TYPE_REQ), METHOD_GET_CONFIG_REQUEST, ByteArray(0))
                }
                Thread.sleep(2000)
            }
        } catch (_: IOException) { } catch (_: InterruptedException) { }
    }

    /** A response passes the request's sequence, as UCarMessage.updateSeqId does; other frames take the next one. */
    private fun send(output: OutputStream, flags: Int, method: Int, plain: ByteArray, responseTo: Long? = null) {
        val body = if (plain.isEmpty()) plain else ExperimentalAuthCrypto.sessionSeal(key, plain)
        val seq = responseTo ?: sequence.getAndIncrement().let { if (it > 0x7fffffffL) { sequence.set(2); 1L } else it }
        val frame = UCarFrameWriter.frame(flags, UCarFrameWriter.CATEGORY_CONTROL, method, body, seq, System.currentTimeMillis() / 1000)
        synchronized(output) { output.write(frame); output.flush() }
        plain.fill(0)
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        heartbeat?.interrupt()
        try { client?.close() } catch (_: IOException) { }
        try { server?.close() } catch (_: IOException) { }
        key.fill(0)
        if (stage in setOf("LISTENING", "CONNECTED")) publish("CLOSED")
    }
}
