package com.headswap.desk.reserve

import android.test.AndroidTestCase
import android.util.Base64

@Suppress("DEPRECATION")
class ReserveCipherTest : AndroidTestCase() {
    fun testRoundTrip() {
        val plain = "reserve-test-payload".toByteArray()
        assertTrue(plain.contentEquals(ReserveCipher.open(ReserveCipher.seal(plain))))
    }

    fun testRandomizedEncryption() {
        val plain = "same-payload".toByteArray()
        assertFalse(ReserveCipher.seal(plain) == ReserveCipher.seal(plain))
    }

    fun testTamperedCiphertextRejected() {
        val bytes = Base64.decode(ReserveCipher.seal("test".toByteArray()), Base64.NO_WRAP)
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        assertTrue(runCatching {
            ReserveCipher.open(Base64.encodeToString(bytes, Base64.NO_WRAP))
        }.isFailure)
    }

    fun testTruncatedCiphertextRejected() {
        assertTrue(runCatching {
            ReserveCipher.open(Base64.encodeToString(ByteArray(12), Base64.NO_WRAP))
        }.isFailure)
    }
}
