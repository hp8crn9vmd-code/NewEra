package com.headswap.desk.reserve

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyStoreException
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException

class ReserveCipherTest {
    @Test fun onlyAnUnopenableLedgerStartsOver() {
        assertTrue(ReserveCipher.lostForGood(ReserveKeyMissing()))
        assertTrue(ReserveCipher.lostForGood(AEADBadTagException()))
        assertTrue(ReserveCipher.lostForGood(IllegalArgumentException("bad base-64")))
    }

    @Test fun aPassingKeystoreErrorKeepsTheBalance() {
        assertFalse(ReserveCipher.lostForGood(KeyStoreException()))
        assertFalse(ReserveCipher.lostForGood(ProviderException("Keystore busy")))
        assertFalse(ReserveCipher.lostForGood(UnrecoverableKeyException()))
        assertFalse(ReserveCipher.lostForGood(java.io.IOException()))
    }
}
