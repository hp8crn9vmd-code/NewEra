package com.headswap.desk.reserve

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class AdConnectionCheckTest {
    private val host = "sdk-exchange.startappservice.com"

    @Test fun checksOnlyTheHttpsRootAndTreatsA404AsReachable() {
        var disconnected = false
        val result = AdConnectionCheck.check(host) { url ->
            assertEquals("https://$host/", url.toExternalForm())
            object : HttpURLConnection(url) {
                override fun getResponseCode(): Int {
                    assertEquals("HEAD", requestMethod)
                    assertFalse(instanceFollowRedirects)
                    assertFalse(useCaches)
                    assertTrue(connectTimeout > 0 && readTimeout > 0)
                    return 404
                }

                override fun disconnect() {
                    disconnected = true
                }
                override fun connect() = Unit
                override fun usingProxy() = false
            }
        }
        assertTrue(disconnected)
        assertEquals("HTTPS root responded (HTTP 404)", result)
    }

    @Test fun reportsFailureCategoriesWithoutExceptionText() {
        assertEquals("DNS lookup failed", AdConnectionCheck.check(host) { throw UnknownHostException("private") })
        assertEquals("TLS connection failed", AdConnectionCheck.check(host) { throw SSLHandshakeException("private") })
        assertEquals("HTTPS connection timed out", AdConnectionCheck.check(host) { throw SocketTimeoutException("private") })
    }

    @Test fun rejectsUnrecognizedOrMalformedHosts() {
        assertEquals("Provider host unavailable", AdConnectionCheck.check("$host.example.com") { error("unexpected connection") })
        assertEquals("Provider host unavailable", AdConnectionCheck.check("example.com/suffix.$host") { error("unexpected connection") })
    }
}
