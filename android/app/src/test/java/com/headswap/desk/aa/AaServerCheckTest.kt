package com.headswap.desk.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * A manual check of the head unit server on a fake transport, passive refusal counters, classification and a real check
 * over loopback.
 */
class AaServerCheckTest {
    private class FakeProbe(private val result: ProbeResult = ProbeResult.ALIVE) : ServerProbe {
        val calls = AtomicInteger()

        @Volatile var gate: CountDownLatch? = null
        @Volatile var entered = CountDownLatch(1)

        override fun probeOnce(): ProbeResult {
            calls.incrementAndGet()
            entered.countDown()
            gate?.await(10, TimeUnit.SECONDS)
            return result
        }
    }

    private val logs = CopyOnWriteArrayList<String>()
    @Volatile private var busy: ManualServerCheck.Refusal? = null

    private fun checker(probe: ServerProbe) = ManualServerCheck(probe, { busy }, { logs.add(it) })

    private class Done {
        val latch = CountDownLatch(1)
        val result = AtomicReference<ProbeResult?>()
        val detail = AtomicReference<String?>()
        val callback: (ProbeResult, String?) -> Unit = { r, d ->
            result.set(r)
            detail.set(d)
            latch.countDown()
        }
    }

    // --- manual check ---

    @Test
    fun manualProbeRunsOnceAndReportsResult() {
        val p = FakeProbe(ProbeResult.REFUSED)
        val done = Done()
        assertNull(checker(p).start(done.callback))
        assertTrue(done.latch.await(5, TimeUnit.SECONDS))
        assertEquals(1, p.calls.get())
        assertEquals(ProbeResult.REFUSED, done.result.get())
        assertNull(done.detail.get())
        assertTrue(logs.toString(), logs.any { it.contains("RESULT: REFUSED") })
    }

    @Test
    fun manualProbeRefusedWhileBridgeOrUsbBusy() {
        val p = FakeProbe()
        val c = checker(p)
        busy = ManualServerCheck.Refusal.BRIDGE
        assertEquals(ManualServerCheck.Refusal.BRIDGE, c.start { _, _ -> })
        busy = ManualServerCheck.Refusal.USB
        assertEquals(ManualServerCheck.Refusal.USB, c.start { _, _ -> })
        assertEquals("the check was not started", 0, p.calls.get())
        busy = null
        val done = Done()
        assertNull(c.start(done.callback))
        assertTrue(done.latch.await(5, TimeUnit.SECONDS))
        assertEquals(1, p.calls.get())
    }

    @Test
    fun secondManualProbeWhileRunningIsRefused() {
        val p = FakeProbe()
        p.gate = CountDownLatch(1)
        val c = checker(p)
        val done = Done()
        assertNull(c.start(done.callback))
        assertTrue(p.entered.await(5, TimeUnit.SECONDS))
        assertEquals(ManualServerCheck.Refusal.RUNNING, c.start { _, _ -> })
        p.gate!!.countDown()
        assertTrue(done.latch.await(5, TimeUnit.SECONDS))
        assertEquals("one check at a time", 1, p.calls.get())
    }

    @Test
    fun probeExceptionIsErrorWithDetail() {
        val done = Done()
        assertNull(checker({ throw IllegalStateException("boom") }).start(done.callback))
        assertTrue(done.latch.await(5, TimeUnit.SECONDS))
        assertEquals(ProbeResult.ERROR, done.result.get())
        assertEquals("IllegalStateException: boom", done.detail.get())
    }

    @Test
    fun bridgeConnectWaitsForProbeInFlight() {
        val p = FakeProbe()
        p.gate = CountDownLatch(1)
        val c = checker(p)
        assertNull(c.start { _, _ -> })
        assertTrue(p.entered.await(5, TimeUnit.SECONDS))
        val returned = AtomicLong(0)
        val t = Thread {
            assertTrue(c.awaitIdle(5000))
            returned.set(System.nanoTime())
        }
        t.start()
        Thread.sleep(150)
        assertEquals("the bridge must not connect while an attempt holds the server", 0L, returned.get())
        val released = System.nanoTime()
        p.gate!!.countDown()
        t.join(5000)
        assertTrue(returned.get() >= released)
    }

