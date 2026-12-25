package com.headswap.desk.link.carlink

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import carlinkpro.AndroidTrust
import carlinkpro.Authorization
import carlinkpro.Grant
import carlinkpro.Provision
import carlinkpro.Route
import carlinkpro.TransportKind
import com.headswap.desk.AppLog
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.ECGenParameterSpec
import javax.crypto.KeyGenerator

/**
 * Pairing with one head unit. The keys are created here, in Android Keystore, and never leave it; the head unit's
 * identity is stored encrypted by CarLinkPro. The PIN lives only in this object and is never logged or saved.
 */
internal class CarLinkPairing(context: Context, private val receiverId: String, private val pin: String?) {
    private val context = context.applicationContext

    /** Called by CarLinkPro once per connection. Null means "not approved": the session ends as DENIED. */
    fun authorize(route: Route): Grant? {
        createKeys()
        // Over the cable a PIN is only asked for when there is no pairing or the old one no longer fits.
        if (receiverId == USB_RECEIVER && !pin.isNullOrEmpty()) AndroidTrust(context, RECORDS).forget(receiverId, TransportKind.USB)
        return AndroidTrust(context, RECORDS).authorize(receiverId, route, SIGNING) { request, key ->
            // A stored USB pairing resumes without a PIN; the first pairing and every Wi-Fi session need it.
            val needed = request.authorization != Authorization.RESUME_USB
            if (needed && pin.isNullOrEmpty()) null
            else Provision(key, CLIENT_ID.toByteArray(), model(), if (needed) pin!!.toByteArray() else null,
                System.currentTimeMillis() + APPROVAL_MS)
        }
    }

    /** The Bluetooth step before a Wi-Fi session uses the same PIN and stores nothing. */
    fun bootstrap(): Grant? = pin?.takeIf { it.isNotEmpty() }?.let { Grant(it.toByteArray(), CLIENT_ID.toByteArray(), model()) }

    private fun model() = Build.MODEL.filter { it.code in 32..126 }.take(32).ifEmpty { "Android" }

    companion object {
        /** All CarLink cables identify themselves the same way, so one USB head unit is remembered at a time. */
        const val USB_RECEIVER = "usb"
        fun wifiReceiver(address: String) = "wifi:$address"

        private const val PROVIDER = "AndroidKeyStore"
        private const val RECORDS = "newera-carlink-records"
        private const val SIGNING = "newera-carlink-signing"
        const val CLIENT_ID = "newera" // The Bluetooth step takes exactly six ASCII letters or digits.
        private const val APPROVAL_MS = 60_000L
        private val lock = Any()

        private fun prefs(context: Context) = context.getSharedPreferences("carlink", Context.MODE_PRIVATE)

        /** Only decides whether to ask for the PIN; the proof is the stored identity, checked by CarLinkPro. */
        fun usbPaired(context: Context): Boolean = prefs(context).getBoolean("usb_paired", false)
        fun rememberUsb(context: Context, paired: Boolean) = prefs(context).edit().putBoolean("usb_paired", paired).apply()

        /** Keystore and file work: not on the main thread. */
        fun forgetUsb(context: Context) {
            rememberUsb(context, false)
            try {
                createKeys()
                AndroidTrust(context.applicationContext, RECORDS).forget(USB_RECEIVER, TransportKind.USB)
                AppLog.i("CARLINK USB pairing forgotten")
            } catch (e: Exception) { AppLog.e("CARLINK forget pairing", e) }
        }

        private fun createKeys() = synchronized(lock) {
            val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
            if (!store.containsAlias(RECORDS)) KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
                init(KeyGenParameterSpec.Builder(RECORDS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                generateKey()
            }
            if (!store.containsAlias(SIGNING)) KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, PROVIDER).run {
                initialize(KeyGenParameterSpec.Builder(SIGNING, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256).build())
                generateKeyPair()
            }
        }
    }
}
