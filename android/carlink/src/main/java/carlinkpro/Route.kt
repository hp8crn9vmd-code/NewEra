// SPDX-License-Identifier: GPL-3.0-or-later
package carlinkpro

import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import org.aionlink.iccoa.ExperimentalAuthWire
import org.aionlink.iccoa.ExperimentalNormalAuth
import org.aionlink.iccoa.PeerCheck
import org.aionlink.iccoa.UCarFrameReader
import org.aionlink.iccoa.UCarFrameWriter
import org.aionlink.projection.WfdSource

/** Where a connection is, so that the driver can be told what to look at when it ends. */
enum class Step { BLUETOOTH, NETWORK, PAIRING, PICTURE, RUNNING }

/** A connection that could not be made. [message] is for the log and names neither networks nor people. */
class RouteFailure(val end: End, message: String) : IOException(message)

/** Opens sockets on the network of the head unit. The phone has others, and its internet usually runs over one of them. */
interface Sockets {
    fun tcp(): Socket
    fun udp(): DatagramSocket

    /** For a network the phone uses for everything. */
    object Default : Sockets {
        override fun tcp() = Socket()
        override fun udp() = DatagramSocket(null)
    }
}

/** One way to one head unit, for one connection. */
open class Route(val peer: Inet4Address, val port: Int = 57209, private val sockets: Sockets = Sockets.Default) : AutoCloseable {
    init { require(port in 1..65535 && !peer.isAnyLocalAddress && !peer.isMulticastAddress) }
    private val unavailable = CompletableFuture<Unit>()
    private val closed = AtomicBoolean()
    internal var onRelease: () -> Unit = {}
    internal fun networkLost() { unavailable.complete(Unit) }

    /** Channels the phone offers besides those every head unit uses. The connection goes on without them. */
    internal open val optionalLanes: List<Int> get() = OPTIONAL_LANES

    internal open fun prepare(lost: (End) -> Unit) {
        unavailable.thenRun { if (!closed.get()) lost(End.LOST) }
    }
    internal open fun localPort(port: Int) = port
    internal open fun bound(port: Int, actual: Int) {}
    internal open fun authenticate(own: (Socket) -> Socket, grant: Grant, listen: (Inet4Address, ByteArray) -> Unit,
                                   sent: () -> Unit, note: (String) -> Unit): End? =
        AuthExchange({ own(sockets.tcp()) }, peer, port, grant, listen, sent, note).run()

    internal open fun configure(source: WfdSource) {
        source.tcpRoute = { port ->
            val socket = sockets.tcp()
            try {
                socket.tcpNoDelay = true
                socket.sendBufferSize = MEDIA_BUFFER
                socket.connect(InetSocketAddress(peer, port), MEDIA_CONNECT_MS)
                socket
            } catch (e: IOException) { socket.close(); throw e }
        }
    }

    internal open fun media(local: Inet4Address): DatagramSocket = sockets.udp().apply {
        sendBufferSize = MEDIA_BUFFER
        bind(InetSocketAddress(local, WfdSource.RTP_SERVER_PORT))
    }

    override fun close() { if (closed.compareAndSet(false, true)) onRelease() }

    internal companion object {
        /** FT listens on these too. What they carry is unknown. */
        val OPTIONAL_LANES = listOf(57249, 57259)
        private const val MEDIA_BUFFER = 512 * 1024
        private const val MEDIA_CONNECT_MS = 4_000
    }
}

/** What the head unit's answer means. Null: it goes on. */
internal fun refusal(result: Int?, quick: Boolean): End? = when (result ?: 0) {
    0 -> null
    2 -> End.APPROVAL_REQUIRED
    MODE_REFUSED -> End.INVALID
    else -> if (quick) End.PAIR_AGAIN_REQUIRED else End.REJECTED
}
internal const val MODE_REFUSED = 4

