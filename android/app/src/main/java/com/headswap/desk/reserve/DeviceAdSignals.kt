package com.headswap.desk.reserve

import android.content.Context
import android.provider.Settings
import com.google.android.gms.ads.identifier.AdvertisingIdClient

/**
 * Phone-side signals that ad servers commonly use to refuse a request, shown only in the local
 * Ad diagnostics. Read-only: NewEra never changes, hides or fakes any of them, and never stores
 * or reports the advertising ID itself, only whether it is usable.
 */
internal object DeviceAdSignals {
    const val NOT_CHECKED = "Not checked yet · run a recharge or fill test"

    @Volatile private var advertisingId = NOT_CHECKED

    /** Only after the user allowed reward videos. getAdvertisingIdInfo blocks, so never on the main thread. */
    fun refreshAdvertisingId(context: Context) {
        val app = context.applicationContext
        Thread({
            advertisingId = try {
                val info = AdvertisingIdClient.getAdvertisingIdInfo(app)
                adIdState(info.id, info.isLimitAdTrackingEnabled)
            } catch (error: Exception) {
                when (error.javaClass.simpleName) {
                    "GooglePlayServicesNotAvailableException" -> "Google Play services not available"
                    "GooglePlayServicesRepairableException" -> "Google Play services need an update"
                    else -> "Unavailable · " + error.javaClass.simpleName
                }
            }
        }, "ad-id-state").apply { isDaemon = true }.start()
    }

    /** All-zero IDs are what Android returns after the user deleted the advertising ID. */
    internal fun adIdState(id: String?, limited: Boolean): String = when {
        id.isNullOrBlank() || id.all { it == '0' || it == '-' } -> "Deleted or blocked on this phone (all zeros)"
        limited -> "Limited (opted out of ad personalization)"
        else -> "Available"
    }

    fun report(context: Context): String = buildString {
        val resolver = context.contentResolver
        fun flag(name: String) = when (runCatching { Settings.Global.getInt(resolver, name, -1) }.getOrDefault(-1)) {
            1 -> "on"
            0 -> "off"
            else -> "unknown"
        }
        val installer = runCatching {
            context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
        }.getOrNull()
        append("\nAdvertising ID: ").append(advertisingId)
        append("\nDeveloper options: ").append(flag(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED))
        append("\nUSB debugging: ").append(flag(Settings.Global.ADB_ENABLED))
        append("\nWireless debugging: ").append(flag("adb_wifi_enabled"))
        append("\nInstalled by: ").append(installer ?: "unknown (installed from a file)")
    }
}
