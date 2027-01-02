package com.headswap.desk.reserve

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.headswap.desk.link.bt.CarBtState
import com.headswap.desk.reserve.ReservePolicy.Moment
import com.unity3d.mediation.LevelPlayAdError
import com.unity3d.mediation.LevelPlayAdInfo
import com.unity3d.mediation.interstitial.LevelPlayInterstitialAd
import com.unity3d.mediation.interstitial.LevelPlayInterstitialAdListener

/**
 * The ad that fills the screen of the phone after a drive. [TripAdPolicy] says when. It is looked for only when it may be
 * shown, and never while the phone is joined to a car by Bluetooth: then somebody still sits in it. Main thread only, but
 * for [began] and [ended].
 */
internal object TripAd {
    const val UNIT = "9psavsay4fkrcz43"
    private const val NAME = "after a drive"
    private const val PREFS = "trip_ad"
    private const val ON = "on"
    private const val DRIVE = "drive"
    private const val LAST = "last"
    private const val ANSWER_MS = 45_000L
    private const val AGAIN_MS = 120_000L

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var beganAt: Moment? = null
    private var ad: LevelPlayInterstitialAd? = null
    private var loaded = false
    private var since = 0L
    private var againAt = 0L
    /** The phone is being asked whether a car is near. */
    private var asking = false

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Null: the person allowed ads before there was this kind, and has not been asked about it. */
    fun wanted(c: Context): Boolean? = prefs(c).run { if (contains(ON)) getBoolean(ON, false) else null }
    fun want(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean(ON, on).apply()
        PhoneAds.note(NAME, null, if (on) "allowed" else "turned off")
        if (!on) drop()
    }

    fun began(now: Moment) { if (beganAt == null) beganAt = now }
    fun ended(c: Context, now: Moment) {
        val began = beganAt ?: return
        beganAt = null
        val p = prefs(c)
        p.edit().putString(DRIVE, TripAdPolicy.line(TripAdPolicy.ended(TripAdPolicy.drive(p.getString(DRIVE, null)), began, now))).apply()
    }

    fun due(c: Context): Boolean {
        val p = prefs(c)
        val drive = TripAdPolicy.drive(p.getString(DRIVE, null)) ?: return false
        return TripAdPolicy.due(drive, TripAdPolicy.moment(p.getString(LAST, null)), PhoneAds.sinceVideo(), DriveReserve.moment(c))
    }

    /** Called again and again while the home page is in front and no car is connected. [may] is asked once more right before the ad. */
    fun tick(page: Activity, may: () -> Boolean, opens: () -> Unit) {
        if (wanted(page) != true || !due(page)) return drop()
        val now = SystemClock.elapsedRealtime()
        val item = ad
        when {
            item == null -> if (now >= againAt) withoutCar(page) { if (ad == null) load() }
            !loaded -> if (now - since > ANSWER_MS) failed(null, "no answer")
            !item.isAdReady() -> failed(null, "too old")
            may() -> withoutCar(page) { if (ad === item && may()) { opens(); show(page, item) } }
        }
    }

    private fun withoutCar(page: Activity, then: () -> Unit) {
        if (asking) return
        asking = true
        CarBtState.anyCar(page) { car ->
            asking = false
            if (!car) then() else { drop(); againAt = SystemClock.elapsedRealtime() + AGAIN_MS }
        }
    }

    fun drop() { ad = null; loaded = false }

    private fun failed(code: Int?, message: String) {
        drop()
        againAt = SystemClock.elapsedRealtime() + AGAIN_MS
        PhoneAds.note(NAME, code, message)
    }

    private fun load() {
        since = SystemClock.elapsedRealtime()
        loaded = false
        try {
            val item = LevelPlayInterstitialAd(UNIT)
            ad = item
            item.setListener(object : LevelPlayInterstitialAdListener {
                override fun onAdLoaded(adInfo: LevelPlayAdInfo) = onMain {
                    if (ad === item) { loaded = true; PhoneAds.note(NAME, null, "ready · ${adInfo.adNetwork}") }
                }
                override fun onAdLoadFailed(error: LevelPlayAdError) = onMain { if (ad === item) failed(error.getErrorCode(), error.getErrorMessage()) }
                override fun onAdDisplayed(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdDisplayFailed(error: LevelPlayAdError, adInfo: LevelPlayAdInfo) = onMain {
                    PhoneAds.finished()
                    PhoneAds.note(NAME, error.getErrorCode(), error.getErrorMessage())
                }
                override fun onAdClosed(adInfo: LevelPlayAdInfo) = onMain { PhoneAds.finished() }
            })
            item.loadAd()
            PhoneAds.note(NAME, null, "asked for")
        } catch (e: Exception) { failed(null, e.toString()) }
    }

    /** It counts as shown from here on: whatever the network does with it, no second one follows on the same day. */
    private fun show(page: Activity, item: LevelPlayInterstitialAd) {
        drop()
        prefs(page).edit().putString(LAST, TripAdPolicy.line(DriveReserve.moment(page))).apply()
        PhoneAds.covers()
        try { item.showAd(page) } catch (e: Exception) { PhoneAds.finished(); failed(null, e.toString()) }
    }

    private fun onMain(work: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) work() else main.post(work) }
}
