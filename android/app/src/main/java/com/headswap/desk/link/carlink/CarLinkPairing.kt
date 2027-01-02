package com.headswap.desk.link.carlink

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import carlinkpro.AndroidTrust
import carlinkpro.Grant
import carlinkpro.Provision
import carlinkpro.Route
import carlinkpro.TransportKind
import com.headswap.desk.AppLog
import org.aionlink.iccoa.ClientName
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.ECGenParameterSpec
import javax.crypto.KeyGenerator

/**
 * Pairing with one head unit. The keys are created here, in Android Keystore, and never leave it; the head unit's
 * identity is stored encrypted by the CarLink library. The PIN lives only in this object and is never logged or saved.
 */
internal class CarLinkPairing(context: Context, private val receiverId: String, pin: String?) {
    private val context = context.applicationContext
    private val pin = pin?.takeIf { it.isNotEmpty() }
    private val clientId = KnownHeadUnits(context).clientId

    /**
     * Called by the library once per connection. Null means "not approved": the session ends as DENIED. A PIN always makes a
     * new pairing, so the driver of another car isn't stopped by an old one. Without a PIN both sides prove the old pairing.
     */
    fun authorize(route: Route): Grant? {
        createKeys()
        return AndroidTrust(context, RECORDS).authorize(receiverId, route, SIGNING) { request, key ->
            if (pin == null && !request.known) null
            else Provision(key, clientId.toByteArray(), model(), pin?.toByteArray(), System.currentTimeMillis() + APPROVAL_MS)
        }
    }

    /** The Bluetooth step before a Wi-Fi session tells the same and stores nothing. Without a PIN it is a phone that comes back. */
    fun introduce() = Grant(pin.orEmpty().toByteArray(), clientId.toByteArray(), model())

    /** How the phone names itself over Bluetooth. */
    fun name() = ClientName(clientId, model(), printable(Build.MANUFACTURER))

    private fun model() = printable(Build.MODEL)
    private fun printable(text: String) = text.filter { it.code in 32..126 }.take(32).ifEmpty { "Android" }

    companion object {
        /** All CarLink cables identify themselves the same way, so one USB head unit is remembered at a time. */
        const val USB_RECEIVER = "usb"

        private const val PROVIDER = "AndroidKeyStore"
        private const val RECORDS = "newera-carlink-records"
        private const val SIGNING = "newera-carlink-signing"
        private const val APPROVAL_MS = 120_000L
        private val lock = Any()

        private fun prefs(context: Context) = context.getSharedPreferences("carlink", Context.MODE_PRIVATE)

        /** Only decides whether to ask for the PIN; the proof is the stored identity, checked by the CarLink module. */
        fun usbPaired(context: Context): Boolean = prefs(context).getBoolean("usb_paired", false)
        fun rememberUsb(context: Context, paired: Boolean) = prefs(context).edit().putBoolean("usb_paired", paired).apply()

        /** Anything to forget, with or without a cable. */
        fun anyPaired(context: Context): Boolean = usbPaired(context) || KnownHeadUnits(context).all.isNotEmpty()

        /** Keystore and file work: not on the main thread. */
        fun forgetAll(context: Context) {
            val units = KnownHeadUnits(context)
            val wireless = units.all
            rememberUsb(context, false)
            units.clear()
            try {
                createKeys()
                val trust = AndroidTrust(context.applicationContext, RECORDS)
                trust.forget(USB_RECEIVER, TransportKind.USB)
                wireless.forEach { trust.forget(it.id, TransportKind.IP) }
                AppLog.i("CARLINK pairings forgotten")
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
