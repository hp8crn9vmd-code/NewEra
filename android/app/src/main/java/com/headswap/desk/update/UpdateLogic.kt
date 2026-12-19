package com.headswap.desk.update

import org.json.JSONArray

/** Only published NewEra releases that actually contain the NewEra APK can be offered. */
object UpdateLogic {
    /** App updates come only from NewEra's own releases, signed with the NewEra key. */
    const val REPO = "hp8crn9vmd-code/NewEra"
    /**
     * DriveDeck component downloads also come from NewEra's releases: the companion only talks to a
     * host with the same signature, so it is rebuilt and signed with the NewEra key for each release.
     */
    const val COMPONENT_REPO = REPO
    const val API_RELEASES = "https://api.github.com/repos/$REPO/releases"
    const val CHECK_INTERVAL_MS = 6 * 3600_000L
    const val RETRY_MS = 3600_000L

    private val tagPattern = Regex("""v(\d+\.\d+\.\d+)""")

    class Release private constructor(val tag: String, val version: String, val apkName: String) {
        internal val canonical get() = apkName == assetName(version)
        val apkUrl get() = "https://github.com/$REPO/releases/download/$tag/$apkName"

        companion object {
            fun fromTag(tag: String?, apkName: String? = null): Release? {
                val v = tagPattern.matchEntire(tag ?: return null)?.groupValues?.get(1) ?: return null
                if (parseVersion(v) == null) return null
                // Old installations may have stored only the tag; NewEra publishes one asset name per release.
                val name = apkName ?: assetName(v)
                return if (name == assetName(v)) Release(tag, v, name) else null
            }
        }
    }

    /** The APK file name the release workflow uploads for a version, e.g. NewEra-0.0.1.apk. */
    fun assetName(version: String) = "NewEra-$version.apk"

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

    /** Include published prereleases. A lone DriveDeck, upstream HeadSwap, or renamed APK is not an update. */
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
                val rel = Release.fromTag(tag, asset.optString("name")) ?: continue
                if (asset.optString("browser_download_url") != rel.apkUrl) continue
                if (best == null || isNewer(rel.version, best.version) ||
                    (rel.tag == best.tag && rel.canonical && !best.canonical)) best = rel
            }
        }
        return best
    }

    fun shouldCheck(enabled: Boolean, lastCheckMs: Long, nowMs: Long): Boolean =
        enabled && (nowMs - lastCheckMs >= CHECK_INTERVAL_MS || nowMs < lastCheckMs)
}
