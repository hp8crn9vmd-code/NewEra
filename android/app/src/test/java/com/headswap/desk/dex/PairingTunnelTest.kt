package com.headswap.desk.dex

import java.io.DataInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class PairingTunnelTest {
    private val loopback = InetAddress.getByName("127.0.0.1")

    @Test fun targetRefusalSurvivesTheClientSideClose() {
        val unusedPort = ServerSocket(0, 1, loopback).use { it.localPort }
        PairingTunnel("127.0.0.1", unusedPort, operationTimeoutMs = 2_000).use { tunnel ->
            Socket(loopback, tunnel.port).use { client ->
                client.soTimeout = 3_000
                // The app's TLS socket sees EOF or reset; diagnostics must retain ECONNREFUSED.
                try { assertEquals(-1, client.getInputStream().read()) } catch (_: IOException) { }
                val failure = tunnel.failure
                assertNotNull(failure)
                assertEquals(PairingTunnel.FailureKind.CONNECT, failure!!.kind)
                assertTrue(failure.error is ConnectException)
                assertEquals(DexAccessReason.REFUSED, DexAccessDiagnostics.classify(failure.error))
            }
        }
    }

    @Test fun hardDeadlineClosesAnUnresponsivePairingPeer() {
        ServerSocket(0, 1, loopback).use { target ->
            val executor = Executors.newSingleThreadExecutor()
            val accepted = CountDownLatch(1)
            val worker = executor.submit {
                target.accept().use { socket ->
                    socket.soTimeout = 3_000
                    accepted.countDown()
                    assertEquals(-1, socket.getInputStream().read())
                }
            }
            try {
                PairingTunnel("127.0.0.1", target.localPort, operationTimeoutMs = 300).use { tunnel ->
                    Socket(loopback, tunnel.port).use { client ->
                        client.soTimeout = 3_000
                        assertTrue(accepted.await(2, TimeUnit.SECONDS))
                        try { assertEquals(-1, client.getInputStream().read()) } catch (_: IOException) { }
                        assertEquals(PairingTunnel.FailureKind.TIMEOUT, tunnel.failure?.kind)
                        assertEquals(DexAccessReason.TIMEOUT, DexAccessDiagnostics.classify(tunnel.failure!!.error))
                    }
                }
                worker.get(3, TimeUnit.SECONDS)
            } finally {
                executor.shutdownNow()
            }
        }
    }

    @Test fun relaysFragmentedBinaryBytesBothWaysAndPreservesHalfClose() {
        val payload = ByteArray(513) { (it % 256).toByte() }
        val response = payload.reversedArray()
        ServerSocket(0, 1, loopback).use { target ->
            val executor = Executors.newSingleThreadExecutor()
            val worker = executor.submit {
                target.accept().use { socket ->
                    socket.soTimeout = 3_000
                    val received = ByteArray(payload.size)
                    DataInputStream(socket.getInputStream()).readFully(received)
                    assertArrayEquals(payload, received)
                    for (offset in response.indices step 7) {
                        socket.getOutputStream().write(response, offset, minOf(7, response.size - offset))
                        socket.getOutputStream().flush()
                    }
                    assertEquals(-1, socket.getInputStream().read())
                    socket.shutdownOutput()
                }
            }
            try {
                PairingTunnel("127.0.0.1", target.localPort, operationTimeoutMs = 5_000).use { tunnel ->
                    Socket(loopback, tunnel.port).use { client ->
                        client.soTimeout = 3_000
                        for (offset in payload.indices step 3) {
                            client.getOutputStream().write(payload, offset, minOf(3, payload.size - offset))
                            client.getOutputStream().flush()
                        }
                        client.shutdownOutput()
                        val received = ByteArray(response.size)
                        DataInputStream(client.getInputStream()).readFully(received)
                        assertArrayEquals(response, received)
                        assertEquals(-1, client.getInputStream().read())
                        worker.get(3, TimeUnit.SECONDS)
                        assertNull(tunnel.failure)
                    }
                }
            } finally {
                executor.shutdownNow()
            }
        }
    }

    /** Android answers before it reads the key, and the library leaves with the answer. The key has to arrive all the same. */
    @Test fun whatTheLibrarySentLastArrivesAlthoughItHasLeft() = theKeyArrives(300_000, unread = 0)

    /** An end with something unread is a reset. The key itself is 8 KB long and has left the library by then. */
    @Test fun aLibraryThatLeavesSomethingUnreadLosesNothing() = theKeyArrives(8_300, unread = 32)

    private fun theKeyArrives(length: Int, unread: Int) {
        val key = ByteArray(length) { (it % 251).toByte() }
        ServerSocket().use { target ->
            target.receiveBufferSize = 4_096 // Most of the key has to wait on the way while nobody reads it.
            target.bind(java.net.InetSocketAddress(loopback, 0), 1)
            val executor = Executors.newFixedThreadPool(2)
            val left = CountDownLatch(1)
            val android = executor.submit<ByteArray> {
                target.accept().use { socket ->
                    socket.soTimeout = 3_000
                    socket.getOutputStream().write(ByteArray(64) { 7 })
                    check(left.await(3, TimeUnit.SECONDS))
                    Thread.sleep(150)
                    socket.getInputStream().readBytes()
                }
            }
            try {
                PairingTunnel("127.0.0.1", target.localPort, operationTimeoutMs = 8_000).use { tunnel ->
                    Socket(loopback, tunnel.port).use { client ->
                        client.soTimeout = 3_000
                        client.sendBufferSize = key.size
                        client.getOutputStream().write(key)
                        DataInputStream(client.getInputStream()).readFully(ByteArray(64 - unread))
                    }
                    left.countDown()
                    assertTrue(tunnel.delivered(4_000))
                }
                assertArrayEquals(key, android.get(4, TimeUnit.SECONDS))
            } finally { executor.shutdownNow() }
        }
    }

    @Test fun anAndroidThatNeverEndsDoesNotHoldTheActivation() {
        ServerSocket(0, 1, loopback).use { target ->
            PairingTunnel("127.0.0.1", target.localPort, operationTimeoutMs = 5_000).use { tunnel ->
                Socket(loopback, tunnel.port).close()
                target.accept().use { assertFalse(tunnel.delivered(200)) }
            }
            val cancelled = PairingTunnel("127.0.0.1", target.localPort, operationTimeoutMs = 5_000)
            cancelled.close()
            assertFalse("a cancelled pairing ends the wait at once", cancelled.delivered(5_000))
        }
    }

    /** Android closes with the key in its hands and the library's goodbye unread: a reset, and the usual end of a good pairing. */
    @Test fun aResetFromAndroidIsItsEndAndNoFailure() {
        ServerSocket(0, 1, loopback).use { target ->
            PairingTunnel("127.0.0.1", target.localPort, operationTimeoutMs = 5_000).use { tunnel ->
                Socket(loopback, tunnel.port).use { client ->
                    val android = target.accept()
                    client.getOutputStream().write(ByteArray(8_300))
                    DataInputStream(android.getInputStream()).readFully(ByteArray(8_200))
                    android.close()
                }
                assertTrue(tunnel.delivered(3_000))
                assertNull(tunnel.failure)
            }
        }
    }
}
