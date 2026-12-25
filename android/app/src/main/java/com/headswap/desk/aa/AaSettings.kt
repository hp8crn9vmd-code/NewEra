package com.headswap.desk.aa

import android.content.Context
import android.content.SharedPreferences
import com.headswap.desk.AppLog
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong

/** AA mode settings (a separate prefs file). */
class AaPrefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("aa", Context.MODE_PRIVATE)

    /** jvc (default, accepted by a live AA 17.7) or hur. */
    var certSet: String
        get() = sp.getString("certSet", "jvc") ?: "jvc"
        set(v) = sp.edit().putString("certSet", v).apply()

    /** AA audio -> CarLife over USB; on by default. */
    var usbAudio: Boolean
        get() = sp.getBoolean("usbAudio", true)
        set(v) = sp.edit().putBoolean("usbAudio", v).apply()

    /** Music sample rate in CarLife (name MusicRate, default Auto). The bridge reads it on every MEDIA INIT. */
    var musicRate: MusicRate
        get() = MusicRate.parse(sp.getString("musicRate", MusicRate.DEFAULT.name))
        set(v) = sp.edit().putString("musicRate", v.name).apply()

    /**
     * Music packet size in CarLife (name MediaChunk, default Auto; experiment, not part of car presets). The bridge
     * reads it on every buffer.
     */
    var mediaChunk: MediaChunk
        get() = MediaChunk.parse(sp.getString("mediaChunk", MediaChunk.DEFAULT.name))
        set(v) = sp.edit().putString("mediaChunk", v.name).apply()

    /**
     * Speech packet size in CarLife (name VoiceChunk, default Auto; experiment, not part of car presets). The bridge
     * reads it on every packet.
     */
    var voiceChunk: VoiceChunk
        get() = VoiceChunk.parse(sp.getString("voiceChunk", VoiceChunk.DEFAULT.name))
        set(v) = sp.edit().putString("voiceChunk", v.name).apply()

    /**
     * Silence pre-roll before a TTS prompt (name TtsPreroll, default Auto; experiment, not part of car presets). The
     * bridge reads it on every TTS INIT.
     */
    var ttsPreroll: TtsPreroll
        get() = TtsPreroll.parse(sp.getString("ttsPreroll", TtsPreroll.DEFAULT.name))
        set(v) = sp.edit().putString("ttsPreroll", v.name).apply()

    /**
     * Touch MOVE decimation (name TouchDecimation, default Off; experiment, not part of car presets). The bridge reads
     * it on every event.
     */
    var touchDecimation: TouchDecimation
        get() = TouchDecimation.parse(sp.getString("touchDecimation", TouchDecimation.DEFAULT.name))
        set(v) = sp.edit().putString("touchDecimation", v.name).apply()

    /** Bridge video: transcoding (default) or passthrough of the AA H.264 as is. */
    var transcode: Boolean
        get() = sp.getBoolean("transcode", true)
        set(v) = sp.edit().putBoolean("transcode", v).apply()

    /** Video resolution (name VideoMode, default 1280×720). Read once per connection. */
    var videoMode: VideoMode
        get() = VideoMode.parse(sp.getString("videoMode", VideoMode.DEFAULT.name))
        set(v) = sp.edit().putString("videoMode", v.name).apply()

    /**
     * Custom resolution (developer section): instead of [videoMode], only with transcoding. Read once per connection.
     */
    var customRes: Boolean
        get() = sp.getBoolean("customRes", false)
        set(v) = sp.edit().putBoolean("customRes", v).apply()

    var customW: Int
        get() = sp.getInt("customW", DEFAULT_CUSTOM_W)
        set(v) = sp.edit().putInt("customW", v).apply()

    var customH: Int
        get() = sp.getInt("customH", DEFAULT_CUSTOM_H)
        set(v) = sp.edit().putInt("customH", v).apply()

    /** The size the HU asked for in VIDEO_ENCODER_INIT in the last session; 0 = none yet. */
    var lastHuW: Int
        get() = sp.getInt("lastHuW", 0)
        set(v) = sp.edit().putInt("lastHuW", v).apply()

    var lastHuH: Int
        get() = sp.getInt("lastHuH", 0)
        set(v) = sp.edit().putInt("lastHuH", v).apply()

    /** Save the size requested by the HU (zeros and garbage are not written). */
    fun saveHuSize(w: Int, h: Int) {
        if (w > 0 && h > 0) sp.edit().putInt("lastHuW", w).putInt("lastHuH", h).apply()
    }

    /**
     * Resulting video geometry: the custom resolution (if enabled and valid) or [videoMode]. Transcoding is accounted
     * for via effective().
     */
    val videoGeometry: VideoGeometry
        get() = CustomVideoMode.resolve(customRes, customW, customH, videoMode)

    /** Manual DPI of the AA interface (AaDensity), 0 = auto (the density of the mode). Read once per connection. */
    var aaDensity: Int
        get() = AaDensity.parse(sp.getInt("aaDensity", AaDensity.AUTO))
        set(v) = sp.edit().putInt("aaDensity", AaDensity.parse(v)).apply()

    /** Frame rate (name FpsSetting, default Auto). Read once per connection. */
    var fpsSetting: FpsSetting
        get() = FpsSetting.parse(sp.getString("fpsSetting", FpsSetting.DEFAULT.name))
        set(v) = sp.edit().putString("fpsSetting", v.name).apply()

    /** Car make for the SDR instead of "Google" (CAR_MAKES); null = default. Read on connection. */
    var carMake: String?
        get() = sp.getString("carMake", null)?.takeIf { it in CAR_MAKES }
        set(v) = sp.edit().apply { if (v == null) remove("carMake") else putString("carMake", v) }.apply()

    /**
     * The car from the "My car" section (name CarPreset); null = not chosen. The choice itself is only a label,
     * [applyCar] writes the settings.
     */
    var carPreset: CarPreset?
        get() = CarPreset.parse(sp.getString("carPreset", null))
        set(v) = sp.edit().apply { if (v == null) remove("carPreset") else putString("carPreset", v.name) }.apply()

    /** Current values of the settings that the car choice sets. */
    val carSettings: CarSettings
        get() = CarSettings(transcode, videoMode, aaDensity, fpsSetting, musicRate)

    /** Choose a car and write its recommended settings. */
    fun applyCar(p: CarPreset) {
        val s = p.settings
        sp.edit()
            .putString("carPreset", p.name)
            .putBoolean("transcode", s.transcode)
            .putString("videoMode", s.videoMode.name)
            .putInt("aaDensity", s.aaDensity)
            .putString("fpsSetting", s.fps.name)
            .putString("musicRate", s.musicRate.name)
            .apply()
    }

    /** Audio source for the AA microphone: car / phone / auto (HU, phone after 2 s of silence). */
    var micMode: MicMode
        get() = MicMode.parse(sp.getString("micMode", MicMode.AUTO.key))
        set(v) = sp.edit().putString("micMode", v.key).apply()

    /** Send MODULE_STATUS VR=1/0 together with the HU recording request (like Baidu). */
    var micVrStatus: Boolean
        get() = sp.getBoolean("micVrStatus", true)
        set(v) = sp.edit().putBoolean("micVrStatus", v).apply()

    /**
     * Tell the HU about calls (TelephonyManager -> MODULE_STATUS PHONE + TELE_STATE); off by default. Read on
     * connection.
     */
    var callsToHu: Boolean
        get() = sp.getBoolean("callsToHu", false)
        set(v) = sp.edit().putBoolean("callsToHu", v).apply()

    /** Track, cover and progress from AA -> MEDIA_INFO / MEDIA_PROGRESS_BAR. Read on connection. */
    var metaMusic: Boolean
        get() = sp.getBoolean("metaMusic", true)
        set(v) = sp.edit().putBoolean("metaMusic", v).apply()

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

    /** Observe the same preference as the developer screen; retain the listener until unsubscribe. */
    fun observeNavigationHints(changed: (Boolean) -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "metaNavi" || key == null) changed(metaNavi)
        }
        sp.registerOnSharedPreferenceChangeListener(listener)
        changed(metaNavi)
        return { sp.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** Field 6 of NAVI_NEXT_TURN_INFO: bytes icon (as in 8.6.7). */
    var naviIcon: Boolean
        get() = sp.getBoolean("naviIcon", true)
        set(v) = sp.edit().putBoolean("naviIcon", v).apply()

    /** Field 6 of NAVI_NEXT_TURN_INFO: int32 time (as in apollo-DuerOS). */
    var naviTime: Boolean
        get() = sp.getBoolean("naviTime", true)
        set(v) = sp.edit().putBoolean("naviTime", v).apply()

    val naviField6: NaviField6 get() = NaviField6.of(naviIcon, naviTime)

    /** MEDIA_PROGRESS_BAR in seconds instead of ms (if the HU shows progress 1000 times too large). */
    var progressSeconds: Boolean
        get() = sp.getBoolean("progressSeconds", false)
        set(v) = sp.edit().putBoolean("progressSeconds", v).apply()

    /**
     * A real AA session was established at least once: the user's head unit server has worked (to say "The head unit
     * server is not responding" instead of "Start the head unit server").
     */
    var serverWorked: Boolean
        get() = sp.getBoolean("serverWorked", false)
        set(v) = sp.edit().putBoolean("serverWorked", v).apply()

    /** The warning about video while driving in the "Apps for the head unit" section has already been shown (once). */
    var appsWarningShown: Boolean
        get() = sp.getBoolean("appsWarningShown", false)
        set(v) = sp.edit().putBoolean("appsWarningShown", v).apply()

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

    companion object {
        const val DEFAULT_CUSTOM_W = 1920
        const val DEFAULT_CUSTOM_H = 720
    }
}

