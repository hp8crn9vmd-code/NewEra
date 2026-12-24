package com.headswap.desk.reserve

import android.app.Activity
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.adlisteners.AdEventListener

/** SDK boundary; consent, safety and reward accounting belong to the caller. */
internal object StartIoRewardEngine {
    fun initialize(activity: Activity, appId: String, test: Boolean, ready: () -> Unit) {
        StartAppSDK.setTestAdsEnabled(test)
        StartAppSDK.initParams(activity.applicationContext, appId)
            .setReturnAdsEnabled(false)
            .setCallback { ready() }
            .init()
        StartAppAd.disableSplash()
    }

    fun create(activity: Activity): StartAppAd = StartAppAd(activity)

    fun load(ad: StartAppAd, listener: AdEventListener) = load(ad, StartAppAd.AdMode.REWARDED_VIDEO, listener)

    /** The fill test loads other modes only to compare demand; they are never shown. */
    fun load(ad: StartAppAd, mode: StartAppAd.AdMode, listener: AdEventListener) {
        ad.loadAd(mode, listener)
    }
}
