package com.headswap.desk.reserve

import android.app.Activity
import android.app.Instrumentation
import android.os.Build
import android.os.Bundle
import android.util.Base64

/** Android Keystore contract tests through the existing disposable-emulator runner. */
object ReserveCipherTest {
    @JvmStatic fun run(test: Instrumentation) {
        val results = Bundle()
        var status = Activity.RESULT_CANCELED
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator only" }
            val plain = "reserve-test-payload".toByteArray()
            check(plain.contentEquals(ReserveCipher.open(ReserveCipher.seal(plain))))
            results.putString("roundTrip", "PASS")

            val repeated = "same-payload".toByteArray()
            check(ReserveCipher.seal(repeated) != ReserveCipher.seal(repeated))
            results.putString("randomizedEncryption", "PASS")

            val bytes = Base64.decode(ReserveCipher.seal("test".toByteArray()), Base64.NO_WRAP)
            bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
            check(runCatching {
                ReserveCipher.open(Base64.encodeToString(bytes, Base64.NO_WRAP))
            }.isFailure)
            results.putString("tamperRejection", "PASS")

            check(runCatching {
                ReserveCipher.open(Base64.encodeToString(ByteArray(12), Base64.NO_WRAP))
            }.isFailure)
            results.putString("truncationRejection", "PASS")
            status = Activity.RESULT_OK
        } catch (error: Throwable) {
            results.putString("error", android.util.Log.getStackTraceString(error))
        } finally {
            test.finish(status, results)
        }
    }
}