/** Makes for the "Car make" setting (canonical English spellings). */
val CAR_MAKES = listOf(
    "Honda", "Mazda", "Toyota", "Nissan", "Hyundai", "Kia", "Volkswagen", "Skoda", "Ford",
    "Chevrolet", "Mitsubishi", "Subaru", "Lexus", "Changan", "Haval", "Chery", "Geely",
)

/** AA mode state for the screen; written by the service, read by the activity (one process). */
object AaState {
    @Volatile var status: String = "not running"
    @Volatile var running: Boolean = false
    @Volatile var cert: String = "-"
    val frames = AtomicLong(0)
    @Volatile var bytes: Long = 0
    @Volatile var codecConfigs: Long = 0
    @Volatile var selftest: String = "-"
    @Volatile var bridgeSent: Long = 0
    @Volatile var bridgeDropped: Long = 0
    @Volatile var audioBytes: Long = 0

    /** A settings error that keeps the bridge from starting (e.g. no head unit certificate); null = all fine. */
    @Volatile var setupError: String? = null

    /**
     * Refusals of the head unit server on the bridge's real connections: the source of the "The head unit server is not
     * responding" state on the home screen.
     */
    val serverFailures = ServerFailures()

    fun reset() {
        frames.set(0)
        bytes = 0
        codecConfigs = 0
        bridgeSent = 0
        bridgeDropped = 0
        audioBytes = 0
    }

