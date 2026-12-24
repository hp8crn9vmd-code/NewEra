package com.headswap.desk.reserve

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdIntegrityTest {
    @Test fun networkIsDiagnosticOnly() {
        assertEquals(AdIntegrity.Failure.NETWORK, AdIntegrity.classify("Network timeout"))
    }
    @Test fun noFillIsNotNetworkFailure() {
        assertEquals(AdIntegrity.Failure.NO_FILL, AdIntegrity.classify("No ads available"))
    }
    @Test fun configurationHint() {
        assertEquals(AdIntegrity.Failure.CONFIGURATION, AdIntegrity.classify("Invalid app ID"))
    }
    @Test fun callbackUsesFallbackAndSeparatesEmptyFromUnknown() {
        assertEquals(AdIntegrity.Failure.NO_FILL, AdIntegrity.callback(null, "NO_FILL"))
        assertEquals(AdIntegrity.Failure.NETWORK, AdIntegrity.callback("Connection timed out", null))
        assertEquals(AdIntegrity.Failure.CONFIGURATION, AdIntegrity.callback("Application not found", "No ads available"))
        assertEquals(AdIntegrity.Failure.EMPTY_CALLBACK, AdIntegrity.callback(" ", null))
        assertEquals(AdIntegrity.Failure.INTERNAL, AdIntegrity.callback("unexpected result", null))
    }
    @Test fun diagnosticsRedactCommonIdentifiersAndBoundText() {
        val hint = AdIntegrity.diagnosticHint("Request https://example.org/token user@example.com 192.168.1.1 211757064")
            .orEmpty()
        assertFalse(hint.contains("example"))
        assertFalse(hint.contains("192.168.1.1"))
        assertFalse(hint.contains("211757064"))
        assertEquals(160, AdIntegrity.diagnosticHint("error ".repeat(80))?.length)
        assertNull(AdIntegrity.diagnosticHint(" "))
    }
    @Test fun extractsOnlyExplicitHttpEvidenceAndDoesNotLeakQuery() {
        val e = AdIntegrity.requestEvidence("GET https://req.startappservice.com/ad?status=503&token=private HTTP 403")!!
        assertEquals("GET", e.method)
        assertEquals("req.startappservice.com", e.providerHost)
        assertEquals(403, e.httpStatus)
        assertEquals(AdIntegrity.Failure.HTTP_REJECTED, AdIntegrity.classify("GET https://req.startappservice.com/ad HTTP 403"))
        assertEquals(AdIntegrity.Failure.HTTP_LIMIT, AdIntegrity.callback("GET https://req.startappservice.com/ad", "HTTP 429"))
        assertEquals(AdIntegrity.Failure.HTTP_SERVER, AdIntegrity.classify("HTTP/1.1 503"))
        assertNull(AdIntegrity.requestEvidence("GET https://req.startappservice.com/ad?status=503")?.httpStatus)
        assertNull(AdIntegrity.requestEvidence("GET https://unrelated.example/ad?key=123")?.providerHost)
        assertEquals("HTTP 429", AdIntegrity.bestHint("GET https://start.io/ad", "HTTP 429"))
    }

    @Test fun recognizesStartIoSdkRequestFailures() {
        val endpoint = "https://req.startappnetwork.com/ad"
        val failed = AdIntegrity.requestEvidence("GET $endpoint, status 403, retry")
        assertEquals(AdIntegrity.RequestEvidence("GET", "req.startappnetwork.com", 403), failed)
        assertEquals(AdIntegrity.Failure.HTTP_REJECTED, AdIntegrity.classify("GET $endpoint, status 403, retry"))
        assertEquals(AdIntegrity.Failure.NO_FILL, AdIntegrity.classify("GET $endpoint, status 204, retry"))
        assertEquals(AdIntegrity.Failure.SERVING_DISABLED, AdIntegrity.classify("Ad wasn't loaded: serving ads disabled"))
        assertEquals(AdIntegrity.Failure.TRANSPORT, AdIntegrity.classify("GET $endpoint?status=403"))
        assertEquals(AdIntegrity.Failure.INTERNAL, AdIntegrity.classify("GET https://unrelated.example/network"))
        assertEquals(AdIntegrity.Failure.EMPTY_CALLBACK, AdIntegrity.callback(null, null))
        assertEquals(AdIntegrity.Failure.TRANSPORT, AdIntegrity.callback("Unknown error", "GET $endpoint"))
        assertEquals(AdIntegrity.Failure.NO_FILL, AdIntegrity.callback("GET $endpoint", "NO FILL"))
    }

    @Test fun unknownOrMissingMessageIsGeneric() {
        assertEquals(AdIntegrity.Failure.INTERNAL, AdIntegrity.classify(null))
        assertEquals(AdIntegrity.Failure.INTERNAL, AdIntegrity.classify("unexpected error"))
    }
    @Test fun fillVerdictSeparatesRewardDemandFromIntegrationFailures() {
        fun r(label: String, rewarded: Boolean, received: Boolean?) =
            AdIntegrity.FillResult(label, rewarded, received, "")
        val rewardMissing = AdIntegrity.fillVerdict(listOf(r("Reward video", true, false),
            r("Video", false, false), r("Full screen", false, true)))
        assertTrue(rewardMissing.startsWith("Other ad types were received"))
        assertTrue(AdIntegrity.fillVerdict(listOf(r("Reward video", true, true), r("Video", false, false)))
            .startsWith("A reward video was received"))
        assertTrue(AdIntegrity.fillVerdict(listOf(r("Reward video", true, false), r("Video", false, null)))
            .startsWith("No ad type was received"))
        assertTrue(AdIntegrity.fillVerdict(listOf(r("Reward video", true, null), r("Video", false, null)))
            .startsWith("No ad type answered"))
        assertEquals("Fill test did not run", AdIntegrity.fillVerdict(emptyList()))
    }
}
