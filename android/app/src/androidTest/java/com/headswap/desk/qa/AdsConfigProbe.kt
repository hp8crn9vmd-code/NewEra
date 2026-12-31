package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.startup.AppInitializer
import com.headswap.desk.reserve.PhoneAds
import com.unity3d.mediation.LevelPlay
import com.unity3d.mediation.LevelPlayConfiguration
import com.unity3d.mediation.LevelPlayInitError
import com.unity3d.mediation.LevelPlayInitListener
import com.unity3d.mediation.LevelPlayInitRequest
import com.unity3d.services.core.configuration.AdsSdkInitializer
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Which networks the dashboard of LevelPlay holds for NewEra, and whether their adapters are part of the app. A network
 * without its adapter never shows an ad, and nothing on the phone says so. It starts the service only and asks for no ad,
 * so nothing is counted. Names alone are printed: the log of the check is public. Run by hand, not with the others.
 */
object AdsConfigProbe {
    @JvmStatic fun run(probe: Instrumentation) {
        val result = Bundle()
        try {
            check(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish") { "Only for a disposable emulator" }
            val app = probe.targetContext.applicationContext
            val answered = CountDownLatch(1)
            var answer = "no answer"
            probe.runOnMainSync {
                AppInitializer.getInstance(app).initializeComponent(AdsSdkInitializer::class.java)
                LevelPlay.init(app, LevelPlayInitRequest.Builder(PhoneAds.APP_KEY).build(), object : LevelPlayInitListener {
                    override fun onInitSuccess(configuration: LevelPlayConfiguration) { answer = "started"; answered.countDown() }
                    override fun onInitFailed(error: LevelPlayInitError) { answer = "${error.errorCode} ${error.errorMessage}"; answered.countDown() }
                })
            }
            answered.await(60, TimeUnit.SECONDS)
            check(answer == "started") { answer }
            Thread.sleep(3_000)
            val kept = app.getSharedPreferences("Mediation_Shared_Preferences", Context.MODE_PRIVATE).getString("last_response", null)
            checkNotNull(kept) { "LevelPlay kept no answer" }
            val response = JSONObject(kept).let { it.optString("response").takeIf(String::isNotEmpty)?.let(::JSONObject) ?: it }
            val names = response.optJSONObject("providerSettings")?.keys()?.asSequence()?.toList().orEmpty()
            result.putString("networks", names.joinToString(" ") { "$it:${if (adapter(it, response)) "adapter" else "NO-ADAPTER"}" }.ifEmpty { "none; the answer has ${paths(response)}" })
            result.putString("banner", "the ad unit is ${if (PhoneAds.BANNER in kept) "known" else "UNKNOWN"}; ${units(response, PhoneAds.BANNER)}")
            result.putString("video", "the ad unit is ${if (PhoneAds.REWARDED in kept) "known" else "UNKNOWN"}; ${units(response, PhoneAds.REWARDED)}")
            result.putString("layout", paths(response))
        } catch (failure: Throwable) {
            result.putString("error", android.util.Log.getStackTraceString(failure))
        }
        probe.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    /** As LevelPlay looks for it: com.ironsource.adapters.<network>.<Network>Adapter. */
    private fun adapter(name: String, response: JSONObject): Boolean {
        val type = response.optJSONObject("providerSettings")?.optJSONObject(name)?.optString("providerDefaultInstance").orEmpty().ifEmpty { name }
        return listOf(name, type).distinct().any { runCatching { Class.forName("com.ironsource.adapters.${it.lowercase()}.${it}Adapter") }.isSuccess }
    }

    /** Every list of networks that stands beside [unit], with the way to it. */
    private fun units(root: JSONObject, unit: String): String {
        val found = mutableListOf<String>()
        fun walk(value: Any?, path: String) {
            when (value) {
                is JSONObject -> for (key in value.keys()) {
                    if (key == "providerOrder" || key == "waterfall") found += "$path.$key=${value.opt(key)}".take(200)
                    walk(value.opt(key), if (key == unit) "$path.<this unit>" else "$path.$key")
                }
                is JSONArray -> for (i in 0 until value.length()) walk(value.opt(i), "$path[]")
            }
        }
        walk(root, "")
        return found.filter { "<this unit>" in it || "anner" in it && unit == PhoneAds.BANNER || "eward" in it && unit == PhoneAds.REWARDED }.distinct().joinToString(" ").take(900)
    }

    /** The names of the fields three levels down, without a value. */
    private fun paths(root: JSONObject): String = root.keys().asSequence().joinToString(" ") { key ->
        val inner = root.optJSONObject(key) ?: return@joinToString key
        "$key{" + inner.keys().asSequence().joinToString(" ") { name ->
            val more = inner.optJSONObject(name)
            if (more == null || key == "providerSettings") name else "$name(" + more.keys().asSequence().joinToString(",") + ")"
        } + "}"
    }.take(1_400)
}
