package com.headswap.desk.voice

/** What the driver asks of NewEra itself. All other words belong to the app on the screen. */
internal sealed interface SpokenCommand<out T> {
    data class Open<T>(val app: T) : SpokenCommand<T>
    /** "Play Fairuz on YouTube": opens the app, then searches in it. */
    data class Search<T>(val app: T, val words: String) : SpokenCommand<T>
    /** "Take me to the airport": a search for the navigation app, whatever is open. */
    data class Route(val place: String) : SpokenCommand<Nothing>
    enum class Act : SpokenCommand<Nothing> { HOME, BACK, CLOSE, APPS, PLAY, PAUSE, NEXT, PREVIOUS }

    companion object {
        /** null: nothing that NewEra knows for sure. A sentence that only resembles a command is none. */
        fun <T> of(words: String, apps: List<SpokenApp.Name<T>>): SpokenCommand<T>? {
            val sentence = SpokenApp.plain(words)
            if (sentence.isEmpty()) return null
            acts[sentence]?.let { return it }
            SpokenApp.command(words, apps)?.let { return Open(it) }
            searchIn(words, apps)?.let { return it }
            return after(words, ROUTE)?.let { Route(withoutTo(it)) }
        }

        /** "NewEra, …": then the words are meant for NewEra also where they could be a message. */
        fun addressed(words: String): String? = after(words, NAME)

        /** "Search for a café" looks for the café. Only for a search: a message keeps every word. */
        fun subject(words: String): String = after(words, SEARCH_FOR) ?: words

        /** The one word that sends the message on the screen. */
        fun send(words: String) = SpokenApp.plain(words) in SEND

        private fun <T> searchIn(words: String, apps: List<SpokenApp.Name<T>>): Search<T>? {
            val rest = after(words, SEARCH_FOR) ?: after(words, PLAY) ?: return null
            val parts = rest.split(SPACE)
            // The last "in" counts: a song may have one of its own.
            for (at in parts.size - 2 downTo 1) {
                if (SpokenApp.plain(parts[at]) !in INSIDE) continue
                val app = SpokenApp.named(parts.drop(at + 1).joinToString(" "), apps) ?: continue
                return Search(app, parts.take(at).joinToString(" "))
            }
            return null
        }

        /** What follows one of these expressions, as it was spoken. null if the words begin in another way, or end there. */
        private fun after(words: String, starts: List<List<String>>): String? {
            val spoken = words.trim().split(SPACE)
            val plain = spoken.map(SpokenApp::plain)
            return starts.filter { it.size < plain.size && plain.subList(0, it.size) == it }.maxByOrNull { it.size }
                ?.let { spoken.drop(it.size).joinToString(" ").trimStart(',', '،', ' ') }?.takeIf { SpokenApp.plain(it).isNotEmpty() }
        }

        /** Arabic joins "to" with the place: "للمطار" is the way to "المطار". */
        private fun withoutTo(place: String) = if (place.startsWith("لل") && place.length > 4) "ال" + place.drop(2) else place

        private val SPACE = Regex("\\s+")
        private fun starts(vararg all: String) = all.map { one -> one.split(' ').map(SpokenApp::plain) }

        private val NAME = starts("newera", "new era", "hey newera", "hey new era", "نيوايرا", "نيو ايرا", "نيو إيرا", "يا نيوايرا", "يا نيو ايرا", "нью эра")
        private val SEARCH_FOR = starts("search for", "look for", "ابحث عن", "ابحث لي عن", "ابحثلي عن", "دور على", "دور لي على", "دورلي على",
            "найди", "поищи", "suche nach", "recherche", "cherche", "busca", "buscar", "cerca")
        private val PLAY = starts("play", "watch", "listen to", "search", "find", "شغل", "شغل لي", "شغلي", "شاهد", "اسمعني", "ابحث", "دور", "включи",
            "spiele", "suche", "joue", "pon", "reproduce", "riproduci")
        private val ROUTE = starts("navigate to", "take me to", "directions to", "drive me to", "drive to", "route to", "get me to",
            "خذني الى", "خذني على", "خذني", "خدني على", "خدني", "وديني الى", "وديني على", "وديني", "اوصلني الى", "وصلني الى", "وصلني على",
            "وصلني", "الطريق الى", "اتجاهات الى", "الاتجاهات الى", "ملاحة الى", "маршрут до", "поехали в", "navigiere zu", "navigiere nach",
            "bring mich zu", "bring mich nach", "emmene moi a", "itineraire vers", "llevame a", "portami a")
        private val INSIDE = setOf("in", "on", "at", "using", "with", "from", "في", "علي", "عبر", "من", "داخل", "в", "на", "auf", "mit", "dans", "sur", "en", "su")
        private val SEND = sentences("send", "send it", "send message", "send the message", "ارسل", "ارسال", "ارسلها", "ارسل الرسالة", "ابعث",
            "ابعثها", "отправить", "отправь", "senden", "envoyer", "envoie", "enviar", "invia", "gonder")

        private fun sentences(vararg all: String) = all.mapTo(HashSet(), SpokenApp::plain)
        private val acts: Map<String, Act> = HashMap<String, Act>().apply {
            fun add(act: Act, vararg all: String) = all.forEach { put(SpokenApp.plain(it), act) }
            // Without "home" and "go home" alone: for a map that is a place.
            add(Act.HOME, "home screen", "go to home screen", "go to the home screen", "show home screen", "main screen", "show desktop", "desktop",
                "الشاشة الرئيسية", "الرئيسية", "ارجع للرئيسية", "ارجع للشاشة الرئيسية", "افتح الشاشة الرئيسية", "اذهب الى الشاشة الرئيسية",
                "الصفحة الرئيسية", "سطح المكتب", "главный экран", "startbildschirm", "ecran d accueil", "pantalla de inicio", "ana ekran")
            add(Act.BACK, "back", "go back", "step back", "ارجع", "رجوع", "ارجع للخلف", "للخلف", "الى الخلف", "ارجع للوراء", "назад", "zuruck",
                "geh zuruck", "retour", "atras", "volver", "indietro", "geri", "geri don")
            add(Act.CLOSE, "close", "close app", "close the app", "close this app", "exit", "exit app", "اغلق", "اغلاق", "اغلق التطبيق",
                "اغلاق التطبيق", "اقفل", "اقفل التطبيق", "سكر", "سكر التطبيق", "اغلق البرنامج", "закрой", "закрыть", "закрой приложение",
                "schliessen", "app schliessen", "fermer", "ferme l application", "cerrar", "cierra la aplicacion", "chiudi", "kapat", "uygulamayi kapat")
            add(Act.APPS, "apps", "all apps", "show apps", "show all apps", "show the apps", "open apps", "open all apps", "app list", "list of apps",
                "التطبيقات", "كل التطبيقات", "جميع التطبيقات", "افتح التطبيقات", "اعرض التطبيقات", "افتح قائمة التطبيقات", "قائمة التطبيقات",
                "البرامج", "приложения", "все приложения", "alle apps", "applications", "aplicaciones", "applicazioni", "uygulamalar")
            add(Act.PLAY, "play", "play music", "play the music", "resume", "resume music", "continue music", "شغل", "تشغيل", "شغل الموسيقى",
                "شغل الاغاني", "شغل الاغنية", "اكمل الموسيقى", "كمل الموسيقى", "включи музыку", "musik abspielen", "spiele musik", "joue de la musique", "pon musica")
            add(Act.PAUSE, "pause", "pause music", "pause the music", "stop music", "stop the music", "stop", "وقف", "اوقف", "ايقاف", "ايقاف مؤقت",
                "وقف الموسيقى", "اوقف الموسيقى", "وقف الاغنية", "اوقف الاغنية", "اطفي الموسيقى", "пауза", "выключи музыку", "останови музыку",
                "musik aus", "musik stoppen", "arrete la musique", "para la musica", "pausa", "durdur")
            add(Act.NEXT, "next", "next song", "next track", "play next", "skip", "skip song", "skip this song", "التالي", "التالية", "الاغنية التالية",
                "الاغنية اللي بعدها", "اللي بعدها", "غير الاغنية", "следующая", "следующая песня", "следующий трек", "nachster titel", "nachstes lied",
                "suivant", "chanson suivante", "siguiente", "siguiente cancion", "successiva", "sonraki", "sonraki sarki")
            add(Act.PREVIOUS, "previous", "previous song", "previous track", "last song", "السابق", "السابقة", "الاغنية السابقة", "الاغنية اللي قبلها",
                "اللي قبلها", "предыдущая", "предыдущая песня", "предыдущий трек", "voriger titel", "voriges lied", "precedent", "chanson precedente",
                "anterior", "cancion anterior", "precedente", "onceki", "onceki sarki")
        }
    }
}
