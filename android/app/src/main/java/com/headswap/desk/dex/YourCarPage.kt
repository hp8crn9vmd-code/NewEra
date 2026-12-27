package com.headswap.desk.dex

import android.app.Activity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import com.headswap.desk.R
import com.headswap.desk.aa.AaPrefs
import com.headswap.desk.aa.CarChoice
import com.headswap.desk.aa.CarPicture
import com.headswap.desk.aa.CarPreset
import com.headswap.desk.aa.DesktopResolution
import com.headswap.desk.aa.HeadUnitId
import com.headswap.desk.aa.MusicRate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the page says, apart from the views. */
internal object YourCarText {
    data class View(val title: String, val detail: String, val summary: String, val known: Boolean)

    fun of(choice: CarChoice, last: HeadUnitId?, today: LocalDate, zone: ZoneId): View {
        val seen = last?.let { "Last connected ${day(it.atMs, today, zone)}." }.orEmpty()
        fun said(vararg parts: String) = parts.filter { it.isNotEmpty() }.joinToString(" ")
        val chosen = choice.car
        if (chosen != null) return View(chosen.title, said("Your choice.", seen), chosen.title, true)
        if (!choice.automatic) return View("Another car", said("NewEra uses its general settings.", seen), "Another car", true)
        CarPreset.byChannel(last?.channel)?.let {
            return View(it.title, said("Recognised by its head unit.", seen), it.title, true)
        }
        val make = CarPreset.makeByChannel(last?.channel)
        return when {
            last == null -> View("No car yet", "NewEra looks for your car when it connects. You can also choose it now.", "Recognised when it connects", false)
            make != null -> View(make, said("Several models have this head unit. Choose yours to use its settings.", seen), "$make, model not chosen", false)
            else -> View(last.name ?: "Your car", said("NewEra has no settings for this head unit. If your car is on the list, choose it.", seen),
                last.name ?: "Not on the list", false)
        }
    }

    private fun day(atMs: Long, today: LocalDate, zone: ZoneId): String {
        val day = Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate()
        return when {
            day == today -> "today"
            day == today.minusDays(1) -> "yesterday"
            else -> "on " + day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "d MMMM" else "d MMMM yyyy", Locale.ENGLISH))
        }
    }

    /** The settings of a car in one line. */
    fun settings(car: CarPreset): String = listOfNotNull(car.settings.picture?.let(::size), car.settings.maxFps?.let { "$it frames" },
        car.settings.musicRate.hz?.let { "music at ${it / 1000} kHz" }).joinToString(", ").ifEmpty { "The size the car asks for" }

    fun size(value: CarPicture) = "${value.width} × ${value.height}"

    /** Automatic first, then the cars that this head unit is known from, its make, all others, and a car without settings. */
    fun offered(last: HeadUnitId?): List<CarChoice> {
        val likely = CarPreset.likely(last?.channel)
        val make = CarPreset.makeByChannel(last?.channel)
        val cars = CarPreset.entries.sortedWith(compareBy({ it !in likely }, { it.make != make }, { it.title }))
        return listOf(CarChoice.AUTOMATIC) + cars.map { CarChoice(false, it) } + CarChoice.OTHER_CAR
    }
}

/** Which car it is, and what NewEra does differently in it. */
internal class YourCarPage(private val activity: Activity, private val ui: DesktopSetupViews, page: LinearLayout,
    private val prefs: AaPrefs, private val changed: () -> Unit) {
    private val status: DesktopSetupViews.Status
    private val button: Button
    private val card: DesktopSetupViews.Card
    private val picture: DesktopSetupViews.Row
    private val music: DesktopSetupViews.Row
    private val colors: DesktopSetupViews.Row
    private val volume: DesktopSetupViews.Row

    init {
        val live = ui.section(page)
        status = ui.status(live)
        button = with(ui) { button(live, "Choose your car") { choose() }.underStatus() }
        card = ui.card(page, "In this car")
        picture = ui.info(card.rows, "Picture")
        music = ui.info(card.rows, "Music")
        colors = ui.info(card.rows, "Colors")
        volume = ui.info(card.rows, "Volume")
    }

    private fun choose() {
        val last = prefs.lastHeadUnit
        val options = YourCarText.offered(last)
        ui.choose("Your car", options.map {
            val car = it.car
            when {
                it.automatic -> DesktopSetupViews.Option("Automatic", CarPreset.byChannel(last?.channel)?.title ?: "NewEra recognises it by its head unit")
                car == null -> DesktopSetupViews.Option("Another car", "NewEra's general settings")
                else -> DesktopSetupViews.Option(car.title, YourCarText.settings(car))
            }
        }, options.indexOf(prefs.car), "The settings come from drivers of these cars. They apply from the next connection.") { index ->
            prefs.car = options[index]
            changed()
        }
    }

    /** Returns the short form for the list of settings. */
    fun render(dex: DexPrefs): String {
        val choice = prefs.car
        val last = prefs.lastHeadUnit
        val view = YourCarText.of(choice, last, LocalDate.now(), ZoneId.systemDefault())
        status.show(R.drawable.ic_car, if (view.known) DesktopSetupViews.Tone.SUCCESS else DesktopSetupViews.Tone.NEUTRAL, view.title, view.detail)
        val label = if (view.known) "Change" else "Choose your car"
        if (button.text.toString() != label) button.text = label
        val car = choice.inUse(last?.channel)
        card.visible(car != null)
        if (car != null) {
            val own = dex.desktopResolution != DesktopResolution.AUTO
            picture.summary(when {
                own -> "${dex.desktopResolutionLabel}, your choice under Picture"
                else -> (car.settings.picture?.let(YourCarText::size) ?: "The size the car asks for") +
                    car.settings.maxFps?.let { ", at most $it frames a second" }.orEmpty()
            })
            music.visible(car.settings.musicRate != MusicRate.AUTO)
            music.summary("${(car.settings.musicRate.hz ?: 0) / 1000} kHz, because more is too much for this head unit")
            colors.visible(car.settings.limitedRange)
            colors.summary("The limited range, so that the picture does not pulse")
            volume.visible(car == CarPreset.HONDA_VEZEL_2022)
            volume.summary("Two fingers at the right edge: up is louder, down is quieter")
            card.footer("Your own choices under Picture always come first.")
        }
        return view.summary
    }
}
