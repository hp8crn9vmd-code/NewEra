package com.headswap.desk

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.adlisteners.AdEventListener

/** Load-only test. No ad display, no reserve credit, no production requests. */
class StartIoProbeActivity : Activity() {
    private var ad: StartAppAd? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val output = TextView(this)
        val button = Button(this).apply { text = "Consent to Start.io test request" }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(output)
            addView(button)
        }
        setContentView(layout)
        output.text = "Debug only. Start.io may process device and network information. No rewards or ad display. Run in a fresh app process while parked."
        button.setOnClickListener {
            button.isEnabled = false
            if (BuildConfig.RESERVE_PRODUCTION_ADS || BridgeService.alive || CarLifeState.running) {
                output.text = "Probe unavailable in production or during a car session"
                return@setOnClickListener
            }
            try {
                StartAppSDK.setTestAdsEnabled(true)
                val appId = if (BuildConfig.RESERVE_DEMO_ADS) "205489527" else "211578051"
                output.text = "Initializing test SDK: " + appId
                StartAppSDK.initParams(applicationContext, appId)
                    .setReturnAdsEnabled(false)
                    .setCallback {
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            StartAppSDK.setUserConsent(this, "pas", System.currentTimeMillis(), false)
                            StartAppSDK.getExtras(this).edit().putString("IABUSPrivacy_String", "1YYN").apply()
                            val request = StartAppAd(this)
                            ad = request
                            output.text = "Loading test video"
                            request.loadAd(StartAppAd.AdMode.REWARDED_VIDEO, object : AdEventListener {
                                override fun onReceiveAd(loaded: Ad) {
                                    runOnUiThread { output.text = "LOAD SUCCESS — no reward granted" }
                                }
                                override fun onFailedToReceiveAd(failed: Ad?) {
                                    runOnUiThread { output.text = "LOAD FAILED — " + (failed?.errorMessage?.substringBefore(" ") ?: "unknown") }
                                }
                            })
                        }
                    }.init()
                StartAppAd.disableSplash()
            } catch (e: RuntimeException) {
                output.text = "Probe failed: " + e.javaClass.simpleName
            }
        }
    }
    override fun onDestroy() {
        runCatching { ad?.close() }
        super.onDestroy()
    }
}
