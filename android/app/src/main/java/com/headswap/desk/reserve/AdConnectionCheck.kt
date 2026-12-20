package com.headswap.desk.reserve

import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Checks the provider's HTTPS origin using the same platform connection API as the SDK. */
internal object AdConnectionCheck {
    fun check(host: String, open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }): String {
        if (!AdIntegrity.isProviderHost(host)) return "Provider host unavailable"
        return try {
            val origin = URI("https", host, "/", null)
            if (origin.host != host) return "Provider host unavailable"
            val connection = open(origin.toURL())
            try {
                connection.requestMethod = "HEAD"
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 5_000
                connection.readTimeout = 5_000
                val status = connection.responseCode
                if (status in 100..599) "HTTPS root responded (HTTP $status)" else "No response from HTTPS root"
            } finally {
                connection.disconnect()
            }
        } catch (_: UnknownHostException) {
            "DNS lookup failed"
        } catch (_: SSLException) {
            "TLS connection failed"
        } catch (_: SocketTimeoutException) {
            "HTTPS connection timed out"
        } catch (_: SecurityException) {
            "Connection denied by Android"
        } catch (_: URISyntaxException) {
            "Provider host unavailable"
        } catch (_: IOException) {
            "HTTPS connection failed"
        }
    }
}
