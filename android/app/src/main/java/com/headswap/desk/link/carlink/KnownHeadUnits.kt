package com.headswap.desk.link.carlink

import android.content.Context
import carlinkpro.wireless.WirelessTarget
import java.security.SecureRandom
import org.aionlink.iccoa.ClientInfo
import org.aionlink.iccoa.NetworkMode
import org.json.JSONArray
import org.json.JSONObject

/**
 * A CarLink head unit that NewEra has met without a cable. [id] names its record in the key store. A head unit may change its
 * Bluetooth address, as phones do, but not the [token] it announces; not every one announces a token.
 */
internal data class KnownHeadUnit(
    val id: String, val token: String?, val address: String, val name: String,
    /** The kind of Wi-Fi that worked. */
    val network: NetworkMode? = null,
    /** Both know each other: no PIN is needed. */
    val paired: Boolean = false,
)

/** The rules of the book, apart from where it is kept. The newest head unit comes first. */
internal object HeadUnitBook {
    const val MOST = 8

    fun find(units: List<KnownHeadUnit>, token: String?, address: String, name: String): KnownHeadUnit? {
        if (token != null) units.firstOrNull { it.token == token }?.let { return it }
        units.firstOrNull { it.address.equals(address, ignoreCase = true) }?.let { return it }
        // A name is weak evidence: two cars of one brand may share it. Two different tokens are two head units.
        val sameName = units.filter { name.isNotBlank() && it.name == name.trim() }
        return sameName.singleOrNull()?.takeIf { token == null || it.token == null }
    }

    fun put(units: List<KnownHeadUnit>, unit: KnownHeadUnit): List<KnownHeadUnit> =
        (listOf(unit) + units.filter { it.id != unit.id }).take(MOST)

    fun write(units: List<KnownHeadUnit>): String = JSONArray(units.map {
        JSONObject().put("id", it.id).put("token", it.token).put("address", it.address).put("name", it.name)
            .put("network", it.network?.name).put("paired", it.paired)
    }).toString()

    /** Whatever can't be read is a head unit that has to be paired again, and no reason to fail. */
    fun read(text: String?): List<KnownHeadUnit> = runCatching {
        val all = JSONArray(text ?: return emptyList())
        (0 until all.length()).mapNotNull { i ->
            val one = all.optJSONObject(i) ?: return@mapNotNull null
            val id = one.optString("id").ifEmpty { return@mapNotNull null }
            KnownHeadUnit(id, one.optString("token").ifEmpty { null }, one.optString("address"), one.optString("name"),
                NetworkMode.entries.firstOrNull { it.name == one.optString("network") }, one.optBoolean("paired"))
        }
    }.getOrDefault(emptyList())
}

/** What NewEra remembers for CarLink without a cable. Nothing of it is a secret: the keys are in Android Keystore. */
internal class KnownHeadUnits(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("carlink", Context.MODE_PRIVATE)

    val all: List<KnownHeadUnit> get() = HeadUnitBook.read(prefs.getString(UNITS, null))
    val anyPaired: Boolean get() = all.any { it.paired }

    fun find(target: WirelessTarget): KnownHeadUnit? = HeadUnitBook.find(all, target.token, target.address, target.name)

    /** The entry for a connection with [target], with what it announces now. It is kept only once it is saved. */
    fun entry(target: WirelessTarget): KnownHeadUnit {
        val known = find(target) ?: return KnownHeadUnit("wifi:" + hex(4), target.token, target.address, target.name)
        return known.copy(token = target.token ?: known.token, address = target.address, name = target.name.ifEmpty { known.name })
    }

    fun save(unit: KnownHeadUnit) = synchronized(lock) { prefs.edit().putString(UNITS, HeadUnitBook.write(HeadUnitBook.put(all, unit))).apply() }

    fun change(id: String, change: (KnownHeadUnit) -> KnownHeadUnit) = synchronized(lock) {
        val units = all
        if (units.any { it.id == id }) prefs.edit().putString(UNITS, HeadUnitBook.write(units.map { if (it.id == id) change(it) else it })).apply()
    }

    fun clear() = synchronized(lock) { prefs.edit().remove(UNITS).apply() }

    /**
     * The address NewEra names to a head unit with a network of its own. Android hides the real one from apps, and the head unit
     * only wants to recognise the phone by it: made up once, then always the same.
     */
    val inventedMac: String get() = synchronized(lock) {
        prefs.getString(MAC, null) ?: ClientInfo.inventedMac(SecureRandom()).also { prefs.edit().putString(MAC, it).apply() }
    }

    /** Head units that a cable has paired know NewEra under its first, common name. Every other phone gets one of its own. */
    val clientId: String get() = synchronized(lock) {
        prefs.getString(CLIENT, null) ?: (if (prefs.getBoolean("usb_paired", false)) FIRST_CLIENT else hex(3))
            .also { prefs.edit().putString(CLIENT, it).apply() }
    }

    private fun hex(bytes: Int) = ByteArray(bytes).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

    private companion object {
        val lock = Any()
        const val UNITS = "units"
        const val MAC = "mac"
        const val CLIENT = "client"
        const val FIRST_CLIENT = "newera"
    }
}
