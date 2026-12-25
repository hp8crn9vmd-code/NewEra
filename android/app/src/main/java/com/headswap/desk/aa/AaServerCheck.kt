package com.headswap.desk.aa

import android.content.Context
import android.hardware.usb.UsbManager
import com.headswap.desk.AppLog
import com.headswap.desk.CarLifeState
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** The result of one check of the head unit server (127.0.0.1:5277). */
enum class ProbeResult {
    /** The full handshake completed and the session was closed properly. */
    ALIVE,

    /** ECONNREFUSED: nobody listens on the port. */
    REFUSED,

    /** TCP was accepted, but VERSION_RESPONSE or TLS did not arrive (or the port does not accept connections). */
    HUNG,

    /** Other: no certificates, the server closed the connection at once, TLS was rejected, a socket failure. */
    ERROR,
}

/** One check attempt. The real one is AaSessionProbe, tests replace it. */
fun interface ServerProbe {
    fun probeOnce(): ProbeResult
}

/**
 * Liveness check of the head unit server: a real AA session (AapSession, as in the bridge and AaProbe), not a bare
 * connect. A bare connect/close without a handshake hangs server 5277, so after TCP the attempt runs to the end:
 * VERSION, TLS, AuthComplete, SDR, opening the channels (video focus NATIVE, no video), and after [HOLD_MS] a proper
 * close (ByeBye, EOF, close). Closing exactly at the SDR hangs the server: 85+ s without VERSION_RESPONSE and a manual
 * restart (stand aa_gap of 30.10; trip of 24.10 on noa11y5). The server survives a second after AuthComplete: the next
 * session works after 1-5 s. It returns only when the session has closed completely (onEnd): otherwise the bridge would
 * connect on top of it.
 */
