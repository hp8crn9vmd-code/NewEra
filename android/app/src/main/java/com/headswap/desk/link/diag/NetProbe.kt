package com.headswap.desk.link.diag

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** What Android lets the app do in the local network, for the log. */
object NetProbe {
    /**
     * Whether ACCESS_LOCAL_NETWORK is granted (before Android 17 there is no such permission and LAN access is open).
     */
    fun localNetworkGranted(ctx: Context): String =
        if (Build.VERSION.SDK_INT < 37) "n/a(api ${Build.VERSION.SDK_INT})"
        else if (ctx.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED) "granted"
        else "denied"
}
