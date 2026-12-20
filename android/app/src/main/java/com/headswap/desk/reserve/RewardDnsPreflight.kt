package com.headswap.desk.reserve

import android.content.Context
import android.net.ConnectivityManager
import android.net.DnsResolver
import android.net.Network
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import java.net.InetAddress

/**
 * Single bounded, consent-gated system DNS refresh before the explicitly requested
 * reward. Uses only the user's currently active network and its configured resolver.
 * No external resolver, alternate network, forced VPN, manual IP or ad request.
 * The provider query may refresh the system cache; the optional control is not cached.
 * A failed preflight never blocks the SDK's own one load attempt by itself.
 */
internal class RewardDnsPreflight(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val manager = app.getSystemService(ConnectivityManager::class.java)
    private var running: Run? = null

    private class Run(
        val network: Network,
        val bound: Network?,
        val completed: (RewardDnsEvidence) -> Unit
    ) {
        var signal: CancellationSignal? = null
        var timeout: Runnable? = null
    }

    fun cancel() {
        val run = running ?: return
        running = null
        run.timeout?.let(main::removeCallbacks)
        run.signal?.cancel()
    }

    fun start(completed: (RewardDnsEvidence) -> Unit) {
        check(Looper.myLooper() == Looper.getMainLooper())
        cancel()
        val net = runCatching { manager.activeNetwork }.getOrNull()
        val boundResult = runCatching { manager.boundNetworkForProcess }
        val bound = boundResult.getOrNull()
        if (net == null || boundResult.isFailure || (bound != null && bound != net)) {
            completed(RewardDnsEvidence(RewardDnsAnswer(RewardDnsState.SKIPPED)))
            return
        }
        val run = Run(net, bound, completed)
        running = run
        query(run, RewardDnsPolicy.PROVIDER_HOST, true) { provider ->
            if (provider.state == RewardDnsState.RESOLVED || provider.state == RewardDnsState.NETWORK_CHANGED) {
                complete(run, RewardDnsEvidence(provider))
            } else {
                query(run, RewardDnsPolicy.CONTROL_HOST, false) { control ->
                    // A changed network makes a cross-host comparison invalid.
                    complete(run, if (control.state == RewardDnsState.NETWORK_CHANGED)
                        RewardDnsEvidence(control) else RewardDnsEvidence(provider, control))
                }
            }
        }
    }

    private fun sameNetwork(run: Run): Boolean = runCatching {
        manager.activeNetwork == run.network && manager.boundNetworkForProcess == run.bound
    }.getOrDefault(false)

    private fun query(run: Run, host: String, refreshCache: Boolean, result: (RewardDnsAnswer) -> Unit) {
        if (running !== run) return
        if (!sameNetwork(run)) {
            result(RewardDnsAnswer(RewardDnsState.NETWORK_CHANGED))
            return
        }
        val signal = CancellationSignal()
        run.signal = signal
        fun finish(answer: RewardDnsAnswer) {
            if (running !== run || run.signal !== signal) return
            run.timeout?.let(main::removeCallbacks)
            run.timeout = null
            run.signal = null
            signal.cancel()
            result(if (sameNetwork(run)) answer else RewardDnsAnswer(RewardDnsState.NETWORK_CHANGED))
        }
        run.timeout = Runnable { finish(RewardDnsAnswer(RewardDnsState.TIMEOUT)) }.also {
            main.postDelayed(it, 4_000L)
        }
        val flags = DnsResolver.FLAG_NO_CACHE_LOOKUP or DnsResolver.FLAG_NO_RETRY or
            (if (refreshCache) 0 else DnsResolver.FLAG_NO_CACHE_STORE)
        try {
            DnsResolver.getInstance().query(run.network, host, flags, app.mainExecutor, signal,
                object : DnsResolver.Callback<List<InetAddress>> {
                    override fun onAnswer(answer: List<InetAddress>, rcode: Int) {
                        finish(RewardDnsPolicy.answer(answer, rcode))
                    }

                    override fun onError(error: DnsResolver.DnsException) {
                        finish(RewardDnsAnswer(if (error.code == DnsResolver.ERROR_PARSE)
                            RewardDnsState.PARSE_ERROR else RewardDnsState.SYSTEM_ERROR))
                    }
                })
        } catch (_: RuntimeException) {
            finish(RewardDnsAnswer(RewardDnsState.SYSTEM_ERROR))
        }
    }

    private fun complete(run: Run, evidence: RewardDnsEvidence) {
        if (running !== run) return
        running = null
        run.timeout?.let(main::removeCallbacks)
        run.signal?.cancel()
        run.completed(evidence)
    }
}