    fun summary(): String =
        "AA: $status\nAA cert: $cert  selftest: $selftest\nAA frames: ${frames.get()} (config $codecConfigs, ${bytes / 1024} KiB)\nBRIDGE: sent to CarLife $bridgeSent, dropped $bridgeDropped, audio ${audioBytes / 1024} KiB"
}

/** No head unit certificate set was found in assets. */
class AaCertsMissingException(message: String) : Exception(message)

/** Loading certificates from assets with a fallback to the second set and a prominent log line about the fallback. */
object AaCreds {
    const val MISSING_TEXT = "No head unit certificate: put cert.pem and key.pem in app/src/main/assets/aa/jvc/ (see README)"

    /** @throws AaCertsMissingException if the certificate files are missing from every set */
    fun load(ctx: Context, preferred: String): AapCerts.Loaded {
        val opener: (String) -> InputStream = { ctx.assets.open(it) }
        val loaded = try {
            AapCerts.loadWithFallback(opener, preferred)
        } catch (e: FileNotFoundException) {
            AppLog.i("AA !!!!!! $MISSING_TEXT", true)
            throw AaCertsMissingException(MISSING_TEXT)
        }
        if (loaded.error != null) {
            AppLog.i("AA !!!!!! ${loaded.error}", true)
            AppLog.i("AA !!!!!! FELL BACK TO CERTIFICATE '${loaded.creds.certSet}' (requested '$preferred') !!!!!!", true)
        } else {
            AppLog.i("AA certificate '${loaded.creds.certSet}' loaded: ${loaded.creds.chain[0].subjectX500Principal}", true)
        }
        return loaded
    }

    /**
     * notBefore/notAfter separately: the JVC one uses UTCTime with a zone, which is not parsed everywhere. For the log
     * only.
     */
    fun describeValidity(creds: AapCredentials): String = try {
        val c = creds.chain[0]
        "notBefore=${c.notBefore} notAfter=${c.notAfter}"
    } catch (e: Throwable) {
        "notBefore/notAfter unreadable: ${e.javaClass.simpleName}: ${e.message}"
    }

    /** Offline self-check: an in-memory TLS handshake with both sets, the result goes to the log. */
    fun selfTest(ctx: Context) {
        val opener: (String) -> InputStream = { ctx.assets.open(it) }
        val parts = ArrayList<String>()
        for (set in AapCerts.SETS) {
            try {
                AppLog.i("AA selftest [$set]: ${describeValidity(AapCerts.load(opener, set))}", true)
            } catch (e: Throwable) {
                AppLog.i("AA selftest [$set]: the certificate/key did not load: ${e.javaClass.simpleName}: ${e.message}", true)
            }
            val r = AapTlsSelfTest.run(opener, set)
            AppLog.i("AA selftest [$set]: TLS in-memory ${if (r.ok) "OK" else "FAIL"} ${r.detail}", true)
            parts.add("$set=${if (r.ok) "OK" else "FAIL"}")
        }
        AaState.selftest = parts.joinToString(" ")
    }
}
