package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import com.headswap.desk.component.DesktopComponents
import com.headswap.desk.dex.DexSetupActivity
import com.headswap.desk.update.ComponentPackages
import com.headswap.desk.update.SelfUpdate

/** Read-only checks for the current component registry and NewEra update boundary. */
internal object ComponentProbe {
    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        var code = Activity.RESULT_CANCELED
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator only" }
            val ctx = test.targetContext
            val trust = ctx.getSharedPreferences("desktop_component_trust_v1", 0)
            val before = trust.all
            check(DesktopComponents.installed(ctx, ComponentName(ctx, DexSetupActivity::class.java)) == null)
            check(DesktopComponents.installed(ctx, ComponentName(ctx.packageName, "invalid.MissingPanel")) == null)
            result.putString("componentNegativeControls", "Host launcher and nonexistent panel rejected")

            val panels = DesktopComponents.list(ctx)
            for (entry in panels) {
                check(entry.packageName != ctx.packageName)
                check(entry.signerSha256.isNotEmpty())
                check(DesktopComponents.installed(ctx, entry.componentName) == entry)
            }
            result.putString("discoveredPanels", "${panels.size}; installed identity revalidated")
            DesktopComponents.selected(ctx)
            check(trust.all == before) { "Discovery must not alter component trust" }

            for (address in listOf("http://github.com/file", "https://example.invalid/file",
                "https://user@github.com/file", "https://github.com:444/file")) {
                check(runCatching {
                    ComponentPackages.fetch(address) { error("Untrusted address must never open a stream") }
                }.exceptionOrNull() is IllegalArgumentException)
            }
            result.putString("downloadBoundary", "Untrusted scheme, host, user info and port rejected")

            val sha = "a".repeat(64)
            check(SelfUpdate.checksumFor("$sha  NewEra-0.0.20.apk", "NewEra-0.0.20.apk") == sha)
            check(SelfUpdate.checksumFor("invalid  NewEra-0.0.20.apk", "NewEra-0.0.20.apk") == null)
            check(SelfUpdate.checksumFor("$sha  other.apk", "NewEra-0.0.20.apk") == null)
            result.putString("checksumBoundary", "Malformed checksum and wrong filename rejected")
            code = Activity.RESULT_OK
        } catch (error: Throwable) {
            result.putString("error", android.util.Log.getStackTraceString(error))
        } finally { test.finish(code, result) }
    }
}
