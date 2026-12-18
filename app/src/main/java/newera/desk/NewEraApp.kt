package newera.desk

import android.app.Application
import android.util.Base64
import android.util.Log
import carlife.phone.security.HuAuth

/** Installs the head-unit authentication key once, before any session starts. */
class NewEraApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val key = String(Base64.decode(BuildConfig.HU_AUTH_KEY_BASE64, Base64.DEFAULT))
        if (key.isBlank()) {
            Log.i(TAG, "no head-unit key in this build: RSA challenges stay unanswered, CarLife 2.0 works")
            return
        }
        runCatching { HuAuth.configure(HuAuth.parsePrivateKey(key)) }
            .onSuccess { Log.i(TAG, "head-unit key installed") }
            .onFailure { Log.w(TAG, "the head-unit key in this build does not parse") }
    }

    companion object { const val TAG = "NewEra" }
}