    @Test
    fun awaitIdleReturnsAtOnceWhenNothingRunsAndTimesOutOtherwise() {
        val p = FakeProbe()
        val c = checker(p)
        assertTrue(c.awaitIdle(50))
        p.gate = CountDownLatch(1)
        assertNull(c.start { _, _ -> })
        assertTrue(p.entered.await(5, TimeUnit.SECONDS))
        assertFalse(c.awaitIdle(100))
        p.gate!!.countDown()
        assertTrue(c.awaitIdle(5000))
    }

    // --- passive refusal counters ---

    @Test
    fun refusedStreakCountsFromFirstRefusal() {
        val clock = AtomicLong(1_000L)
        val f = ServerFailures { clock.get() }
        assertEquals(0L, f.refusedForMs)
        f.onRefused()
        clock.addAndGet(6_000)
        f.onRefused()
        assertEquals("counted from the first refusal, not from the last", 6_000L, f.refusedForMs)
        clock.addAndGet(10_000)
        f.onRefused()
        assertEquals(16_000L, f.refusedForMs)
    }

    @Test
    fun acceptedTcpBreaksRefusedStreak() {
        val clock = AtomicLong(1_000L)
        val f = ServerFailures { clock.get() }
        f.onRefused()
        clock.addAndGet(20_000)
        f.onTcpAccepted()
        assertEquals(0L, f.refusedForMs)
        f.onRefused()
        clock.addAndGet(1_000)
        assertEquals("a new series starts over", 1_000L, f.refusedForMs)
    }

    @Test
    fun versionHangsAreConsecutive() {
        val f = ServerFailures { 0L }
        f.onNoVersionResponse()
        f.onNoVersionResponse()
        assertEquals(2, f.versionHangs)
        f.onRefused()
        assertEquals("a refusal between hangs breaks the series", 0, f.versionHangs)
        f.onNoVersionResponse()
        f.reset()
        assertEquals(0, f.versionHangs)
    }

    @Test
    fun establishedSessionClearsStreaksAndRemembersThatServerWorked() {
        val clock = AtomicLong(0L)
        val f = ServerFailures { clock.get() }
        assertFalse(f.worked)
        f.onRefused()
        f.onNoVersionResponse()
        f.onEstablished()
        assertEquals(0L, f.refusedForMs)
        assertEquals(0, f.versionHangs)
        assertTrue(f.worked)
        f.reset()
        assertTrue("reset does not forget that the server was running", f.worked)
    }

    @Test
    fun refusalRightAfterOwnSessionEndIsNormalForWorkedServer() {
        val clock = AtomicLong(0L)
        val f = ServerFailures { clock.get() }
        f.onEstablished()
        f.onSessionEnded()
        clock.set(3_000)
        f.onRefused()
        assertFalse("a refusal 3 s after our own ByeBye - AA is still opening the port", f.refusedFresh)
        assertFalse(f.needsStart())
        clock.set(18_000)
        assertTrue("longer than 15 s - ask to start it anyway", f.needsStart())
    }

    @Test
    fun refusalWithoutPrecedingOwnSessionEndIsFresh() {
        val clock = AtomicLong(0L)
        val f = ServerFailures { clock.get() }
        assertFalse(f.refusedFresh)
        f.onEstablished()
        f.onRefused()
        assertTrue(f.refusedFresh)
        assertTrue("a fresh bridge start: a server that was running is not waited for", f.needsStart())
    }

    @Test
    fun refusalAfterRelistenWindowIsFresh() {
        val clock = AtomicLong(0L)
        val f = ServerFailures { clock.get() }
        f.onEstablished()
        f.onSessionEnded()
        clock.set(12_000)
        f.onRefused()
        assertTrue(f.refusedFresh)
        assertTrue(f.needsStart())
        // the window survives reset() of the connector loop
        val g = ServerFailures { clock.get() }
        g.onEstablished()
        g.onSessionEnded()
        g.reset()
        clock.set(14_000)
        g.onRefused()
        assertFalse(g.refusedFresh)
    }

    // --- classification of the result of a real check ---

