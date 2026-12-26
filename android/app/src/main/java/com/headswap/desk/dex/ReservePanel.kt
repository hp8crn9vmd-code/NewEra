package com.headswap.desk.dex

import android.app.AlertDialog
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.headswap.desk.DriveReserve
import com.headswap.desk.ReservePolicy
import com.headswap.desk.VideoReceipt
import com.unity3d.mediation.*
import com.unity3d.mediation.banner.*
import com.unity3d.mediation.rewarded.*
import java.util.Locale

// Process-wide SDK state. Never retain a phone Activity in a full-screen ad listener.
private object PhoneAds {
    private const val TAG = "DriveReserve"
    const val BANNER = "pjfh9aldwym6pvrt"
    private const val REWARDED = "iepszj5a0kz9t9n2"
    private var loading = false
    private var initializing = false
    var ready = false
        private set
    var problem: String? = null
        private set
    private var ad: LevelPlayRewardedAd? = null

    private fun fail(stage: String, reason: Any) {
        Log.w(TAG, "$stage: $reason")
        problem = "Video unavailable. Check your connection or retry later."
        loading = false
        initializing = false
        ad = null
    }

    @Suppress("DEPRECATION")
    fun prepare(context: Context, video: Boolean) {
        val app = context.applicationContext
        if (initializing || loading || DriveReserve.showing || problem != null) return
        if (!ready) {
            initializing = true
            try {
                LevelPlay.setConsent(false)
                LevelPlay.setMetaData("do_not_sell", "true")
                LevelPlay.init(app, LevelPlayInitRequest.Builder("2afec8cc5").build(), object : LevelPlayInitListener {
                    override fun onInitSuccess(configuration: LevelPlayConfiguration) {
                        initializing = false
                        ready = true
                    }
                    override fun onInitFailed(error: LevelPlayInitError) = fail("init", error)
                })
            } catch (e: Exception) { fail("init", e) }
            return
        }
        if (!video || ad != null) return
        loading = true
        try {
            val item = LevelPlayRewardedAd(REWARDED)
            ad = item
            item.setListener(object : LevelPlayRewardedAdListener {
                private val receipt = VideoReceipt()
                override fun onAdLoaded(adInfo: LevelPlayAdInfo) { if (ad === item) loading = false }
                override fun onAdLoadFailed(error: LevelPlayAdError) { if (ad === item) fail("load", error) }
                override fun onAdDisplayed(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdClicked(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdInfoChanged(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdDisplayFailed(error: LevelPlayAdError, adInfo: LevelPlayAdInfo) {
                    if (ad !== item) return
                    DriveReserve.showing = false
                    fail("display", error)
                }
                override fun onAdClosed(adInfo: LevelPlayAdInfo) {
                    if (ad !== item) return
                    DriveReserve.showing = false
                    ad = null
                }
                override fun onAdRewarded(reward: LevelPlayReward, adInfo: LevelPlayAdInfo) {
                    // This callback can come after close. Each ad object is shown only once.
                    if (receipt.claim() && !DriveReserve.grant(app)) Log.w(TAG, "Reserve credit could not be saved")
                }
            })
            item.loadAd()
        } catch (e: Exception) { fail("load", e) }
    }

    fun retry() { problem = null }
    fun available() = !loading && !DriveReserve.showing && ad?.isAdReady() == true
    fun show(host: DexSetupActivity) {
        val item = ad ?: return
        if (!available() || !ReservePolicy.room(DriveReserve.left(host))) return
        DriveReserve.showing = true
        try { item.showAd(host) } catch (e: Exception) {
            DriveReserve.showing = false
            fail("show", e)
        }
    }
}

internal class ReservePanel(
    private val host: DexSetupActivity, ui: DesktopSetupViews, home: LinearLayout,
    private val disconnected: () -> Boolean
) {
    private val card = ui.section(home, "Drive Reserve")
    private val clock = ui.text(card, "", 21f, true)
    private val details = ui.text(card, "", 13f)
    private val button = ui.button(card, "Recharge") { prompt() }
    private val privacy = ui.button(card, "Ad preferences", DesktopSetupViews.Emphasis.QUIET) { preferences() }
    private val slot = FrameLayout(host)
    private val prefs = host.getSharedPreferences("newera_ads", 0)
    private var enabled = prefs.getBoolean("enabled", false)
    private var active = false
    private var banner: LevelPlayBannerAdView? = null
    private var retryAt = 0L

    fun attachBanner(home: LinearLayout) {
        slot.visibility = View.GONE
        home.addView(slot, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = (24 * host.resources.displayMetrics.density).toInt()
        })
    }
    private fun safe() = active && !host.isFinishing && !host.isDestroyed &&
        host.display?.displayId == Display.DEFAULT_DISPLAY && disconnected() && !DriveReserve.showing
    fun resume() { active = true; refresh() }
    fun pause() { active = false; clearBanner() }

    private fun preferences() {
        if (!safe()) return
        AlertDialog.Builder(host).setTitle("Ads on this phone")
            .setMessage("Unity LevelPlay and its ad networks use device and network information to serve and measure ads. Personalization is off. Enable banners and optional videos to recharge Drive Reserve. You can turn ads off here at any time. Your existing time stays available.")
            .setPositiveButton("Enable ads") { _, _ -> setEnabled(true) }
            .setNegativeButton("Keep ads off") { _, _ -> setEnabled(false) }
            .setNeutralButton("Privacy policy") { _, _ ->
                runCatching { host.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://unity.com/legal/privacy-policy"))) }
            }.show()
    }
    private fun setEnabled(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean("enabled", value).apply()
        refresh()
    }
    fun prompt() {
        if (!safe()) return
        if (!enabled) { preferences(); return }
        if (PhoneAds.problem != null) { PhoneAds.retry(); refresh(); return }
        if (!PhoneAds.available() || !ReservePolicy.room(DriveReserve.left(host))) return
        AlertDialog.Builder(host).setTitle("Add 6 hours")
            .setMessage("Only watch while parked. Complete one video to add 6 hours to your reserve. Time starts immediately.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("I'm parked · Watch") { _, _ ->
                if (safe() && enabled) { clearBanner(); PhoneAds.show(host); refresh() }
            }.show()
    }
    fun refresh() {
        val show = safe()
        card.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) { clearBanner(); return }
        val left = DriveReserve.left(host)
        val room = ReservePolicy.room(left)
        val seconds = (left + 999) / 1000
        clock.text = String.format(Locale.US, "%02d:%02d:%02d  /  30 h", seconds / 3600, seconds / 60 % 60, seconds % 60)
        privacy.visibility = if (enabled) View.VISIBLE else View.GONE
        if (enabled) PhoneAds.prepare(host, room)
        details.text = when {
            !room -> "Recharge when at least 6 hours are free."
            !enabled -> "Enable ads to recharge. One completed video adds 6 hours of connection access."
            else -> PhoneAds.problem ?: "One video adds 6 hours. Watch only while parked."
        }
        button.visibility = if (room) View.VISIBLE else View.GONE
        button.isEnabled = !enabled || PhoneAds.problem != null || PhoneAds.available()
        button.text = when {
            !enabled -> "Ad preferences"
            PhoneAds.problem != null -> "Retry video"
            PhoneAds.available() -> "Watch video  ·  +6 h"
            else -> "Loading video…"
        }
        if (enabled && PhoneAds.ready) loadBanner() else clearBanner()
    }
    private fun clearBanner() {
        val old = banner
        banner = null
        slot.visibility = View.GONE
        slot.removeAllViews()
        old?.destroy()
    }
    private fun loadBanner() {
        if (banner != null || SystemClock.elapsedRealtime() < retryAt) return
        val density = host.resources.displayMetrics.density
        if (card.width < 320 * density) return
        try {
            val config = LevelPlayBannerAdView.Config.Builder().setAdSize(LevelPlayAdSize.BANNER).build()
            val view = LevelPlayBannerAdView(host, PhoneAds.BANNER, config)
            banner = view
            view.setBannerListener(object : LevelPlayBannerAdViewListener {
                override fun onAdLoaded(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdDisplayed(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdLoadFailed(error: LevelPlayAdError) = failed(error)
                override fun onAdDisplayFailed(adInfo: LevelPlayAdInfo, error: LevelPlayAdError) = failed(error)
                override fun onAdClicked(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdExpanded(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdCollapsed(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdLeftApplication(adInfo: LevelPlayAdInfo) = Unit
                private fun failed(error: LevelPlayAdError) {
                    if (banner !== view) return
                    Log.w("DriveReserve", "Banner: $error")
                    retryAt = SystemClock.elapsedRealtime() + 60000
                    clearBanner()
                }
            })
            slot.addView(view, FrameLayout.LayoutParams((320 * density).toInt(), (50 * density).toInt(), Gravity.CENTER))
            slot.visibility = View.VISIBLE
            view.loadAd()
        } catch (e: Exception) {
            retryAt = SystemClock.elapsedRealtime() + 60000
            Log.w("DriveReserve", "Banner unavailable", e)
            clearBanner()
        }
    }
}
