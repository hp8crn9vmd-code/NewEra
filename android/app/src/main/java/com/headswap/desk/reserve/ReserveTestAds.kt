package com.headswap.desk.reserve

import android.app.Activity
import android.os.Looper
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.util.UUID

/**
 * Test-only controller. All calls and callbacks run on the main thread.
 * The host must supply a conservative, live phone/connection safety predicate.
 * No production ad ID or production entitlement is used here.
 */
class ReserveTestAds(
    private val activity: Activity,
    private val safeToShow: () -> Boolean,
    private val onStatus: (String) -> Unit
) {
    private val store = ReserveTestStore(activity)
    private val consent = UserMessagingPlatform.getConsentInformation(activity)
    private var busy = false
    private var closed = false

    private fun safe(): Boolean =
        !closed && !activity.isFinishing && !activity.isDestroyed &&
            activity.hasWindowFocus() && safeToShow()

    private fun finish(status: String) {
        busy = false
        if (!closed) onStatus(status)
    }

    fun close() {
        check(Looper.myLooper() == Looper.getMainLooper())
        closed = true
    }

    fun recharge() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (busy || closed) return
        if (!safe()) { onStatus("Recharge unavailable"); return }
        if (store.remaining() > ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS) {
            onStatus("Reserve full"); return
        }
        busy = true
        onStatus("Checking privacy settings")
        consent.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
            if (!safe()) finish("Recharge cancelled")
            else UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
                if (error != null || !consent.canRequestAds() || !safe()) finish("Recharge unavailable")
                else initialize()
            }
        }, { finish("Privacy check unavailable") })
    }

    private fun initialize() {
        MobileAds.initialize(activity) {
            activity.runOnUiThread {
                if (!safe() || !consent.canRequestAds()) finish("Recharge cancelled")
                else load()
            }
        }
    }

    private fun load() {
        onStatus("Loading test video")
        RewardedAd.load(activity, TEST_UNIT, AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdFailedToLoad(error: LoadAdError) {
                    finish("No test video available")
                }
                override fun onAdLoaded(ad: RewardedAd) {
                    if (!safe() || !consent.canRequestAds() ||
                        store.remaining() > ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS) {
                        finish("Recharge cancelled"); return
                    }
                    val requestId = UUID.randomUUID().toString()
                    var credited = false
                    ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                        override fun onAdDismissedFullScreenContent() {
                            finish(if (credited) "Test reserve recharged" else "No reward recorded")
                        }
                        override fun onAdFailedToShowFullScreenContent(error: AdError) {
                            finish("Test video unavailable")
                        }
                    }
                    ad.show(activity) {
                        if (!closed && !credited) {
                            credited = store.recordTestReward(requestId)
                        }
                    }
                }
            })
    }

    companion object {
        private const val TEST_UNIT = "ca-app-pub-3940256099942544/5224354917"
    }
}
