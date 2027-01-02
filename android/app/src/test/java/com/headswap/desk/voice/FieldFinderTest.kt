package com.headswap.desk.voice

import com.headswap.desk.voice.ScreenField.Kind
import org.junit.Assert.*
import org.junit.Test

class FieldFinderTest {
    private class View(val cls: String, override val left: Int, override val top: Int, override val width: Int, override val height: Int,
        override val id: String? = null, override val hint: String? = null, override val description: String? = null,
        override val text: String? = null, override val inputType: Int = 0, override val clickable: Boolean = false,
        override val focused: Boolean = false, override val visible: Boolean = true, override val enabled: Boolean = true,
        override val scrollY: Int = 0, vararg val children: View) : FieldFinder.Node {
        override val className get() = "android.widget.$cls"
        override val childCount get() = children.size
        override fun child(index: Int) = children[index]
    }

    private fun screen(vararg children: View) = View("FrameLayout", 0, 0, 1280, 640, children = children)
    private fun find(vararg children: View) = FieldFinder.find(screen(*children), 1280, 640)!!
    private fun picked(vararg children: View) = VoiceRoute.pick(find(*children))
    private fun edit(top: Int = 20, id: String? = null, hint: String? = null, type: Int = 1, focused: Boolean = false) =
        View("EditText", 100, top, 800, 60, id = id, hint = hint, inputType = type, focused = focused)

    /** A number, by which NewEra sees that the words have arrived. */
    @Test fun aFieldTellsHowManyLettersItHolds() {
        fun letters(text: String?, hint: String? = "Message") = find(View("EditText", 100, 20, 800, 60, hint = hint, text = text, inputType = 1)).single().length
        assertEquals(5, letters("hello"))
        assertEquals(0, letters(""))
        assertEquals("an empty field that shows its hint", 0, letters("Message"))
        assertEquals(0, letters("", hint = null))
        assertEquals("it does not tell", -1, letters(null))
    }

    @Test fun aSearchBarIsKnownInTheLanguageOfTheApp() {
        for (hint in listOf("Search", "Search here", "Search or type web address", "بحث", "البحث في الخرائط", "ابحث عن أغنية", "إبحث هنا",
            "Поиск", "Suche", "Rechercher", "Buscar", "Ara", "検索", "검색", "ค้นหา", "搜索", "Where to?", "إلى أين؟", "Ask Meta AI or Search"))
            assertEquals(hint, Kind.SEARCH, picked(edit(hint = hint))?.kind)
        for (id in listOf("search_src_text", "searchEditText", "mainsearchbox", "url_bar_search", "omnibox"))
            assertEquals(id, Kind.SEARCH, picked(edit(id = id))?.kind)
        assertEquals("An address bar", Kind.SEARCH, picked(edit(type = 0x11))?.kind)
    }

    @Test fun aMessageBoxIsNotASearchBar() {
        for (hint in listOf("Message", "Text message", "Type a message", "رسالة", "مراسلة", "اكتب رسالة", "Reply…", "Add a comment…", "أضف تعليقًا",
            "Сообщение", "Nachricht", "Mensaje", "メッセージを入力", "메시지 입력", "发消息", "Ask anything"))
            assertEquals(hint, Kind.MESSAGE, picked(edit(hint = hint))?.kind)
        assertEquals("The type of the keyboard tells it too", Kind.MESSAGE, picked(edit(type = 0x41))?.kind)
        assertEquals("Searching among messages is a search", Kind.SEARCH, picked(edit(hint = "Search messages"))?.kind)
    }

    /** Telegram and others name neither the box nor its purpose. */
    @Test fun aNamelessBoxBesideSendIsAMessageBox() {
        val send = View("ImageView", 920, 560, 60, 60, description = "Send", clickable = true)
        val fields = find(View("EditText", 100, 560, 800, 60, inputType = 1), send)
        assertEquals(listOf(Kind.MESSAGE, Kind.SEND), fields.map { it.kind })
        assertEquals("A send button far away is about something else", Kind.TEXT,
            picked(View("EditText", 100, 40, 800, 60, inputType = 1), send)?.kind)
    }

