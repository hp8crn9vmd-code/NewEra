package com.headswap.desk.dex

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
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

    override fun attachBaseContext(base: Context) = super.attachBaseContext(EnglishUi.wrap(base))

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        prefs = Prefs(this).apply { tidy() }
        ui = DesktopSetupViews(this)
        val page = ui.page()
        setContentView(ui.phoneScroll(this, page))
        ui.pageHeader(page, "NewEra Launcher") { finish() }
        home = ui.card(page, "Home page", "The nine places of Home on the car screen. In the car, hold an app and carry it to any place, from Home or from the list of apps. Hold it without moving to take it off.")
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
        .getOrDefault(packageManager.defaultActivityIcon), resources, ui.dp(40))

    private fun render() {
        for (card in listOf(home, look)) card.rows.removeAllViews()
        for (place in PLACES.indices) cardRow(CardGrid.at(place), PLACES[place])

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

    /** In the place of an app icon, so that all names stand in one line. */
    private fun symbol(id: Int) = LayerDrawable(arrayOf(
        GradientDrawable().apply { setColor(UniformIcon.PLATE); cornerRadius = ui.dp(40) * UniformIcon.CORNER },
        InsetDrawable(getDrawable(id)!!.mutate().apply { setTint(NewEraPalette.textSecondary) }, ui.dp(10))))

    private fun themeName(palette: Palette) = if (palette == Palette.NIGHT) "Night" else "Dark"

    private fun cardRow(card: Int, place: String) {
        val app = prefs.card(card)?.let(::entry)
        val pick = { choose(place) { prefs.chooseForHome(it, card); render() } }
        val row = ui.app(home.rows, place, icon = app?.let { icon(it.key) } ?: symbol(R.drawable.ic_plus)) { pick() }
        row.summary(if (installed == null) "" else app?.label ?: "Free")
        row.enabled = installed != null
    }

    private fun choose(title: String, pick: (String?) -> Unit) {
        val apps = installed.orEmpty().map { app -> AppPicker.App(app.key, app.label) { icon(app.key) } }
        AppPicker.show(this, ui, title, apps, "No app") { app -> pick(app?.key) }
    }
}
