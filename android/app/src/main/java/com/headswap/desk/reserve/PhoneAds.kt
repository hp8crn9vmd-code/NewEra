package com.headswap.desk.reserve

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.startup.AppInitializer
import com.headswap.desk.AppLog
import com.unity3d.mediation.LevelPlay
import com.unity3d.mediation.LevelPlayAdError
import com.unity3d.mediation.LevelPlayAdInfo
import com.unity3d.mediation.LevelPlayConfiguration
import com.unity3d.mediation.LevelPlayInitError
import com.unity3d.mediation.LevelPlayInitListener
import com.unity3d.mediation.LevelPlayInitRequest
import com.unity3d.mediation.LevelPlayPrivacySettings
import com.unity3d.mediation.rewarded.LevelPlayReward
import com.unity3d.mediation.rewarded.LevelPlayRewardedAd
import com.unity3d.mediation.rewarded.LevelPlayRewardedAdListener
import com.unity3d.services.core.configuration.AdsSdkInitializer

/**
 * Unity LevelPlay, on the phone and only after the user allowed ads. Nothing of it runs before that: the manifest takes
 * its automatic start away. The service may stay silent in every way there is, so each wait here has an end. Lives as
 * long as the process and never holds the page. Main thread only.
 */
internal object PhoneAds {
    const val BANNER = "pjfh9aldwym6pvrt"
    private const val REWARDED = "iepszj5a0kz9t9n2"
    private const val APP_KEY = "2afec8cc5"
    private const val PREFS = "phone_ads"
    private const val ANSWER_MS = 45_000L
    private const val AGAIN_MS = 120_000L

    private val main = Handler(Looper.getMainLooper())
    var video = Video.IDLE
        private set
    /** The service answered: a banner may be asked for. */
    var ready = false
        private set
    /** What the service said last, for the settings page. Null while there is nothing to report. */
    var trouble: String? = null
        private set
    /** The same for the banner. A video that comes says nothing about it. */
    var bannerTrouble: String? = null
        private set
    private var bannerState = "not asked yet"
    private var ad: LevelPlayRewardedAd? = null
    private var since = 0L
    private var attempt = 0
    private var shownAt = 0L

    fun allowed(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("allowed", false)
    fun allow(c: Context, on: Boolean) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("allowed", on).apply()
        AppLog.i("ads: ${if (on) "allowed" else "turned off"}", ui = false)
        attempt++
        ad = null
        video = Video.IDLE
        bannerTrouble = null
        bannerState = "not asked yet"
    }

    /** Called again and again while the home page is in front. [wanted]: there is room for another video. */
    fun tick(c: Context, wanted: Boolean) {
        if (!allowed(c) || DriveReserve.showing) return
        val waited = SystemClock.elapsedRealtime() - since
        when (video) {
            Video.LOADING -> if (waited > ANSWER_MS) failed(c, "no answer", null, "")
            // An ad that waited too long is worth nothing any more.
            Video.READY -> if (ad?.isAdReady() != true) again()
            Video.NONE, Video.OFFLINE -> if (waited > AGAIN_MS) again()
            Video.IDLE -> if (!ready) start(c.applicationContext) else if (wanted) load(c.applicationContext)
        }
    }

    fun again() {
        if (video == Video.LOADING) return
        ad = null
        video = Video.IDLE
    }

    private fun waiting(): Int { video = Video.LOADING; since = SystemClock.elapsedRealtime(); return ++attempt }

    private fun start(app: Context) {
        val mine = waiting()
        try {
            AppInitializer.getInstance(app).initializeComponent(AdsSdkInitializer::class.java)
            // NewEra asks nobody for permission to use their interests, so the answer to that question is no.
            LevelPlayPrivacySettings.setGDPRConsent(false)
            LevelPlayPrivacySettings.setCCPA(true)
            LevelPlay.init(app, LevelPlayInitRequest.Builder(APP_KEY).build(), object : LevelPlayInitListener {
                override fun onInitSuccess(configuration: LevelPlayConfiguration) = onMain {
                    AppLog.i("ads: started", ui = false)
                    ready = true
                    trouble = null
                    if (mine == attempt) video = Video.IDLE
                }
                override fun onInitFailed(error: LevelPlayInitError) = onMain { if (mine == attempt) failed(app, "start", error.errorCode, error.errorMessage) }
            })
        } catch (e: Exception) { failed(app, "start", null, e.toString()) }
    }

