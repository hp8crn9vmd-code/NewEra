package com.headswap.desk.voice

import com.headswap.desk.voice.ScreenField.Kind
import org.junit.Assert.*
import org.junit.Test

class EditorDumpTest {
    private fun dump(display: Int = 7, app: String = "com.example", type: String = "0x1", options: String = "0x3", client: String = "  mCurClient=") = """
        |Current Input Method Manager state:
        |  Clients:
        |  ClientState{11 mUid=10201 mPid=40 mSelfReportedDisplayId=0}:
        |${client}ClientState{5f2b mUid=10203 mPid=60 mSelfReportedDisplayId=$display} mCurSeq=12
        |  mCurId=com.keyboard/.Service
        |Input method client state for InputMethodManager@1:
        |  mCurrentEditorInfo:
        |    inputType=$type imeOptions=$options privateImeOptions=null
        |    actionLabel=null actionId=0
        |    initialSelStart=0 initialSelEnd=0 initialToolType=0 initialCapsMode=0x0
        |    hintText=Anything label=null
        |    packageName=$app autofillId=null fieldId=1 fieldName=null
        |""".trimMargin()

    private fun counted(start: Int, end: Int = start, ime: String = "com.keyboard/.Service", active: Boolean = true, display: Int = 7, app: String = "com.example") = """
        |  mCurClient=ClientState{5f2b mUid=10203 mPid=60 mSelfReportedDisplayId=$display} mCurSeq=12
        |  mCurrentEditorInfo:
        |    packageName=$app autofillId=null
        |Input method client state for android.view.inputmethod.InputMethodManager@1:
        |  mFallbackInputConnection=null
        |  mActive=$active mRestartOnNextWindowFocus=false mBindSequence=12 mCurImeId=$ime
        |  mCurrentEditorInfo:
        |    inputType=0x1 imeOptions=0x3 privateImeOptions=null
        |    initialSelStart=0 initialSelEnd=0 initialToolType=0 initialCapsMode=0x0
        |    packageName=$app autofillId=null fieldId=1 fieldName=null
        |  mCursorRect=Rect(0, 0 - 0, 0)
        |  mCursorSelStart=$start mCursorSelEnd=$end
        |Input method client state for android.view.inputmethod.InputMethodManager@2:
        |  mActive=true mRestartOnNextWindowFocus=false mBindSequence=12 mCurImeId=com.keyboard/.Service
        |  mCurrentEditorInfo:
        |    packageName=com.another autofillId=null
        |  mCursorSelStart=99 mCursorSelEnd=99
        |""".trimMargin()

    @Test fun theCursorTellsHowManyLettersStandThere() {
        fun letters(text: String) = EditorDump.letters(text, 7, "com.example")
        assertEquals(0, letters(counted(0)))
        assertEquals(19, letters(counted(19)))
        assertEquals("Android 13", 19, letters(counted(19).replace("mCurImeId", "mCurId").replace("mSelfReportedDisplayId", "displayId")))
        assertEquals("Selected", -1, letters(counted(0, 19)))
        assertEquals("The field does not say", -1, letters(counted(-1)))
        assertEquals("Nobody is told of a change", -1, letters(counted(0, ime = "null")))
        assertEquals("No longer in use", -1, letters(counted(0, active = false)))
        assertEquals("The phone's own screen", -1, letters(counted(4, display = 0)))
        assertEquals("Another app", -1, letters(counted(4, app = "com.example.other")))
        assertEquals("Nothing about a cursor", -1, letters(dump()))
    }

    private fun kind(text: String) = EditorDump.field(text, 7, "com.example")?.let { assertTrue(it.focused && it.placeless); it.kind }

    @Test fun theFieldWithTheKeyboardIsKnownWithoutAPlace() {
        assertEquals(Kind.SEARCH, kind(dump()))
        assertEquals("Send", Kind.MESSAGE, kind(dump(options = "0x4")))
        assertEquals("Several lines", Kind.TEXT, kind(dump(type = "0x20001", options = "0x40000006")))
        assertEquals("A web address", Kind.SEARCH, kind(dump(type = "0x11", options = "0x2")))
        assertEquals("Android 17", Kind.SEARCH, kind(dump(client = "      curClient=")))
        val thirteen = { display: Int -> dump(client = "  mCurClient=ClientState{4b1a63b uid=10175 pid=5457 displayId=$display} mCurSeq=12\n  was ") }
        assertEquals("Android 13", Kind.SEARCH, kind(thirteen(7)))
        assertNull(kind(thirteen(0)))
    }

    @Test fun theHintTellsWhatTheFieldIsFor() {
        fun hinted(hint: String, type: String = "0x1", options: String = "0x6") = kind(dump(type = type, options = options).replace("hintText=Anything", "hintText=$hint"))
        assertEquals(Kind.SEARCH, hinted("Search YouTube"))
        assertEquals(Kind.SEARCH, hinted("\u0627\u0628\u062d\u062b \u0641\u064a \u0627\u0644\u062e\u0631\u0627\u0626\u0637"))
        assertEquals(Kind.MESSAGE, hinted("Message", type = "0x24001", options = "0x40000000"))
        assertEquals(Kind.MESSAGE, hinted("\u0631\u0633\u0627\u0644\u0629"))
        assertEquals(Kind.TEXT, hinted("Title"))
        assertEquals("No hint", Kind.TEXT, hinted("null"))
        for (type in listOf("0x2", "0x3", "0x4", "0x2002")) assertEquals(type, Kind.NUMBER, hinted("Amount", type))
        assertNull("A code from a message", hinted("Enter OTP", "0x2"))
        assertNull(hinted("\u0643\u0644\u0645\u0629 \u0627\u0644\u0645\u0631\u0648\u0631"))
        assertNull("The name tells", kind(dump(options = "0x6").replace("fieldName=null", "fieldName=user_password")))
    }

    @Test fun nobodyElseIsWrittenTo() {
        assertNull("The phone's own screen", kind(dump(display = 0)))
        assertNull("Another app", kind(dump(app = "com.example.other")))
        assertNull("No keyboard", kind("  mCurClient=null\n  mCurrentEditorInfo: null"))
        assertNull("Nothing to write in", kind(dump(type = "0x0")))
    }

    @Test fun aPasswordIsNeverSpoken() {
        for (type in listOf("0x81", "0x91", "0xe1", "0x12")) assertNull(type, kind(dump(type = type)))
    }

    @Test fun aFieldWithoutAPlaceTravelsBetweenProcesses() {
        val field = ScreenField(Kind.SEARCH, 0, 0, 1, 1, focused = true)
        assertEquals(listOf(field), ScreenField.decode(ScreenField.encode(listOf(field))))
        assertFalse(ScreenField(Kind.SEARCH, 0, 0, 200, 60, focused = true).placeless)
    }
}
