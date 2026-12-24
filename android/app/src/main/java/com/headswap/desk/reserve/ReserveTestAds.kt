package com.headswap.desk.reserve

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.headswap.desk.BridgeService
import com.headswap.desk.CarLifeState
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener
import com.startapp.sdk.adsbase.adlisteners.AdEventListener
import java.util.UUID

/** Direct Start.io rewarded video controller. All transitions run on the main thread.
 * Historical class name retained for compatibility with Reserve UI and tier access.
 */
class ReserveTestAds(
    private val activity: Activity,
    private val safeToShow: () -> Boolean,
    private val safeForPrivacy: () -> Boolean = safeToShow,
    private val onStatus: (String) -> Unit
) {
    private val testStore = ReserveTestStore(activity)
    private val localStore = LocalReserveStore(activity)
    private val preferences = activity.getSharedPreferences("startio_privacy_v1", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private var closed = false
    private var busy = false
    private var generation = 0L
    private var currentAd: StartAppAd? = null
    private var receipt: RewardReceipt? = null
    private var lease: String? = null
    private var dialog: AlertDialog? = null
    private var stage = AdIntegrity.Stage.PREFLIGHT
    private var diagnostic: AdIntegrity.Diagnostic? = null
    private var dnsTunnel: StartIoDnsCompat? = null
    private var dnsEvidence = "Not attempted"
    private val timeout = Runnable {
        if (busy && !closed) {
            val waiting = stage == AdIntegrity.Stage.SDK_WAIT
            fail(if (waiting) AdIntegrity.Failure.INIT_TIMEOUT else AdIntegrity.Failure.TIMEOUT,
                when {
                    waiting -> AdIntegrity.Stage.SDK_WAIT_TIMEOUT
                    stage == AdIntegrity.Stage.SHOW_REQUEST || stage == AdIntegrity.Stage.SHOW_CALLBACK -> AdIntegrity.Stage.SHOW_TIMEOUT
                    else -> AdIntegrity.Stage.LOAD_TIMEOUT
                }, closeAd = true)
        }
    }
    private val safetyMonitor = object : Runnable {
        override fun run() {
            if (!busy || closed || lease == null) return
            if (!transportSafe()) finish("Recharge cancelled · disconnect the car first", closeAd = true)
            else main.postDelayed(this, 250L)
        }
    }

    private fun remaining() = if (PRODUCTION_ENABLED) localStore.remainingSeconds() else testStore.remaining()
    private fun canRecharge() = if (PRODUCTION_ENABLED) localStore.canRecharge()
        else remaining() <= ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS
    private fun credit(id: String) = if (PRODUCTION_ENABLED) localStore.recordEarnedReward(id) else testStore.recordTestReward(id)
    private fun allowed() = preferences.getBoolean("allowed", false)
    private fun current(attempt: Long) = !closed && busy && generation == attempt
    private fun alive() = !closed && !activity.isFinishing && !activity.isDestroyed
    // During the SDK's own fullscreen Activity the host legitimately loses focus.
    private fun transportSafe() = alive() && runCatching {
        !BridgeService.alive && !CarLifeState.running &&
            activity.getSystemService(UsbManager::class.java).accessoryList.isNullOrEmpty() &&
            !activity.getSystemService(KeyguardManager::class.java).isDeviceLocked
    }.getOrDefault(false)
    private fun safe() = transportSafe() && activity.hasWindowFocus() && safeToShow()
    private fun privacySafe() = transportSafe() && activity.hasWindowFocus() && safeForPrivacy()
    fun isBusy() = busy
    internal fun hasDiagnostic() = diagnostic != null
    internal fun diagnosticReport(): String? = diagnostic?.let { d ->
        buildString {
            append("NewEra ").append(com.headswap.desk.BuildConfig.VERSION_NAME)
            append("\nAndroid API: ").append(Build.VERSION.SDK_INT)
            append("\nStart.io SDK: ").append(SDK_VERSION)
            append("\nApp ID: ").append(APP_ID)
            append("\nMode: ").append(if (PRODUCTION_ENABLED) "Production" else if (com.headswap.desk.BuildConfig.RESERVE_DEMO_ADS) "Official demo ID (test)" else "Test")
            if (DNS_COMPAT_ENABLED) append("\nDNS compatibility: ").append(dnsEvidence)
            append("\nStage: ").append(d.stage.name)
            append("\nResult: ").append(d.failure.name)
            append("\nNetwork: ").append(d.network.name)
            append("\nSDK ready callback: ").append(sdkReadiness.state.name)
            append("\nNetwork checks: ").append(d.networkFlags)
            d.request?.let { evidence ->
                append("\nRequest: ").append(evidence.method)
                evidence.providerHost?.let { append(" · ").append(it) }
                evidence.httpStatus?.let { append("\nReported HTTP status: ").append(it) }
            }
            d.probe?.let { probe ->
                append("\nReachability check: ").append(probe.reach.label)
                probe.exceptionType?.let { append(" · ").append(it) }
            }
            d.exceptionType?.let { append("\nException: ").append(it) }
            d.sdkHint?.let { append("\nSDK hint: ").append(it) }
            append("\n\nThis is a local diagnostic, not proof of the underlying cause. Review before sharing.")
        }
    }

    private fun network(): AdIntegrity.Network = runCatching {
        val manager = activity.getSystemService(ConnectivityManager::class.java)
        val active = manager.activeNetwork ?: return@runCatching AdIntegrity.Network.OFFLINE
        val caps = manager.getNetworkCapabilities(active) ?: return@runCatching AdIntegrity.Network.UNKNOWN
        when {
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> AdIntegrity.Network.OFFLINE
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> AdIntegrity.Network.VALIDATED
            else -> AdIntegrity.Network.UNVERIFIED
        }
    }.getOrDefault(AdIntegrity.Network.UNKNOWN)

    private fun networkFlags(): String = runCatching {
        val manager = activity.getSystemService(ConnectivityManager::class.java)
        val active = manager.activeNetwork ?: return@runCatching "No active network"
        val caps = manager.getNetworkCapabilities(active)
        val transport = when {
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true -> "VPN"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobile"
            else -> "Other"
        }
        val privateDns = manager.getLinkProperties(active)?.isPrivateDnsActive
        "$transport · Private DNS: " + (privateDns?.toString() ?: "unknown")
    }.getOrDefault("Unknown")

    private fun fail(failure: AdIntegrity.Failure, at: AdIntegrity.Stage,
        error: RuntimeException? = null, hint: String? = null, closeAd: Boolean = false,
        probe: TransportProbe.Result? = null) {
        diagnostic = AdIntegrity.Diagnostic(at, failure, network(),
            error?.javaClass?.simpleName, AdIntegrity.diagnosticHint(hint), networkFlags(),
            AdIntegrity.requestEvidence(hint), probe)
        // Only stable categories and class names; no raw SDK responses or user identifiers.
        Log.w(TAG, "Start.io ${at.name}: ${failure.name} · ${diagnostic?.network?.name}" +
            (error?.javaClass?.simpleName?.let { " · $it" } ?: "") +
            (probe?.let { " · probe ${it.reach.name}" + (it.exceptionType?.let { t -> " $t" } ?: "") } ?: ""))
        finish(probe?.reach?.advice ?: failure.message, closeAd)
    }

    /** The SDK hides why the connection failed; name the failing layer before reporting. */
    private fun failTransport(attempt: Long, id: String, hint: String?) {
        if (DNS_COMPAT_ENABLED) {
            // Do not run a separate HTTP probe through the tunnel: counts must reflect SDK traffic.
            fail(AdIntegrity.Failure.TRANSPORT, AdIntegrity.Stage.LOAD_CALLBACK, hint = hint, closeAd = true)
            return
        }
        currentAd?.let { ad -> runCatching { ad.close() } }
        currentAd = null
        onStatus("Checking connection to reward service")
        armTimeout(25_000L) // The probe is bounded by its own 8 s connect + 8 s read timeouts.
        Thread({
            val result = TransportProbe.run()
            main.post {
                if (current(attempt) && lease == id)
                    fail(AdIntegrity.Failure.TRANSPORT, AdIntegrity.Stage.LOAD_CALLBACK, hint = hint,
                        closeAd = true, probe = result)
            }
        }, "reward-transport-probe").apply { isDaemon = true }.start()
    }

    fun cancel() {
        if (!busy || closed) return
        dialog?.dismiss()
        dialog = null
        finish(if (receipt?.credited == true) "Reserve recharged · all apps unlocked" else "Recharge cancelled", closeAd = true)
    }
    fun privacyOptionsRequired() = true

    private fun armTimeout(ms: Long = 60_000L) {
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, ms)
    }

    private fun finish(status: String, closeAd: Boolean = false) {
        main.removeCallbacks(timeout)
        main.removeCallbacks(safetyMonitor)
        generation++
        busy = false
        receipt?.cancel()
        receipt = null
        val ad = currentAd
        currentAd = null
        if (closeAd) runCatching { ad?.close() }
        dnsTunnel?.let { tunnel ->
            dnsEvidence += " · " + tunnel.evidence()
            tunnel.close()
        }
        dnsTunnel = null
        if (DNS_COMPAT_ENABLED && dnsEvidence != "Not attempted")
            Log.i(TAG, "DNS compatibility: $dnsEvidence") // Local, count-only connection evidence.
        lease?.let { ReserveAdLease.release(it) }
        lease = null
        if (!closed) onStatus(status)
    }

    fun close() {
        check(Looper.myLooper() == Looper.getMainLooper())
        closed = true
        dialog?.dismiss()
        dialog = null
        finish("", closeAd = true)
    }

    fun showPrivacyOptions() {
        if (busy || !privacySafe()) return
        busy = true
        val attempt = ++generation
        onStatus("Privacy options")
        privacyDialog(attempt, recharge = false)
    }

    private fun persistChoice(allow: Boolean, personalized: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        if (!preferences.edit().putBoolean("allowed", allow).putBoolean("personalized", allow && personalized).putLong("chosen_at", now).commit()) return false
        // Personalization requires separate explicit consent. Revocation stops new requests.
        if (sdkReadiness.state == SdkReadinessGate.State.WAITING || sdkReadiness.canRequest())
            runCatching { applyPrivacy(now) }
        return true
    }

    private fun privacyDialog(attempt: Long, recharge: Boolean) {
        if (!current(attempt) || !(if (recharge) safe() else privacySafe())) {
            finish("Privacy options unavailable")
            return
        }
        // This is separate from permission to personalize ads, which is always false.
        dialog = AlertDialog.Builder(activity)
            .setTitle("Advertising privacy")
            .setMessage("Reward videos are served by Start.io. Its SDK may process device identifiers, IP address, device and app information, approximate location and ad interactions, and share information with advertising partners. You may separately choose personalized or non-personalized ads. NewEra retains the US privacy opt-out.\n\nYou can decline and continue using Maps and Phone. You can change this choice here at any time. Turning ads off stops new NewEra ad requests; an already initialized SDK may continue some processing until the app is restarted. Review the advertising privacy notice before choosing.")
            .setPositiveButton("Allow reward videos") { _, _ ->
                if (current(attempt)) {
                    main.post {
                        if (current(attempt)) {
                            dialog = AlertDialog.Builder(activity)
                                .setTitle("Ad personalization")
                                .setMessage("Allow Start.io to use your app data for personalized advertising? You can decline and still request reward videos.")
                                .setPositiveButton("Allow personalization") { _, _ -> completeConsent(attempt, recharge, true) }
                                .setNegativeButton("Non-personalized") { _, _ -> completeConsent(attempt, recharge, false) }
                                .setOnCancelListener { if (current(attempt)) finish("Privacy choice unchanged") }
                                .show()
                        }
                    }
                }
            }
            .setNegativeButton("Disable ads") { _, _ ->
                if (current(attempt)) finish(if (persistChoice(false)) "Reward videos disabled · Basic available" else "Privacy setting could not be saved")
            }
            .setNeutralButton("Privacy notice") { _, _ ->
                if (current(attempt)) {
                    finish("Review privacy · then choose Privacy options")
                    runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL))) }
                }
            }
            .setOnCancelListener { if (current(attempt)) finish("Privacy choice unchanged") }
            .create()
        dialog?.setOnDismissListener { dialog = null }
        dialog?.show()
    }

    private fun completeConsent(attempt: Long, recharge: Boolean, personalized: Boolean) {
        if (!current(attempt)) return
        dialog = null
        if (!persistChoice(true, personalized)) finish("Privacy setting could not be saved")
        else if (recharge) awaitReady(attempt) { load(attempt) }
        else finish("Reward videos enabled")
    }

    fun rechargeWhenFocused() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (busy || closed || !alive()) return
        if (!canRecharge()) {
            onStatus(if (remaining() > ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS) "Reserve full" else "Reserve storage unavailable (LEDGER)")
            return
        }
        diagnostic = null
        dnsEvidence = "Not attempted"
        stage = AdIntegrity.Stage.PREFLIGHT
        busy = true
        val attempt = ++generation
        onStatus("Preparing reward video")
        awaitReady(attempt) {
            if (allowed()) load(attempt) else privacyDialog(attempt, recharge = true)
        }
    }

    fun recharge() = rechargeWhenFocused()

    private fun awaitReady(attempt: Long, next: () -> Unit) {
        val deadline = SystemClock.elapsedRealtime() + 3_000L
        fun poll() {
            if (!current(attempt)) return
            if (!alive()) finish("Recharge cancelled", closeAd = true)
            else if (safe()) next()
            else if (SystemClock.elapsedRealtime() >= deadline)
                finish("Recharge unavailable · phone or connection not ready", closeAd = true)
            else main.postDelayed({ poll() }, 100L)
        }
        poll()
    }

    private fun applyPrivacy(timestamp: Long) {
        StartAppSDK.setUserConsent(activity, "pas", timestamp, allowed() && preferences.getBoolean("personalized", false))
        StartAppSDK.getExtras(activity).edit().putString("IABUSPrivacy_String", "1YYN").apply()
    }

    private fun load(attempt: Long) {
        if (!current(attempt) || !safe() || !allowed() || !canRecharge()) {
            finish("Recharge cancelled")
            return
        }
        if (network() == AdIntegrity.Network.OFFLINE) {
            fail(AdIntegrity.Failure.NETWORK, AdIntegrity.Stage.PREFLIGHT)
            return
        }
        val id = UUID.randomUUID().toString()
        if (!ReserveAdLease.acquire(id)) {
            finish("A reward video is already in progress")
            return
        }
        lease = id
        receipt = RewardReceipt()
        main.post(safetyMonitor)
        if (DNS_COMPAT_ENABLED) prepareDnsCompatibility(attempt, id)
        else initializeAndWait(attempt, id)
    }

    private fun prepareDnsCompatibility(attempt: Long, id: String) {
        onStatus("Preparing Start.io DNS compatibility")
        armTimeout(30_000L)
        val context = activity.applicationContext
        Thread({
            val prepared = StartIoDnsCompat.prepare(context)
            main.post {
                if (!current(attempt) || lease != id || !transportSafe() || !allowed()) {
                    prepared.tunnel?.close()
                    if (current(attempt)) finish("Recharge cancelled", closeAd = true)
                    return@post
                }
                dnsEvidence = prepared.status
                val tunnel = prepared.tunnel
                if (tunnel != null) {
                    if (tunnel.activate()) {
                        dnsTunnel = tunnel
                        dnsEvidence += " · forwarding original HTTPS"
                        onStatus("Start.io DNS compatibility active")
                    } else {
                        tunnel.close()
                        dnsEvidence += " · not activated"
                    }
                }
                awaitReady(attempt) { initializeAndWait(attempt, id) }
            }
        }, "startio-dns-compatibility").apply { isDaemon = true }.start()
    }

    private fun initializeAndWait(attempt: Long, id: String) {
        // Explicit opt-in happened before acquiring the lease. Follow the official SDK demo:
        // use initParams and wait for its readiness callback, never request ads while initializing.
        val token = sdkReadiness.begin()
        if (token != null) {
            try {
                stage = AdIntegrity.Stage.SDK_INIT
                val callbackHandler = Handler(Looper.getMainLooper())
                StartIoRewardEngine.initialize(activity, APP_ID, !PRODUCTION_ENABLED) {
                    callbackHandler.post { sdkReadiness.ready(token) }
                }
                stage = AdIntegrity.Stage.SDK_PRIVACY
                applyPrivacy(preferences.getLong("chosen_at", System.currentTimeMillis()))
            } catch (error: RuntimeException) {
                sdkReadiness.fail(token)
                if (current(attempt)) fail(
                    if (stage == AdIntegrity.Stage.SDK_PRIVACY) AdIntegrity.Failure.PRIVACY else AdIntegrity.Failure.INITIALIZATION,
                    stage, error, closeAd = true)
                return
            }
        }
        stage = AdIntegrity.Stage.SDK_WAIT
        armTimeout(25_000L)
        onStatus("Preparing reward service")
        fun poll() {
            if (!current(attempt) || lease != id) return
            if (!transportSafe() || !allowed()) {
                finish("Recharge cancelled", closeAd = true)
                return
            }
            when (sdkReadiness.state) {
                SdkReadinessGate.State.READY -> awaitReady(attempt) { requestReward(attempt, id) }
                SdkReadinessGate.State.FAILED -> fail(AdIntegrity.Failure.INITIALIZATION, AdIntegrity.Stage.SDK_INIT, closeAd = true)
                else -> main.postDelayed({ poll() }, 100L)
            }
        }
        poll()
    }

    private fun requestReward(attempt: Long, id: String) {
        if (!current(attempt) || lease != id) return
        if (!safe() || !allowed() || !canRecharge() || !sdkReadiness.canRequest()) {
            finish("Recharge cancelled", closeAd = true)
            return
        }
        if (network() == AdIntegrity.Network.OFFLINE) {
            fail(AdIntegrity.Failure.NETWORK, AdIntegrity.Stage.PREFLIGHT)
            return
        }
        armTimeout()
        onStatus(if (PRODUCTION_ENABLED) "Loading reward video" else "Loading test video")
        try {
            stage = AdIntegrity.Stage.SDK_PRIVACY
            applyPrivacy(preferences.getLong("chosen_at", System.currentTimeMillis()))
            stage = AdIntegrity.Stage.AD_CREATE
            val ad = StartIoRewardEngine.create(activity)
            currentAd = ad
            stage = AdIntegrity.Stage.LOAD_REQUEST
            StartIoRewardEngine.load(ad, object : AdEventListener {
                override fun onReceiveAd(loaded: Ad) {
                    main.post {
                        if (!current(attempt) || currentAd !== ad || stage != AdIntegrity.Stage.LOAD_REQUEST) return@post
                        stage = AdIntegrity.Stage.LOAD_CALLBACK
                        awaitReady(attempt) { show(attempt, id, ad) }
                    }
                }
                override fun onFailedToReceiveAd(failed: Ad?) {
                    main.post {
                        if (!current(attempt) || currentAd !== ad || stage != AdIntegrity.Stage.LOAD_REQUEST) return@post
                        stage = AdIntegrity.Stage.LOAD_CALLBACK
                        val primary = runCatching { failed?.errorMessage }.getOrNull()
                        val fallback = runCatching { ad.errorMessage }.getOrNull()
                        val hint = AdIntegrity.bestHint(primary, fallback)
                        val failure = AdIntegrity.callback(primary, fallback)
                        if (failure == AdIntegrity.Failure.TRANSPORT) {
                            failTransport(attempt, id, hint)
                        } else {
                            fail(failure, AdIntegrity.Stage.LOAD_CALLBACK, hint = hint, closeAd = true)
                        }
                    }
                }
            })
        } catch (error: RuntimeException) {
            if (current(attempt)) {
                val failure = when (stage) {
                    AdIntegrity.Stage.SDK_INIT -> AdIntegrity.Failure.INITIALIZATION
                    AdIntegrity.Stage.SDK_PRIVACY -> AdIntegrity.Failure.PRIVACY
                    else -> AdIntegrity.Failure.REQUEST
                }
                fail(failure, stage, error, closeAd = true)
            }
        }
    }

    private fun show(attempt: Long, id: String, ad: StartAppAd) {
        if (!current(attempt)) return
        if (!safe() || !allowed() || !canRecharge()) {
            finish("Recharge cancelled", closeAd = true)
            return
        }
        val reward = receipt ?: return finish("Reward unavailable")
        if (!reward.beginShow()) return
        stage = AdIntegrity.Stage.SHOW_REQUEST
        armTimeout(240_000L)
        try {
            ad.setVideoListener {
                main.post {
                    if (current(attempt) && allowed() && transportSafe()) {
                        reward.complete { credit(id) }
                        if (reward.credited) onStatus("Reserve recharged · all apps unlocked")
                    }
                }
            }
            onStatus("Reward video playing")
            val shown = ad.showAd(object : AdDisplayListener {
                override fun adDisplayed(shown: Ad) {}
                override fun adClicked(clicked: Ad) {}
                override fun adNotDisplayed(failed: Ad) {
                    main.post {
                        if (current(attempt)) fail(AdIntegrity.Failure.SHOW, AdIntegrity.Stage.SHOW_CALLBACK,
                            hint = runCatching { failed.errorMessage }.getOrNull(), closeAd = true)
                    }
                }
                override fun adHidden(hidden: Ad) {
                    // Never reward dismissal. A short grace window accepts an already queued
                    // completion event for this exact attempt, then invalidates all callbacks.
                    main.postDelayed({
                        if (current(attempt)) finish(when {
                            reward.credited -> "Reserve recharged · all apps unlocked"
                            reward.attempted -> "Reward storage failed (LEDGER)"
                            else -> "Video closed · no reward recorded"
                        })
                    }, 500L)
                }
            })
            if (!shown && current(attempt)) fail(AdIntegrity.Failure.SHOW, AdIntegrity.Stage.SHOW_REQUEST,
                hint = runCatching { ad.errorMessage }.getOrNull(), closeAd = true)
        } catch (error: RuntimeException) {
            if (current(attempt)) fail(AdIntegrity.Failure.SHOW, AdIntegrity.Stage.SHOW_REQUEST, error, closeAd = true)
        }
    }

    companion object {
        internal val PRODUCTION_ENABLED = com.headswap.desk.BuildConfig.RESERVE_PRODUCTION_ADS
        private val DNS_COMPAT_ENABLED = com.headswap.desk.BuildConfig.RESERVE_DNS_COMPAT
        private val APP_ID = if (com.headswap.desk.BuildConfig.RESERVE_DEMO_ADS) "205489527" else "211578051"
        private const val SDK_VERSION = "5.5.2"
        private const val TAG = "DriveReserveAds"
        private const val PRIVACY_URL = "https://github.com/hp8crn9vmd-code/NewEra/blob/main/docs/ADVERTISING_PRIVACY.md"
        // Only read/write on the main thread, after explicit consent.
        private val sdkReadiness = SdkReadinessGate()
    }
}
