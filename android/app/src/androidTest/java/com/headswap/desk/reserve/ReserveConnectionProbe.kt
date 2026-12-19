package com.headswap.desk.reserve

import android.app.Activity
import android.app.Instrumentation
import android.os.Build
import android.os.Bundle
import com.headswap.desk.BuildConfig

/** Runs only on a disposable emulator with the explicit connection lab build. Never shows an advert. */
object ReserveConnectionProbe {
    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        var code = Activity.RESULT_CANCELED
        var saved: Map<String, *>? = null
        var prefs: android.content.SharedPreferences? = null
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish"))
            check(BuildConfig.RESERVE_CONNECTION_LAB && !ReserveTestAds.PRODUCTION_ENABLED)
            val ctx = test.targetContext
            prefs = ctx.getSharedPreferences("drive_reserve_test_only", 0)
            saved = prefs.all
            check(prefs.edit().clear().commit())
            val store = ReserveTestStore(ctx)
            check(store.remaining() == 0L)
            check(ReserveConnectionAccess.denial(ctx) != null)
            check(ReserveConnectionAccess.denial(ctx, establishedSession = true) == null)
            result.putString("zero", "new connection denied; established session exempt")
            val id = "reserve-lab-probe-unique"
            check(store.recordTestReward(id))
            check(!store.recordTestReward(id))
            check(store.remaining() in 43197L..43200L)
            check(ReserveConnectionAccess.denial(ctx) == null)
            result.putString("reward", "one synthetic test ledger credit enables admission; duplicate rejected")
            check(prefs.edit().clear().commit())
            check(ReserveConnectionAccess.denial(ctx) != null)
            result.putString("expiry", "empty balance denies a new admission again")
            code = Activity.RESULT_OK
        } catch (failure: Throwable) {
            result.putString("error", android.util.Log.getStackTraceString(failure))
        } finally {
            if (saved != null && prefs != null) {
                val restore = prefs.edit().clear()
                for ((key, value) in saved) when (value) {
                    is Int -> restore.putInt(key, value)
                    is Long -> restore.putLong(key, value)
                    is String -> restore.putString(key, value)
                    is Boolean -> restore.putBoolean(key, value)
                    is Float -> restore.putFloat(key, value)
                    is Set<*> -> restore.putStringSet(key, value.filterIsInstance<String>().toSet())
                }
                if (!restore.commit()) {
                    code = Activity.RESULT_CANCELED
                    result.putString("restore", "Failed to restore test ledger")
                }
            }
            test.finish(code, result)
        }
    }
}
