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
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.inmobi.ads.AdMetaInfo
import com.inmobi.ads.InMobiAdRequestStatus
import com.inmobi.ads.InMobiInterstitial
import com.inmobi.ads.listeners.InterstitialAdEventListener
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener
import com.startapp.sdk.adsbase.adlisteners.AdEventListener
import java.util.UUID

/** Rewarded video controller: AdMob first, then InMobi, then Start.io, each only when the previous has no video.
 * All transitions run on the main thread.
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
    private val preferences = activity.getSharedPreferences(PRIVACY_PREFS, Context.MODE_PRIVATE)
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
    private var fillResults: List<AdIntegrity.FillResult>? = null
    private var adMobAd: RewardedAd? = null
    private var adMobPhase = false
    private var adMobTimer: Runnable? = null
    private var adMobEvidence = NOT_ATTEMPTED
    private var inMobiAd: InMobiInterstitial? = null
    private var inMobiPhase = false
    private var inMobiTimer: Runnable? = null
    private var inMobiEvidence = NOT_ATTEMPTED
    /** True only when InMobi itself answered that it has no ad; not for timeouts or errors. */
    private var inMobiNoFill = false
    private var freeEvidence: String? = null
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
    // Choices made under the earlier non-personalized wording must be asked again.
    private fun allowed() = consentGranted(preferences)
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
    internal fun hasDiagnostic() = diagnostic != null || fillResults != null ||
        inMobiEvidence != NOT_ATTEMPTED || adMobEvidence != NOT_ATTEMPTED
    internal fun diagnosticReport(): String? {
        val d = diagnostic
        val fill = fillResults
        if (!hasDiagnostic()) return null
        return buildString {
            append("NewEra ").append(com.headswap.desk.BuildConfig.VERSION_NAME)
            append("\nAndroid API: ").append(Build.VERSION.SDK_INT)
            append("\nDevice signals (local, read-only):").append(DeviceAdSignals.report(activity))
            append("\nAdMob SDK: ").append(AdMobRewardEngine.SDK_VERSION)
            append(if (PRODUCTION_ENABLED) " · live unit" else " · Google sample unit (test)")
            append("\nAdMob result: ").append(adMobEvidence)
            append("\nInMobi SDK: ").append(InMobiRewardEngine.SDK_VERSION)
            append(if (InMobiRewardEngine.ENABLED) " · placement configured" else " · not configured")
            append("\nInMobi result: ").append(inMobiEvidence)
            SdkLogTail.inMobi.takeIf { it.isNotEmpty() }?.let { lines ->
                append("\nInMobi log (this app only, redacted):")
                lines.forEach { append("\n  ").append(it) }
            }
            append("\nInMobi test or live ads: set in the InMobi dashboard")
            freeEvidence?.let { append("\nNo-video grant: ").append(it) }
            append("\nStart.io SDK: ").append(SDK_VERSION)
            append("\nApp ID: ").append(APP_ID)
            append("\nMode: ").append(if (PRODUCTION_ENABLED) "Production" else if (com.headswap.desk.BuildConfig.RESERVE_DEMO_ADS) "Official demo ID (test)" else "Test")
            if (DNS_COMPAT_ENABLED) append("\nDNS compatibility: ").append(dnsEvidence)
            if (d != null) {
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
            }
            if (fill != null) {
                append("\n\nFill test (loaded only, never shown, no reward):")
                if (d == null) append("\nNetwork checks: ").append(networkFlags())
                fill.forEach { r ->
                    append("\n").append(r.label).append(": ")
                    append(when (r.received) { true -> "received"; false -> "not received"; null -> "no answer" })
                    if (r.detail.isNotEmpty()) append(" · ").append(r.detail)
                }
                append("\nVerdict: ").append(AdIntegrity.fillVerdict(fill))
            }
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
        probe: TransportProbe.Result? = null, status: String? = null) {
        diagnostic = AdIntegrity.Diagnostic(at, failure, network(),
            error?.javaClass?.simpleName, AdIntegrity.diagnosticHint(hint), networkFlags(),
            AdIntegrity.requestEvidence(hint), probe)
        // Only stable categories and class names; no raw SDK responses or user identifiers.
        Log.w(TAG, "Start.io ${at.name}: ${failure.name} · ${diagnostic?.network?.name}" +
            (error?.javaClass?.simpleName?.let { " · $it" } ?: "") +
            (probe?.let { " · probe ${it.reach.name}" + (it.exceptionType?.let { t -> " $t" } ?: "") } ?: ""))
        finish(status ?: probe?.reach?.advice ?: failure.message, closeAd)
    }

    /**
     * InMobi and Start.io both answered "no ad" (AdMob had none either, or could not be asked), so the user cannot earn Reserve by watching one. Grant the
     * same 12 hours, at most once per 24 hours. Blocked connections, timeouts, errors, cancelled
     * and unfinished videos never reach this. Returns the status to show, or null for the default.
     */
    private fun grantWithoutVideo(id: String): String? {
        if (!PRODUCTION_ENABLED || !inMobiNoFill || !allowed() || !transportSafe()) return null
        val granted = localStore.recordFreeGrant(id)
        val wait = if (granted) null else localStore.freeWaitMillis()
        freeEvidence = when {
            granted -> "12 hours added"
            wait == null -> "ledger unavailable"
            wait > 0 -> "already used in the last 24 hours"
            else -> "not recorded"
        }
        return ReservePresentation.noVideoMessage(granted, wait)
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
        finish("Recharge cancelled", closeAd = true)
    }
    fun privacyOptionsRequired() = true

    private fun armTimeout(ms: Long = 60_000L) {
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, ms)
    }

    private fun finish(status: String, closeAd: Boolean = false) {
        main.removeCallbacks(timeout)
        main.removeCallbacks(safetyMonitor)
        cancelAdMobTimer()
        adMobPhase = false
        adMobAd = null
        cancelInMobiTimer()
        inMobiPhase = false
        inMobiAd = null // InMobi has no close call; stale callbacks are ignored by identity.
        generation++
        busy = false
        // The reward is already saved: a late timeout or a plugged-in cable must not report it as lost.
        val outcome = if (receipt?.credited == true) RECHARGED else status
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
        if (!closed) onStatus(outcome)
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

    private fun persistChoice(allow: Boolean): Boolean {
        val now = System.currentTimeMillis()
        if (!preferences.edit().putBoolean("allowed", allow).putLong("chosen_at", now)
                .putInt("consent_version", CONSENT_VERSION).commit()) return false
        if (!allow) InMobiRewardEngine.revokeConsent()
        // Revocation prevents future app-initiated ad requests.
        if (sdkReadiness.state == SdkReadinessGate.State.WAITING || sdkReadiness.canRequest())
            runCatching { applyPrivacy(now) }
        return true
    }

    private fun privacyDialog(attempt: Long, recharge: Boolean) {
        if (!current(attempt) || !(if (recharge) safe() else privacySafe())) {
            finish("Privacy options unavailable")
            return
        }
        dialog = AlertDialog.Builder(activity)
            .setTitle("Advertising privacy")
            .setMessage("Reward videos are served by Google AdMob and, when it has no video, by InMobi or Start.io. Their SDKs may process device identifiers, IP address, device and app information, approximate location and ad interactions, and share information with advertising partners. Allowing reward videos lets Google, InMobi, Start.io and their partners use this information to choose relevant ads. In some regions Google also shows its own consent form.\n\nYou can decline and continue using Maps and Phone. You can change this choice here at any time. Turning ads off stops new NewEra ad requests; an already initialized SDK may continue some processing until the app is restarted. Review the advertising privacy notice before choosing.")
            .setPositiveButton("Allow reward videos") { _, _ ->
                if (current(attempt)) {
                    if (!persistChoice(true)) finish("Privacy setting could not be saved")
                    else if (recharge) awaitReady(attempt) { load(attempt) }
                    else googlePrivacyForm(attempt)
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

    /** Where Google requires it, its consent choices stay changeable from Privacy options. */
    private fun googlePrivacyForm(attempt: Long) {
        val shown = runCatching {
            AdMobRewardEngine.privacyFormRequired(activity).also { required ->
                if (required) AdMobRewardEngine.showPrivacyForm(activity) {
                    if (current(attempt)) finish("Reward videos enabled")
                }
            }
        }.getOrDefault(false)
        if (!shown) finish("Reward videos enabled")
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
        adMobEvidence = NOT_ATTEMPTED
        inMobiEvidence = NOT_ATTEMPTED
        inMobiNoFill = false
        freeEvidence = null
        SdkLogTail.clear()
        stage = AdIntegrity.Stage.PREFLIGHT
        busy = true
        val attempt = ++generation
        onStatus("Preparing reward video")
        awaitReady(attempt) {
            if (allowed()) load(attempt) else privacyDialog(attempt, recharge = true)
        }
    }

    fun recharge() = rechargeWhenFocused()

    /**
     * Loads one ad of each type with the same SDK session, app ID, consent and connection as a
     * reward request, and never shows any of them. If another type arrives while reward video
     * does not, the integration works and only reward video demand is missing.
     */
    fun runFillTest() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (busy || closed || !alive()) return
        if (!allowed()) {
            onStatus("Allow reward videos in Privacy options first")
            return
        }
        stage = AdIntegrity.Stage.PREFLIGHT
        fillResults = null
        DeviceAdSignals.refreshAdvertisingId(activity)
        busy = true
        val attempt = ++generation
        onStatus("Running ad fill test")
        awaitReady(attempt) {
            if (network() == AdIntegrity.Network.OFFLINE) {
                finish(AdIntegrity.Failure.NETWORK.message)
                return@awaitReady
            }
            val id = UUID.randomUUID().toString()
            if (!ReserveAdLease.acquire(id)) {
                finish("A reward video is already in progress")
                return@awaitReady
            }
            lease = id
            dnsEvidence = "Not attempted"
            main.post(safetyMonitor)
            startSdk(attempt, id) { fillStep(attempt, id, 0, emptyList()) }
        }
    }

    /**
     * Opens [OfficialStartIoProbeActivity] in its own process: Start.io set up exactly as its
     * official demo, without this controller. Same consent and car-disconnected gates.
     */
    fun runOfficialProbe() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (busy || closed || !alive()) return
        if (!allowed()) {
            onStatus("Allow reward videos in Privacy options first")
            return
        }
        // Window focus may not be back yet right after the chooser closes.
        if (!transportSafe() || !safeToShow()) {
            onStatus("Official test unavailable · phone or connection not ready")
            return
        }
        runCatching { activity.startActivity(Intent(activity, OfficialStartIoProbeActivity::class.java)) }
            .onFailure { onStatus("Official test could not start") }
    }

    private fun fillStep(attempt: Long, id: String, index: Int, results: List<AdIntegrity.FillResult>) {
        if (!current(attempt) || lease != id) return
        main.removeCallbacks(timeout) // Each step has its own bounded timer.
        if (!transportSafe() || !allowed()) {
            finish("Fill test cancelled", closeAd = true)
            return
        }
        if (index >= FILL_MODES.size) {
            fillResults = results
            finish(if (results.any { it.received == true }) "Fill test done · ads received · see Ad diagnostics"
                else "Fill test done · no ads received · see Ad diagnostics", closeAd = true)
            return
        }
        val (mode, label) = FILL_MODES[index]
        val rewarded = mode == StartAppAd.AdMode.REWARDED_VIDEO
        onStatus("Fill test ${index + 1}/${FILL_MODES.size} · $label")
        val ad = try {
            stage = AdIntegrity.Stage.SDK_PRIVACY
            applyPrivacy(preferences.getLong("chosen_at", System.currentTimeMillis()))
            stage = AdIntegrity.Stage.AD_CREATE
            StartIoRewardEngine.create(activity)
        } catch (error: RuntimeException) {
            fillStep(attempt, id, index + 1,
                results + AdIntegrity.FillResult(label, rewarded, null, error.javaClass.simpleName))
            return
        }
        currentAd = ad
        var settled = false
        lateinit var timer: Runnable
        fun settle(received: Boolean?, detail: String) {
            if (settled) return
            settled = true
            main.removeCallbacks(timer)
            if (!current(attempt) || lease != id || currentAd !== ad) return
            currentAd = null
            runCatching { ad.close() } // Loaded only for evidence; never shown.
            fillStep(attempt, id, index + 1, results + AdIntegrity.FillResult(label, rewarded, received, detail))
        }
        timer = Runnable { settle(null, "timed out") }
        main.postDelayed(timer, FILL_STEP_MS)
        stage = AdIntegrity.Stage.LOAD_REQUEST
        try {
            StartIoRewardEngine.load(ad, mode, object : AdEventListener {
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
            })
        } catch (error: RuntimeException) {
            settle(null, error.javaClass.simpleName)
        }
    }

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
        // Match the user's explicit choice. Sending a refusal plus the US "opted out of sale"
        // string to every user lets most bidders skip the request (HTTP 204, NO_FILL).
        val allow = allowed()
        StartAppSDK.setUserConsent(activity, "pas", timestamp, allow)
        StartAppSDK.getExtras(activity).edit()
            .putString("IABUSPrivacy_String", if (allow) "1YNN" else "1YYN").apply()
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
        DeviceAdSignals.refreshAdvertisingId(activity) // Consent is granted here; state only, never the ID.
        val id = UUID.randomUUID().toString()
        if (!ReserveAdLease.acquire(id)) {
            finish("A reward video is already in progress")
            return
        }
        lease = id
        receipt = RewardReceipt()
        main.post(safetyMonitor)
        requestAdMob(attempt, id)
    }

    private fun adMobCurrent(attempt: Long, id: String) = current(attempt) && lease == id && adMobPhase

    private fun cancelAdMobTimer() {
        adMobTimer?.let { main.removeCallbacks(it) }
        adMobTimer = null
    }

    /** Each AdMob wait is bounded separately: a slow, blocked or empty answer moves on to InMobi. */
    private fun armAdMobTimer(attempt: Long, id: String, ms: Long, step: String) {
        cancelAdMobTimer()
        val timer = Runnable { leaveAdMob(attempt, id, "$step timed out") }
        adMobTimer = timer
        main.postDelayed(timer, ms)
    }

    private fun leaveAdMob(attempt: Long, id: String, evidence: String) {
        if (!adMobCurrent(attempt, id)) return
        cancelAdMobTimer()
        adMobPhase = false
        adMobAd = null
        adMobEvidence = evidence
        Log.i(TAG, "AdMob: $evidence · trying the next network")
        if (!transportSafe() || !allowed() || !canRecharge()) {
            finish("Recharge cancelled", closeAd = true)
            return
        }
        if (InMobiRewardEngine.ENABLED) requestInMobi(attempt, id) else startStartIo(attempt, id)
    }

    private fun requestAdMob(attempt: Long, id: String) {
        if (!current(attempt) || lease != id) return
        main.removeCallbacks(timeout) // The AdMob timer below bounds this phase.
        adMobPhase = true
        stage = AdIntegrity.Stage.SDK_PRIVACY
        onStatus("Checking privacy settings")
        armAdMobTimer(attempt, id, ADMOB_START_MS, "Consent check")
        try {
            AdMobRewardEngine.updateConsent(activity) { error ->
                if (!adMobCurrent(attempt, id)) return@updateConsent
                // An earlier session's consent may still be valid when the update fails.
                if (error != null) startAdMob(attempt, id, error)
                else {
                    cancelAdMobTimer() // Never time out while the user reads Google's form.
                    awaitReady(attempt) {
                        AdMobRewardEngine.showConsentFormIfRequired(activity) { formError ->
                            if (adMobCurrent(attempt, id)) startAdMob(attempt, id, formError)
                        }
                    }
                }
            }
        } catch (error: RuntimeException) {
            leaveAdMob(attempt, id, "Consent check failed · ${error.javaClass.simpleName}")
        }
    }

    private fun startAdMob(attempt: Long, id: String, consentError: String?) {
        if (!AdMobRewardEngine.canRequestAds(activity)) {
            leaveAdMob(attempt, id, "Not asked · " + (consentError ?: "no consent in Google's form"))
            return
        }
        stage = AdIntegrity.Stage.SDK_INIT
        onStatus("Preparing reward service")
        armAdMobTimer(attempt, id, ADMOB_START_MS, "Start")
        try {
            AdMobRewardEngine.initialize(activity) {
                if (adMobCurrent(attempt, id)) awaitReady(attempt) { loadAdMob(attempt, id) }
            }
        } catch (error: RuntimeException) {
            leaveAdMob(attempt, id, "Start failed · ${error.javaClass.simpleName}")
        }
    }

    private fun loadAdMob(attempt: Long, id: String) {
        if (!adMobCurrent(attempt, id)) return
        if (!safe() || !allowed() || !canRecharge()) {
            finish("Recharge cancelled", closeAd = true)
            return
        }
        if (network() == AdIntegrity.Network.OFFLINE) {
            fail(AdIntegrity.Failure.NETWORK, AdIntegrity.Stage.PREFLIGHT)
            return
        }
        onStatus(if (PRODUCTION_ENABLED) "Loading reward video" else "Loading test video")
        armAdMobTimer(attempt, id, ADMOB_LOAD_MS, "Load")
        stage = AdIntegrity.Stage.LOAD_REQUEST
        try {
            AdMobRewardEngine.load(activity, PRODUCTION_ENABLED, object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) {
                    main.post {
                        if (!adMobCurrent(attempt, id) || stage != AdIntegrity.Stage.LOAD_REQUEST) return@post
                        cancelAdMobTimer()
                        stage = AdIntegrity.Stage.LOAD_CALLBACK
                        adMobEvidence = "Video received"
                        adMobAd = ad
                        awaitReady(attempt) { showAdMob(attempt, id, ad) }
                    }
                }
                override fun onAdFailedToLoad(error: LoadAdError) {
                    main.post {
                        if (adMobCurrent(attempt, id) && stage == AdIntegrity.Stage.LOAD_REQUEST)
                            leaveAdMob(attempt, id, AdMobRewardEngine.loadError(error))
                    }
                }
            })
        } catch (error: RuntimeException) {
            leaveAdMob(attempt, id, "Load failed · ${error.javaClass.simpleName}")
        }
    }

    private fun showAdMob(attempt: Long, id: String, ad: RewardedAd) {
        if (!adMobCurrent(attempt, id) || adMobAd !== ad) return
        if (!safe() || !allowed() || !canRecharge()) {
            finish("Recharge cancelled", closeAd = true)
            return
        }
        val reward = receipt ?: return finish("Reward unavailable")
        if (!reward.beginShow()) return
        adMobPhase = false // From here a failure ends the attempt; no second video after this one.
        stage = AdIntegrity.Stage.SHOW_REQUEST
        armTimeout(240_000L)
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                main.post { if (current(attempt) && adMobAd === ad) stage = AdIntegrity.Stage.SHOW_CALLBACK }
            }
            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                main.post {
                    if (current(attempt) && adMobAd === ad) {
                        adMobEvidence = "Video could not be displayed (${error.code})"
                        fail(AdIntegrity.Failure.SHOW, AdIntegrity.Stage.SHOW_CALLBACK,
                            hint = "AdMob display failed", closeAd = true)
                    }
                }
            }
            override fun onAdDismissedFullScreenContent() {
                // Never reward dismissal. Accept an already queued reward event for this exact attempt.
                main.postDelayed({
                    val done = receipt
                    if (current(attempt) && adMobAd === ad) finish(when {
                        done?.credited == true -> RECHARGED
                        done?.attempted == true -> "Reward storage failed (LEDGER)"
                        else -> "Video closed · no reward recorded"
                    })
                }, 500L)
            }
        }
        onStatus("Reward video playing")
        try {
            ad.show(activity) {
                main.post {
                    if (current(attempt) && adMobAd === ad && allowed() && transportSafe()) {
                        reward.complete { credit(id) }
                        if (reward.credited) {
                            adMobEvidence = "Video completed · reward recorded"
                            onStatus(RECHARGED)
                        }
                    }
                }
            }
        } catch (error: RuntimeException) {
            if (current(attempt)) {
                adMobEvidence = "Video could not be displayed"
                fail(AdIntegrity.Failure.SHOW, AdIntegrity.Stage.SHOW_REQUEST, error, closeAd = true)
            }
        }
    }

    private fun startStartIo(attempt: Long, id: String) = startSdk(attempt, id) { requestReward(attempt, id) }

    private fun inMobiCurrent(attempt: Long, id: String) = current(attempt) && lease == id && inMobiPhase

    private fun cancelInMobiTimer() {
        inMobiTimer?.let { main.removeCallbacks(it) }
        inMobiTimer = null
    }

    /** InMobi waits are bounded separately: a slow or empty answer falls back to Start.io. */
    private fun armInMobiTimer(attempt: Long, id: String, ms: Long, step: String) {
        cancelInMobiTimer()
        val timer = Runnable { if (inMobiCurrent(attempt, id)) fallbackToStartIo(attempt, id, "$step timed out") }
        inMobiTimer = timer
        main.postDelayed(timer, ms)
    }

    private fun fallbackToStartIo(attempt: Long, id: String, evidence: String) {
        if (!inMobiCurrent(attempt, id)) return
        cancelInMobiTimer()
        inMobiPhase = false
        inMobiAd = null
        inMobiEvidence = evidence
        Log.i(TAG, "InMobi: $evidence · trying Start.io")
        SdkLogTail.captureInMobi()
        if (!transportSafe() || !allowed() || !canRecharge()) {
            finish("Recharge cancelled", closeAd = true)
            return
        }
        startStartIo(attempt, id)
    }

    private fun requestInMobi(attempt: Long, id: String) {
        if (!current(attempt) || lease != id) return
        main.removeCallbacks(timeout) // The InMobi timer below bounds this phase.
        inMobiPhase = true
        stage = AdIntegrity.Stage.SDK_INIT
        onStatus("Preparing reward service")
        armInMobiTimer(attempt, id, INMOBI_INIT_MS, "Start")
        InMobiRewardEngine.initialize(activity) { error ->
            if (!inMobiCurrent(attempt, id)) return@initialize
            when {
                !transportSafe() || !allowed() -> finish("Recharge cancelled", closeAd = true)
                error != null -> fallbackToStartIo(attempt, id, "Start failed · $error")
                else -> awaitReady(attempt) { loadInMobi(attempt, id) }
            }
        }
    }

    private fun loadInMobi(attempt: Long, id: String) {
        if (!inMobiCurrent(attempt, id)) return
        if (!safe() || !allowed() || !canRecharge()) {
            finish("Recharge cancelled", closeAd = true)
            return
        }
        if (network() == AdIntegrity.Network.OFFLINE) {
            fail(AdIntegrity.Failure.NETWORK, AdIntegrity.Stage.PREFLIGHT)
            return
        }
        onStatus(if (PRODUCTION_ENABLED) "Loading reward video" else "Loading test video")
        armInMobiTimer(attempt, id, INMOBI_LOAD_MS, "Load")
        stage = AdIntegrity.Stage.AD_CREATE
        val ad = try {
            InMobiRewardEngine.create(activity, inMobiListener(attempt, id))
        } catch (error: RuntimeException) {
            fallbackToStartIo(attempt, id, "Create failed · ${error.javaClass.simpleName}")
            return
        }
        inMobiAd = ad
        stage = AdIntegrity.Stage.LOAD_REQUEST
        try {
            ad.load()
        } catch (error: RuntimeException) {
            fallbackToStartIo(attempt, id, "Load failed · ${error.javaClass.simpleName}")
        }
    }

    private fun inMobiListener(attempt: Long, id: String) = object : InterstitialAdEventListener() {
        override fun onAdLoadSucceeded(ad: InMobiInterstitial, info: AdMetaInfo) {
            main.post {
                if (!inMobiCurrent(attempt, id) || inMobiAd !== ad || stage != AdIntegrity.Stage.LOAD_REQUEST) return@post
                cancelInMobiTimer()
                stage = AdIntegrity.Stage.LOAD_CALLBACK
                inMobiEvidence = "Video received"
                awaitReady(attempt) { showInMobi(attempt, id, ad) }
            }
        }
        override fun onAdLoadFailed(ad: InMobiInterstitial, status: InMobiAdRequestStatus) {
            main.post {
                if (!inMobiCurrent(attempt, id) || inMobiAd !== ad || stage != AdIntegrity.Stage.LOAD_REQUEST) return@post
                // Code name plus InMobi's own message, with IDs, addresses and long numbers redacted.
                val code = runCatching { status.statusCode.name }.getOrNull() ?: "UNKNOWN"
                val message = runCatching { AdIntegrity.diagnosticHint(status.message) }.getOrNull()
                inMobiNoFill = status.statusCode == InMobiAdRequestStatus.StatusCode.NO_FILL
                fallbackToStartIo(attempt, id, "No video · $code" + (message?.let { " · InMobi says: $it" } ?: ""))
            }
        }
        override fun onAdDisplayFailed(ad: InMobiInterstitial) {
            main.post {
                if (current(attempt) && inMobiAd === ad) {
                    inMobiEvidence = "Video could not be displayed"
                    fail(AdIntegrity.Failure.SHOW, AdIntegrity.Stage.SHOW_CALLBACK, hint = "InMobi display failed", closeAd = true)
                }
            }
        }
        override fun onAdDisplayed(ad: InMobiInterstitial, info: AdMetaInfo) {
            main.post { if (current(attempt) && inMobiAd === ad) stage = AdIntegrity.Stage.SHOW_CALLBACK }
        }
        override fun onRewardsUnlocked(ad: InMobiInterstitial, rewards: Map<Any, Any>?) {
            main.post {
                val reward = receipt
                if (current(attempt) && inMobiAd === ad && reward != null && allowed() && transportSafe()) {
                    reward.complete { credit(id) }
                    if (reward.credited) {
                        inMobiEvidence = "Video completed · reward recorded"
                        onStatus(RECHARGED)
                    }
                }
            }
        }
        override fun onAdDismissed(ad: InMobiInterstitial) {
            // Never reward dismissal. Accept an already queued reward event for this exact attempt.
            main.postDelayed({
                val reward = receipt
                if (current(attempt) && inMobiAd === ad) finish(when {
                    reward?.credited == true -> RECHARGED
                    reward?.attempted == true -> "Reward storage failed (LEDGER)"
                    else -> "Video closed · no reward recorded"
                })
            }, 500L)
        }
    }

    private fun showInMobi(attempt: Long, id: String, ad: InMobiInterstitial) {
        if (!inMobiCurrent(attempt, id) || inMobiAd !== ad) return
        if (!safe() || !allowed() || !canRecharge()) {
            finish("Recharge cancelled", closeAd = true)
            return
        }
        val reward = receipt ?: return finish("Reward unavailable")
        if (!ad.isReady()) {
            fallbackToStartIo(attempt, id, "Video expired before display")
            return
        }
        if (!reward.beginShow()) return
        inMobiPhase = false // From here a failure ends the attempt; no second video after this one.
        stage = AdIntegrity.Stage.SHOW_REQUEST
        armTimeout(240_000L)
        onStatus("Reward video playing")
        try {
            ad.show()
        } catch (error: RuntimeException) {
            if (current(attempt)) {
                inMobiEvidence = "Video could not be displayed"
                fail(AdIntegrity.Failure.SHOW, AdIntegrity.Stage.SHOW_REQUEST, error, closeAd = true)
            }
        }
    }

    /** Same path for reward requests and the fill test: DNS compatibility, then SDK readiness. */
    private fun startSdk(attempt: Long, id: String, next: () -> Unit) {
        if (DNS_COMPAT_ENABLED) prepareDnsCompatibility(attempt, id) { initializeAndWait(attempt, id, next) }
        else initializeAndWait(attempt, id, next)
    }

    private fun prepareDnsCompatibility(attempt: Long, id: String, next: () -> Unit) {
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
                awaitReady(attempt) { next() }
            }
        }, "startio-dns-compatibility").apply { isDaemon = true }.start()
    }

    private fun initializeAndWait(attempt: Long, id: String, next: () -> Unit) {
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
                SdkReadinessGate.State.READY -> awaitReady(attempt) { next() }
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
                            fail(failure, AdIntegrity.Stage.LOAD_CALLBACK, hint = hint, closeAd = true,
                                status = if (failure == AdIntegrity.Failure.NO_FILL) grantWithoutVideo(id) else null)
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
                        if (reward.credited) onStatus(RECHARGED)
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
                            reward.credited -> RECHARGED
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
        internal val APP_ID = if (com.headswap.desk.BuildConfig.RESERVE_DEMO_ADS) "205489527" else "211443831"
        private const val SDK_VERSION = "5.5.2"
        // 4: Google AdMob added as a reward video provider; earlier choices are asked again.
        private const val CONSENT_VERSION = 4
        private const val NOT_ATTEMPTED = "Not attempted"
        private const val RECHARGED = "Reserve recharged · all apps unlocked"
        private const val ADMOB_START_MS = 10_000L
        private const val ADMOB_LOAD_MS = 20_000L
        private const val INMOBI_INIT_MS = 15_000L
        private const val INMOBI_LOAD_MS = 30_000L
        internal const val PRIVACY_PREFS = "startio_privacy_v1"
        internal fun consentGranted(prefs: android.content.SharedPreferences) =
            prefs.getBoolean("allowed", false) && prefs.getInt("consent_version", 1) >= CONSENT_VERSION
        private const val FILL_STEP_MS = 20_000L
        // AUTOMATIC lets the server pick any available type: the widest check that anything can arrive.
        private val FILL_MODES = listOf(
            StartAppAd.AdMode.REWARDED_VIDEO to "Reward video",
            StartAppAd.AdMode.VIDEO to "Video",
            StartAppAd.AdMode.FULLPAGE to "Full screen",
            StartAppAd.AdMode.AUTOMATIC to "Automatic")
        private const val TAG = "DriveReserveAds"
        private const val PRIVACY_URL = "https://github.com/hp8crn9vmd-code/NewEra/blob/main/docs/ADVERTISING_PRIVACY.md"
        // Only read/write on the main thread, after explicit consent.
        private val sdkReadiness = SdkReadinessGate()
    }
}
