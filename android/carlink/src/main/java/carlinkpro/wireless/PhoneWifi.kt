// SPDX-License-Identifier: GPL-3.0-or-later
package carlinkpro.wireless

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.MacAddress
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Looper
import android.os.SystemClock
import carlinkpro.End
import carlinkpro.Route
import carlinkpro.RouteFailure
import carlinkpro.Sockets
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.aionlink.iccoa.ClientInfo
import org.aionlink.iccoa.NetworkMode
import org.aionlink.iccoa.ServerInfo
import org.aionlink.iccoa.validUnicastMac

/**
 * Joins the network a head unit offers, through Android's public interfaces. It never changes the phone's Wi-Fi settings,
 * and a Wi-Fi Direct group that isn't its own stays untouched. The phone keeps its internet over the other connection.
 */
@SuppressLint("MissingPermission") // The app asks for the permissions before it starts a connection.
internal class PhoneWifi(private val context: Context, private val note: (String) -> Unit) : CarWifi {
    private sealed interface Signal {
        data object Group : Signal
        data object Accepted : Signal
        data class Failed(val reason: Int) : Signal
        class Ready(val network: Network) : Signal
        data object Refused : Signal
        class Lost(val network: Network) : Signal
    }

    private val wifi = context.getSystemService(WifiManager::class.java)
    private val direct = context.getSystemService(WifiP2pManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val signals = Signals<Signal>()
    private val cleanup = ArrayDeque<() -> Unit>()
    private var closed = false // guarded by cleanup
    private var channelToDirect: WifiP2pManager.Channel? = null

    override val supports5Ghz: Boolean get() = wifi.is5GHzBandSupported
    @Suppress("DEPRECATION") // The replacement needs a registered callback for one number.
    override val channel: Int get() = ClientInfo.channel(wifi.connectionInfo?.frequency ?: 0)

    private fun later(undo: () -> Unit) {
        synchronized(cleanup) { if (!closed) { cleanup.addFirst(undo); return } }
        undo()
        throw RouteFailure(End.CANCELLED, "ended")
    }

    private fun undo() {
        val all = synchronized(cleanup) { cleanup.toList().also { cleanup.clear() } }
        all.forEach { runCatching(it) }
    }

    override fun close() {
        synchronized(cleanup) { closed = true }
        signals.close()
        undo()
        channelToDirect?.close()
        channelToDirect = null
    }

    override fun join(server: ServerInfo): Route {
        if (!wifi.isWifiEnabled) throw RouteFailure(End.LOST, "Wi-Fi is off")
        signals.clear()
        val begun = SystemClock.elapsedRealtime()
        try {
            val route = if (server.mode == NetworkMode.P2P) joinGroup(server) else joinNetwork(server)
            note("${server.mode}: joined after ${SystemClock.elapsedRealtime() - begun} ms")
            return route
        } catch (e: RouteFailure) {
            undo()
            throw e
        } catch (_: SecurityException) {
            undo()
            throw RouteFailure(End.DENIED, "no permission for Wi-Fi")
        } catch (e: RuntimeException) { // Android checks the head unit's data itself, and may say so with its contents.
            undo()
            throw RouteFailure(End.INVALID, "Android didn't take the network data (${e.javaClass.simpleName})")
        }
    }

    // ---------------- the head unit's own network ----------------

    private fun joinNetwork(server: ServerInfo): Route {
        val specifier = WifiNetworkSpecifier.Builder().setSsid(server.ssid).setWpa2Passphrase(server.passphrase)
            .apply { server.mac?.let { setBssid(MacAddress.fromString(it)) } }.build()
        // Without the internet capability only this connection uses the network; the rest of the phone keeps its own.
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(specifier).build()
        val lost = CompletableFuture<Network>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = signals.send(Signal.Ready(network))
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) = signals.send(Signal.Ready(network))
            override fun onUnavailable() = signals.send(Signal.Refused)
            override fun onLost(network: Network) { lost.complete(network); signals.send(Signal.Lost(network)) }
        }
        connectivity.requestNetwork(request, callback, NETWORK_MS.toInt())
        later { connectivity.unregisterNetworkCallback(callback) }
        val end = SystemClock.elapsedRealtime() + NETWORK_MS + 5_000
        var network: Network? = null
        while (true) {
            val left = end - SystemClock.elapsedRealtime()
            when (val signal = signals.await(minOf(left, GATEWAY_RETRY_MS))) {
                is Signal.Ready -> network = signal.network
                is Signal.Refused -> throw RouteFailure(End.TIMEOUT, "Android didn't join the network, or the request was declined")
                is Signal.Lost -> throw RouteFailure(End.LOST, "the network went away")
                else -> if (left <= 0) throw RouteFailure(End.TIMEOUT,
                    if (network == null) "no network" else "the network has no address for the head unit")
            }
            val joined = network ?: continue
            val peer = peerIn(joined) ?: continue
            val route = Route(peer, sockets = object : Sockets {
                override fun tcp(): Socket = joined.socketFactory.createSocket()
                override fun udp() = DatagramSocket(null).also(joined::bindSocket)
            })
            lost.thenAccept { if (it == joined) route.networkLost() }
            return route
        }
    }

    private fun peerIn(network: Network): Inet4Address? {
        val properties = connectivity.getLinkProperties(network) ?: return null
        val link = properties.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
        properties.routes.firstNotNullOfOrNull { it.gateway as? Inet4Address }?.takeIf { !it.isAnyLocalAddress }?.let {
            note("ACCESS_POINT: gateway from the routes")
            return it
        }
        @Suppress("DEPRECATION") // Nothing else names the gateway of a network without internet.
        val dhcp = wifi.dhcpInfo ?: return null
        return Addresses.gateway(link.address as Inet4Address, link.prefixLength, dhcp.ipAddress, dhcp.gateway)
            ?.also { note("ACCESS_POINT: gateway from DHCP") }
    }

    // ---------------- Wi-Fi Direct ----------------

    private fun <T> ask(question: (CompletableFuture<T?>) -> Unit): T? {
        val answer = CompletableFuture<T?>()
        question(answer)
        return try { answer.get(ANSWER_MS, TimeUnit.MILLISECONDS) } catch (_: TimeoutException) { null }
    }

    override fun directAddress(): String? = try { findDirectAddress() } catch (_: SecurityException) { null }

    private fun findDirectAddress(): String? {
        if (direct == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT) || !wifi.isWifiEnabled) return null
        val channel = channelToDirect ?: direct.initialize(context, Looper.getMainLooper(), null)?.also { channelToDirect = it } ?: return null
        // A group that exists already belongs to someone else: a television, a printer, another car app.
        if (ask<WifiP2pGroup> { direct.requestGroupInfo(channel, it::complete) } != null) { note("P2P: a group exists already"); return null }
        val address = ask<String> { answer -> direct.requestDeviceInfo(channel) { answer.complete(it?.deviceAddress) } } ?: return null
        return address.takeIf { validUnicastMac(it) || it == ClientInfo.HIDDEN_MAC }
    }

    private fun joinGroup(server: ServerInfo): Route {
        val channel = channelToDirect ?: throw RouteFailure(End.LOST, "Wi-Fi Direct is not available")
        val watcher = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = signals.send(Signal.Group)
        }
        context.registerReceiver(watcher, IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION), Context.RECEIVER_NOT_EXPORTED)
        later { context.unregisterReceiver(watcher) }
        val config = WifiP2pConfig.Builder().setNetworkName(server.ssid).setPassphrase(server.passphrase)
            .apply { server.mac?.let { setDeviceAddress(MacAddress.fromString(it)) } }
            .setGroupOperatingFrequency(server.frequency).enablePersistentMode(false).build()
        fun connect() = direct.connect(channel, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = signals.send(Signal.Accepted)
            override fun onFailure(reason: Int) = signals.send(Signal.Failed(reason))
        })
        connect()
        later { direct.cancelConnect(channel, null) }
        val end = SystemClock.elapsedRealtime() + GROUP_MS
        var tries = 1
        while (true) {
            val left = end - SystemClock.elapsedRealtime()
            when (val signal = signals.await(minOf(left, GATEWAY_RETRY_MS))) {
                is Signal.Failed -> {
                    if (signal.reason != WifiP2pManager.BUSY || tries++ >= 3) throw RouteFailure(End.LOST, "Wi-Fi Direct failed with ${signal.reason}")
                    SystemClock.sleep(BUSY_MS)
                    connect()
                    continue
                }
                null -> if (left <= 0) throw RouteFailure(End.TIMEOUT, "no Wi-Fi Direct group within ${GROUP_MS / 1000} s")
                else -> Unit
            }
            return groupRoute(channel, server) ?: continue
        }
    }

    private fun groupRoute(channel: WifiP2pManager.Channel, server: ServerInfo): Route? {
        val info = ask<WifiP2pInfo> { direct!!.requestConnectionInfo(channel, it::complete) }?.takeIf { it.groupFormed } ?: return null
        val group = ask<WifiP2pGroup> { direct!!.requestGroupInfo(channel, it::complete) } ?: return null
        if (group.networkName != server.ssid) throw RouteFailure(End.LOST, "another Wi-Fi Direct group is active")
        later { direct!!.removeGroup(channel, null) }
        if (info.isGroupOwner) throw RouteFailure(End.INVALID, "the phone became the owner of the group")
        val peer = info.groupOwnerAddress as? Inet4Address ?: return null
        val name = group.`interface` ?: return null
        @Suppress("DEPRECATION") // The group is no network Android would report to a callback on every phone.
        val network = connectivity.allNetworks.firstOrNull { connectivity.getLinkProperties(it)?.interfaceName == name }
        val source = if (network != null) null else Addresses.source(peer, NetworkInterface.getByName(name)?.interfaceAddresses.orEmpty()
            .mapNotNull { entry -> entry.address?.let { it to entry.networkPrefixLength.toInt() } }) ?: return null // not there yet
        note("P2P: reached through ${if (network != null) "its network" else "the phone's address in the group"}")
        val route = Route(peer, sockets = object : Sockets {
            override fun tcp(): Socket = network?.socketFactory?.createSocket() ?: Socket().apply { bind(InetSocketAddress(source, 0)) }
            override fun udp() = DatagramSocket(null).also { network?.bindSocket(it) }
        })
        watchGroup(channel, route)
        return route
    }

    private fun watchGroup(channel: WifiP2pManager.Channel, route: Route) {
        val watcher = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                direct!!.requestConnectionInfo(channel) { if (it?.groupFormed != true) route.networkLost() }
            }
        }
        context.registerReceiver(watcher, IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION), Context.RECEIVER_NOT_EXPORTED)
        later { context.unregisterReceiver(watcher) }
    }

    private companion object {
        const val NETWORK_MS = 60_000L // The driver may have to confirm the network in Android's dialog.
        const val GROUP_MS = 30_000L
        const val GATEWAY_RETRY_MS = 1_000L
        const val ANSWER_MS = 5_000L
        const val BUSY_MS = 2_000L
    }
}
