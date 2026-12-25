package com.headswap.desk.aa

import android.content.Context
import com.headswap.desk.AppLog
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Debug check `--es cmd aa_probe`: a real AA session (AapSession, as in the bridge) to 127.0.0.1:5277 without CarLife
 * and USB. Video is counted and discarded (the session itself sends the acks). After PROBE_MS the session is closed
 * properly (ByeBye, EOF, close): server 5277 is single-use. Needed to check loopback access with targetSdk 37 (Local
 * Network Permission). Do not run it while the bridge is running: the server accepts only one connection.
 */
object AaProbe {
    private const val TAG = "AAPROBE"
    private const val PROBE_MS = 15_000L
    private const val CLOSE_WAIT_MS = 20_000L

    @Volatile private var running = false

    private class CountingSink : AaVideoSink {
        val configs = AtomicLong()
        val frames = AtomicLong()
        val bytes = AtomicLong()

        override fun onCodecConfig(annexB: ByteArray) {
            configs.incrementAndGet()
            bytes.addAndGet(annexB.size.toLong())
        }

        override fun onFrame(annexB: ByteArray, ptsUs: Long) {
            frames.incrementAndGet()
            bytes.addAndGet(annexB.size.toLong())
        }
    }

    fun run(ctx: Context) {
        val app = ctx.applicationContext
        synchronized(this) {
            if (running) {
                AppLog.i("$TAG is already running, skipping")
                return
            }
            running = true
        }
        Thread({
            try {
                probe(app)
            } catch (e: Throwable) {
                AppLog.i("$TAG RESULT: check failed ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                running = false
            }
        }, "aa-probe").start()
    }

    private fun probe(ctx: Context) {
        val host = AapOptions().host
        val port = AapOptions().port
        AppLog.i("$TAG start: checking an AA session to $host:$port (${PROBE_MS / 1000} s)")
        val loaded = try {
            AaCreds.load(ctx, AaPrefs(ctx).certSet)
        } catch (e: Throwable) {
            AppLog.i("$TAG RESULT: the certificates did not load ${e.javaClass.simpleName}: ${e.message}")
            return
        }
        val sink = CountingSink()
        val ended = CountDownLatch(1)
        // written by the session thread, read after ended.await (the latch gives happens-before)
        var endReason = "-"
        var endOk = false
        var discovery = false
        val channelOpens = AtomicLong()
        var connectLogged = false
        var connectError: String? = null

        val log: (String, Boolean) -> Unit = { line, ui ->
            AppLog.i(line, ui)
            when {
                line.startsWith("AA TCP connected") && !connectLogged -> {
                    connectLogged = true
                    AppLog.i("$TAG connect OK $host:$port")
                }
                line.startsWith("AA server ") && line.contains("unavailable") -> {
                    connectError = line
                    AppLog.i("$TAG connect FAIL: $line")
                }
                line.startsWith("AA socket error:") || line.startsWith("AA failure:") || line.startsWith("AA TLS error:") -> {
                    if (!connectLogged) connectError = line
                    AppLog.i("$TAG ERROR: $line")
                }
                line.contains("RX CONTROL(0) SERVICE_DISCOVERY_REQUEST") && !discovery -> {
                    discovery = true
                    AppLog.i("$TAG service discovery: the phone's request received, SDR sent")
                }
                line.contains("RX ") && line.contains("CHANNEL_OPEN_REQUEST") -> {
                    AppLog.i("$TAG channel opened #${channelOpens.incrementAndGet()}: $line")
                }
            }
        }

        val session = AapSession(
            loaded.creds, sink,
            AapOptions(sdProvider = { VideoMode.DEFAULT.sdOptions(fullAudio = false) }),
            log,
            onEstablished = { AppLog.i("$TAG TLS + AuthComplete passed, session established") },
            onFirstVideo = { AppLog.i("$TAG first video frame received") },
            onEnd = { reason, ok ->
                endReason = reason
                endOk = ok
                ended.countDown()
            },
        )
        session.start()
        val endedEarly = ended.await(PROBE_MS, TimeUnit.MILLISECONDS)
        if (!endedEarly) {
            AppLog.i("$TAG ${PROBE_MS / 1000} s passed, closing the session properly (ByeBye)")
            session.requestStop("the check is complete")
            if (!ended.await(CLOSE_WAIT_MS, TimeUnit.MILLISECONDS)) AppLog.i("$TAG the session did not close within ${CLOSE_WAIT_MS / 1000} s")
        }
        val s = session.stats
        val verdict = when {
            !session.connected -> "FAIL connect: ${connectError ?: endReason}"
            session.videoStarted && sink.frames.get() > 0 -> "OK, video is running"
            session.videoStarted -> "partial: there was a MEDIA_START, but no frames"
            session.established -> "partial: session established, video did not start"
            else -> "partial: TCP connected, no session was established ($endReason)"
        }
        AppLog.i(
            "$TAG RESULT: $verdict | connected=${session.connected} established=${session.established} discovery=$discovery " +
                "channelOpens=${channelOpens.get()} videoStarted=${session.videoStarted} " +
                "video config=${sink.configs.get()} frames=${sink.frames.get()} bytes=${sink.bytes.get()} " +
                "rx=${s.rxFrames} tx=${s.txFrames} | clean close=$endOk, reason: $endReason"
        )
    }
}
