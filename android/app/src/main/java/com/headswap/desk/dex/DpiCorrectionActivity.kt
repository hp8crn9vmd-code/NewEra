package com.headswap.desk.dex

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import com.headswap.desk.AppLocale
import com.headswap.desk.desktop.DesktopAppCatalog
import java.util.concurrent.Executors

/** The selected packages are independent of the phone's installed-app inventory. */
class DpiCorrectionActivity : Activity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLocale.wrap(base))

    private lateinit var prefs: DexPrefs
    private lateinit var ui: DesktopSetupViews
    private lateinit var rows: LinearLayout
    private lateinit var add: Button
    private val loader = Executors.newSingleThreadExecutor()
    private lateinit var inventoryStatus: android.widget.TextView
    private var inventoryGeneration = 0L
    private var installed: Map<String, String> = emptyMap()

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        prefs = DexPrefs(this)
        ui = DesktopSetupViews(this)
        val page = ui.column().apply {
            setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24))
        }
        setContentView(ui.phoneScroll(this, page))
        ui.pageHeader(page, "Fix app DPI") { finish() }
        val settings = ui.section(page)
        val correction = ui.toggle(settings, "Enable DPI fix", prefs.compactMapSymbols) { prefs.compactMapSymbols = it }
        ui.help(correction.row, "Enable DPI fix") {
            "For apps in the list, NewEra increases the internal resolution and renders the image at the original size of the head unit window. The choice applies the next time Android Desktop connects."
        }
        val apps = ui.section(page, "Apps")
        rows = ui.group(apps)
        add = ui.button(apps, "Add app") { chooseApp() }
        add.isEnabled = false
        inventoryStatus = ui.text(apps, "Loading installed apps…", 13f).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        renderRows()
    }

    override fun onResume() {
        super.onResume()
        loadInventory()
    }

    private fun loadInventory() {
        val generation = ++inventoryGeneration
        add.isEnabled = false
        inventoryStatus.visibility = View.VISIBLE
        inventoryStatus.text = "Loading installed apps…"
        loader.execute {
            val result = runCatching {
                val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val candidates = packageManager.queryIntentActivities(query, 0).mapNotNull { result ->
                    val info = result.activityInfo ?: return@mapNotNull null
                    DesktopAppCatalog.Entry(info.packageName, info.name, runCatching { result.loadLabel(packageManager).toString() }.getOrDefault(info.packageName),
                        info.enabled && info.applicationInfo.enabled, info.exported)
                }
                DesktopAppCatalog.select(candidates, packageName).distinctBy { it.packageName }
                    .associate { it.packageName to it.label }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || generation != inventoryGeneration) return@runOnUiThread
                result.fold(onSuccess = { inventory ->
                    installed = inventory
                    add.text = "Add app"
                    add.setOnClickListener { chooseApp() }
                    add.isEnabled = true
                    inventoryStatus.text = ""
                    inventoryStatus.visibility = View.GONE
                    renderRows()
                }, onFailure = {
                    inventoryStatus.visibility = View.VISIBLE
                    inventoryStatus.text = "Could not load installed apps. Try again."
                    add.text = "Retry"
                    add.isEnabled = true
                    add.setOnClickListener { loadInventory() }
                })
            }
        }
    }

    override fun onDestroy() { loader.shutdownNow(); super.onDestroy() }

    private fun label(pkg: String): String = installed[pkg] ?: when (pkg) {
        "ru.yandex.yandexmaps" -> "Yandex Maps"
        "ru.yandex.yandexnavi" -> "Yandex Navigator"
        else -> pkg
    }

    private fun renderRows() {
        rows.removeAllViews()
        val selected = prefs.dpiCorrectionPackages
        if (selected.isEmpty()) ui.text(rows, "The list is empty. Add an app for DPI correction.")
        for (pkg in selected.sortedBy(::label)) {
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ui.dp(58)
            }
            rows.addView(row)
            val icon = ImageView(this)
            icon.setImageDrawable(runCatching { packageManager.getApplicationIcon(pkg) }.getOrDefault(packageManager.defaultActivityIcon))
            row.addView(icon, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)))
            val labels = ui.column().apply { setPadding(ui.dp(12), 0, ui.dp(8), 0) }
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            ui.text(labels, label(pkg), 16f, true)
            ui.text(labels, pkg, 12f)
            ui.iconButton(row, com.headswap.desk.R.drawable.ic_close, "Remove ${label(pkg)} from the list", framed = false) {
                prefs.dpiCorrectionPackages = prefs.dpiCorrectionPackages - pkg
                renderRows()
            }
        }
    }

    private fun chooseApp() {
        val available = installed.keys.filterNot(prefs.dpiCorrectionPackages::contains)
        val content = ui.column().apply { setPadding(ui.dp(16), 0, ui.dp(16), 0) }
        val search = EditText(this).apply { hint = "Search by name or package"; setSingleLine(true) }
        val list = ListView(this)
        val empty = android.widget.TextView(this).apply { text = "No apps found"; gravity = Gravity.CENTER }
        content.addView(search)
        content.addView(list, LinearLayout.LayoutParams(-1, ui.dp(280)))
        content.addView(empty)
        val adapter = ArrayAdapter<String>(this, android.R.layout.simple_list_item_1)
        list.adapter = adapter
        var visible: List<String> = emptyList()
        fun filter(query: String) {
            visible = available.filter { label(it).contains(query, true) || it.contains(query, true) }
            adapter.clear()
            adapter.addAll(visible.map { "${label(it)}\n$it" })
            list.visibility = if (visible.isEmpty()) View.GONE else View.VISIBLE
            empty.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
        }
        filter("")
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(text: Editable?) = filter(text?.toString().orEmpty())
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        })
        val dialog = AlertDialog.Builder(this).setTitle("Add app").setView(content)
            .setNegativeButton("Cancel", null).create()
        list.setOnItemClickListener { _, _, position, _ ->
            prefs.dpiCorrectionPackages = prefs.dpiCorrectionPackages + visible[position]
            renderRows()
            dialog.dismiss()
        }
        dialog.show()
    }
}
