package com.headswap.desk.dex

import com.headswap.desk.AppLog
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Some phones (e.g. Xiaomi HyperOS) never announce "_adb-tls-connect" over mDNS, although pairing is
 * announced. adbd's wireless port is an ephemeral port on all interfaces, so the phone itself can find it
 * on loopback: open ports are probed with an ADB CNXN and only a port that answers like adbd is used.
 * Nothing leaves the phone.
 */
internal object AdbLoopbackPortScan {
    private const val HOST = "127.0.0.1"
    private val RANGE = 30_000..65_535
    private const val CNXN = 0x4e584e43
    private const val STLS = 0x534c5453
    private const val AUTH = 0x48545541

    fun find(shouldContinue: () -> Boolean): DexEndpoint? {
        val started = System.nanoTime()
        val pool = Executors.newFixedThreadPool(32) { r -> Thread(r, "newera-adb-port-scan").apply { isDaemon = true } }
        try {
            val chunks = RANGE.chunked(1_100)
            val open = pool.invokeAll(chunks.map { chunk ->
                Callable { chunk.filter { port -> shouldContinue() && listening(port) } }
            }).flatMap { runCatching { it.get() }.getOrDefault(emptyList()) }
            val port = open.firstOrNull { shouldContinue() && speaksAdb(it) }
            AppLog.i("PHONE loopback debugging port scan: open=${open.size} found=${port != null} ms=${(System.nanoTime() - started) / 1_000_000}", false)
            return port?.let { DexEndpoint(HOST, it) }
        } finally { pool.shutdownNow(); pool.awaitTermination(1, TimeUnit.SECONDS) }
    }

    private fun listening(port: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(HOST, port), 120); true }
    }.getOrDefault(false)

    /** adbd answers a CNXN with STLS (TLS required), AUTH or CNXN. */
    internal fun speaksAdb(port: Int): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(HOST, port), 300)
            socket.soTimeout = 800
            socket.getOutputStream().apply { write(cnxnPacket()); flush() }
            val header = ByteArray(24)
            DataInputStream(socket.getInputStream()).readFully(header)
            AdbLoopbackPortPolicy.isAdbReply(header)
        }
    }.getOrDefault(false)

    private fun cnxnPacket(): ByteArray {
        val payload = "host::\u0000".toByteArray()
        return ByteBuffer.allocate(24 + payload.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(CNXN); putInt(0x01000001); putInt(256 * 1024); putInt(payload.size)
            putInt(payload.sumOf { it.toInt() and 0xff }); putInt(CNXN.inv()); put(payload)
        }.array()
    }

    internal object AdbLoopbackPortPolicy {
        fun isAdbReply(header: ByteArray): Boolean {
            if (header.size < 24) return false
            val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val command = buffer.getInt(0)
            val magic = buffer.getInt(20)
            return command in setOf(STLS, AUTH, CNXN) && magic == command.inv()
        }
    }
}
