package com.headswap.desk.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList

/** The connector loop: retry when the head unit server is unavailable, and growing pauses after bare EOFs (h224). */
class AaConnectorLoopTest {
    private val events = CopyOnWriteArrayList<String>()
    private val logs = CopyOnWriteArrayList<String>()
    private val creds = AapCerts.load(TestAssets.opener, "jvc")

    private fun waitFor(ms: Long = 5000, cond: () -> Boolean) {
        val t0 = System.currentTimeMillis()
        while (!cond() && System.currentTimeMillis() - t0 < ms) Thread.sleep(10)
    }

    private fun connector(failures: ServerFailures = ServerFailures(), socket: () -> java.net.Socket): AaConnector {
        val core = AaBridgeCore({ _, _ -> })
        return AaConnector(
            core, creds, { m, _ -> logs.add(m) },
            options = { AapOptions(preVideoTimeoutMs = 1000) },
            retryMs = 50,
            failures = failures,
            sessionFactory = { sink, o, lg, end ->
                events.add("session")
                AapSession(creds, sink, o, lg, socketFactory = socket, onEnd = end)
            },
        )
    }

    @Test
    fun retriesWhileServerStaysUnavailable() {
        val c = connector { throw IOException("refused") }
        c.start()
        waitFor { events.count { it == "session" } >= 3 }
        c.stop()
        assertTrue(events.toString(), events.count { it == "session" } >= 3)
        assertTrue(logs.toString(), logs.count { it.contains("unavailable (connection refused)") } == 1)
    }

    @Test
    fun connectionRefusedFeedsServerFailuresButOtherConnectErrorsDoNot() {
        val refused = ServerFailures()
        val c = connector(refused) { throw java.net.ConnectException("Connection refused") }
        c.start()
        waitFor { events.count { it == "session" } >= 3 && refused.refusedForMs > 0 }
        assertTrue("the refusal is counted", refused.refusedForMs > 0)
        c.stop()
        waitFor { refused.refusedForMs == 0L }
        assertEquals("the series is reset after the connector stops", 0L, refused.refusedForMs)

        events.clear()
        val other = ServerFailures()
        val c2 = connector(other) { throw IOException("EPERM") }
        c2.start()
        waitFor { events.count { it == "session" } >= 3 }
        assertEquals("anything but ECONNREFUSED is not counted as a refusal", 0L, other.refusedForMs)
        c2.stop()
    }

    @Test
    fun bareEofKeepsReconnectingWithGrowingPauses() {
        // The "server" accepts and closes at once: connect+EOF without a session (h224). The counter grows,
        // reconnecting continues.
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        server.use {
            Thread {
                try {
                    while (true) server.accept().close()
                } catch (_: IOException) {
                }
            }.start()
            val c = connector {
                java.net.Socket().also { s -> s.connect(java.net.InetSocketAddress("127.0.0.1", server.localPort), 2000) }
            }
            c.start()
            waitFor { c.bareEofs >= 3 }
            c.stop()
            assertTrue(events.toString(), c.bareEofs >= 3)
            assertTrue(events.toString(), events.count { it == "session" } >= 3)
            assertTrue(logs.toString(), logs.none { it.contains("autostart") })
        }
    }
}
