package com.headswap.desk.reserve

import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportProbeTest {
    @Test fun namesTheFailingLayer() {
        assertEquals(TransportProbe.Reach.REACHABLE, TransportProbe.classify(null))
        assertEquals(TransportProbe.Reach.DNS, TransportProbe.classify(UnknownHostException("host")))
        assertEquals(TransportProbe.Reach.TLS, TransportProbe.classify(SSLHandshakeException("cert")))
        assertEquals(TransportProbe.Reach.TIMEOUT, TransportProbe.classify(SocketTimeoutException()))
        assertEquals(TransportProbe.Reach.REFUSED, TransportProbe.classify(ConnectException()))
        assertEquals(TransportProbe.Reach.RESET, TransportProbe.classify(SocketException("reset")))
        assertEquals(TransportProbe.Reach.OTHER, TransportProbe.classify(IOException("eof")))
    }

    @Test fun looksThroughWrappedCauses() {
        assertEquals(TransportProbe.Reach.DNS,
            TransportProbe.classify(IOException("wrapped", UnknownHostException("host"))))
    }

    @Test fun everyOutcomeHasUserAdviceWithCode() {
        TransportProbe.Reach.entries.forEach { assertTrue(it.name, it.advice.contains("(START-")) }
    }
}
