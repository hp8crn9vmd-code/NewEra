package com.headswap.desk.link.car

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Handler
import android.os.Looper
import com.headswap.desk.link.diag.WLog
import java.net.Inet4Address

/** The state of the car network request (in the report as [label]). */
enum class CarNetState(val label: String) {
    IDLE("idle"),
    REQUESTING("requesting"),
    AVAILABLE("available"),
    UNAVAILABLE("unavailable"),
}

/**
 * The phone joins the car's Wi-Fi through WifiNetworkSpecifier: a local network without internet, the internet stays on
 * the main network (bindProcessToNetwork is not used). Callbacks arrive on the main thread. The request is held until
 * [release] is called (or the network is lost: then [state] resets to IDLE and the caller decides whether to ask
 * again). The first attempt is WPA2, on a refusal with a password one more with WPA3; without a password the network is
 * open.
 *
 * A phone that is already in the car's network stays in it: the network is held with an ordinary request. A specifier
 * would open a second connection with a new random MAC, and the head unit would list one more CarLife device
 * (HeadSwap ADR 0053). Android hides the name of the current network, so the car is recognised by its addresses.
 *
 * SSID and password do not reach WL, only the class name of an exception goes to the log. [onState] mirrors the
 * state for the report: only the service's instance writes it, the check from settings does not pass it.
 */
class CarNetwork(ctx: Context, private val onState: (CarNetState) -> Unit = {}) {
    private val app = ctx.applicationContext
    private val cm = app.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    var state: CarNetState = CarNetState.IDLE
        private set(v) {
            field = v
            onState(v)
        }

    /** The car network while [state] == AVAILABLE. */
    @Volatile var current: Network? = null
        private set

    /**
     * The car network interface (wlan0/wlan1): addresses for the beacon are picked by it. Known together with
     * [current].
     */
    @Volatile var ifaceName: String? = null
        private set

    private var watch: Watch? = null

    private enum class Sec(val label: String) { OPEN("open"), WPA2("wpa2"), WPA3("wpa3") }

    private class Params(
        val ssid: String,
        val pass: String,
        val timeoutMs: Long,
        val onAvailable: (Network) -> Unit,
        val onUnavailable: (String) -> Unit,
        val onLost: () -> Unit,
    )

    /**
     * Request the network. Already asking or got it - do nothing. [onAvailable] is called when both the network and the
     * interface name are known; [onUnavailable] - the network was not found, refused in the dialog or the request
     * failed (reason - a short code).
     */
    fun request(
        ssid: String,
        pass: String,
        timeoutMs: Long,
        onAvailable: (Network) -> Unit,
        onUnavailable: (String) -> Unit,
        onLost: () -> Unit,
    ) {
        if (state == CarNetState.REQUESTING || state == CarNetState.AVAILABLE) return
        logStaConcurrency()
        val p = Params(ssid, pass, timeoutMs, onAvailable, onUnavailable, onLost)
        val lan = rememberedLan(ssid)
        if (lan != null && alreadyJoined(lan)) hold(p, lan) else join(p)
    }

    /** The working security from [CarWifi], if we request the saved car network specifically. */
    private fun rememberedSec(ssid: String): String? = CarWifi(app).let { if (it.ssid == ssid) it.sec else null }

    /** Drop the request (and the network, if only it held it). Can be called any number of times. */
    fun release(why: String) {
        val c = watch
        watch = null
        if (c != null) {
            c.unregister()
            WLog.ev(NET, "car-release", "why" to why)
        }
        current = null
        ifaceName = null
        if (state != CarNetState.IDLE) state = CarNetState.IDLE
    }

    /** The network of the last connection to this car. */
    private fun rememberedLan(ssid: String): Lan? {
        val w = CarWifi(app)
        if (w.ssid != ssid || w.lanPrefix !in CarNetPolicy.LAN_PREFIXES) return null
        val addr = CarNetPolicy.ipv4(w.lanAddr) ?: return null
        return Lan(addr, w.lanPrefix, CarNetPolicy.ipv4(w.lanGateway))
    }

