package com.headswap.desk

import android.content.Context

/**
 * The settings a person changed, in the log at the start of a connection: a report about a picture or a sound says little
 * without them (HeadSwap's h1806). Only the settings of the car screen, by name of the store. Whatever tells about the
 * network, a key or the apps of the person stays out.
 */
internal object SettingsSummary {
    private val STORES = listOf("aa", "headswap_dex")
    private val PRIVATE = Regex("(?i)pass|ssid|token|nonce|secret|psk|key|host|port|paired|app|lastHu")
    private const val VALUE_MAX = 80

    fun log(context: Context) = AppLog.i(line(STORES.associateWith {
        context.getSharedPreferences(it, Context.MODE_PRIVATE).all
    }), false)

    fun line(stores: Map<String, Map<String, *>>): String = "SETTINGS changed: " + stores.values
        .flatMap { it.entries }.filterNot { PRIVATE.containsMatchIn(it.key) }.sortedBy { it.key }
        .joinToString(", ") { (name, value) -> "$name=" + value.toString().replace('\n', ' ').take(VALUE_MAX) }
        .ifEmpty { "none" }
}
