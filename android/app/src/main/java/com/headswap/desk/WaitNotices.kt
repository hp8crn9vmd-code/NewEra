package com.headswap.desk

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.headswap.desk.dex.DexSetupActivity

/** What NewEra tells while it waits for the car. Each notice has a place of its own, and a tap leads to where it is solved. */
internal enum class WaitNotice(
    /** Place of the notification. 1 belongs to the service itself. */
    val id: Int,
    val title: Int,
    val text: Int,
    val page: Page,
    /** Gone by itself after this time; 0 stays until it is solved. */
    val goneMs: Long = 0,
) {
    /** In automatic mode nobody came over Wi-Fi: the head unit may be in another network than the phone. */
    JOIN_WIFI(2, R.string.wl_hint_title, R.string.wl_hint_text, Page.WIFI),
    /** The car is connected over Bluetooth but does not open CarLife. */
    RENEW_BLUETOOTH(3, R.string.wl_bt_hint_title, R.string.wl_bt_hint_text, Page.BLUETOOTH),
    /** Wi-Fi Direct needs the Wi-Fi of the phone. */
    WIFI_OFF(4, R.string.wl_wifi_off_title, R.string.wl_wifi_off_text, Page.WIFI),
    /** The cable is out, and the car is awaited over the air. */
    CABLE_OUT(5, R.string.wl_usb_to_air_title, R.string.wl_usb_to_air_text, Page.NEWERA, goneMs = 60_000),
    /** The head unit finds the phone over Bluetooth. */
    BLUETOOTH_OFF(6, R.string.wl_bt_off_title, R.string.wl_bt_off_text, Page.BLUETOOTH);

    enum class Page { NEWERA, WIFI, BLUETOOTH }
}

internal class WaitNotices(private val context: Context, private val channel: String) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun show(notice: WaitNotice) {
        val page = when (notice.page) {
            WaitNotice.Page.NEWERA -> Intent(context, DexSetupActivity::class.java)
            WaitNotice.Page.WIFI -> Intent(Settings.Panel.ACTION_WIFI)
            WaitNotice.Page.BLUETOOTH -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val open = PendingIntent.getActivity(context, notice.id, page, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = context.getString(notice.text)
        manager.notify(notice.id, Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_headswap)
            .setLargeIcon(BrandArtwork.bitmap(context.resources))
            .setContentTitle(context.getString(notice.title))
            .setContentText(text)
            // One line of the shade holds half of what is said here. Opened, it shows all of it.
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .apply { if (notice.goneMs > 0) setTimeoutAfter(notice.goneMs) }
            .build())
    }

    fun cancel(notice: WaitNotice) = manager.cancel(notice.id)
}
