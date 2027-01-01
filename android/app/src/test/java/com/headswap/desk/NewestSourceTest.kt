package com.headswap.desk

import org.junit.Assert.assertEquals
import org.junit.Test

class NewestSourceTest {
    private val got = ArrayList<String>()
    private val sources = NewestSource(Any(), object : VideoSource.Listener {
        override fun onConfig(csd: ByteArray) { got += "config ${csd[0]}" }
        override fun onFrame(data: ByteArray, key: Boolean) { got += "picture ${data[0]}" }
        override fun onError(msg: String, t: Throwable?) { got += msg }
    })
    private fun VideoSource.Listener.say(size: Byte) { onConfig(byteArrayOf(size)); onFrame(byteArrayOf(size), true) }

    @Test fun aPictureOfTheOldSizeIsNotSentAfterTheChange() {
        val old = sources.next()
        old.say(1)
        sources.none()
        old.say(1)
        val new = sources.next()
        new.say(2)
        old.say(1)
        new.say(2)
        assertEquals(listOf("config 1", "picture 1", "config 2", "picture 2", "config 2", "picture 2"), got)
    }

    @Test fun anErrorIsHeardFromEveryOne() {
        val old = sources.next()
        sources.none()
        old.onError("drain", null)
        assertEquals(listOf("drain"), got)
    }
}
