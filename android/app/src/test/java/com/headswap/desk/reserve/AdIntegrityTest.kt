package com.headswap.desk.reserve

import org.junit.Assert.assertEquals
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
    @Test fun unknownOrMissingMessageIsGeneric() {
        assertEquals(AdIntegrity.Failure.INTERNAL, AdIntegrity.classify(null))
        assertEquals(AdIntegrity.Failure.INTERNAL, AdIntegrity.classify("unexpected error"))
    }
}