class AaSessionProbe(
    private val loadCreds: () -> AapCredentials,
    private val sd: () -> AapSdOptions,
    private val log: (String, Boolean) -> Unit,
    private val host: String = "127.0.0.1",
    private val port: Int = 5277,
    private val connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
    private val holdMs: Long = HOLD_MS,
) : ServerProbe {
    private object NoSink : AaVideoSink {
        override fun onCodecConfig(annexB: ByteArray) {}
        override fun onFrame(annexB: ByteArray, ptsUs: Long) {}
    }

    /** How the last attempt ended (a connection error or the reason the session ended): for the toast on ERROR. */
    @Volatile var lastDetail: String = ""
        private set

    override fun probeOnce(): ProbeResult {
        lastDetail = ""
        val creds = try {
            loadCreds()
        } catch (e: Throwable) {
            lastDetail = "${e.javaClass.simpleName}: ${e.message}"
            log("SRVCHECK the certificates did not load: $lastDetail", true)
            return ProbeResult.ERROR
        }
        val ended = CountDownLatch(1)
        val endReason = AtomicReference("-")
        val connectError = AtomicReference<IOException?>(null)
        val session = AapSession(
            creds, NoSink, AapOptions(host = host, port = port, sdProvider = sd, videoFocus = false),
            log = { line, _ ->
                // "AA " -> "aa ": LogDiag looks for the bridge markers ("AA TCP connected", "AA server ...
                // unavailable") as a substring anywhere in the line
                log("SRVCHECK | " + (if (line.startsWith("AA ")) "aa " + line.substring(3) else line), false)
            },
            socketFactory = {
                Socket().also { s ->
                    try {
                        s.connect(InetSocketAddress(host, port), connectTimeoutMs)
                    } catch (e: IOException) {
                        connectError.set(e)
                        try {
                            s.close()
                        } catch (_: IOException) {
                        }
                        throw e
                    }
                }
            },
            onEnd = { reason, _ ->
                endReason.set(reason)
                ended.countDown()
            },
        )
        session.start()
        // Once TCP is accepted it must not be interrupted: a stop before TLS would close the socket without ByeBye. The
        // session limits itself with timeouts (version 10 s, TLS 15 s, bye and EOF a few seconds more), so wait for its
        // end.
        var establishedAtMs = 0L
        var stopAsked = false
        var interrupted = false
        var polls = 0
        while (true) {
            try {
                if (ended.await(50, TimeUnit.MILLISECONDS)) break
            } catch (_: InterruptedException) {
                interrupted = true      // do not abandon the thread: the session still holds the socket
            }
            if (session.established && !stopAsked) {
                val nowMs = System.nanoTime() / 1_000_000
                if (establishedAtMs == 0L) establishedAtMs = nowMs
                if (nowMs - establishedAtMs >= holdMs) {
                    stopAsked = true
                    session.requestStop("check: the session is done")
                }
            }
            if (++polls > MAX_POLLS) {
                log("SRVCHECK the session did not close within ${MAX_POLLS * 50 / 1000} s, leaving without waiting", true)
                break
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
        val result = classify(connectError.get(), session.connected, session.established, endReason.get())
        lastDetail = connectError.get()?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: endReason.get()
        log(
            "SRVCHECK session: connected=${session.connected} established=${session.established} clean close=${session.exitOk} " +
                "rx=${session.stats.rxFrames} tx=${session.stats.txFrames}, reason: ${endReason.get()}",
            true,
        )
        return result
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 3000
        /**
         * How long to hold the session after AuthComplete: enough for the phone to request the SDR and open the
         * channels.
         */
        const val HOLD_MS = 1000L
        private const val MAX_POLLS = 120 * 20      // 120 s when polling every 50 ms

        /** The result by how far the session got. Handshake timeouts = HUNG, anything else unusual = ERROR. */
        fun classify(connectError: Throwable?, connected: Boolean, established: Boolean, endReason: String): ProbeResult = when {
            !connected -> when {
                connectError is ConnectException && connectError.message?.contains("refused", ignoreCase = true) == true -> ProbeResult.REFUSED
                connectError is SocketTimeoutException -> ProbeResult.HUNG       // the backlog is full: the port does not accept
                else -> ProbeResult.ERROR
            }
            established -> ProbeResult.ALIVE
            endReason.startsWith(AapSession.NO_VERSION_RESPONSE_REASON) || endReason.startsWith("TLS handshake: timeout") -> ProbeResult.HUNG
            else -> ProbeResult.ERROR
        }
    }
}

/**
 * A check on request (a button or opening the screen): one attempt on a background thread, no series and no retries. It
 * does not start while the bridge is running or USB is connected (they need the single-use server 5277 then), nor in
 * parallel with another one. An attempt that got as far as TCP cannot be interrupted, so the bridge waits for its end
 * before connecting (awaitIdle).
 */
class ManualServerCheck(
    private val probe: ServerProbe,
    private val busy: () -> Refusal?,
    private val log: (String) -> Unit,
) {
    /** Why the check was not started. */
    enum class Refusal { BRIDGE, USB, RUNNING }

    private val lock = ReentrantLock()
    private val idle = lock.newCondition()
    private var running = false

    /**
     * null = the check has started, onDone will be called from the worker thread (detail - the failure text if the
     * check threw an exception); otherwise the reason for the refusal.
     */
    fun start(onDone: (ProbeResult, String?) -> Unit): Refusal? {
        lock.withLock {
            if (running) return Refusal.RUNNING
            busy()?.let { return it }
            running = true
        }
        val t = Thread({
            var result = ProbeResult.ERROR
            var detail: String? = null
            try {
                log("SRVCHECK manual check: start")
                result = probe.probeOnce()
            } catch (e: Throwable) {
                detail = "${e.javaClass.simpleName}: ${e.message}"
                log("SRVCHECK failure: $detail")
            } finally {
                lock.withLock {
                    running = false
                    idle.signalAll()
                }
            }
            log("SRVCHECK RESULT: $result")
            onDone(result, detail)
        }, "aa-srvcheck")
        t.isDaemon = true
        t.start()
        return null
    }

    /** Wait for the end of the running check; false = it did not finish within timeoutMs. */
    fun awaitIdle(timeoutMs: Long): Boolean = lock.withLock {
        var left = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        var interrupted = false
        while (running && left > 0) {
            try {
                left = idle.awaitNanos(left)
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
        !running
    }
}

/**
 * Passive diagnostics of the head unit server from the bridge's real connections (AaConnector); it never contacts the
 * server itself: how long it has been refusing in a row (ECONNREFUSED) and how many times in a row it accepted TCP but
 * sent no VERSION_RESPONSE. Short refusals (~6 s after ByeBye, until AA listens on the port again) are normal: the home
 * screen (HomeLogic) decides by thresholds. A series belongs to one connector loop: reset() at the start and at the
 * end, old refusals do not reach a new trip.
 */
class ServerFailures(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    @Volatile private var refusedSince = NONE

    /** When the last established session ended (our ByeBye or a drop); NONE - there was none in this loop. */
    @Volatile private var lastEndAt = NONE

    /** Connections accepted over TCP in a row without VERSION_RESPONSE. */
    @Volatile var versionHangs = 0
        private set

    /** A real AA session was established at least once in this process: the server worked. Never reset. */
    @Volatile var worked = false
        private set

    /** How many milliseconds the server has been refusing without a break (0 = it is not refusing). */
    val refusedForMs: Long get() = refusedSince.let { if (it == NONE) 0L else now() - it }

    fun onRefused() {
        if (refusedSince == NONE) refusedSince = now()
        versionHangs = 0
    }

    /** TCP accepted: the port no longer refuses (VERSION_RESPONSE decides the rest). */
    fun onTcpAccepted() {
        refusedSince = NONE
    }

    fun onNoVersionResponse() {
        refusedSince = NONE
        versionHangs++
    }

    /** The session was established: the server works, the series are reset to zero. */
    fun onEstablished() {
        reset()
        worked = true
    }

    /**
     * An established session ended (our ByeBye or a drop): for the next [RELISTEN_MS] a refusal is normal, AA is
     * bringing the port up again.
     */
    fun onSessionEnded() {
        lastEndAt = now()
    }

    /** Our established session ended less than [RELISTEN_MS] ago: AA may not be listening on the port yet. */
    fun inRelistenWindow(): Boolean = lastEndAt.let { it != NONE && now() - it < RELISTEN_MS }

    /**
     * The server refuses, and this is not the [RELISTEN_MS] window after our own session closed: on a fresh start of
     * the bridge a refusal means the server is not running. The allowance for the port restart is needed only right
     * after our own ByeBye.
     */
    val refusedFresh: Boolean
        get() = refusedSince != NONE && (lastEndAt == NONE || refusedSince - lastEndAt >= RELISTEN_MS)

    /**
     * Time to ask the user to turn the server on (the placeholder text on the HU): hangs in a row, a refusal from a
     * server that has not worked in this process yet, a refusal outside the window after our own session closed
     * ([refusedFresh]), or a refusal longer than [START_HINT_REFUSED_MS] from one that worked (like
     * HomeLogic.REFUSED_DOWN_MS).
     */
    fun needsStart(): Boolean =
        versionHangs >= START_HINT_HANGS ||
            (refusedSince != NONE && (!worked || refusedFresh || refusedForMs >= START_HINT_REFUSED_MS))

    /** Any other outcome (a bare EOF, TLS and so on), the start and the end of the connector loop. */
    fun reset() {
        refusedSince = NONE
        versionHangs = 0
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
        const val START_HINT_REFUSED_MS = 15_000L
        const val RELISTEN_MS = 10_000L
        const val START_HINT_HANGS = 2
    }
}

/**
 * Head unit server check: the button in "For developers" (Actions.checkServer) and the automatic check when the home
 * screen opens. The bridge waits for the end of a running check before connecting.
 */
object AaServerCheck {
    @Volatile private var manual: ManualServerCheck? = null
    @Volatile private var probe: AaSessionProbe? = null

    /** How long the bridge waits for a manual check to end before connecting. An attempt itself fits into ~35 s. */
    private const val AWAIT_MS = 45_000L

    /** A reopened screen does not touch the server more often than this: every check is a short AA session. */
    private const val AUTO_EVERY_MS = 15_000L

    /**
     * The result of the automatic check: true - the session was established, false - a refusal or a hang, null - not
     * checked, a failure or forgotten.
     */
    @Volatile var autoRunning: Boolean? = null
        private set

    /** The automatic check is running now (the screen shows "Checking the head unit server"). */
    @Volatile var autoBusy = false
        private set

    @Volatile private var autoWanted = false
    @Volatile private var autoAtMs = 0L

    /** The home screen is open: check the server as soon as possible (autoTick). */
    fun wantAuto() {
        autoWanted = true
    }

    /**
     * The result is stale (the user went to turn the server on, the bridge started): check again the next time it
     * opens.
     */
    fun forgetAuto() {
        autoRunning = null
        autoAtMs = 0L
    }

    /**
     * Home screen tick (main). It checks only if the bridge is not running, USB is not connected and the bridge's own
     * session did not close just now (otherwise a refusal only means that AA is not listening on the port yet).
     */
    fun autoTick(ctx: Context) {
        if (!autoWanted || autoBusy) return
        if (AaState.serverFailures.inRelistenWindow()) return
        val now = System.nanoTime() / 1_000_000
        if (autoAtMs != 0L && now - autoAtMs < AUTO_EVERY_MS) {
            autoWanted = false
            return
        }
        autoBusy = true
        val refusal = checker(ctx).start { result, _ ->
            autoRunning = when (result) {
                ProbeResult.ALIVE -> true
                ProbeResult.REFUSED, ProbeResult.HUNG -> false
                ProbeResult.ERROR -> null       // the server closed at once and so on: claim neither one nor the other
            }
            autoAtMs = System.nanoTime() / 1_000_000
            autoBusy = false
        }
        if (refusal != null) {
            autoBusy = false        // the bridge, USB or a manual check: try on the next tick when it is free
            return
        }
        autoWanted = false
    }

    private fun checker(ctx: Context): ManualServerCheck {
        manual?.let { return it }
        synchronized(this) {
            manual?.let { return it }
            val app = ctx.applicationContext
            val usb = app.getSystemService(UsbManager::class.java)
            val p = AaSessionProbe(
                loadCreds = { AaCreds.load(app, AaPrefs(app).certSet).creds },
                sd = { VideoMode.DEFAULT.sdOptions(fullAudio = false, carMake = AaPrefs(app).carMake) },
                log = { line, ui -> AppLog.i(line, ui) },
            )
            probe = p
            val c = ManualServerCheck(
                probe = p,
                busy = {
                    when {
                        CarLifeState.running -> ManualServerCheck.Refusal.BRIDGE
                        usb.accessoryList?.isNotEmpty() == true -> ManualServerCheck.Refusal.USB
                        else -> null
                    }
                },
                log = { AppLog.i(it) },
            )
            manual = c
            return c
        }
    }

    /**
     * The button in "For developers". null = the check has started, onDone will be called from the worker thread
     * (detail - the reason on ERROR).
     */
    fun start(ctx: Context, onDone: (ProbeResult, String?) -> Unit): ManualServerCheck.Refusal? =
        checker(ctx).start { result, err -> onDone(result, err ?: if (result == ProbeResult.ERROR) probe?.lastDetail else null) }

    /**
     * AaConnector before every connection to the head unit server (connector thread, not main): a manual check must not
     * hold the server.
     */
    fun beforeBridgeConnect() {
        val c = manual ?: return
        if (!c.awaitIdle(AWAIT_MS)) AppLog.i("SRVCHECK the check did not finish within $AWAIT_MS ms, connecting anyway")
    }
}
