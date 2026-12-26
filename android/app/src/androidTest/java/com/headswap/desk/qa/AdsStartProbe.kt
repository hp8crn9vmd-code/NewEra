package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.os.Build
import android.os.Bundle
import androidx.startup.AppInitializer
import androidx.work.WorkManager
import com.unity3d.mediation.LevelPlay
import com.unity3d.mediation.LevelPlayAdError
import com.unity3d.mediation.LevelPlayAdInfo
import com.unity3d.mediation.LevelPlayConfiguration
import com.unity3d.mediation.LevelPlayInitError
import com.unity3d.mediation.LevelPlayInitListener
import com.unity3d.mediation.LevelPlayInitRequest
import com.unity3d.mediation.rewarded.LevelPlayReward
import com.unity3d.mediation.rewarded.LevelPlayRewardedAd
import com.unity3d.mediation.rewarded.LevelPlayRewardedAdListener
import com.unity3d.services.core.configuration.AdsSdkInitializer
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Starts the ad service and loads a video as PhoneAds does, but as the public demo app of LevelPlay: nothing is counted
 * for NewEra, and nothing is shown.
 */
object AdsStartProbe {
    private const val DEMO_APP = "85460dcd"
    private const val DEMO_VIDEO = "76yy3nay3ceui2a3"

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
                LevelPlay.init(app, LevelPlayInitRequest.Builder(DEMO_APP).build(), object : LevelPlayInitListener {
                    override fun onInitSuccess(configuration: LevelPlayConfiguration) { answer = "started"; answered.countDown() }
                    override fun onInitFailed(error: LevelPlayInitError) { answer = "${error.errorCode} ${error.errorMessage}"; answered.countDown() }
                })
            }
            answered.await(60, TimeUnit.SECONDS)
            check(answer == "started") { answer }
            result.putString("video", video(probe)) // The demo may have no ad: the answer counts, not the ad.
            // This is how Android itself reaches it for a waiting job.
            WorkManager.getInstance(app).cancelAllWorkByTag("probe").result.get(20, TimeUnit.SECONDS)
            check(database.exists()) { "The database of the ads did not open" }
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
}
