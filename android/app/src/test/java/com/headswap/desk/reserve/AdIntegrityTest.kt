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
    @Test fun unknownOrMissingMessageIsGeneric() {
        assertEquals(AdIntegrity.Failure.INTERNAL, AdIntegrity.classify(null))
        assertEquals(AdIntegrity.Failure.INTERNAL, AdIntegrity.classify("unexpected error"))
    }
}
