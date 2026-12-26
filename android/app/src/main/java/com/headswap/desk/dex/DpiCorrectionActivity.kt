package com.headswap.desk.dex

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import com.headswap.desk.R
import com.headswap.desk.desktop.DesktopAppCatalog
import com.newera.launcher.apps.EnglishLabels
import com.newera.launcher.apps.UniformIcon
import java.util.concurrent.Executors

/** Apps that look too large on the car screen. The list starts empty and shows installed apps only. */
class DpiCorrectionActivity : Activity() {
    private lateinit var prefs: DexPrefs
    private lateinit var ui: DesktopSetupViews
    private lateinit var apps: DesktopSetupViews.Card
    private lateinit var correction: DesktopSetupViews.Toggle
    private val loader = Executors.newSingleThreadExecutor()
    private var inventoryGeneration = 0L
    private var inventory = Inventory.LOADING
    private var installed: Map<String, String> = emptyMap()

    private enum class Inventory { LOADING, READY, FAILED }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        prefs = DexPrefs(this)
        ui = DesktopSetupViews(this)
        val page = ui.page()
        setContentView(ui.phoneScroll(this, page))
        ui.pageHeader(page, "App scaling") { finish() }
        val main = ui.card(page, footer = "Some apps, mostly maps, draw their symbols too large on a car screen. Add them here and they are drawn finer from the next connection.")
        correction = ui.toggle(main.rows, "Correct app scaling", prefs.compactMapSymbols) { prefs.compactMapSymbols = it; render() }
        apps = ui.card(page, "Apps")
        apps.block.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        render()
    }

    override fun onResume() {
        super.onResume()
        loadInventory()
    }

    private fun loadInventory() {
        val generation = ++inventoryGeneration
        inventory = Inventory.LOADING
        render()
        loader.execute {
            val result = runCatching {
                val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val names = EnglishLabels(this)
                val candidates = packageManager.queryIntentActivities(query, 0).mapNotNull { result ->
                    val info = result.activityInfo ?: return@mapNotNull null
                    DesktopAppCatalog.Entry(info.packageName, info.name, runCatching { names.of(result) }.getOrDefault(info.packageName),
                        info.enabled && info.applicationInfo.enabled, info.exported)
                }
                DesktopAppCatalog.select(candidates, packageName).distinctBy { it.packageName }
                    .associate { it.packageName to it.label }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || generation != inventoryGeneration) return@runOnUiThread
                result.onSuccess { installed = it }
                inventory = if (result.isSuccess) Inventory.READY else Inventory.FAILED
                render()
            }
        }
    }

    override fun onDestroy() { loader.shutdownNow(); super.onDestroy() }

    private fun label(pkg: String): String = installed[pkg] ?: pkg

    private fun icon(pkg: String) = UniformIcon.of(runCatching { packageManager.getApplicationIcon(pkg) }
        .getOrDefault(packageManager.defaultActivityIcon), resources, ui.dp(40))

    private fun render() {
        // An app that was removed from the phone keeps its choice for a reinstall, but there is nothing to show for it.
        val selected = prefs.dpiCorrectionPackages.filter { it in installed }
        apps.visible(prefs.compactMapSymbols)
        apps.rows.removeAllViews()
        for (pkg in selected.sortedBy { label(it).lowercase() }) {
            val row = ui.app(apps.rows, label(pkg), "", icon(pkg))
            ui.control(row, R.drawable.ic_close, "Remove ${label(pkg)}") {
                prefs.dpiCorrectionPackages = prefs.dpiCorrectionPackages - pkg
                render()
            }
        }
        when (inventory) {
            Inventory.FAILED -> ui.action(apps.rows, "Couldn't read the installed apps", "Tap to try again", R.drawable.ic_refresh) { loadInventory() }
            else -> ui.action(apps.rows, "Add app", icon = R.drawable.ic_plus) { chooseApp() }.enabled = inventory == Inventory.READY
        }
    }

    private fun chooseApp() {
        val choices = installed.filterKeys { it !in prefs.dpiCorrectionPackages }.entries.sortedBy { it.value.lowercase() }
            .map { (pkg, name) -> AppPicker.App(pkg, name) { icon(pkg) } }
        AppPicker.show(this, ui, "Add app", choices) { app ->
            if (app != null) { prefs.dpiCorrectionPackages = prefs.dpiCorrectionPackages + app.key; render() }
        }
    }
}