    /** The phone is in the car's network, or in a Wi-Fi network that has no address yet: worth [HOLD_MS] of waiting. */
    @Suppress("DEPRECATION") // One look at the present networks: there is no callback yet that could tell them.
    private fun alreadyJoined(lan: Lan): Boolean = try {
        cm.allNetworks.any { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@any false
            val lp = cm.getLinkProperties(network) ?: return@any false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && (isCarLan(caps, lp, lan) ||
                address(lp) == null && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
        }
    } catch (e: Exception) {
        WLog.ev(NET, "car-lan-fail", "err" to e.javaClass.simpleName)
        false
    }

    /**
     * Only a Wi-Fi network without proven internet can be the car's: a home router often uses the same 192.168.1.0/24 as
     * head units do. A saved network carries INTERNET even without internet, so the proof is VALIDATED.
     */
    private fun isCarLan(caps: NetworkCapabilities, lp: LinkProperties, lan: Lan): Boolean {
        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return false
        val here = lp.linkAddresses.any { a ->
            val ip = (a.address as? Inet4Address)?.hostAddress?.let(CarNetPolicy::ipv4) ?: return@any false
            CarNetPolicy.sameCarLan(ip, a.prefixLength, lan.addr, lan.prefix)
        }
        return here || lan.gateway != null && CarNetPolicy.ipv4(gateway(lp)) == lan.gateway
    }

    /** Holds the Wi-Fi network the phone is in already: no specifier, no demand for internet. */
    private fun hold(p: Params, lan: Lan) {
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val h = Hold(p, lan)
        watch = h
        state = CarNetState.REQUESTING
        WLog.ev(NET, "car-hold", "prefix" to lan.prefix, "timeoutMs" to HOLD_MS)
        try {
            cm.requestNetwork(req, h, handler, HOLD_MS)
            h.registered = true
        } catch (e: Exception) {
            watch = null
            WLog.ev(NET, "car-hold-fail", "err" to e.javaClass.simpleName)
            join(p)
            return
        }
        // Android's own timeout is over once a network matched, even if that network never gets an address.
        handler.postDelayed({ if (!h.ready) notHeld(h) }, HOLD_MS.toLong())
    }

    /** Another network than the car's, or no address in time: join the car the usual way. */
    private fun notHeld(h: Hold) {
        if (watch !== h) return
        h.unregister()
        watch = null
        WLog.ev(NET, "car-hold-miss")
        join(h.p)
    }

    private fun join(p: Params) {
        val first = CarSecPolicy.first(rememberedSec(p.ssid), p.pass.isNotEmpty())
        start(p, Sec.entries.first { it.label == first })
    }

    private fun start(p: Params, sec: Sec) {
        val req = try {
            val spec = WifiNetworkSpecifier.Builder().setSsid(p.ssid).apply {
                when (sec) {
                    Sec.OPEN -> {}
                    Sec.WPA2 -> setWpa2Passphrase(p.pass)
                    Sec.WPA3 -> setWpa3Passphrase(p.pass)
                }
            }.build()
            NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(spec)
                .build()
        } catch (e: Exception) {      // SSID length, short password: the message may contain the SSID, only the class goes to the log
            watch = null
            fail(p, sec, e.javaClass.simpleName)
            return
        }
        val c = Cb(p, sec)
        watch = c
        state = CarNetState.REQUESTING
        WLog.ev(NET, "car-request", "sec" to sec.label, "timeoutMs" to p.timeoutMs)
        try {
            cm.requestNetwork(req, c, handler, p.timeoutMs.toInt())
            c.registered = true
        } catch (e: Exception) {
            watch = null
            fail(p, sec, e.javaClass.simpleName)
        }
    }

    private fun fail(p: Params, sec: Sec, err: String) {
        WLog.ev(NET, "car-unavailable", "sec" to sec.label, "err" to err)
        state = CarNetState.UNAVAILABLE
        p.onUnavailable("error:$err")
    }

    /** One registered request: joining the car ([Cb]) or holding the network the phone is in ([Hold]). */
    private abstract inner class Watch(val p: Params) : ConnectivityManager.NetworkCallback() {
        var registered = false
        protected var net: Network? = null
        var ready = false
            protected set

        /** A callback of a previous attempt or an already dropped request. */
        protected fun stale() = watch !== this

        fun unregister() {
            if (!registered) return
            registered = false
            try {
                cm.unregisterNetworkCallback(this)
            } catch (_: IllegalArgumentException) {      // timeout: the system has already removed the registration
            }
        }

        protected fun lost() {
            unregister()
            watch = null
            current = null
            ifaceName = null
            state = CarNetState.IDLE
            WLog.ev(NET, "car-lost")
            p.onLost()
        }
    }

    private inner class Cb(p: Params, val sec: Sec) : Watch(p) {

        override fun onAvailable(network: Network) {
            if (!stale()) net = network
        }

        /** The interface name is taken from here: LinkProperties are not there yet in onAvailable. */
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            if (stale() || ready || network != net) return
            val name = linkProperties.interfaceName ?: return
            ready = true
            current = network
            ifaceName = name
            state = CarNetState.AVAILABLE
            CarWifi(app).let { if (it.ssid == p.ssid) it.rememberSec(sec.label) }
            rememberLan(p, linkProperties)
            WLog.ev(NET, "car-available", "iface" to name, "sec" to sec.label, "addr" to address(linkProperties))
            p.onAvailable(network)
        }

        override fun onUnavailable() {
            if (stale()) return
            unregister()
            WLog.ev(NET, "car-unavailable", "sec" to sec.label)
            if (CarSecPolicy.retryWpa3(rememberedSec(p.ssid), sec.label, p.pass.isNotEmpty())) {
                start(p, Sec.WPA3)      // the network may have been WPA3: one retry
                return
            }
            watch = null
            state = CarNetState.UNAVAILABLE
            p.onUnavailable(CarNetPolicy.NO_NETWORK)
        }

        override fun onLost(network: Network) {
            if (!stale() && network == net) lost()
        }
    }

