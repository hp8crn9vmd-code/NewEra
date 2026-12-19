package com.headswap.desk.reserve

import android.util.Base64
import org.json.JSONObject
import java.security.PublicKey
import java.security.Signature

internal data class VerifiedEntitlement(val issuedAt: Long, val expiresAt: Long)

internal object SignedEntitlement {
    private fun decode(value: String): ByteArray =
        Base64.decode(value, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    /** trustedNow must be independently authenticated, never device wall time. */
    fun verify(token: String, accountId: String, trustedNow: Long,
               pinnedKeys: Map<String, PublicKey>): VerifiedEntitlement? = runCatching {
        require(token.length <= 4096 && trustedNow >= 0)
        val parts = token.split('.')
        require(parts.size == 2 && parts.all { it.matches(Regex("[A-Za-z0-9_-]+")) })
        val json = JSONObject(String(decode(parts[0]), Charsets.UTF_8))
        val key = pinnedKeys[json.getString("kid")] ?: error("Unknown key")
        val raw = decode(parts[1])
        require(raw.size == 64)
        val verifier = Signature.getInstance("SHA256withECDSAinP1363Format")
        verifier.initVerify(key)
        verifier.update(parts[0].toByteArray(Charsets.US_ASCII))
        require(verifier.verify(raw))
        require(json.getInt("v") == 1 && json.getString("aud") == "newera-drive-reserve")
        require(json.getString("sub") == accountId)
        val issued = json.getLong("iat")
        val expiry = json.getLong("exp")
        require(issued in 0..trustedNow && trustedNow - issued <= 300)
        require(expiry >= issued && expiry - issued <= ReservePolicy.CAPACITY_SECONDS)
        VerifiedEntitlement(issued, expiry)
    }.getOrNull()
}
