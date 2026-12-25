package com.headswap.desk.dex

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import com.headswap.desk.R
import com.newera.launcher.apps.AppCatalog
import com.newera.launcher.apps.AppEntry
import com.newera.launcher.core.Favorites
import com.newera.launcher.core.Palette
import com.newera.launcher.core.WeatherPlace
import com.newera.launcher.settings.FirstChoices
import com.newera.launcher.settings.NativeWidgetFlow
import com.newera.launcher.settings.Prefs
import com.newera.launcher.settings.Weather
import com.newera.launcher.ui.EnglishUi
import com.newera.launcher.ui.SettingsPanel
import com.newera.launcher.ui.Ui
import com.newera.launcher.ui.WidgetEditor
import java.util.concurrent.Executors
import com.newera.launcher.R as LauncherR

/**
 * What NewEra Launcher shows on the car screen, set on the phone. The car screen follows at once: both write the
 * same file, and both run in the process of the launcher, so that neither overwrites the other.
 */
class LauncherSettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var ui: DesktopSetupViews
    private lateinit var widgets: NativeWidgetFlow
    private val worker = Executors.newSingleThreadExecutor()
    private var installed: List<AppEntry>? = null

    private lateinit var map: DesktopSetupViews.Card
    private lateinit var dock: DesktopSetupViews.Card
    private lateinit var home: DesktopSetupViews.Card
    private lateinit var extras: DesktopSetupViews.Card
    private lateinit var look: DesktopSetupViews.Card

    override fun attachBaseContext(base: Context) = super.attachBaseContext(EnglishUi.wrap(base))

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        prefs = Prefs(this)
        Ui.setPalette(prefs.palette())
        ui = DesktopSetupViews(this)
        widgets = NativeWidgetFlow(this, prefs, ::render)
        val page = ui.page()
        setContentView(ui.phoneScroll(this, page))
        ui.pageHeader(page, "NewEra Launcher") { finish() }
        map = ui.card(page, "Apps")
        dock = ui.card(page, "Dock", "The bar at the bottom of the car screen. There, hold an app to add or remove it.")
        home = ui.card(page, "Home page")
        extras = ui.card(page, "Music and weather")
        look = ui.card(page, "Look")
        render()
        worker.execute {
            val apps = AppCatalog.load(this)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                installed = apps
                FirstChoices.apply(this, prefs, apps)
                render()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The same settings may have changed on the car screen.
        render()
    }

    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        widgets.onActivityResult(requestCode, resultCode)
    }

    private fun entry(key: String) = AppCatalog.find(installed.orEmpty(), key)
    private fun icon(key: String) = runCatching { packageManager.getActivityIcon(ComponentName.unflattenFromString(key)!!) }
        .getOrDefault(packageManager.defaultActivityIcon)

    private fun render() {
        for (card in listOf(map, dock, home, extras, look)) card.rows.removeAllViews()
        appRow("Map", LauncherR.drawable.nl_map, prefs.navigationApp()) { prefs.setNavigationApp(it) }
        appRow("Phone", LauncherR.drawable.nl_phone, prefs.phoneApp()) { prefs.setPhoneApp(it) }
        appRow("Voice assistant", R.drawable.ic_mic, prefs.voiceApp()) { prefs.setVoiceApp(it) }
        ui.toggle(map.rows, "Open the map after connecting", prefs.autoMap()) { prefs.setAutoMap(it) }

        val chosen = prefs.favorites().items().toList()
        chosen.forEachIndexed { index, key ->
            val name = entry(key)?.label ?: return@forEachIndexed
            val row = ui.app(dock.rows, name, icon = icon(key))
            ui.control(row, LauncherR.drawable.nl_up, "Move $name up") { change { it.move(key, -1) } }.available(index > 0)
            ui.control(row, LauncherR.drawable.nl_down, "Move $name down") { change { it.move(key, 1) } }.available(index < chosen.lastIndex)
            ui.control(row, R.drawable.ic_close, "Remove $name") { change { it.remove(key) } }
        }
        if (chosen.size < Favorites.MAX) ui.action(dock.rows, "Add app", "Up to ${Favorites.MAX}", R.drawable.ic_plus) {
            choose("Add app", null, chosen) { app -> change { it.add(app!!) } }
        }.enabled = installed != null

        ui.navigation(home.rows, "Arrange the cards", "Which cards, their order and width") {
            WidgetEditor.open(this, prefs.widgetLayout(), prefs.homeWidthDp()) { prefs.setWidgetLayout(it); render() }
        }
        ui.choice(home.rows, "Layout") { WidgetEditor.choosePreset(this, prefs, ::render) }
            .summary(getString(WidgetEditor.presetLabel(prefs.widgetPresets().active())))
        if (widgets.available()) {
            widgets.hostedLabels().forEachIndexed { index, name ->
                val row = ui.action(home.rows, name, "Android widget") {}
                row.view.isClickable = false
                ui.control(row, R.drawable.ic_close, "Remove $name") { widgets.remove(index) }
            }
            ui.action(home.rows, "Add Android widget", "From the apps on this phone", R.drawable.ic_plus) { widgets.choose() }
        }

        ui.toggle(extras.rows, "Music beside the open app", prefs.musicVisible(), "On wide screens") { prefs.setMusicVisible(it); render() }
        if (prefs.musicVisible()) ui.toggle(extras.rows, "On the right side", prefs.musicOnRight()) { prefs.setMusicOnRight(it) }
        val place = prefs.weatherPlace()
        ui.toggle(extras.rows, "Weather", prefs.weather(), "By Open-Meteo.com, CC BY 4.0") { on ->
            when {
                !on || prefs.weatherPlace() != null -> { prefs.setWeather(on); render() }
                else -> askTown { known -> prefs.setWeather(known); render() }
            }
        }
        if (prefs.weather() && place != null) ui.choice(extras.rows, "Town") { askTown { render() } }.summary(place.name())

        ui.choice(look.rows, "Theme") {
            val all = Palette.ALL
            ui.choose("Theme", all.map { DesktopSetupViews.Option(getString(SettingsPanel.themeLabel(it)),
                if (it == Palette.NIGHT) "Darker, for driving at night" else "") }, all.indexOf(prefs.palette())) {
                prefs.setPalette(all[it]); Ui.setPalette(all[it]); render()
            }
        }.summary(getString(SettingsPanel.themeLabel(prefs.palette())))
        ui.toggle(look.rows, "24-hour clock", prefs.clock24h()) { prefs.setClock24h(it) }
        ui.toggle(look.rows, "Less motion", prefs.reduceMotion()) { prefs.setReduceMotion(it) }
    }

    private fun android.widget.ImageButton.available(yes: Boolean) { isEnabled = yes; alpha = if (yes) 1f else 0.3f }

    private fun change(edit: (Favorites) -> Boolean) {
        val favorites = prefs.favorites()
        if (edit(favorites)) prefs.setFavorites(favorites)
        render()
    }

    private fun appRow(role: String, unset: Int, current: ComponentName?, save: (ComponentName?) -> Unit) {
        val app = current?.let { entry(it.flattenToString()) }
        val pick = { choose(role, "None", emptyList()) { save(it?.let(ComponentName::unflattenFromString)); render() } }
        val row = if (app == null) ui.choice(map.rows, role, unset) { pick() } else ui.app(map.rows, role, icon = icon(app.key)) { pick() }
        row.summary(when {
            installed == null || app?.label.equals(role, ignoreCase = true) -> ""
            else -> app?.label ?: "None"
        })
        row.enabled = installed != null
    }

    private fun choose(title: String, none: String?, without: List<String>, pick: (String?) -> Unit) {
        val apps = installed.orEmpty().filter { it.key !in without }.map { app -> AppPicker.App(app.key, app.label) { icon(app.key) } }
        AppPicker.show(this, ui, title, apps, none) { app -> pick(app?.key) }
    }

    // ---------------------------------------------------------------- town for the weather

    private fun askTown(done: (Boolean) -> Unit) {
        val town = EditText(this).apply {
            hint = getString(LauncherR.string.nl_weather_town_hint)
            setSingleLine(true)
            minHeight = ui.dp(48)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        }
        val frame = FrameLayout(this).apply { setPadding(ui.dp(20), 0, ui.dp(20), 0); addView(town) }
        AlertDialog.Builder(this).setTitle(LauncherR.string.nl_weather_town).setMessage(LauncherR.string.nl_weather_town_note).setView(frame)
            .setPositiveButton(LauncherR.string.nl_action_search) { _, _ ->
                val name = town.text.toString().trim()
                if (name.isEmpty()) { done(false); return@setPositiveButton }
                worker.execute {
                    val found = Weather.search(name)
                    runOnUiThread { if (!isDestroyed && !isFinishing) offerTowns(found, done) }
                }
            }
            .setNegativeButton("Cancel") { _, _ -> done(prefs.weatherPlace() != null && prefs.weather()) }
            .setOnCancelListener { done(prefs.weatherPlace() != null && prefs.weather()) }.show()
    }

    /** Towns with the same name are told apart by their region. */
    private fun offerTowns(found: List<WeatherPlace>?, done: (Boolean) -> Unit) {
        val known = prefs.weatherPlace() != null && prefs.weather()
        if (found.isNullOrEmpty()) {
            Toast.makeText(this, if (found == null) LauncherR.string.nl_weather_offline else LauncherR.string.nl_weather_not_found, Toast.LENGTH_LONG).show()
            done(known)
            return
        }
        AlertDialog.Builder(this).setTitle(LauncherR.string.nl_weather_town)
            .setItems(found.map { it.name() }.toTypedArray()) { _, which -> prefs.setWeatherPlace(found[which]); done(true) }
            .setNegativeButton("Cancel") { _, _ -> done(known) }
            .setOnCancelListener { done(known) }.show()
    }
}
