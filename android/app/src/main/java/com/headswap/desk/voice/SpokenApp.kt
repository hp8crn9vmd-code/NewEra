package com.headswap.desk.voice

import com.headswap.desk.desktop.DesktopAppCatalog

/** Finds the app that the driver named. */
internal object SpokenApp {
    class Name<T>(val app: T, names: Collection<String>) {
        internal val names = names.map(::plain).filter { it.isNotEmpty() }.distinct()
        internal val sounds by lazy { this.names.map(SpokenSound::of) }
    }

    private val verbs = ("open launch start run go to show play " +
        "افتح افتحلي افتحي فتح شغل اذهب الي ابدا открой открыть запусти offne starte ouvre ouvrir lance abre abrir apri ac").split(' ')
        .mapTo(HashSet(), FieldWords::plain)
    /** Words that open an app and nothing else. "Play" and "go to" also begin what an open app is asked for. */
    private val opens = "open launch افتح افتحلي افتحي فتح открой открыть запусти offne ouvre ouvrir abre abrir apri ac".split(' ')
        .mapTo(HashSet(), FieldWords::plain)
    /** "افتح لي يوتيوب", "اذهب على الخرائط" */
    private val links = setOf("لي", "لنا", "علي", "me", "up")
    private val fillers = setOf("the", "app", "application", "please", "تطبيق", "برنامج", "приложение")

    /** Only the letters and digits count, each in its simplest form, with one space between words. */
    fun plain(text: String) = FieldWords.plain(text).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString(" ")

    /** "Open" and nothing but the name of an app. "Open now restaurants" is for the app on the screen. */
    fun <T> command(words: String, apps: List<Name<T>>): T? {
        val spoken = plain(words).split(' ')
        if (spoken.first() !in verbs) return null
        val rest = spoken.drop(1).dropWhile { it in verbs || it in fillers || it in links }.filterNot { it in fillers }
        val named = rest.joinToString("")
        if (named.isEmpty() || apps.any { app -> app.names.any { it.replace(" ", "") == spoken.joinToString("") } }) return null
        return apps.filter { app -> app.names.any { it.replace(" ", "") == named } }.singleOrNull()?.app
            ?: if (spoken.first() in opens) sounds(rest.joinToString(" "), apps, part = true) else null
    }

    /**
     * The one app whose name sounds like these words, in any script, and with [part] also the one that begins like them. Of
     * two that are as near as each other none is meant.
     */
    private fun <T> sounds(words: String, apps: List<Name<T>>, part: Boolean): T? {
        val spoken = SpokenSound.of(words)
        if (spoken.short) return null
        fun near(match: (SpokenSound.Name) -> Boolean) = apps.mapNotNull { app ->
            app.sounds.filter(match).minByOrNull { SpokenSound.distance(spoken, it) }?.let { Triple(app.app, it, SpokenSound.distance(spoken, it)) }
        }.sortedBy { it.third }
        // With two sounds alone many words are alike, so their vowels have to be as well.
        val same = near { SpokenSound.same(it, spoken) && (spoken.long || SpokenSound.distance(spoken, it) <= 2) }
        if (same.isNotEmpty()) return same.first().first.takeIf { same.size == 1 || same[0].third < same[1].third }
        // "واتس" is WhatsApp, also beside WhatsApp Business. "Google" alone is the beginning of several.
        val begun = if (part) near { SpokenSound.begins(it, spoken) } else emptyList()
        return begun.firstOrNull()?.takeIf { first -> begun.drop(1).all { SpokenSound.begins(it.second, first.second) } }?.first
    }

    /** The app with exactly this name. */
    fun <T> named(words: String, apps: List<Name<T>>): T? {
        val name = plain(words).split(' ').filterNot { it in fillers }.joinToString("")
        return if (name.isEmpty()) null else apps.filter { app -> app.names.any { it.replace(" ", "") == name } }.singleOrNull()?.app ?: sounds(words, apps, part = false)
    }

    /** Only one clear answer opens an app. null means the words are something to search for. */
    fun <T> find(words: String, apps: List<Name<T>>): T? {
        val spoken = plain(words).split(' ')
        val asked = spoken.firstOrNull() in verbs
        val named = spoken.dropWhile { it in verbs || it in fillers || asked && it in links }.filterNot { it in fillers }.joinToString(" ")
        if (named.isEmpty()) return null
        fun one(match: (String) -> Boolean) = apps.filter { it.names.any(match) }.singleOrNull()?.app
        // Speech recognition writes "you tube" and "what's app" in its own way.
        fun close(text: String) = text.replace(" ", "")
        // First the words as they are: Play Store begins with a verb.
        for (text in listOf(spoken.joinToString(" "), named)) {
            apps.firstOrNull { app -> app.names.any { it == text } }?.let { return it.app }
            apps.firstOrNull { app -> app.names.any { close(it) == close(text) } }?.let { return it.app }
        }
        // "Maps" is Google Maps when nothing else has the word. A longer sentence is a search unless it asks to open.
        val alone = named.count { it == ' ' } == 0
        if (named.length < 3 || !asked && !alone) return if (named.length < 3) null else sounds(named, apps, part = false)
        return one { " $it ".contains(" $named ") } ?: sounds(named, apps, part = true) ?: if (asked) one { " $named ".contains(" $it ") } else null
    }

    /**
     * What people say for the app of a purpose, whatever it is called: "open the maps", "افتح الخرائط". The pinned app of that
     * purpose comes first, as it is the one that the driver uses.
     */
    fun <T> purposes(apps: List<T>, pinned: List<T>, role: (T) -> DesktopAppCatalog.Role?): Map<T, List<String>> =
        WORDS.mapNotNull { (purpose, words) -> (pinned + apps).firstOrNull { role(it) == purpose }?.let { it to words } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.flatten() }

    private val WORDS = mapOf(
        DesktopAppCatalog.Role.NAVIGATION to listOf("maps", "map", "navigation", "الخرائط", "خرائط", "الخريطة", "الخارطة", "الملاحة"),
        DesktopAppCatalog.Role.PHONE to listOf("phone", "telephone", "dialer", "الهاتف", "هاتف", "التلفون", "تلفون", "التليفون", "الجوال", "الاتصال", "الاتصالات"),
        DesktopAppCatalog.Role.MUSIC to listOf("music", "الموسيقى", "موسيقى", "الاغاني"),
        DesktopAppCatalog.Role.MESSAGES to listOf("messages", "الرسائل", "رسائل"))
}
