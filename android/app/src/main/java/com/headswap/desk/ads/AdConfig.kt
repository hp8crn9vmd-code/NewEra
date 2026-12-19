package com.headswap.desk.ads

import org.json.JSONObject

/** Ad placements on the phone's home screen. Nothing here is ever drawn on the head unit. */
enum class AdSlot(val key: String) {
    /** The larger card at the end of the home page, after the quick actions. A direct sponsor takes it first. */
    HERO("hero"),

    /** A slim banner under the connection card, below the Connect button. */
    BOTTOM("bottom"),

    /** Full screen, once, right after the user turns on "Connect automatically". */
    FULLSCREEN("fullscreen"),
}

/** What a slot shows: a direct sponsor card, or a web ad tag loaded in a sandboxed WebView. */
sealed class AdUnit {
    abstract val id: String

    data class Sponsor(
        override val id: String,
        val title: Map<String, String>,
        val text: Map<String, String>,
        val cta: Map<String, String>,
        val url: String,
    ) : AdUnit()

    data class Web(override val id: String, val html: String, val heightDp: Int) : AdUnit()
}

/**
 * Remote ad settings (ads/config.json in the NewEra repository), so ads can be changed or switched off
 * without an app update. Unknown or malformed entries are skipped; a broken file means no ads.
 */
data class AdConfig(
    val enabled: Boolean,
    /** No ads at all during the first days after install. */
    val quietDays: Int,
    /** Only the hero slot until this many days after install; then both home slots. */
    val fullDays: Int,
    /** At most one full-screen ad per this many hours. */
    val fullscreenEveryHours: Int,
    val sponsors: List<Sponsored>,
    val web: Map<AdSlot, AdUnit.Web>,
    /** Page address the web tags run under; ad networks check it against the site registered with them. */
    val webBaseUrl: String = DEFAULT_BASE_URL,
) {
    data class Sponsored(val unit: AdUnit.Sponsor, val from: String, val to: String)

    /** The unit for [slot] on [today] (ISO date). The hero slot prefers a live sponsor over the web tag. */
    fun unitFor(slot: AdSlot, today: String): AdUnit? {
        if (slot == AdSlot.HERO) sponsors.firstOrNull { today >= it.from && today <= it.to }?.let { return it.unit }
        return web[slot]
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://hp8crn9vmd-code.github.io/NewEra/"
        private val DATE = Regex("""\d{4}-\d{2}-\d{2}""")

        fun parse(json: String): AdConfig? = runCatching {
            val o = JSONObject(json)
            val sponsors = ArrayList<Sponsored>()
            o.optJSONArray("sponsors")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i) ?: continue
                    val url = s.optString("url")
                    val from = s.optString("from")
                    val to = s.optString("to")
                    val title = texts(s.optJSONObject("title"))
                    if (!url.startsWith("https://") || !DATE.matches(from) || !DATE.matches(to) || title.isEmpty()) continue
                    sponsors += Sponsored(
                        AdUnit.Sponsor(s.optString("id", "sponsor-$i"), title, texts(s.optJSONObject("text")), texts(s.optJSONObject("cta")), url),
                        from, to,
                    )
                }
            }
            val web = HashMap<AdSlot, AdUnit.Web>()
            o.optJSONObject("web")?.let { w ->
                for (slot in AdSlot.entries) {
                    val u = w.optJSONObject(slot.key) ?: continue
                    val html = u.optString("html")
                    if (html.isBlank()) continue
                    val height = if (slot == AdSlot.FULLSCREEN) 0 else u.optInt("height", 100).coerceIn(50, 320)
                    web[slot] = AdUnit.Web(u.optString("id", "web-${slot.key}"), html, height)
                }
            }
            AdConfig(
                enabled = o.optBoolean("enabled", false),
                quietDays = o.optInt("quietDays", 7).coerceAtLeast(0),
                fullDays = o.optInt("fullDays", 14).coerceAtLeast(0),
                fullscreenEveryHours = o.optInt("fullscreenEveryHours", 24).coerceAtLeast(1),
                sponsors = sponsors,
                web = web,
                webBaseUrl = o.optString("webBaseUrl").takeIf { it.startsWith("https://") } ?: DEFAULT_BASE_URL,
            )
        }.getOrNull()

        private fun texts(o: JSONObject?): Map<String, String> {
            if (o == null) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (k in o.keys()) o.optString(k).takeIf { it.isNotBlank() }?.let { out[k] = it }
            return out
        }

        /** Text in the user's language, else English, else the first one given. */
        fun pick(texts: Map<String, String>, language: String): String? =
            texts[language] ?: texts["en"] ?: texts.values.firstOrNull()
    }
}
