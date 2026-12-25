package com.headswap.desk.link.car

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.headswap.desk.link.diag.WLog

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
 * open. SSID and password do not reach WL, only the class name of an exception goes to the log. [onState] mirrors the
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

    private var cb: Cb? = null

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
        val first = CarSecPolicy.first(rememberedSec(ssid), pass.isNotEmpty())
        start(Params(ssid, pass, timeoutMs, onAvailable, onUnavailable, onLost), Sec.entries.first { it.label == first })
    }

    /** The working security from [CarWifi], if we request the saved car network specifically. */
    private fun rememberedSec(ssid: String): String? = CarWifi(app).let { if (it.ssid == ssid) it.sec else null }

    /** Drop the request (and the network, if only it held it). Can be called any number of times. */
    fun release(why: String) {
        val c = cb
        cb = null
        if (c != null) {
            c.unregister()
            WLog.ev(NET, "car-release", "why" to why)
        }
        current = null
        ifaceName = null
        if (state != CarNetState.IDLE) state = CarNetState.IDLE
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
            cb = null
            fail(p, sec, e.javaClass.simpleName)
            return
        }
        val c = Cb(p, sec)
        cb = c
        state = CarNetState.REQUESTING
        WLog.ev(NET, "car-request", "sec" to sec.label, "timeoutMs" to p.timeoutMs)
        try {
            cm.requestNetwork(req, c, handler, p.timeoutMs.toInt())
            c.registered = true
        } catch (e: Exception) {
            cb = null
            fail(p, sec, e.javaClass.simpleName)
        }
    }

    private fun fail(p: Params, sec: Sec, err: String) {
        WLog.ev(NET, "car-unavailable", "sec" to sec.label, "err" to err)
        state = CarNetState.UNAVAILABLE
        p.onUnavailable("error:$err")
    }

    private inner class Cb(val p: Params, val sec: Sec) : ConnectivityManager.NetworkCallback() {
        var registered = false
        private var net: Network? = null
        private var ready = false

        /** A callback of a previous attempt or an already dropped request. */
        private fun stale() = cb !== this

        fun unregister() {
            if (!registered) return
            registered = false
            try {
                cm.unregisterNetworkCallback(this)
            } catch (_: IllegalArgumentException) {      // timeout: the system has already removed the registration
            }
        }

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
            WLog.ev(NET, "car-available", "iface" to name, "sec" to sec.label,
                "addr" to linkProperties.linkAddresses.firstOrNull { it.address is java.net.Inet4Address }?.address?.hostAddress)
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
            cb = null
            state = CarNetState.UNAVAILABLE
            p.onUnavailable("no-network")
        }

        override fun onLost(network: Network) {
            if (stale() || network != net) return
            unregister()
            cb = null
            current = null
            ifaceName = null
            state = CarNetState.IDLE
            WLog.ev(NET, "car-lost")
            p.onLost()
        }
    }

    private fun logStaConcurrency() {
        if (staLogged) return
        staLogged = true
        val v = if (Build.VERSION.SDK_INT >= 31) {
            try {
                app.getSystemService(WifiManager::class.java).isStaConcurrencyForLocalOnlyConnectionsSupported.toString()
            } catch (e: Exception) {
                e.javaClass.simpleName
            }
        } else "n/a"
        WLog.ev(NET, "sta-concurrency", "local" to v)
    }

    private companion object {
        const val NET = "net"
        @Volatile var staLogged = false
    }
}
