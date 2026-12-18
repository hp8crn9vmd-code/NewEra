package com.newera.desk

import carlife.phone.security.HuAuth

/**
 * Installs the head-unit authentication key injected at build time (BuildConfig.HU_AUTH_KEY_BASE64) into the CarLife
 * SDK. The app ships no key of its own: CarLife 2.0 head units ("2.0;<random>") need none, and head units with the RSA
 * challenge only get an answer when the build carries an authorized key.
 */
object CarLifeAuthKey {
    @Volatile private var installed = false

    /** True when a key was installed. Never logs the key. */
    fun install(): Boolean {
        if (installed) return true
        val encoded = BuildConfig.HU_AUTH_KEY_BASE64
        if (encoded.isEmpty()) return false
        return try {
            HuAuth.configure(HuAuth.parsePrivateKey(String(java.util.Base64.getDecoder().decode(encoded), Charsets.UTF_8)))
            installed = true
            true
        } catch (e: Exception) {
            AppLog.e("CarLife: ключ аутентификации ГУ не разобран (${e.javaClass.simpleName})")
            false
        }
    }
}
