package com.headswap.desk.link

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import java.util.Locale

/** Only the reported model and connection type identify a calibration, never a VIN, address or serial. */
class ReceiverAudioCalibration(context: Context, private val kind: String) {
    private val store = prefs(context)
    @Volatile private var key = ""
    init { identify(null, null) }
    fun identify(manufacturer: String?, model: String?) {
        fun clean(s: String?) = s.orEmpty().filterNot(Char::isISOControl).trim().take(64)
        val maker = clean(manufacturer); val name = clean(model)
        val route = if (kind == TransportCaps.TCP6.kind) "Wi-Fi" else "USB"
        val identity = listOf(route, maker, name).joinToString("\u0000").lowercase(Locale.ROOT)
        val id = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString("") { "%02x".format(it) }
        key = id
        // The name of a head unit is not shown: it may be that of another car.
        store.edit().putString("selected", id).putString("route", route).remove("name").apply()
    }
    /** What the person set: the sound later (above 0) or the picture of a video later (below 0). null = automatic. */
    fun own(): Int? = own(store, key)
    data class Selection(val key: String, val route: String, val ms: Int?)
    companion object {
        const val MAX_MS = 2000
        private fun prefs(c: Context) = c.getSharedPreferences("desktop_receiver_audio_v1", Context.MODE_PRIVATE)
        fun selected(c: Context): Selection? = prefs(c).let { p ->
            val key = p.getString("selected", null) ?: return null
            Selection(key, p.getString("route", "").orEmpty(), own(p, key))
        }
        private fun own(p: SharedPreferences, key: String): Int? =
            if (p.contains("delay.$key")) p.getInt("delay.$key", 0).coerceIn(-MAX_MS, MAX_MS) else null
        /** Every head unit is measured again instead of using what the person set. */
        fun restoreAutomatic(c: Context) = prefs(c).let { p ->
            p.edit().apply { p.all.keys.filter { it.startsWith("delay.") }.forEach(::remove) }.apply()
        }
        fun set(c: Context, target: Selection, value: Int?) {
            require(value == null || value in -MAX_MS..MAX_MS)
            prefs(c).edit().apply { if (value == null) remove("delay.${target.key}") else putInt("delay.${target.key}", value) }.apply()
        }
    }
}
