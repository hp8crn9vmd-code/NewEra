package com.headswap.desk.dex

import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** One opaque TLS connection; no TLS interception and no preliminary pairing-port probe. */
internal class PairingTunnel(
    targetHost: String,
    targetPort: Int,
    private val connectTimeoutMs: Int = 3_000,
    private val operationTimeoutMs: Long = 25_000,
    private val onConnected: () -> Unit = {},
) : Closeable {
    enum class FailureKind { CONNECT, TIMEOUT, RELAY }
    data class Failure(val kind: FailureKind, val error: Exception)
    private val firstFailure = AtomicReference<Failure?>(null)
    val failure: Failure? get() = firstFailure.get()
    private val server = listener(connectTimeoutMs, operationTimeoutMs)
    val port: Int = server.localPort
    private val timeout = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "dex-pair-deadline").apply { isDaemon = true } }
    @Volatile private var incoming: Socket? = null
    @Volatile private var outgoing: Socket? = null
    private val closed = AtomicBoolean(false)
    /** Android has ended its side, or nothing can be delivered any more. */
    private val ended = CountDownLatch(1)

    init {
        timeout.schedule({
            record(FailureKind.TIMEOUT, SocketTimeoutException("Pairing deadline"))
            close()
        }, operationTimeoutMs, TimeUnit.MILLISECONDS)
        Thread({
            try {
                val a = server.accept()
                incoming = a
                if (closed.get()) { a.close(); return@Thread }
                server.close() // Accept exactly one connection, including on failure.
                val b = Socket()
                outgoing = b
                if (closed.get()) { b.close(); return@Thread }
                try {
                    b.connect(InetSocketAddress(targetHost, targetPort), connectTimeoutMs)
                } catch (e: Exception) {
                    record(FailureKind.CONNECT, e)
                    close()
                    return@Thread
                }
                a.tcpNoDelay = true
                b.tcpNoDelay = true
                a.soTimeout = operationTimeoutMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                b.soTimeout = a.soTimeout
                onConnected()
                Thread({ answer(b, a) }, "dex-pair-response").apply { isDaemon = true }.start()
                request(a, b)
            } catch (e: Exception) {
                record(FailureKind.RELAY, e)
                close()
            }
        }, "dex-pair-request").apply { isDaemon = true }.start()
    }

    private fun record(kind: FailureKind, error: Exception) {
        if (!closed.get()) firstFailure.compareAndSet(null, Failure(kind, error))
    }

    /**
     * To be called when the library is done, before [close]. It ends its side as soon as it has read Android's answer, but
     * Android answers before it has read the last thing that was sent to it: the public key. On a busy phone that key was
     * still on its way here, and closing lost it. The code then looked accepted, and the phone had stored no pairing.
     * Waits until Android has read everything and ends its side. False if it did not do so in time.
     */
    fun delivered(timeoutMs: Long = 5_000): Boolean = ended.await(timeoutMs, TimeUnit.MILLISECONDS) && !closed.get()

    private fun request(library: Socket, android: Socket) = guarded {
        val input = library.getInputStream(); val output = android.getOutputStream(); val buffer = ByteArray(16 * 1024)
        while (true) {
            // The library may leave something unread, and its end is a reset then. What it sent before still counts.
            val size = try { input.read(buffer) } catch (e: SocketTimeoutException) { throw e } catch (_: IOException) { -1 }
            if (size < 0) break
            // Android ends its side as soon as it has the key, often with a reset. Why it did so is for the library to say.
            try { output.write(buffer, 0, size) } catch (_: IOException) { break }
        }
        runCatching { android.shutdownOutput() }
    }

    private fun answer(android: Socket, library: Socket) = guarded {
        val input = android.getInputStream(); val output = library.getOutputStream(); val buffer = ByteArray(16 * 1024)
        var listens = true
        while (true) {
            val size = try { input.read(buffer) } catch (e: SocketTimeoutException) { throw e } catch (_: IOException) { -1 }
            if (size < 0) break
            // Without a listener as well: Android has to be heard to its end, or the key on the way to it is lost.
            if (listens) try { output.write(buffer, 0, size) } catch (_: IOException) { listens = false }
        }
        ended.countDown()
        if (listens) runCatching { library.shutdownOutput() }
    }

    private fun guarded(relay: () -> Unit) {
        try { relay() } catch (e: Exception) {
            record(if (e is SocketTimeoutException) FailureKind.TIMEOUT else FailureKind.RELAY, e)
            close()
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { server.close() }
        runCatching { incoming?.close() }
        runCatching { outgoing?.close() }
        ended.countDown()
        timeout.shutdownNow()
    }

    private companion object {
        fun listener(connectTimeoutMs: Int, operationTimeoutMs: Long): ServerSocket {
            require(connectTimeoutMs > 0 && operationTimeoutMs > 0)
            return ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        }
    }
}
