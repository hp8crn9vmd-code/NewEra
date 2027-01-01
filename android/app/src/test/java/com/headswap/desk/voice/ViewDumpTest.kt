package com.headswap.desk.voice

import com.headswap.desk.voice.ScreenField.Kind
import org.junit.Assert.*
import org.junit.Test

class ViewDumpTest {
    private fun page(vararg views: String, decor: String = "DecorView@5f8c1a2[Main]") = """
        |TASK 10201:com.other id=8 userId=0
        |  ACTIVITY com.other/.Main 1a2b3c pid=50
        |    Local Activity 1122 State:
        |      mResumed=true mStopped=false mFinished=false
        |    View Hierarchy:
        |      $decor
        |        android.widget.EditText{1 VFED..CL. ........ 0,0-900,60 #7f0a0001 app:id/search_bar}
        |
        |TASK 10203:com.example id=12 userId=0 displayId=7(type=VIRTUAL)
        |  ACTIVITY com.example/.Behind 778899 pid=60
        |    Local Activity 3344 State:
        |      mResumed=false mStopped=true mFinished=false
        |    View Hierarchy:
        |      $decor
        |        android.widget.EditText{3 VFED..CL. ........ 0,0-900,60 #7f0a0002 app:id/message_input}
        |    Local FragmentActivity 3344 State:
        |      mCreated=true mResumed=true mStopped=false
        |  ACTIVITY com.example/.OtherName 4d5e6f pid=60 userId=0 uid=10203
        |    Local Activity 7788 State:
        |      mResumed=true mStopped=false mFinished=false
        |    ViewRoot:
        |      mAdded=true
        |    View Hierarchy:
        |      $decor
        |        android.widget.FrameLayout{2 V.E...... ........ 0,0-1000,560 #1020002 android:id/content}
        |${views.joinToString("\n") { "|          $it".substring(1) }}
        |    Looper (main, tid 2) {1}
        |      android.widget.EditText{9 VFED..CL. ........ 0,0-900,60 #7f0a0009 app:id/search_bar}
        |""".trimMargin()

    private fun find(text: String, task: Int = 12) = ViewDump.fields(text, task)

    @Test fun theAppInFrontIsReadAndNothingElse() {
        val text = page("com.example.SearchBar\$Input{4 V.E...... ........ 100,20-900,100 #7f0a0003 app:id/top}",
            "  a.b.c{5 VFED..CL. .F...... 10,10-700,70 #7f0a0004 app:id/search_input aid=1073741824}")
        assertEquals(listOf(ScreenField(Kind.SEARCH, 110, 30, 800, 90, focused = true)), find(text))
        assertNull("Another task", ViewDump.fields(text, 99))
        assertNull(ViewDump.fields("", 12))
        assertNull("Android before 13 and other texts", ViewDump.fields("Bad activity command, or no activities match: com.example", 12))
    }

    @Test fun theFrameOfAndroid15IsAnOrdinaryView() {
        val text = page("android.widget.EditText{4 VFED..CL. ........ 0,480-900,550 #7f0a0003 app:id/message_input}",
            "android.widget.ImageButton{5 VFED..C.. ........ 910,480-990,550 #7f0a0004 app:id/send_button}",
            decor = "com.android.internal.policy.DecorView{9 V.E...... R....... 0,0-1000,560 aid=0}[Main]")
        assertEquals(listOf(Kind.MESSAGE, Kind.SEND), find(text)?.map { it.kind })
    }

    @Test fun passwordsAndHiddenViewsAreLeftOut() {
        assertEquals(emptyList<ScreenField>(), find(page(
            "android.widget.EditText{4 VFED..CL. ........ 0,0-900,60 #7f0a0003 app:id/login_password}",
            "android.widget.EditText{5 GFED..CL. ........ 0,80-900,140 #7f0a0004 app:id/search_input}",
            "android.widget.EditText{6 VF.D..CL. ........ 0,160-900,220 #7f0a0005 app:id/search_input}")))
    }

