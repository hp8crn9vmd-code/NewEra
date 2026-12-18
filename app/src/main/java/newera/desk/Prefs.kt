package newera.desk

import android.content.Context

enum class Profile { DESKTOP, MIRROR }
enum class Link { AUTO, USB, WIFI }

/** User settings. New installs start with the desktop profile at 128 DPI and an 8 Mbit/s ceiling. */
class Prefs(context: Context) {
    private val store = context.getSharedPreferences("newera", Context.MODE_PRIVATE)

    var profile: Profile
        get() = enumOr(store.getString(PROFILE, null), Profile.DESKTOP)
        set(value) = store.edit().putString(PROFILE, value.name).apply()
    var link: Link
        get() = enumOr(store.getString(LINK, null), Link.AUTO)
        set(value) = store.edit().putString(LINK, value.name).apply()
    var dpi: Int
        get() = store.getInt(DPI, 128)
        set(value) = store.edit().putInt(DPI, value.coerceIn(80, 320)).apply()
    var maxBitrate: Int
        get() = store.getInt(BITRATE, 8_000_000)
        set(value) = store.edit().putInt(BITRATE, value.coerceIn(1_000_000, 20_000_000)).apply()

    /** Desktop profile: send the phone's media sound to the car (asks for capture consent on each connect). */
    var desktopSound: Boolean
        get() = store.getBoolean(SOUND, true)
        set(value) = store.edit().putBoolean(SOUND, value).apply()

    /** Components pinned to the desktop sidebar, in order. */
    var pinned: List<String>
        get() = store.getString(PINNED, null)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
        set(value) = store.edit().putString(PINNED, value.distinct().joinToString("\n")).apply()

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback

    private companion object {
        const val PROFILE = "profile"
        const val LINK = "link"
        const val DPI = "dpi"
        const val BITRATE = "max_bitrate"
        const val PINNED = "pinned"
        const val SOUND = "desktop_sound"
    }
}