    @Test
    fun classifyConnectFailures() {
        val refusedAndroid = ConnectException("failed to connect to /127.0.0.1 (port 5277) from /:: (port 4242) after 3000ms: isConnectionRefused failed: ECONNREFUSED (Connection refused)")
        val c = AaSessionProbe.Companion
        assertEquals(ProbeResult.REFUSED, c.classify(refusedAndroid, false, false, "server unavailable"))
        assertEquals(ProbeResult.REFUSED, c.classify(ConnectException("Connection refused: connect"), false, false, "-"))
        assertEquals(ProbeResult.HUNG, c.classify(SocketTimeoutException("failed to connect after 3000ms"), false, false, "-"))
        assertEquals(ProbeResult.ERROR, c.classify(SocketException("socket failed: EPERM (Operation not permitted)"), false, false, "-"))
        assertEquals(ProbeResult.ERROR, c.classify(null, false, false, "not connected"))
    }

    @Test
    fun classifyHandshakeOutcomes() {
        val c = AaSessionProbe.Companion
        assertEquals(ProbeResult.ALIVE, c.classify(null, true, true, "check: the session is done"))
        assertEquals(ProbeResult.HUNG, c.classify(null, true, false, "no VERSION_RESPONSE. If the connection is open but silent, the head unit server is hung"))
        assertEquals(ProbeResult.HUNG, c.classify(null, true, false, "TLS handshake: timeout"))
        assertEquals("the server closed the connection right away (h224): do not claim that it is dead", ProbeResult.ERROR, c.classify(null, true, false, "peer closed: the phone closed the connection (EOF)"))
        assertEquals(ProbeResult.ERROR, c.classify(null, true, false, "TLS handshake failed: SSLHandshakeException"))
    }

    // --- a real AapSession against a fake "phone" over loopback (like AapSessionTest) ---

    private val creds by lazy { AapCerts.load(TestAssets.opener, "jvc") }

    private fun probe(port: Int) = AaSessionProbe(
        loadCreds = { creds }, sd = { AapSdOptions() }, log = { l, _ -> logs.add(l) },
        port = port, holdMs = 300,
    )

    @Test
    fun realProbeAgainstFakePhoneClosesWithByeBye() {
        // Evaluate the optional fixture outside AaSessionProbe's exception handler.
        // Otherwise its caught AssumptionViolatedException becomes a false ERROR result.
        creds
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        server.use {
            lateinit var phone: AapSessionTest.Phone
            val accepted = CountDownLatch(1)
            Thread {
                phone = AapSessionTest.Phone(server.accept(), "jvc", false, "no_video")
                accepted.countDown()
                phone.start()
            }.start()
            val r = probe(server.localPort).probeOnce()
            assertEquals(logs.joinToString("\n"), ProbeResult.ALIVE, r)
            assertTrue(accepted.await(5, TimeUnit.SECONDS))
            phone.join(10_000)
            assertFalse("the phone script hung", phone.isAlive)
            // the no_video script checks: the SDR got its reply, then exactly ByeBye arrived, and only then EOF
            assertNull("phone error: ${phone.error}\n" + logs.joinToString("\n"), phone.error)
            assertTrue("the HU did not close the socket properly (EOF)", phone.sawEof && !phone.reset)
            assertTrue(logs.any { it.contains("SRVCHECK session: connected=true established=true clean close=true") })
            // the check's session lines must not match the bridge markers in LogDiag ("AA TCP connected" and so on)
            assertTrue(logs.any { it.contains("SRVCHECK | aa TCP connected") })
            assertFalse(logs.any { it.contains("AA TCP connected") || it.contains("AA session established") })
        }
    }

    @Test
    fun realProbeOnClosedPortIsRefusedWithDetail() {
        creds
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val p = probe(port)
        assertEquals(logs.joinToString("\n"), ProbeResult.REFUSED, p.probeOnce())
        assertTrue(p.lastDetail, p.lastDetail.startsWith("ConnectException"))
    }

    @Test
    fun realProbeOnServerThatClosesAtOnceIsErrorNotDown() {
        creds
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        server.use {
            Thread {
                try {
                    server.accept().close()
                } catch (_: IOException) {
                }
            }.start()
            assertEquals(logs.joinToString("\n"), ProbeResult.ERROR, probe(server.localPort).probeOnce())
        }
    }
}