    /** Chrome. What stands in it is not in the list, but its name tells that it takes a search. */
    @Test fun theAddressBarOfABrowserIsASearch() {
        assertEquals(listOf(ScreenField(Kind.SEARCH, 60, 10, 800, 70, focused = true)), find(page(
            "org.chromium.chrome.browser.omnibox.UrlBarApi26{4 VFED..CL. .F....I. 60,10-800,70 #7f0a0003 app:id/url_bar}")))
    }

    @Test fun aScrolledPageHasNoKnownPlaces() {
        fun list(bottom: Int) = page("android.widget.ScrollView{4 VFED.V... ........ 0,0-1000,560}",
            "  android.widget.LinearLayout{5 V.E...... ........ 0,0-1000,$bottom}",
            "    android.widget.EditText{6 VFED..CL. ........ 0,0-900,60 #7f0a0003 app:id/search_input}")
        assertEquals(listOf(Kind.SEARCH), find(list(560))?.map { it.kind })
        assertEquals(emptyList<ScreenField>(), find(list(2400)))
    }

    /** A view may describe itself in its own words. What it holds has no place then. */
    @Test fun nothingIsGuessedBelowAnUnknownView() {
        assertEquals(emptyList<ScreenField>(), find(page("My own view", "  android.widget.EditText{4 VFED..CL. ........ 0,0-900,60 #7f0a0003 app:id/search_input}")))
    }

    private val list = """
        |  ACTIVITY com.example/.List 4d5e6f pid=60 userId=0 uid=10203
        |    Local Activity 1 State:
        |      mResumed=true mStopped=false mFinished=false
        |      mCurrentConfig={1.0 ?mcc?mnc winConfig={ mBounds=Rect(0, 0 - 400, 560) mAppBounds=Rect(0, 0 - 400, 560)}}
        |    View Hierarchy:
        |      DecorView@1[List]
        |        android.widget.FrameLayout{2 V.E...... ........ 0,0-400,560 #1020002 android:id/content}
        |          android.widget.ImageButton{3 VFED..C.. ........ 300,10-380,60 #7f0a0003 app:id/menu_search}
        |""".trimMargin()
    private val chat = """
        |  ACTIVITY com.example/.Chat 7a8b9c pid=60 userId=0 uid=10203
        |    Local Activity 2 State:
        |      mResumed=true mStopped=false mFinished=false
        |      mCurrentConfig={1.0 ?mcc?mnc winConfig={ mBounds=Rect(400, 0 - 1000, 560) mAppBounds=Rect(400, 0 - 1000, 560)}}
        |    View Hierarchy:
        |      DecorView@2[Chat]
        |        android.widget.FrameLayout{4 V.E...... ........ 0,0-600,560 #1020002 android:id/content}
        |          com.example.ChatInput{5 VFED..CL. ........ 60,490-460,550 #7f0a0004 app:id/entry}
        |          android.widget.ImageButton{6 VFED..C.. ........ 500,490-590,550 #7f0a0005 app:id/send}
        |""".trimMargin()
    private val task = "TASK 10203:com.example id=12 userId=0 displayId=7(type=VIRTUAL)\n"

    /** On a wide screen a messenger shows the list of chats and the open chat side by side, each an activity of its own. */
    @Test fun twoPagesSideBySideAreBothRead() {
        for (text in listOf(task + list + chat, task + chat + list)) {
            val fields = find(text)!!
            assertEquals(setOf(Kind.SEARCH_BUTTON, Kind.MESSAGE, Kind.SEND), fields.map { it.kind }.toSet())
            val box = VoiceRoute.pick(fields)!!
            assertEquals(Kind.MESSAGE, box.kind)
            assertEquals("In the pixels of the display", listOf(460, 490, 860, 550), listOf(box.left, box.top, box.right, box.bottom))
        }
    }

    /** The app was too slow to say everything. Its first page is complete, and the broken one is not guessed. */
    @Test fun whatIsCompleteCountsWhenTheAnswerBreaksOff() {
        val broken = task + list + chat.substringBefore("com.example.ChatInput")
        assertEquals(listOf(Kind.SEARCH_BUTTON), ViewDump.fields(broken, 12, complete = false)?.map { it.kind })
        assertNull(ViewDump.fields(task + list.substringBefore("android.widget.ImageButton"), 12, complete = false))
    }
}
