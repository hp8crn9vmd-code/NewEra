package com.headswap.desk.update

import com.headswap.desk.BuildConfig
import org.json.JSONArray

/** Only published NewEra releases that actually contain the NewEra APK can be offered. */
object UpdateLogic {
    /** App updates come only from NewEra's own releases, signed with the NewEra key. */
    const val REPO = "hp8crn9vmd-code/NewEra"
    const val API_RELEASES = "https://api.github.com/repos/$REPO/releases"
    const val CHECK_INTERVAL_MS = 6 * 3600_000L
    const val RETRY_MS = 3600_000L
    /** Without internet nothing was asked: the next look at the home page may find a network. */
    const val RETRY_OFFLINE_MS = 60_000L
    private const val MAX_NOTES = 16_000

    private val tagPattern = Regex("""v(\d+\.\d+\.\d+)""")

    /** One change of a release: a short name, if it has one, and what it means. */
    data class Note(val title: String, val text: String)

    /** [notes]: the description of the release as published. [bytes]: 0 if unknown. */
    class Release private constructor(val tag: String, val version: String, val apkName: String, val notes: String, val bytes: Long) {
        internal val canonical get() = apkName == assetName(version)
        val apkUrl get() = "https://github.com/$REPO/releases/download/$tag/$apkName"

        companion object {
            fun fromTag(tag: String?, apkName: String? = null, notes: String = "", bytes: Long = 0): Release? {
                val v = tagPattern.matchEntire(tag ?: return null)?.groupValues?.get(1) ?: return null
                if (parseVersion(v) == null) return null
                // Backfill the package-specific filename if only the tag was saved.
                val name = apkName ?: assetName(v)
                return if (name == assetName(v)) Release(tag, v, name, notes.take(MAX_NOTES), bytes.coerceAtLeast(0)) else null
            }
        }
    }

    /** The release filename identifies the Android package that can install the APK as an update. */
    fun assetName(version: String) = "NewEra-$version-${BuildConfig.APPLICATION_ID}.apk"

    fun parseVersion(s: String): List<Int>? {
        val m = Regex("""^[vV]?(\d+(?:\.\d+)*)""").find(s.trim()) ?: return null
        return m.groupValues[1].split('.').map { it.toIntOrNull() ?: return null }
    }

    /** Numeric comparison; 0.2.13-desktop-experimental is the installed version of release v0.2.13. */
    fun isNewer(remote: String, local: String): Boolean {
        val r = parseVersion(remote) ?: return false
        val l = parseVersion(local) ?: return false
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    /** The release a page of github.com belongs to: https://github.com/hp8crn9vmd-code/NewEra/releases/tag/v0.0.50. */
    fun releaseAt(address: String?): Release? {
        val start = "https://github.com/$REPO/releases/tag/"
        return if (address?.startsWith(start) == true) Release.fromTag(address.removePrefix(start)) else null
    }

    /** Include published prereleases. Upstream HeadSwap or a renamed APK is not an update. */
    fun newestInPage(page: JSONArray, previous: Release? = null): Release? {
        var best = previous
        for (i in 0 until page.length()) {
            val item = page.optJSONObject(i) ?: continue
            if (item.optBoolean("draft")) continue
            val tag = item.optString("tag_name")
            val assets = item.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val asset = assets.optJSONObject(j) ?: continue
                if (asset.optString("state") != "uploaded") continue
                val rel = Release.fromTag(tag, asset.optString("name"), if (item.isNull("body")) "" else item.optString("body"),
                    asset.optLong("size")) ?: continue
                if (asset.optString("browser_download_url") != rel.apkUrl) continue
                if (best == null || isNewer(rel.version, best.version) ||
                    (rel.tag == best.tag && rel.canonical && !best.canonical)) best = rel
            }
        }
        return best
    }

    /** The description of the installed version, if this page has it. */
    fun notesOf(page: JSONArray, version: String): String? = (0 until page.length()).firstNotNullOfOrNull { i ->
        page.optJSONObject(i)?.takeIf { it.optString("tag_name") == "v$version" && !it.isNull("body") }?.optString("body")?.take(MAX_NOTES)
    }

    /** The list items of a release description, without its marks for GitHub: "- **Name:** text". */
    fun whatsNew(notes: String): List<Note> {
        val items = ArrayList<StringBuilder>()
        for (raw in notes.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("- ") || line.startsWith("* ") -> items += StringBuilder(line.drop(2))
                line.isEmpty() || line.startsWith("#") -> Unit
                raw.startsWith(" ") && items.isNotEmpty() -> items.last().append(' ').append(line)
            }
        }
        return items.map { item ->
            val named = Regex("""^\*\*(.+?)\*\*\s*(.*)$""").matchEntire(item)
            if (named == null) Note("", unmarked(item.toString()))
            else Note(unmarked(named.groupValues[1]).trimEnd(':', '.'), unmarked(named.groupValues[2]).replaceFirstChar { it.uppercase() })
        }.filter { it.title.isNotEmpty() || it.text.isNotEmpty() }
    }

    private fun unmarked(text: String): String = text.replace(Regex("""\[([^\]]+)]\([^)]*\)"""), "$1").replace("**", "").replace("`", "").trim()

    /** When something happened, in words. */
    fun ago(then: Long, now: Long): String {
        val minutes = (now - then) / 60_000
        fun some(count: Long, unit: String) = "$count $unit${if (count == 1L) "" else "s"} ago"
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> some(minutes, "minute")
            minutes < 24 * 60 -> some(minutes / 60, "hour")
            else -> some(minutes / (24 * 60), "day")
        }
    }

    fun megabytes(bytes: Long): String = "${(bytes + 512 * 1024) / (1024 * 1024)} MB"

    fun shouldCheck(enabled: Boolean, lastCheckMs: Long, nowMs: Long): Boolean =
        enabled && (nowMs - lastCheckMs >= CHECK_INTERVAL_MS || nowMs < lastCheckMs)
}