    private inner class Hold(p: Params, val lan: Lan) : Watch(p) {
        override fun onAvailable(network: Network) {
            if (!stale()) net = network
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (!stale()) cm.getLinkProperties(network)?.let { accept(network, caps, it) }
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            if (!stale()) cm.getNetworkCapabilities(network)?.let { accept(network, it, linkProperties) }
        }

        private fun accept(network: Network, caps: NetworkCapabilities, lp: LinkProperties) {
            if (ready || network != net) return
            val name = lp.interfaceName ?: return
            val addr = address(lp) ?: return
            if (!isCarLan(caps, lp, lan)) {
                notHeld(this)
                return
            }
            ready = true
            current = network
            ifaceName = name
            state = CarNetState.AVAILABLE
            rememberLan(p, lp)
            WLog.ev(NET, "car-available", "iface" to name, "sec" to "saved", "addr" to addr, "held" to "lan")
            // Through the handler: Android may call from inside requestNetwork, and the service would ask again from here.
            handler.post { if (watch === this && current == network) p.onAvailable(network) }
        }

        override fun onUnavailable() {
            if (!stale()) notHeld(this)
        }

        override fun onLost(network: Network) {
            if (stale() || network != net) return
            if (ready) lost() else notHeld(this)
        }
    }

    private fun rememberLan(p: Params, lp: LinkProperties) {
        val car = CarWifi(app).takeIf { it.ssid == p.ssid } ?: return
        val own = lp.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return
        car.rememberLan(own.address.hostAddress.orEmpty(), own.prefixLength, gateway(lp))
    }

    private fun address(lp: LinkProperties): String? =
        lp.linkAddresses.firstOrNull { it.address is Inet4Address }?.address?.hostAddress

    private fun gateway(lp: LinkProperties): String? = lp.dhcpServerAddress?.hostAddress
        ?: lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress

    private fun logStaConcurrency() {
        if (staLogged) return
        staLogged = true
        val v = try {
            app.getSystemService(WifiManager::class.java).isStaConcurrencyForLocalOnlyConnectionsSupported.toString()
        } catch (e: Exception) {
            e.javaClass.simpleName
        }
        WLog.ev(NET, "sta-concurrency", "local" to v)
    }

    private class Lan(val addr: Int, val prefix: Int, val gateway: Int?)

    private companion object {
        const val NET = "net"
        /** How long the address of a network the phone is joining right now is waited for. */
        const val HOLD_MS = 4_000
        @Volatile var staLogged = false
    }
}
