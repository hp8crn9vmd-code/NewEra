package com.headswap.desk.reserve

import org.junit.Assert.assertEquals
import org.junit.Test

class AdIntegrityTest {
    private val domain = "com.google.android.gms.ads"

    @Test fun networkIsDiagnosticOnly() {
        assertEquals(AdIntegrity.Failure.NETWORK, AdIntegrity.classify(domain, 2))
    }

    @Test fun noFillIsNotNetworkFailure() {
        assertEquals(AdIntegrity.Failure.NO_FILL, AdIntegrity.classify(domain, 3))
    }

    @Test fun invalidRequestIsConfiguration() {
        assertEquals(AdIntegrity.Failure.CONFIGURATION, AdIntegrity.classify(domain, 1))
    }

    @Test fun unknownCodeIsGeneric() {
        assertEquals(AdIntegrity.Failure.INTERNAL, AdIntegrity.classify(domain, 999))
    }

    @Test fun mediationDomainDoesNotReuseGoogleCodes() {
        assertEquals(AdIntegrity.Failure.INTERNAL, AdIntegrity.classify("other.adapter", 2))
    }
}
