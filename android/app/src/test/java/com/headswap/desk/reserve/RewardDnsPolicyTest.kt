package com.headswap.desk.reserve

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RewardDnsPolicyTest {
    private fun ip(vararg bytes: Int): InetAddress = InetAddress.getByAddress(ByteArray(bytes.size) { bytes[it].toByte() })

    @Test fun resolvedAddressAndNoAddressAreDifferent() {
        assertEquals(RewardDnsState.RESOLVED, RewardDnsPolicy.answer(listOf(ip(8,8,8,8)),0).state)
        assertEquals(RewardDnsState.NO_ADDRESS, RewardDnsPolicy.answer(emptyList(),0).state)
        assertEquals(RewardDnsState.NXDOMAIN, RewardDnsPolicy.answer(emptyList(),3).state)
        assertEquals(RewardDnsState.RCODE_ERROR, RewardDnsPolicy.answer(emptyList(),2).state)
    }

    @Test fun localOnlyAndMixedResultsAreDifferent() {
        assertEquals(RewardDnsState.LOCAL_ONLY, RewardDnsPolicy.answer(listOf(ip(127,0,0,1),ip(0,0,0,0)),0).state)
        assertEquals(RewardDnsState.LOCAL_ONLY, RewardDnsPolicy.answer(listOf(ip(192,168,1,1)),0).state)
        assertEquals(RewardDnsState.RESOLVED, RewardDnsPolicy.answer(listOf(ip(127,0,0,1),ip(8,8,8,8)),0).state)
        assertEquals(RewardDnsState.LOCAL_ONLY, RewardDnsPolicy.answer(listOf(ip(0xfc,0,0,0,0,0,0,0,0,0,0,0,0,0,0,1)),0).state)
    }

    @Test fun providerAndControlComparisonIsNotAnAccountVerdict() {
        val missing = RewardDnsAnswer(RewardDnsState.NXDOMAIN, 3)
        val resolved = RewardDnsAnswer(RewardDnsState.RESOLVED, 0)
        assertTrue(missing.failed)
        assertFalse(resolved.failed)
        assertEquals("Provider lookup failed while control resolved", RewardDnsEvidence(missing,resolved).comparison)
        assertEquals("Both provider and control lookups failed", RewardDnsEvidence(missing,missing).comparison)
    }

    @Test fun onlyAnObservedMatchingRequestCanBeCorrelated() {
        val e = RewardDnsEvidence(RewardDnsAnswer(RewardDnsState.NXDOMAIN,3))
        val host = "GET https://sdk-exchange.startappservice.com/path?token=secret"
        assertEquals(AdIntegrity.Failure.DNS, AdIntegrity.withDnsEvidence(AdIntegrity.Failure.REQUEST,host,e))
        assertEquals(AdIntegrity.Failure.REQUEST, AdIntegrity.withDnsEvidence(AdIntegrity.Failure.REQUEST,"GET https://req.startappservice.com/path",e))
        assertEquals(AdIntegrity.Failure.HTTP_REJECTED, AdIntegrity.withDnsEvidence(AdIntegrity.Failure.HTTP_REJECTED,"$host HTTP 403",e))
        assertEquals(AdIntegrity.Failure.NO_FILL, AdIntegrity.withDnsEvidence(AdIntegrity.Failure.NO_FILL,host,e))
        assertEquals(AdIntegrity.Failure.REQUEST, AdIntegrity.withDnsEvidence(AdIntegrity.Failure.REQUEST,host,RewardDnsEvidence(RewardDnsAnswer(RewardDnsState.NETWORK_CHANGED))))
        assertEquals(AdIntegrity.Failure.REQUEST, AdIntegrity.withDnsEvidence(AdIntegrity.Failure.REQUEST,host,null))
    }

    @Test fun exceptionNamesAndGenericGetArePreciselyClassified() {
        assertEquals(AdIntegrity.Failure.DNS, AdIntegrity.classify("UnknownHostException"))
        assertEquals(AdIntegrity.Failure.DNS, AdIntegrity.classify("Unable to resolve host example.com"))
        assertEquals(AdIntegrity.Failure.DNS, AdIntegrity.classify("getaddrinfo EAI_AGAIN"))
        assertEquals(AdIntegrity.Failure.REQUEST, AdIntegrity.classify("GET https://sdk-exchange.startappservice.com/path"))
        assertEquals(AdIntegrity.Failure.NO_FILL, AdIntegrity.callback("GET https://sdk-exchange.startappservice.com/path","No ads available"))
        assertEquals(AdIntegrity.Failure.HTTP_REJECTED, AdIntegrity.callback("GET https://sdk-exchange.startappservice.com/path","HTTP 403"))
    }
}
