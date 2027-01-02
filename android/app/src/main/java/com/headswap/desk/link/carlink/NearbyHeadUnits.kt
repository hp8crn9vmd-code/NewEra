package com.headswap.desk.link.carlink

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import carlinkpro.wireless.CarSearch
import carlinkpro.wireless.WirelessTarget
import com.headswap.desk.AppLog

/** Head units found around, newest state only. The key is the address of this search; it is never shown. */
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
 * Looks for CarLink head units around. [quiet] is for the service, which waits with the screen off and only wants to hear of
 * head units. Bluetooth may be off or go off meanwhile: the search then begins again by itself. Main thread only. It connects
 * to nothing.
 */
internal class CarLinkSearch(context: Context, private val quiet: Boolean, private val heard: (WirelessTarget) -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var search: CarSearch? = null
    private var since = 0L
    var running = false
        private set

    private val round = Runnable { look() }

    fun start() {
        if (running || !allowed(app)) return
        running = true
        look()
    }

    fun stop() {
        if (!running) return
        running = false
        main.removeCallbacks(round)
        end()
    }

    private fun end() { search?.close(); search = null }

    private fun look() {
        if (!running) return
        val now = SystemClock.elapsedRealtime()
        // Android lets a search of half an hour fade away. Five starts within half a minute would be one too many.
        if (search != null && now - since >= FRESH_MS) end()
        if (search == null) {
            val next = CarSearch(app, { if (running) heard(it) }, { code ->
                AppLog.i("CARLINK search: Android ended it with $code", false)
                end()
            })
            try { if (next.start(quiet)) { search = next; since = now } }
            catch (e: RuntimeException) { AppLog.i("CARLINK search: ${e.javaClass.simpleName}", false) }
        }
        main.postDelayed(round, ROUND_MS)
    }

    companion object {
        private const val ROUND_MS = 20_000L
        private const val FRESH_MS = 10 * 60_000L

        fun allowed(context: Context) =
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
    }
}

/** What a page shows of the search while it is open, so that the person doesn't have to know what the car speaks. */
internal class NearbyHeadUnits(context: Context, private val changed: (List<WirelessTarget>) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val list = NearbyList<WirelessTarget>(KEEP_MS)
    private val search = CarLinkSearch(context, quiet = false) { target ->
        list.found(target.token ?: target.address, target, SystemClock.elapsedRealtime())
        changed(list.units)
    }
    private val tidy = object : Runnable {
        override fun run() {
            if (list.expire(SystemClock.elapsedRealtime())) changed(list.units)
            if (search.running) main.postDelayed(this, TIDY_MS)
        }
    }

    fun run(wanted: Boolean) { if (wanted) start() else stop() }

    fun start() {
        if (search.running) return
        search.start()
        if (search.running) main.postDelayed(tidy, TIDY_MS)
    }

    fun stop() {
        if (!search.running) return
        search.stop()
        main.removeCallbacks(tidy)
        list.clear()
    }

    companion object {
        private const val TIDY_MS = 5_000L
        private const val KEEP_MS = 45_000L

        fun name(target: WirelessTarget): String = shownName(target.name)
        internal fun shownName(reported: String): String = reported.trim().ifEmpty { "Head unit" }
    }
}
