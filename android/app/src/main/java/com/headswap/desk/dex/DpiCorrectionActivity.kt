package com.headswap.desk.dex

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import com.headswap.desk.R
import com.headswap.desk.desktop.AppScale
import com.headswap.desk.desktop.DesktopAppCatalog
import com.headswap.desk.embed.EmbeddedSessionRegistry
import com.newera.launcher.apps.EnglishLabels
import com.newera.launcher.apps.UniformIcon
import java.util.concurrent.Executors

/** The size of single apps on the car screen. The list starts empty and shows installed apps only. */
class DpiCorrectionActivity : Activity() {
    private lateinit var prefs: DexPrefs
    private lateinit var ui: DesktopSetupViews
    private lateinit var apps: DesktopSetupViews.Card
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
        apps = ui.card(page, footer = "The other apps keep the interface size of the car screen. A change applies at once, also while the car is connected.")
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
                        info.canBeStarted(), info.exported)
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
        val scales = prefs.appScales.filterKeys { it in installed }
        apps.rows.removeAllViews()
        for ((pkg, scale) in scales.entries.sortedBy { label(it.key).lowercase() })
            ui.app(apps.rows, label(pkg), scale.title, icon(pkg)) { chooseSize(pkg) }
        when (inventory) {
            Inventory.FAILED -> ui.action(apps.rows, "Couldn't read the installed apps", "Tap to try again", R.drawable.ic_refresh) { loadInventory() }
            else -> ui.action(apps.rows, "Add app", icon = R.drawable.ic_plus) { chooseApp() }.enabled = inventory == Inventory.READY
        }
    }

    private fun chooseApp() {
        val choices = installed.filterKeys { it !in prefs.appScales }.entries.sortedBy { it.value.lowercase() }
            .map { (pkg, name) -> AppPicker.App(pkg, name) { icon(pkg) } }
        AppPicker.show(this, ui, "Add app", choices) { app -> if (app != null) chooseSize(app.key) }
    }

    private fun chooseSize(pkg: String) {
        val sizes = AppScale.entries
        val current = prefs.appScales[pkg]
        ui.choose(label(pkg), listOf(DesktopSetupViews.Option("Normal", "The interface size of the car screen")) +
            sizes.map { DesktopSetupViews.Option(it.title, it.detail) }, current?.let { sizes.indexOf(it) + 1 } ?: 0) { index ->
            prefs.appScales = if (index == 0) prefs.appScales - pkg else prefs.appScales + (pkg to sizes[index - 1])
            EmbeddedSessionRegistry.updateScales(prefs.appScales)
            render()
        }
    }
}
