package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.startup.AppInitializer
import androidx.work.WorkManager
import com.headswap.desk.dex.DexSetupActivity
import com.unity3d.mediation.LevelPlay
import com.unity3d.mediation.LevelPlayAdError
import com.unity3d.mediation.LevelPlayAdInfo
import com.unity3d.mediation.LevelPlayAdSize
import com.unity3d.mediation.LevelPlayConfiguration
import com.unity3d.mediation.LevelPlayInitError
import com.unity3d.mediation.LevelPlayInitListener
import com.unity3d.mediation.LevelPlayInitRequest
import com.unity3d.mediation.banner.LevelPlayBannerAdView
import com.unity3d.mediation.banner.LevelPlayBannerAdViewListener
import com.unity3d.mediation.interstitial.LevelPlayInterstitialAd
import com.unity3d.mediation.interstitial.LevelPlayInterstitialAdListener
import com.unity3d.mediation.rewarded.LevelPlayReward
import com.unity3d.mediation.rewarded.LevelPlayRewardedAd
import com.unity3d.mediation.rewarded.LevelPlayRewardedAdListener
import com.unity3d.services.core.configuration.AdsSdkInitializer
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Starts the ad service, loads a video and shows a banner as PhoneAds and ReservePanel do, but as the public demo app of
 * LevelPlay: nothing is counted for NewEra.
 */
object AdsStartProbe {
    private const val DEMO_APP = "85460dcd"
    private const val DEMO_VIDEO = "76yy3nay3ceui2a3"
    private const val DEMO_BANNER = "thnfvcsog13bhn08"
    private const val DEMO_FULL = "aeyqi3vqlv6o8sh9"

