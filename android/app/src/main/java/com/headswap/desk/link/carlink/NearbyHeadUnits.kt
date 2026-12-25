package com.headswap.desk.link.carlink

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import carlinkpro.sdk.AutoDiscovery
import carlinkpro.sdk.DiscoveryListener
import carlinkpro.sdk.WirelessTarget
import com.headswap.desk.AppLog

/** Head units found around, newest state only. The key is the address of this search; it is never shown or stored. */
internal class NearbyList<T : Any>(private val keepMs: Long) {
    private class Seen<T>(val unit: T, val at: Long)
    private val seen = LinkedHashMap<String, Seen<T>>()
    val units: List<T> get() = seen.values.map { it.unit }

    fun found(key: String, unit: T, now: Long) { seen[key] = Seen(unit, now) }
    /** True if something left. */
    fun expire(now: Long): Boolean = seen.values.removeAll { now - it.at > keepMs }
    fun clear() = seen.clear()
}

/**
 * Looks for CarLink head units around while a screen needs them, so that the user doesn't have to know what the car
 * speaks. Main thread only. It connects to nothing.
 */
internal class NearbyHeadUnits(context: Context, private val changed: (List<WirelessTarget>) -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val list = NearbyList<WirelessTarget>(KEEP_MS)
    private var search: AutoDiscovery? = null
    var running = false
        private set

    private val round = Runnable { begin() }

    fun run(wanted: Boolean) { if (wanted) start() else stop() }

    fun start() {
        if (running || app.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) return
        running = true
        begin()
    }

    fun stop() {
        if (!running) return
        running = false
        main.removeCallbacks(round)
        search?.close()
        search = null
        list.clear()
    }

    /** One library search lasts 15 seconds. Android allows five starts in half a minute. */
    private fun begin() {
        search?.close()
        if (list.expire(SystemClock.elapsedRealtime())) changed(list.units)
        if (!running) return // the screen may have stopped the search in between
        val next = AutoDiscovery(app, object : DiscoveryListener {
            override fun onWireless(target: WirelessTarget) {
                if (!running) return
                list.found(target.device.address, target, SystemClock.elapsedRealtime())
                changed(list.units)
            }
        })
        search = next
        try { next.start(wireless = true) }
        catch (e: RuntimeException) { AppLog.i("CARLINK search: ${e.javaClass.simpleName}", false) }
        main.postDelayed(round, ROUND_MS)
    }

    companion object {
        private const val ROUND_MS = 20_000L
        private const val KEEP_MS = 45_000L

        /** CarLinkPro reports a unit without a name under a Spanish placeholder. */
        fun name(target: WirelessTarget): String = shownName(target.name)
        internal fun shownName(reported: String): String =
            reported.trim().takeUnless { it.isEmpty() || it == "Sin nombre" } ?: "Head unit"
    }
}
