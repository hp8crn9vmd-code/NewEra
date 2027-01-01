package com.headswap.desk.dex

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android keeps the switch of an app until it is taken back, so nothing may be forgotten. */
class AppFillRecordTest {
    private val context = object : ContextWrapper(null) {
        private val values = HashMap<String, Any>()
        private val editor = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, args ->
            when (method.name) {
                "remove" -> { values.remove(args!![0] as String); proxy }
                "putStringSet" -> { values[args!![0] as String] = args[1]; proxy }
                "commit" -> true
                "apply" -> null
                else -> error(method.name)
            }
        } as SharedPreferences.Editor
        private val prefs = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) { "getStringSet" -> values[args!![0] as String] ?: args[1]; "edit" -> editor; else -> error(method.name) }
        } as SharedPreferences
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs
    }
    private val calls = ArrayList<String>()
    private val works: (List<String>, Boolean) -> Unit = { apps, on -> calls += "${apps.sorted().joinToString("+")} $on" }

    @Test fun eachAppIsSwitchedOnceAndAllAreTakenBack() {
        AppFill.Record(context).apply { opened("a.map", works); opened("b.music", works); opened("a.map", works) }
        assertEquals(listOf("a.map true", "b.music true"), calls)
        calls.clear()
        AppFill.Record(context).ended(works)
        AppFill.Record(context).ended(works)
        assertEquals("Once, and nothing is left", listOf("a.map+b.music false"), calls)
    }

    @Test fun whatCouldNotBeTakenBackIsTriedAgain() {
        AppFill.Record(context).opened("a.map", works)
        assertTrue(runCatching { AppFill.Record(context).ended { _, _ -> error("The activation is gone") } }.isFailure)
        calls.clear()
        AppFill.Record(context).ended(works)
        assertEquals(listOf("a.map false"), calls)
    }

    @Test fun whatAndroidRefusedIsAskedForWhenTheAppIsOpenedAgain() {
        runCatching { AppFill.Record(context).opened("a.map") { _, _ -> error("The activation is not there yet") } }
        repeat(2) { AppFill.Record(context).opened("a.map", works) }
        AppFill.Record(context).ended(works)
        AppFill.Record(context).opened("a.map", works)
        AppFill.Record(context).ended(works)
        assertEquals(listOf("a.map true", "a.map false", "a.map true", "a.map false"), calls)
    }

    /** Should NewEra end during the call, Android may have taken it all the same. */
    @Test fun anAppIsWrittenDownBeforeAndroidHearsOfIt() {
        runCatching { AppFill.Record(context).opened("a.map") { _, _ -> error("ended") } }
        AppFill.Record(context).ended(works)
        assertEquals(listOf("a.map false"), calls)
    }
}
