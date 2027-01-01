package com.headswap.desk.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import com.headswap.desk.desktop.DesktopAppCatalog
import com.newera.launcher.apps.EnglishLabels

/** Which phone app the car opens, and what NewEra's own one needs for it. */
internal object PhoneChoice {
    /** To see a call, to start one and to answer. */
    val calls = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS)
    /** Names and recent calls, and the Edit button that deletes calls. */
    val lists = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG)

    fun allowed(context: Context, permissions: Array<String>) = permissions.count { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun ownPackage(context: Context): String? = context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage

    /** The name of the phone app that Android uses. null if it cannot be opened like an app. */
    fun ownApp(context: Context): String? = ownEntry(context)?.label

    /** The phone app that Android uses, asked now. The list of apps on the car screen may be older than it. */
    fun ownEntry(context: Context): DesktopAppCatalog.Entry? = runCatching {
        val name = ownPackage(context) ?: return null
        val open = context.packageManager.getLaunchIntentForPackage(name)?.component ?: return null
        val info = context.packageManager.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER).setPackage(name), 0).firstOrNull { it.activityInfo.name == open.className } ?: return null
        DesktopAppCatalog.Entry(name, open.className, EnglishLabels(context).of(info))
    }.getOrNull()
}
