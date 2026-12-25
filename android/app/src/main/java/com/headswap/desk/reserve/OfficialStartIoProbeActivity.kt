package com.headswap.desk.reserve

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.headswap.desk.BuildConfig
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.adlisteners.AdEventListener

/**
 * Start.io set up exactly as its official Android demo (StartApp-SDK/android-sdk-demo), in a
 * separate process so no Reserve controller state exists: initParams(appId)
 * .setReturnAdsEnabled(false) with the ready callback, then plain loads. No NewEra consent or
 * US privacy calls, no Reserve gates, no reward accounting. The DNS compatibility tunnel is used
 * only on a second pass, when the platform resolver cannot reach Start.io at all.
 * Loads only: nothing is shown and no reward is given.
 */
class OfficialStartIoProbeActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val report = StringBuilder()
    private lateinit var output: TextView
    private var current: StartAppAd? = null
    private var tunnel: StartIoDnsCompat? = null
    private var ready = false
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        output = TextView(this).apply {
            textSize = 14f
            setTextIsSelectable(true)
            setPadding(pad, pad, pad, pad)
        }
        val copy = Button(this).apply {
            text = "Copy report"
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Official Start.io test", report.toString()))
            }
        }
        val close = Button(this).apply {
            text = "Close"
            setOnClickListener { finish() }
        }
        setContentView(ScrollView(this).apply {
            addView(LinearLayout(this@OfficialStartIoProbeActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(output)
                addView(copy)
                addView(close)
            })
        })
        log("Official Start.io setup test")
        log("NewEra ${BuildConfig.VERSION_NAME} · Android API ${Build.VERSION.SDK_INT}")
        log("App ID: ${ReserveTestAds.APP_ID} · " + if (ReserveTestAds.PRODUCTION_ENABLED) "Production" else "Test")
        log("Separate process, official demo calls only. Loads only: nothing is shown, no reward.")
        if (!ReserveTestAds.consentGranted(getSharedPreferences(ReserveTestAds.PRIVACY_PREFS, Context.MODE_PRIVATE))) {
            log("\nAllow reward videos in Privacy options first.")
            return
        }
        if (savedInstanceState != null) {
            log("\nScreen was recreated. Run the test again from Ad diagnostics.")
            return
        }
        start()
    }

    private fun log(line: String) {
        report.append(line).append('\n')
        output.text = report.toString()
    }

    private fun start() {
        log("\nPass 1 · official setup, platform DNS only")
        try {
            // The official demo never sets a US privacy string; keep NewEra's out of this test.
            StartAppSDK.getExtras(this).edit().remove("IABUSPrivacy_String").apply()
            StartAppSDK.setTestAdsEnabled(!ReserveTestAds.PRODUCTION_ENABLED)
            StartAppSDK.initParams(applicationContext, ReserveTestAds.APP_ID)
                .setReturnAdsEnabled(false)
                .setCallback {
                    main.post {
                        if (done || ready) return@post
                        ready = true
                        log("SDK ready")
                        runPass(1, 0, emptyList())
                    }
                }
                .init()
        } catch (error: RuntimeException) {
            log("SDK init failed: ${error.javaClass.simpleName}")
            return
        }
        main.postDelayed({ if (!done && !ready) log("SDK did not become ready within 25 s") }, 25_000L)
    }

    private fun runPass(pass: Int, index: Int, results: List<AdIntegrity.FillResult>) {
        if (done) return
        if (index >= MODES.size) {
            finishPass(pass, results)
            return
        }
        val (mode, label) = MODES[index]
        val ad = StartAppAd(this)
        current = ad
        var settled = false
        lateinit var timer: Runnable
        fun settle(received: Boolean?, detail: String) {
            if (settled || done) return
            settled = true
            main.removeCallbacks(timer)
            runCatching { ad.close() } // Loaded only for evidence; never shown.
            if (current === ad) current = null
            log("  $label: " + when (received) { true -> "received"; false -> "not received"; null -> "no answer" } +
                (if (detail.isNotEmpty()) " · $detail" else ""))
            runPass(pass, index + 1,
                results + AdIntegrity.FillResult(label, mode == StartAppAd.AdMode.REWARDED_VIDEO, received, detail))
        }
        timer = Runnable { settle(null, "timed out") }
        main.postDelayed(timer, STEP_MS)
        val listener = object : AdEventListener {
            override fun onReceiveAd(loaded: Ad) {
                main.post { settle(true, "") }
            }
            override fun onFailedToReceiveAd(failed: Ad?) {
                main.post {
                    val primary = runCatching { failed?.errorMessage }.getOrNull()
                    val fallback = runCatching { ad.errorMessage }.getOrNull()
                    val http = AdIntegrity.requestEvidence(AdIntegrity.bestHint(primary, fallback))?.httpStatus
                    settle(false, AdIntegrity.callback(primary, fallback).name + (http?.let { " · HTTP $it" } ?: ""))
                }
            }
        }
        try {
            // The demo loads its interstitial with the default mode and its rewarded ad with REWARDED_VIDEO.
            if (mode == null) ad.loadAd(listener) else ad.loadAd(mode, listener)
        } catch (error: RuntimeException) {
            settle(null, error.javaClass.simpleName)
        }
    }

    private fun finishPass(pass: Int, results: List<AdIntegrity.FillResult>) {
        log("  Verdict: " + AdIntegrity.fillVerdict(results))
        val unreachable = results.none { it.received == true } && results.all {
            it.received == null || it.detail.startsWith("TRANSPORT") || it.detail.startsWith("NETWORK")
        }
        if (pass == 1 && unreachable && BuildConfig.RESERVE_DNS_COMPAT) {
            log("\nPass 2 · same official setup through the DNS compatibility tunnel (forwards bytes; TLS unchanged)")
            Thread({
                val prepared = StartIoDnsCompat.prepare(applicationContext)
                main.post {
                    if (done) {
                        prepared.tunnel?.close()
                        return@post
                    }
                    log("  DNS: " + prepared.status)
                    val candidate = prepared.tunnel
                    if (candidate != null && candidate.activate()) {
                        tunnel = candidate
                        runPass(2, 0, emptyList())
                    } else {
                        candidate?.close()
                        complete()
                    }
                }
            }, "startio-official-dns").apply { isDaemon = true }.start()
            return
        }
        complete()
    }

    private fun complete() {
        tunnel?.let { log("  Tunnel: " + it.evidence()); it.close() }
        tunnel = null
        log("\nDone. Copy this report and compare it with the NewEra path fill test.")
    }

    override fun onDestroy() {
        done = true
        main.removeCallbacksAndMessages(null)
        runCatching { current?.close() }
        tunnel?.close()
        tunnel = null
        super.onDestroy()
    }

    private companion object {
        const val STEP_MS = 20_000L
        // Same order as the demo's buttons; null is the demo's default-mode interstitial.
        val MODES = listOf<Pair<StartAppAd.AdMode?, String>>(
            StartAppAd.AdMode.REWARDED_VIDEO to "Reward video",
            null to "Interstitial (default)",
            StartAppAd.AdMode.VIDEO to "Video",
            StartAppAd.AdMode.AUTOMATIC to "Automatic")
    }
}
