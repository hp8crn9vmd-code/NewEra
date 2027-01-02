package com.headswap.desk.aa

import android.content.Context
import android.content.SharedPreferences

/** Settings of the picture source, navigation hints and sound (a separate prefs file). */
class AaPrefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("aa", Context.MODE_PRIVATE)

    /**
     * Touch MOVE decimation (name TouchDecimation, default Off; experiment, not part of car presets). The bridge reads
     * it on every event.
     */
    val touchDecimation: TouchDecimation
        get() = TouchDecimation.parse(sp.getString("touchDecimation", TouchDecimation.DEFAULT.name))

    /** Frame rate (name FpsSetting, default Auto). Read once per connection. */
    val fpsSetting: FpsSetting
        get() = FpsSetting.parse(sp.getString("fpsSetting", FpsSetting.DEFAULT.name))

    /** Which car the person has, for each head unit. Earlier versions stored one name under "carPreset". */
    var cars: CarChoices
        get() = CarChoices.parse(sp.getString("carPreset", null), sp.getString("carByHeadUnit", null))
        set(value) { sp.edit().putString("carPreset", value.next.stored).putString("carByHeadUnit", value.storedByChannel).apply() }

    /** The step of [CarVolume]. */
    var carVolume: Int
        get() = sp.getInt("carVolume", CarVolume.MAX)
        set(value) { sp.edit().putInt("carVolume", value).apply() }

    /** Whether the head unit is told about the calls of the phone. Read at every call. */
    var callsToCar: CallsToCar
        get() = CallsToCar.entries.firstOrNull { it.name == sp.getString("callsToCar", null) } ?: CallsToCar.AUTOMATIC
        set(value) { sp.edit().putString("callsToCar", value.name).apply() }

    /** The last head unit, in one write: the time never stands next to the channel of another car. */
    var lastHeadUnit: HeadUnitId?
        get() = sp.getLong("lastHuAt", 0L).takeIf { it > 0 }?.let {
            HeadUnitId(sp.getString("lastHuChannel", null), it)
        }
        set(value) {
            sp.edit().putString("lastHuChannel", value?.channel).putLong("lastHuAt", value?.atMs ?: 0L).apply()
        }

    /** What each head unit said about its screen. The name keeps it out of the log, like the other values of a head unit. */
    var screens: HeadUnitScreens
        get() = HeadUnitScreens.parse(sp.getString("lastHuScreens", null))
        set(value) { sp.edit().putString("lastHuScreens", value.stored).apply() }

    /** Everything but the car: which one it is, what its head unit said, and the own values of the equalizer. */
    internal fun restoreDefaults() {
        sp.edit().apply { sp.all.keys.filterNot { it.startsWith("car") || it.startsWith("lastHu") || it.startsWith("eqCustom") }.forEach(::remove) }.apply()
        EqLive.settings = eq
        carVolume = CarVolume.MAX
    }

    /** Track, cover and progress from AA -> MEDIA_INFO / MEDIA_PROGRESS_BAR. Read on connection. */
    val metaMusic: Boolean
        get() = sp.getBoolean("metaMusic", true)

    /** Turn hints from AA -> NAVI_NEXT_TURN_INFO (if the HU subscribed). Read on connection. */
    var metaNavi: Boolean
        get() = sp.getBoolean("metaNavi", true)
        set(v) = sp.edit().putBoolean("metaNavi", v).apply()

    /** Experimental next-street text; arrows and distances are controlled separately by metaNavi. */
    var metaNaviStreetNames: Boolean
        get() = sp.getBoolean("metaNaviStreetNames", false)
        set(v) = sp.edit().putBoolean("metaNaviStreetNames", v).apply()

    fun observeNavigationStreetNames(changed: (Boolean) -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "metaNaviStreetNames" || key == null) changed(metaNaviStreetNames)
        }
        sp.registerOnSharedPreferenceChangeListener(listener)
        changed(metaNaviStreetNames)
        return { sp.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** Retain the listener until unsubscribe. */
    fun observeNavigationHints(changed: (Boolean) -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "metaNavi" || key == null) changed(metaNavi)
        }
        sp.registerOnSharedPreferenceChangeListener(listener)
        changed(metaNavi)
        return { sp.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** Field 6 of NAVI_NEXT_TURN_INFO: bytes icon (as in 8.6.7). */
    val naviIcon: Boolean
        get() = sp.getBoolean("naviIcon", true)

    /** Field 6 of NAVI_NEXT_TURN_INFO: int32 time (as in apollo-DuerOS). */
    val naviTime: Boolean
        get() = sp.getBoolean("naviTime", true)

    val naviField6: NaviField6 get() = NaviField6.of(naviIcon, naviTime)

    /** MEDIA_PROGRESS_BAR in seconds instead of ms (if the HU shows progress 1000 times too large). */
    val progressSeconds: Boolean
        get() = sp.getBoolean("progressSeconds", false)

    /** Equalizer preset (EqPreset.key); bands and preamp are stored separately, the preset is only a label. */
    var eqPreset: EqPreset
        get() = EqPreset.parse(sp.getString("eqPreset", EqPreset.FLAT.key))
        set(v) = sp.edit().putString("eqPreset", v.key).apply()

    /** Bands (CSV, dB) and preamp; writing applies to the bridge immediately via EqLive. */
    var eq: EqSettings
        get() = EqSettings(EqSettings.parseBands(sp.getString("eqBands", null)), sp.getInt("eqPreamp", 0)).normalized()
        set(v) {
            val n = v.normalized()
            sp.edit().putString("eqBands", n.bandsCsv()).putInt("eqPreamp", n.preamp).apply()
            EqLive.settings = n
        }

    /** The last "Custom" values: returning to it after trying presets. */
    var eqCustom: EqSettings
        get() = EqSettings(EqSettings.parseBands(sp.getString("eqCustomBands", null)), sp.getInt("eqCustomPreamp", 0)).normalized()
        set(v) {
            val n = v.normalized()
            sp.edit().putString("eqCustomBands", n.bandsCsv()).putInt("eqCustomPreamp", n.preamp).apply()
        }
}
