package com.headswap.desk.reserve

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Start.io 5.5.2 reports a failed request as "GET <url>" with no status when the connection failed
 * before any HTTP response (status 0, cause hidden from the public callback). This probe repeats a
 * bare HTTPS request to the same provider host to name the failing layer. It sends no identifiers,
 * runs only after the user allowed reward videos, and is a local observation, not proof of cause.
 */
internal object TransportProbe {
    enum class Reach(val label: String, val advice: String) {
        REACHABLE("Reachable now", "Reward service reachable now · try again (START-TRANSPORT)"),
        DNS("DNS lookup failed", "Reward service blocked by DNS · turn off ad blocker/VPN or try Wi-Fi (START-DNS)"),
        TLS("Secure connection failed", "Secure connection intercepted · check VPN, ad blocker and date/time (START-TLS)"),
        TIMEOUT("Connection timed out", "Reward service too slow on this network · try Wi-Fi (START-TIMEOUT-NET)"),
        REFUSED("Connection refused", "Reward service blocked on this network · try another connection (START-BLOCKED)"),
        RESET("Connection reset", "Connection to reward service was cut · try another connection (START-RESET)"),
        OTHER("Connection failed", "Could not reach the reward service · try another connection (START-TRANSPORT)")
    }

    data class Result(val reach: Reach, val exceptionType: String?)

    const val PROBE_URL = "https://sdk-exchange.startappservice.com/"
    private const val TIMEOUT_MS = 8_000

    /** Pure mapping, unit-tested on the JVM. Any HTTP response at all means the host was reached. */
    fun classify(error: Throwable?): Reach {
        var cause: Throwable? = error
        var depth = 0
        while (cause != null && depth < 8) {
            when (cause) {
                is UnknownHostException -> return Reach.DNS
                is SSLException -> return Reach.TLS
                is SocketTimeoutException -> return Reach.TIMEOUT
                is ConnectException, is NoRouteToHostException -> return Reach.REFUSED
                is SocketException -> return Reach.RESET
                is InterruptedIOException -> return Reach.TIMEOUT
            }
            cause = cause.cause
            depth++
        }
        return if (error == null) Reach.REACHABLE else Reach.OTHER
    }

    /** Blocking: call off the main thread. */
    fun run(url: String = PROBE_URL): Result {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = false
                useCaches = false
                requestMethod = "HEAD"
            }
            connection.responseCode
            Result(Reach.REACHABLE, null)
        } catch (error: IOException) {
            Result(classify(error), error.javaClass.simpleName)
        } catch (error: RuntimeException) {
            Result(Reach.OTHER, error.javaClass.simpleName)
        } finally {
            connection?.disconnect()
        }
    }
}
