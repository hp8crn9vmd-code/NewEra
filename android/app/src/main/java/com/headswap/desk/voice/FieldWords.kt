package com.headswap.desk.voice

import java.text.Normalizer

/** What a search bar, a message box and a send button call themselves, in the languages of the apps that drivers use. */
internal object FieldWords {
    enum class Topic { SEARCH, MESSAGE, SEND, PASSWORD, NOT_A_SEARCH_BUTTON }

    private val words: Map<Topic, Set<String>> = mapOf(
        Topic.SEARCH to words("search searchbar searchbox searchview find omnibox query lookup " +
            "بحث ابحث جستجو تلاش поиск найти искать suche suchen durchsuchen recherche rechercher buscar busqueda busca " +
            "pesquisar pesquisa cerca cercare arama ara zoeken zoek szukaj wyszukaj hledat sok haku cari tim"),
        Topic.MESSAGE to words("message messages chat reply comment compose imessage sms prompt " +
            "رساله الرساله مراسله دردشه رد تعليق محادثه پيام پاسخ сообщение ответить ответ комментарий nachricht antworten antwort " +
            "kommentar repondre commentaire mensaje responder comentario comentar mensagem messaggio rispondi commento mesaj " +
            "yanitla yorum bericht reactie wiadomosc odpowiedz pesan"),
        Topic.SEND to words("send ارسال ارسل отправить senden absenden envoyer enviar invia inviare gonder verzenden wyslij kirim"),
        Topic.PASSWORD to words("password passwd passcode pin cvv otp سر пароль passwort kennwort contrasena senha parola sifre wachtwoord haslo"),
        // Beside the search itself, and different from it. Without "settings": Android's own say "Search settings" on their bar.
        Topic.NOT_A_SEARCH_BUTTON to words("voice mic microphone speech clear cancel close back history recent image images lens camera " +
            "photo filter options delete remove results suggestion suggestions engine " +
            "صوت صوتي مسح الغاء اغلاق رجوع سجل صوره كاميرا فلتر حذف голосовой очистить закрыть"))

    /** Scripts without spaces between words, and expressions of more than one word. */
    private val parts: Map<Topic, List<String>> = mapOf(
        Topic.SEARCH to listOf("搜索", "搜尋", "検索", "검색", "ค้นหา", "where to", "الي اين", "اين تريد", "search_", "_search", "ask maps",
            "url_bar", "address_bar", "location_bar"),
        Topic.MESSAGE to listOf("消息", "信息", "メッセージ", "메시지", "اكتب ردا", "text message", "write a ", "ask ", "اسال"),
        Topic.SEND to listOf("发送", "傳送", "送信", "전송", "보내기"),
        Topic.PASSWORD to listOf("密码", "パスワード", "비밀번호", "كلمه المرور", "كلمه السر", "رمز التحقق", "one-time"),
        Topic.NOT_A_SEARCH_BUTTON to emptyList<String>())
        // Written like the text that they are compared with: Japanese and Korean signs fall apart in it.
        .mapValues { (_, list) -> list.map(::plain) }

    private fun words(list: String) = list.split(' ').filter { it.isNotEmpty() }.mapTo(HashSet(), ::plain)

    /** Lower case, without accents, and with the Arabic letters that people write in several ways made equal. */
    fun plain(text: CharSequence): String {
        val out = StringBuilder(text.length)
        for (c in Normalizer.normalize(text, Normalizer.Form.NFD)) when {
            Character.getType(c) == Character.NON_SPACING_MARK.toInt() || c == 'ـ' -> Unit
            c == 'ة' -> out.append('ه')
            c == 'ى' || c == 'ی' -> out.append('ي')
            c == 'ک' -> out.append('ك')
            c == 'ı' -> out.append('i')
            else -> out.append(c.lowercaseChar())
        }
        return out.toString()
    }

    private fun tokens(text: String): List<String> = plain(text.replace(CAMEL, "$1 $2")).split(SEPARATOR).filter { it.isNotEmpty() }

    /** Arabic words may carry an article in front and an ending behind. */
    private fun known(token: String, set: Set<String>): Boolean =
        token in set || token.startsWith("ال") && token.length > 4 && token.substring(2) in set ||
            token.endsWith('ا') && token.length > 4 && token.dropLast(1) in set

    fun says(text: CharSequence?, topic: Topic): Boolean {
        if (text.isNullOrBlank()) return false
        val short = text.take(MOST_CHARS).toString()
        // Authors also write it as one word, such as mainsearchbox.
        if (topic == Topic.SEARCH && RUN_TOGETHER.containsMatchIn(short.lowercase())) return true
        return tokens(short).any { known(it, words.getValue(topic)) } || plain(short).let { whole -> parts.getValue(topic).any { it in whole } }
    }

    /** The text is a label that begins with the topic. "Search here" is one, a headline about searches is not. */
    fun startsWith(text: CharSequence?, topic: Topic): Boolean {
        if (text.isNullOrBlank() || text.length > MOST_LABEL) return false
        val first = tokens(text.toString()).firstOrNull() ?: return false
        return known(first, words.getValue(topic)) || plain(text).trim().let { whole -> parts.getValue(topic).any(whole::startsWith) }
    }

    private val RUN_TOGETHER = Regex("(?<!re)search")
    private const val MOST_CHARS = 120
    private const val MOST_LABEL = 40
    private val CAMEL = Regex("([a-z0-9])([A-Z])")
    private val SEPARATOR = Regex("[^\\p{L}\\p{N}]+")
}