/** The pairing over TCP: one request, one answer, one confirmation. */
private class AuthExchange(
    private val dial: () -> Socket,
    private val peer: Inet4Address,
    private val port: Int,
    private val grant: Grant,
    private val listen: (Inet4Address, ByteArray) -> Unit,
    private val sent: () -> Unit,
    private val note: (String) -> Unit,
) {
    private val quick = grant.binding?.mode == Authorization.RESUME

    /** Null once the head unit has everything it needs. */
    fun run(): End? = try {
        // Some head units only know the plain way of showing a picture and refuse a longer list.
        if (once(grant.offer) == Outcome.OTHER_MODE && (grant.offer == CastOffer.NORMAL || once(CastOffer.NORMAL) == Outcome.OTHER_MODE))
            End.INVALID else end
    } catch (e: RouteFailure) { note("Pairing: ${e.message}"); e.end }
    catch (_: SocketTimeoutException) { note("Pairing: no answer in time"); End.TIMEOUT }
    catch (e: IOException) { note("Pairing: ${e.javaClass.simpleName}"); End.LOST }
    catch (_: IllegalArgumentException) { note("Pairing: unusable answer"); End.INVALID }

    private enum class Outcome { DONE, OTHER_MODE }
    private var end: End? = null

    private fun once(offer: CastOffer): Outcome = grant.auth(usb = false, offer).use { auth ->
        val socket = connect()
        socket.soTimeout = ANSWER_MS
        val response = try { ask(socket, auth) } catch (e: EOFException) {
            if (quick) throw RouteFailure(End.PAIR_AGAIN_REQUIRED, "the head unit hung up") else throw e
        }
        note("Pairing: result ${response.result ?: 0}, version ${response.version}, modes ${response.workModes}")
        if (response.result == MODE_REFUSED) { socket.close(); return Outcome.OTHER_MODE }
        end = refusal(response.result, quick) ?: confirm(socket, auth, response)
        Outcome.DONE
    }

    private fun confirm(socket: Socket, auth: ExperimentalNormalAuth, response: ExperimentalAuthWire.Response): End? {
        val check = auth.verify(response)
        if (check != PeerCheck.VERIFIED_PROOF_AND_SIGNATURE) {
            note("Pairing: $check")
            return if (quick) End.PAIR_AGAIN_REQUIRED else End.REJECTED
        }
        val local = socket.localAddress as? Inet4Address ?: return End.LOCAL_ERROR
        listen(local, auth.sessionKeyCopy()) // The head unit connects as soon as it has the confirmation.
        val sealed = auth.confirmCipher(local.hostAddress!!)
        val confirm = try { ExperimentalAuthWire.confirmFrame(sealed, FIRST + 1, now()) } finally { sealed.fill(0) }
        try { socket.getOutputStream().run { write(confirm); flush() } } finally { confirm.fill(0) }
        sent()
        return null // The head unit closes this connection when it no longer needs it.
    }

    /** The head unit may still be starting its side when the network is up already. */
    private fun connect(): Socket {
        val last = System.nanoTime() + CONNECT_MS * 1_000_000L
        while (true) {
            val socket = dial()
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(peer, port), CONNECT_MS)
                return socket
            } catch (e: IOException) {
                socket.close()
                if (e !is ConnectException && e !is NoRouteToHostException || System.nanoTime() >= last) throw e
                Thread.sleep(300)
            }
        }
    }

    private fun ask(socket: Socket, auth: ExperimentalNormalAuth): ExperimentalAuthWire.Response {
        val request = auth.request()
        val frame = try { ExperimentalAuthWire.requestFrame(request, FIRST, now()) }
            finally { request.proof.fill(0); request.nonce.fill(0); request.clientId.fill(0) }
        try { socket.getOutputStream().run { write(frame); flush() } } finally { frame.fill(0) }
        val reply = UCarFrameReader.read(socket.getInputStream(), UCarFrameReader.HEADER_BYTES + ExperimentalAuthWire.MAX_BODY)
            ?: throw EOFException()
        require(reply.header.category == UCarFrameWriter.CATEGORY_AUTH && reply.header.format == UCarFrameWriter.FORMAT_PB3)
        return ExperimentalAuthWire.response(reply.bodyCopy())
    }

    private fun now() = System.currentTimeMillis() / 1000
    private companion object {
        const val FIRST = ExperimentalAuthWire.FIRST_SEQUENCE
        const val CONNECT_MS = 8_000
        const val ANSWER_MS = 15_000
    }
}