    private fun load(app: Context) {
        val mine = waiting()
        try {
            val item = LevelPlayRewardedAd(REWARDED)
            ad = item
            item.setListener(object : LevelPlayRewardedAdListener {
                private var paid = false
                override fun onAdLoaded(adInfo: LevelPlayAdInfo) = onMain {
                    if (mine == attempt && ad === item) { video = Video.READY; trouble = null; AppLog.i("ads: video ready", ui = false) }
                }
                override fun onAdLoadFailed(error: LevelPlayAdError) = onMain { if (mine == attempt) failed(app, "video", error.getErrorCode(), error.getErrorMessage()) }
                override fun onAdDisplayed(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdDisplayFailed(error: LevelPlayAdError, adInfo: LevelPlayAdInfo) = onMain {
                    finished()
                    failed(app, "showing", error.getErrorCode(), error.getErrorMessage())
                }
                // It may come after the video was closed, and it counts once.
                override fun onAdRewarded(reward: LevelPlayReward, adInfo: LevelPlayAdInfo) = onMain {
                    if (!paid) { paid = true; DriveReserve.addVideo(app) }
                }
                override fun onAdClosed(adInfo: LevelPlayAdInfo) = onMain { finished() }
                override fun onAdClicked(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdInfoChanged(adInfo: LevelPlayAdInfo) = Unit
            })
            item.loadAd()
        } catch (e: Exception) { failed(app, "video", null, e.toString()) }
    }

    fun show(page: Activity) {
        val item = ad?.takeIf { video == Video.READY && it.isAdReady() } ?: return again()
        ad = null
        video = Video.IDLE
        DriveReserve.showing = true
        shownAt = SystemClock.elapsedRealtime()
        try { item.showAd(page) } catch (e: Exception) { finished(); failed(page, "showing", null, e.toString()) }
    }

    /**
     * The home page is in front again since [resumedAt]. If the video did not say that it ended, or never came, it is over
     * all the same: otherwise no connection could start until NewEra is closed.
     */
    fun pageInFront(resumedAt: Long) {
        if (!DriveReserve.showing) return
        val now = SystemClock.elapsedRealtime()
        if (VideoEndPolicy.over(shownAt, resumedAt, now)) finished()
    }

    private fun finished() { DriveReserve.showing = false }

    private fun failed(c: Context, stage: String, code: Int?, message: String) {
        ad = null
        attempt++
        since = SystemClock.elapsedRealtime()
        video = ReserveOfferPolicy.missing(code, online(c))
        trouble = answer(stage, code, message)
    }

    fun bannerFailed(code: Int?, message: String) { bannerTrouble = answer("banner", code, message) }
    fun bannerAsked() { bannerState = "asked, no answer yet" }
    fun bannerReady() { bannerTrouble = null; bannerState = "came"; AppLog.i("ads: banner ready", ui = false) }

    /** What is known of both now. It always says something: a missing line would leave open whether a banner was asked for. */
    fun answers() = listOf(
        trouble ?: when (video) { Video.IDLE -> "video · not asked yet"; Video.READY -> "video · came"; else -> "video · asked, no answer yet" },
        bannerTrouble ?: "banner · $bannerState")

    private fun answer(stage: String, code: Int?, message: String): String {
        val text = listOfNotNull(stage, code?.toString(), ReserveOfferPolicy.clean(message).ifEmpty { null }).joinToString(" · ")
        AppLog.i("ads: $text", ui = false)
        return text
    }

    private fun online(c: Context): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    private fun onMain(work: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) work() else main.post(work) }
}

internal object VideoEndPolicy {
    private const val SETTLE_MS = 3_000L
    private const val OPEN_MS = 20_000L

    fun over(shownAt: Long, resumedAt: Long, now: Long) =
        if (resumedAt > shownAt) now - resumedAt > SETTLE_MS else now - shownAt > OPEN_MS
}
