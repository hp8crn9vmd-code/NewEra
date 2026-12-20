package com.headswap.desk.reserve

import android.content.Context
import android.content.Intent
import android.telecom.TelecomManager
import com.headswap.desk.desktop.DesktopAppCatalog
import com.headswap.desk.dex.DexPrefs
import com.headswap.desk.dex.DesktopModePolicy

internal object ReserveTierAccess {
    // Set before starting a display source, clear only after the transport ends.
    // Never tear down navigation or calls because the clock expires while driving.
    @Volatile private var drivePro: Boolean? = null
    fun isPro(context: Context): Boolean = ReserveTierPolicy.pro(runCatching {
        if (ReserveTestAds.PRODUCTION_ENABLED) LocalReserveStore(context).remainingSeconds()
        else ReserveTestStore(context).remaining()
    }.getOrDefault(0))
    fun drivingPro(context: Context): Boolean = drivePro ?: isPro(context)
    fun beginDrive(pro: Boolean) { drivePro = pro }
    fun endDrive() { drivePro = null }
    fun automatic(context: Context) = ReserveTierPolicy.automatic(isPro(context), DexPrefs(context).autoConnectUsb)
    fun profileBlock(context: Context, pro: Boolean = isPro(context)): String? =
        if (!pro && (DexPrefs(context).desktopMode != DesktopModePolicy.ANDROID_DESKTOP ||
            !DexPrefs(context).useDesktopService))
            "Basic mode supports Android Desktop. Choose Android Desktop to use Maps and Phone."
        else null

    fun basicApps(context: Context, entries: List<DesktopAppCatalog.Entry>): List<DesktopAppCatalog.Entry> {
        val pm = context.packageManager
        val dialer = runCatching { context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage }.getOrNull()
        val map = runCatching { pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MAPS),
            android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }.getOrNull()
        val canonical = entries.map { it.packageName }.distinct().mapNotNull { pkg ->
            runCatching { pm.getLaunchIntentForPackage(pkg)?.component?.className }.getOrNull()?.let { pkg to it }
        }.toMap()
        return ReserveTierPolicy.basicEntries(entries, dialer, map, canonical)
    }
}
