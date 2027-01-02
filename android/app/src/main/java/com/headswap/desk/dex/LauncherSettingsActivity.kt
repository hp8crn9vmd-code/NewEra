package com.headswap.desk.dex

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.InsetDrawable
import android.os.Bundle
import com.headswap.desk.R
import com.newera.launcher.apps.AppCatalog
import com.newera.launcher.apps.UniformIcon
import com.newera.launcher.apps.AppEntry
import com.newera.launcher.core.CardGrid
import com.newera.launcher.core.Palette
import com.newera.launcher.settings.FirstChoices
import com.newera.launcher.settings.Prefs
import com.newera.launcher.ui.EnglishUi
import java.util.concurrent.Executors

/** In reading order, as they stand on the car screen. */
private val PLACES = listOf("Top left", "Top center", "Top right", "Middle left", "Center", "Middle right", "Bottom left", "Bottom center", "Bottom right")

/**
 * What NewEra Launcher shows on the car screen, set on the phone. The car screen follows at once: both write the
 * same file, and both run in the process of the launcher, so that neither overwrites the other.
 */
class LauncherSettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var ui: DesktopSetupViews
    private val worker = Executors.newSingleThreadExecutor()
    private var installed: List<AppEntry>? = null

    private lateinit var home: DesktopSetupViews.Card
    private lateinit var look: DesktopSetupViews.Card
    private lateinit var places: List<DesktopSetupViews.Place>

    override fun attachBaseContext(base: Context) = super.attachBaseContext(EnglishUi.wrap(base))

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        prefs = Prefs(this).apply { tidy() }
        ui = DesktopSetupViews(this)
        val page = ui.page()
        setContentView(ui.phoneScroll(this, page))
        ui.pageHeader(page, "NewEra Launcher") { finish() }
        home = ui.card(page, "Home page", "Home as it stands on the car screen. Tap a place to choose its app. In the car, hold an app and carry it to its place, or hold it without moving to take it off.")
        places = ui.places(home.rows, PLACES, 3) { place -> CardGrid.at(place).let { card -> choose(PLACES[place]) { prefs.chooseForHome(it, card); render() } } }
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

    private fun entry(key: String) = AppCatalog.find(installed.orEmpty(), key)
    /** With the outline that it has on the car screen. */
    private fun icon(key: String) = UniformIcon.of(runCatching { packageManager.getActivityIcon(ComponentName.unflattenFromString(key)!!) }
        .getOrDefault(packageManager.defaultActivityIcon), resources, ui.dp(44))

    private fun render() {
        look.rows.removeAllViews()
        for ((place, view) in places.withIndex()) {
            val app = prefs.card(CardGrid.at(place))?.let(::entry)
            view.show(app?.let { icon(it.key) } ?: free(), app?.label.orEmpty(), "Free")
            view.enabled = installed != null
        }

        ui.choice(look.rows, "Theme") {
            val all = Palette.ALL
            ui.choose("Theme", all.map { DesktopSetupViews.Option(themeName(it),
                if (it == Palette.NIGHT) "Darker, for driving at night" else "") }, all.indexOf(prefs.palette())) {
                prefs.setPalette(all[it]); render()
            }
        }.summary(themeName(prefs.palette()))
        ui.toggle(look.rows, "24-hour clock", prefs.clock24h(), "18:30 instead of 6:30 on the car screen") { prefs.setClock24h(it) }
        ui.toggle(look.rows, "Less motion", prefs.reduceMotion(), "Pages of the car screen change without moving") { prefs.setReduceMotion(it) }
    }

    private fun free() = InsetDrawable(getDrawable(R.drawable.ic_plus)!!.mutate().apply { setTint(NewEraPalette.textSecondary) }, ui.dp(10))

    private fun themeName(palette: Palette) = if (palette == Palette.NIGHT) "Night" else "Dark"

    private fun choose(title: String, pick: (String?) -> Unit) {
        val apps = installed.orEmpty().map { app -> AppPicker.App(app.key, app.label) { icon(app.key) } }
        AppPicker.show(this, ui, title, apps, "No app") { app -> pick(app?.key) }
    }
}