    @JvmStatic fun run(probe: Instrumentation) {
        val result = Bundle()
        try {
            check(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish") { "Only for a disposable emulator" }
            val app = probe.targetContext.applicationContext
            val database = File(app.noBackupFilesDir, "androidx.work.workdb")
            check(!database.exists()) { "The database of the ads opened without them" }
            val answered = CountDownLatch(1)
            var answer = "no answer"
            probe.runOnMainSync {
                AppInitializer.getInstance(app).initializeComponent(AdsSdkInitializer::class.java)
                LevelPlay.setAdaptersDebug(true)
                LevelPlay.init(app, LevelPlayInitRequest.Builder(DEMO_APP).build(), object : LevelPlayInitListener {
                    override fun onInitSuccess(configuration: LevelPlayConfiguration) { answer = "started"; answered.countDown() }
                    override fun onInitFailed(error: LevelPlayInitError) { answer = "${error.errorCode} ${error.errorMessage}"; answered.countDown() }
                })
            }
            answered.await(60, TimeUnit.SECONDS)
            check(answer == "started") { answer }
            result.putString("video", video(probe)) // The demo may have no ad: the answer counts, not the ad.
            // Often there is no banner for an emulator, so it is asked for as often as a minute allows.
            val until = SystemClock.elapsedRealtime() + 60_000
            var tries = 0
            var banner: String
            do {
                if (tries++ > 0) Thread.sleep(2_000)
                banner = banner(probe)
            } while (banner.startsWith("none") && SystemClock.elapsedRealtime() < until)
            result.putString("banner", "$banner (try $tries)")
            // This is how Android itself reaches it for a waiting job.
            WorkManager.getInstance(app).cancelAllWorkByTag("probe").result.get(20, TimeUnit.SECONDS)
            check(database.exists()) { "The database of the ads did not open" }
            result.putString("full-screen", fullScreen(probe)) // Last, because nobody closes it here.
            result.putString("ads", "PASS started")
        } catch (failure: Throwable) {
            result.putString("error", android.util.Log.getStackTraceString(failure))
        }
        probe.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    private fun video(probe: Instrumentation): String {
        val answered = CountDownLatch(1)
        var answer = ""
        probe.runOnMainSync {
            val ad = LevelPlayRewardedAd(DEMO_VIDEO)
            ad.setListener(object : LevelPlayRewardedAdListener {
                override fun onAdLoaded(adInfo: LevelPlayAdInfo) { answer = "loaded from ${adInfo.adNetwork}"; answered.countDown() }
                override fun onAdLoadFailed(error: LevelPlayAdError) { answer = "none: ${error.getErrorCode()} ${error.getErrorMessage()}"; answered.countDown() }
                override fun onAdDisplayed(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdRewarded(reward: LevelPlayReward, adInfo: LevelPlayAdInfo) = Unit
            })
            ad.loadAd()
        }
        check(answered.await(50, TimeUnit.SECONDS)) { "The video never answered" }
        return answer
    }

    /** As TripAd does it after a drive. The demo may have no ad; one that came has to open over the page. */
    private fun fullScreen(probe: Instrumentation): String {
        val page = probe.startActivitySync(Intent(probe.targetContext, DexSetupActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val answered = CountDownLatch(1)
        val opened = CountDownLatch(1)
        var answer = "no answer"
        var loaded = false
        lateinit var ad: LevelPlayInterstitialAd
        probe.runOnMainSync {
            ad = LevelPlayInterstitialAd(DEMO_FULL)
            ad.setListener(object : LevelPlayInterstitialAdListener {
                override fun onAdLoaded(adInfo: LevelPlayAdInfo) { answer = "loaded from ${adInfo.adNetwork}"; loaded = true; answered.countDown() }
                override fun onAdLoadFailed(error: LevelPlayAdError) { answer = "none: ${error.getErrorCode()} ${error.getErrorMessage()}"; answered.countDown() }
                override fun onAdDisplayed(adInfo: LevelPlayAdInfo) { opened.countDown() }
                override fun onAdDisplayFailed(error: LevelPlayAdError, adInfo: LevelPlayAdInfo) { answer += ", not shown: ${error.getErrorCode()} ${error.getErrorMessage()}"; opened.countDown() }
            })
            ad.loadAd()
        }
        answered.await(50, TimeUnit.SECONDS)
        if (!loaded) return answer
        probe.runOnMainSync { ad.showAd(page) }
        check(opened.await(20, TimeUnit.SECONDS)) { "$answer, but it never opened" }
        return "$answer, opened, page in front=${page.hasWindowFocus()}"
    }

    /** The place stays invisible until the ad is there, as on the home page. */
    private fun banner(probe: Instrumentation): String {
        val page = probe.startActivitySync(Intent(probe.targetContext, DexSetupActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val answered = CountDownLatch(1)
        var answer = ""
        var loaded = false
        lateinit var view: LevelPlayBannerAdView
        try {
            probe.runOnMainSync {
                val density = page.resources.displayMetrics.density
                val slot = FrameLayout(page).apply { visibility = View.INVISIBLE }
                page.setContentView(FrameLayout(page).apply { addView(slot, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)) })
                view = LevelPlayBannerAdView(page, DEMO_BANNER, LevelPlayBannerAdView.Config.Builder().setAdSize(LevelPlayAdSize.BANNER).build())
                view.setBannerListener(object : LevelPlayBannerAdViewListener {
                    override fun onAdLoaded(adInfo: LevelPlayAdInfo) {
                        page.runOnUiThread { slot.visibility = View.VISIBLE }
                        answer = "loaded from ${adInfo.adNetwork}"; loaded = true; answered.countDown()
                    }
                    override fun onAdLoadFailed(error: LevelPlayAdError) { answer = "none: ${error.getErrorCode()} ${error.getErrorMessage()}"; answered.countDown() }
                })
                slot.addView(view, FrameLayout.LayoutParams((320 * density).toInt(), (50 * density).toInt(), Gravity.CENTER_HORIZONTAL))
                view.loadAd()
            }
            check(answered.await(50, TimeUnit.SECONDS)) { "The banner never answered" }
            if (loaded) {
                Thread.sleep(3_000)
                probe.runOnMainSync {
                    check(view.isShown && view.childCount > 0 && view.getChildAt(0).height > 0) { "$answer, but its place stayed empty" }
                    answer += ", ${view.getChildAt(0).width} x ${view.getChildAt(0).height} on the page"
                    // The home page is left and comes back: the same ad stands there again.
                    view.pauseAutoRefresh()
                    (view.parent as View).visibility = View.INVISIBLE
                }
                Thread.sleep(3_000)
                probe.runOnMainSync { (view.parent as View).visibility = View.VISIBLE; view.resumeAutoRefresh() }
                Thread.sleep(1_000)
                probe.runOnMainSync {
                    check(view.isShown && view.childCount > 0 && view.getChildAt(0).height > 0) { "$answer, but it was gone after a pause" }
                    answer += ", still there after a pause"
                }
            }
        } finally {
            probe.runOnMainSync { runCatching { view.destroy() }; page.finish() }
        }
        return answer
    }
}