    @Test fun aConversationWinsOverItsSearchButton() {
        val magnifier = View("ImageButton", 1200, 10, 60, 60, description = "Search", clickable = true)
        assertEquals(Kind.MESSAGE, picked(magnifier, edit(top = 560, hint = "Message"))?.kind)
        assertEquals(Kind.SEARCH_BUTTON, picked(magnifier)?.kind)
        assertEquals("What the driver has tapped counts first", Kind.SEARCH,
            picked(edit(top = 560, hint = "Message"), edit(hint = "Search", focused = true))?.kind)
    }

    @Test fun passwordsAreNeverReported() {
        for (field in listOf(edit(type = 0x81), edit(type = 0x91), edit(type = 0xe1), edit(type = 0x12), edit(hint = "Password"),
            edit(id = "login_password"), edit(hint = "كلمة المرور"), edit(hint = "PIN"), edit(hint = "Пароль", focused = true)))
            assertEquals(emptyList<ScreenField>(), find(field))
    }

    @Test fun aSearchButtonIsKnownByItsNameOnly() {
        fun kind(view: View) = picked(view)?.kind
        assertEquals(Kind.SEARCH_BUTTON, kind(View("ImageView", 10, 10, 60, 60, id = "menu_search", clickable = true)))
        assertEquals(Kind.SEARCH_BUTTON, kind(View("TextView", 10, 10, 600, 60, text = "Search here", clickable = true)))
        assertEquals("The bar of Android's settings", Kind.SEARCH_BUTTON, kind(View("LinearLayout", 10, 10, 900, 60, id = "search_action_bar",
            clickable = true, children = arrayOf(View("TextView", 60, 10, 500, 40, id = "search_bar_title", text = "Search Settings")))))
        assertEquals("The label of a tab", Kind.SEARCH_BUTTON, kind(View("LinearLayout", 10, 560, 200, 70, clickable = true,
            children = arrayOf(View("TextView", 40, 40, 100, 24, text = "بحث")))))
        for (other in listOf("Voice search", "Clear search", "Search history", "البحث الصوتي", "Research news", "Search by image"))
            assertNull(other, kind(View("ImageView", 10, 10, 60, 60, description = other, clickable = true)))
        assertNull("A headline", kind(View("TextView", 10, 10, 900, 60, text = "Search teams found the missing hikers after two days", clickable = true)))
        assertNull("Not a button", kind(View("TextView", 10, 10, 300, 60, text = "Search")))
    }

    @Test fun onlyWhatIsOnTheScreenCounts() {
        assertTrue(find(View("EditText", 100, 20, 800, 60, hint = "Search", visible = false)).isEmpty())
        assertTrue(find(View("EditText", 100, 700, 800, 60, hint = "Search")).isEmpty())
        assertTrue(find(View("EditText", 100, 20, 0, 0, hint = "Search")).isEmpty())
        assertTrue(find(View("EditText", 100, 20, 800, 60, hint = "Search", enabled = false)).isEmpty())
    }

    /** The place is on the display of the app, also inside a page that is scrolled and only partly in sight. */
    @Test fun theTapGoesToTheVisiblePart() {
        val list = View("ScrollView", 40, 100, 1200, 400, scrollY = 90, children = arrayOf(View("EditText", 20, 60, 600, 80, hint = "Search")))
        assertEquals(ScreenField(Kind.SEARCH, 60, 100, 660, 150), find(list).single())
    }

    @Test fun aHugeScreenIsUnknownInsteadOfHalfRead() {
        fun many(count: Int) = Array(count) { View("TextView", 0, 0, 100, 20, text = "$it") }
        assertNull(FieldFinder.find(screen(*many(21_000)), 1280, 640))
        val search = View("EditText", 100, 20, 800, 60, hint = "Search")
        assertEquals("A long list is read", Kind.SEARCH, FieldFinder.find(screen(*many(7_000), search), 1280, 640)?.single()?.kind)
    }

    @Test fun onlyKindsAndPlacesTravel() {
        val fields = listOf(ScreenField(Kind.SEARCH, 1, 2, 30, 40, true), ScreenField(Kind.SEND, 5, 6, 70, 80))
        assertEquals(fields, ScreenField.decode(ScreenField.encode(fields)))
        assertEquals(emptyList<ScreenField>(), ScreenField.decode(IntArray(0)))
        for (wrong in listOf(null, IntArray(5), intArrayOf(99, 1, 2, 3, 4, 0), intArrayOf(0, 5, 5, 5, 9, 0), intArrayOf(0, -1, 2, 3, 4, 0), IntArray(600)))
            assertNull(ScreenField.decode(wrong))
    }
}
