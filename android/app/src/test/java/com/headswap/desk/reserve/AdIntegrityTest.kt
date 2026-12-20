package com.headswap.desk.reserve

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test fun unknownOrMissingMessageIsGeneric() {
        assertEquals(AdIntegrity.Failure.INTERNAL, AdIntegrity.classify(null))
        assertEquals(AdIntegrity.Failure.INTERNAL, AdIntegrity.classify("unexpected error"))
    }
}
