package com.headswap.desk.dex

import android.app.Activity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import com.headswap.desk.R
import com.headswap.desk.aa.AaPrefs
import com.headswap.desk.aa.CarChoice
import com.headswap.desk.aa.CarChoices
import com.headswap.desk.aa.CarPicture
import com.headswap.desk.aa.CarPreset
import com.headswap.desk.aa.DesktopResolution
import com.headswap.desk.aa.HeadUnitId
import com.headswap.desk.aa.HeadUnitScreen
import com.headswap.desk.aa.MusicRate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What the page says, apart from the views. It names a car only when the person chose it for this head unit: the channel and
 * the name that a head unit sends tell the head unit, and the same one can be in another model or make.
 */
internal object YourCarText {
    data class View(val title: String, val detail: String, val summary: String, val chosen: Boolean)

    fun of(choices: CarChoices, last: HeadUnitId?, today: LocalDate, zone: ZoneId, screen: HeadUnitScreen? = null): View {
        val choice = choices.of(last?.channel)
        val seen = last?.let { "Last connected ${day(it.atMs, today, zone)}." }
        fun view(title: String, detail: String, summary: String = title, chosen: Boolean = false) =
            View(title, listOfNotNull(detail, seen).joinToString(" "), summary, chosen)
        val yours = if (last == null) "Your choice, for the next car you connect." else "Your choice."
        return when {
            choice.car != null -> view(choice.car.title, yours, chosen = true)
            !choice.automatic -> view("Another car", "$yours NewEra uses its general settings.", chosen = true)
            last == null -> view("No car yet", "Connect it, or choose it now.", "Not chosen")
            choice.inUse(last.channel) != null -> view("Head unit recognised",
                "NewEra has settings for it. Which car you have, only you can say.", "Head unit recognised")
            screen != null -> view("Car screen recognised", "${screen(screen)}. NewEra fits the picture to it by itself. If your car is on the list, choose it to add its other settings.",
                "Screen ${screen.width} × ${screen.height}")
            else -> view("Which car is it?", "NewEra does not guess. If yours is on the list, choose it to use its settings.", "Not chosen")
        }
    }

    fun screen(value: HeadUnitScreen) = "${value.width} × ${value.height}" + if (value.fps > 0) ", ${value.fps} frames a second" else ""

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

    /** Automatic first, then the cars seen with this head unit, all others, and a car without settings. */
    fun offered(last: HeadUnitId?): List<CarChoice> {
        val seen = CarPreset.seenWith(last?.channel)
        val cars = CarPreset.entries.sortedWith(compareBy({ it !in seen }, { it.title }))
        return listOf(CarChoice.AUTOMATIC) + cars.map { CarChoice(false, it) } + CarChoice.OTHER_CAR
    }

    fun option(car: CarPreset, last: HeadUnitId?) =
        if (car in CarPreset.seenWith(last?.channel)) "Seen with this head unit. ${settings(car)}" else settings(car)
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
    private val hint: android.widget.TextView
    private val screen: DesktopSetupViews.Row
    private val sent: DesktopSetupViews.Row
    private val size: DesktopSetupViews.Row
    private val screenCard: DesktopSetupViews.Card

    init {
        val live = ui.section(page)
        status = ui.status(live)
        button = with(ui) { button(live, "Choose your car") { choose() }.underStatus() }
        screenCard = ui.card(page, "Screen of the car")
        screen = ui.info(screenCard.rows, "The head unit asks for")
        sent = ui.info(screenCard.rows, "The picture it gets")
        size = ui.info(screenCard.rows, "Text and buttons")
        card = ui.card(page, "What NewEra does in it")
        picture = ui.info(card.rows, "Picture")
        music = ui.info(card.rows, "Music")
        colors = ui.info(card.rows, "Colors")
        volume = ui.info(card.rows, "Volume")
        hint = ui.text(page, "With your car chosen, NewEra uses the picture size, the frames and the sound that work best in it. " +
            "Without it, NewEra goes by what the head unit says about its screen.", 13f).apply { setPadding(ui.dp(16), ui.dp(8), ui.dp(16), 0) }
    }

    private fun choose() {
        val last = prefs.lastHeadUnit
        val options = YourCarText.offered(last)
        ui.choose("Your car", options.map {
            val car = it.car
            when {
                it.automatic -> DesktopSetupViews.Option("Automatic", "What is known for the head unit, without a model")
                car == null -> DesktopSetupViews.Option("Another car", "NewEra's general settings")
                else -> DesktopSetupViews.Option(car.title, YourCarText.option(car, last))
            }
        }, options.indexOf(prefs.cars.of(last?.channel)), "The settings come from drivers of these cars. They apply from the next connection.") { index ->
            prefs.cars = prefs.cars.choose(last, options[index])
            changed()
        }
    }

    /** Returns the short form for the list of settings. */
    fun render(dex: DexPrefs): String {
        val choices = prefs.cars
        val last = prefs.lastHeadUnit
        val now = CarScreen.of(dex, prefs)
        val view = YourCarText.of(choices, last, LocalDate.now(), ZoneId.systemDefault(), now.seen)
        screen.summary(now.seen?.let(YourCarText::screen) ?: if (last == null) "NewEra reads it at the first connection" else "Nothing in particular")
        sent.summary("${now.width} × ${now.height}" + when {
            now.running -> ", now"
            dex.desktopResolution != DesktopResolution.AUTO -> ", your choice under Picture"
            last == null -> ", until a car says otherwise"
            else -> ", from the next connection"
        })
        size.summary("${now.dpi} DPI, " + if (dex.desktopDensity > 0) "your own number" else dex.interfaceSize.title.lowercase())
        status.show(R.drawable.ic_car, if (view.chosen) DesktopSetupViews.Tone.SUCCESS else DesktopSetupViews.Tone.NEUTRAL, view.title, view.detail)
        val label = if (view.chosen) "Change" else "Choose your car"
        if (button.text.toString() != label) button.text = label
        val car = choices.of(last?.channel).inUse(last?.channel)
        card.visible(car != null)
        hint.visibility = if (car == null) View.VISIBLE else View.GONE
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
