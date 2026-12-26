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
import com.newera.launcher.ui.HomePage
import com.newera.launcher.ui.Ui
import java.util.concurrent.Executors
import com.newera.launcher.R as LauncherR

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
    private lateinit var start: DesktopSetupViews.Card
    private lateinit var look: DesktopSetupViews.Card

    override fun attachBaseContext(base: Context) = super.attachBaseContext(EnglishUi.wrap(base))

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        prefs = Prefs(this).apply { tidy() }
        Ui.setPalette(prefs.palette())
        ui = DesktopSetupViews(this)
        val page = ui.page()
        setContentView(ui.phoneScroll(this, page))
        ui.pageHeader(page, "NewEra Launcher") { finish() }
        home = ui.card(page, "Home page", "Six equal cards on the car screen: the map, the phone below it, and four apps of your choice.")
        start = ui.card(page, "After connecting")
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
        for (card in listOf(home, start, look)) card.rows.removeAllViews()
        for (card in 0 until CardGrid.CARDS) cardRow(card)
        ui.toggle(start.rows, "Open the map", prefs.autoMap()) { prefs.setAutoMap(it) }

        ui.choice(look.rows, "Theme") {
            val all = Palette.ALL
            ui.choose("Theme", all.map { DesktopSetupViews.Option(themeName(it),
                if (it == Palette.NIGHT) "Darker, for driving at night" else "") }, all.indexOf(prefs.palette())) {
                prefs.setPalette(all[it]); Ui.setPalette(all[it]); render()
            }
        }.summary(themeName(prefs.palette()))
        ui.toggle(look.rows, "24-hour clock", prefs.clock24h()) { prefs.setClock24h(it) }
        ui.toggle(look.rows, "Less motion", prefs.reduceMotion()) { prefs.setReduceMotion(it) }
    }

    /** In the place of an app icon, so that all names stand in one line. */
    private fun symbol(id: Int) = LayerDrawable(arrayOf(
        GradientDrawable().apply { setColor(UniformIcon.PLATE); cornerRadius = ui.dp(40) * UniformIcon.CORNER },
        InsetDrawable(getDrawable(id)!!.mutate().apply { setTint(NewEraPalette.textSecondary) }, ui.dp(10))))

    private fun themeName(palette: Palette) = if (palette == Palette.NIGHT) "Night" else "Dark"

    private fun cardRow(card: Int) {
        val role = when (card) {
            HomePage.MAP -> "Map"
            HomePage.PHONE -> "Phone"
            else -> "Card ${card + 1}"
        }
        val app = prefs.card(card)?.let(::entry)
        val pick = { choose(role) { prefs.setCard(card, it); render() } }
        val unset = when (card) {
            HomePage.MAP -> LauncherR.drawable.nl_map
            HomePage.PHONE -> LauncherR.drawable.nl_phone
            else -> R.drawable.ic_plus
        }
        val row = ui.app(home.rows, role, icon = app?.let { icon(it.key) } ?: symbol(unset)) { pick() }
        row.summary(when {
            installed == null || app?.label.equals(role, ignoreCase = true) -> ""
            else -> app?.label ?: "Empty"
        })
        row.enabled = installed != null
    }

    private fun choose(title: String, pick: (String?) -> Unit) {
        val apps = installed.orEmpty().map { app -> AppPicker.App(app.key, app.label) { icon(app.key) } }
        AppPicker.show(this, ui, title, apps, "Leave empty") { app -> pick(app?.key) }
    }
}
