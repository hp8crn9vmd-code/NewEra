package com.headswap.desk.voice

/** Finds the app that the driver named. */
internal object SpokenApp {
    class Name<T>(val app: T, names: Collection<String>) {
        internal val names = names.map(::plain).filter { it.isNotEmpty() }.distinct()
    }

    private val verbs = ("open launch start run go to show play " +
        "افتح شغل اذهب الي ابدا открой открыть запусти offne starte ouvre ouvrir lance abre abrir apri ac").split(' ')
        .mapTo(HashSet(), FieldWords::plain)
    private val fillers = setOf("the", "app", "application", "please", "تطبيق", "برنامج", "приложение")

    /** Only the letters and digits count, each in its simplest form, with one space between words. */
    fun plain(text: String) = FieldWords.plain(text).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString(" ")

    /** "Open" and nothing but the name of an app. "Open now restaurants" is for the app on the screen. */
    fun <T> command(words: String, apps: List<Name<T>>): T? {
        val spoken = plain(words).split(' ')
        if (spoken.first() !in verbs) return null
        val named = spoken.dropWhile { it in verbs || it in fillers }.filterNot { it in fillers }.joinToString("")
        if (named.isEmpty() || apps.any { app -> app.names.any { it.replace(" ", "") == spoken.joinToString("") } }) return null
        return apps.filter { app -> app.names.any { it.replace(" ", "") == named } }.singleOrNull()?.app
    }

    /** The app with exactly this name. */
    fun <T> named(words: String, apps: List<Name<T>>): T? {
        val name = plain(words).split(' ').filterNot { it in fillers }.joinToString("")
        return if (name.isEmpty()) null else apps.filter { app -> app.names.any { it.replace(" ", "") == name } }.singleOrNull()?.app
    }

    /** Only one clear answer opens an app. null means the words are something to search for. */
    fun <T> find(words: String, apps: List<Name<T>>): T? {
        val spoken = plain(words).split(' ')
        val named = spoken.dropWhile { it in verbs || it in fillers }.filterNot { it in fillers }.joinToString(" ")
        val asked = spoken.firstOrNull() in verbs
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
        if (named.length < 3 || !asked && named.count { it == ' ' } > 0) return null
        return one { " $it ".contains(" $named ") } ?: if (asked) one { " $named ".contains(" $it ") } else null
    }
}
