package com.headswap.desk.dex

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android names permissions in the language of the phone, and those names once stood between English ones. */
class PermissionWordsTest {
    /** All that Android calls dangerous and an app such as this could ask for. */
    private val dangerous = setOf("POST_NOTIFICATIONS", "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE", "READ_PHONE_STATE",
        "READ_PHONE_NUMBERS", "CALL_PHONE", "ANSWER_PHONE_CALLS", "RECORD_AUDIO", "NEARBY_WIFI_DEVICES", "ACCESS_LOCAL_NETWORK", "CAMERA",
        "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS", "READ_CALL_LOG", "WRITE_CALL_LOG", "READ_SMS", "SEND_SMS", "RECEIVE_SMS",
        "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION", "READ_CALENDAR", "WRITE_CALENDAR", "BODY_SENSORS",
        "ACTIVITY_RECOGNITION", "READ_MEDIA_AUDIO", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "UWB_RANGING")

    @Test fun everyPermissionOfNewEraHasItsOwnWords() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val asked = Regex("<uses-permission android:name=\"(android\\.permission\\.(\\w+))\"").findAll(manifest)
            .filter { it.groupValues[2] in dangerous }.map { it.groupValues[1] }.toList()
        assertTrue("the manifest was read", asked.size >= 9)
        assertEquals(emptyList<String>(), asked.filterNot(PermissionWords::known))
    }

    @Test fun oneThatALibraryBringsIsEnglishToo() =
        assertEquals("Body sensors" to "Managed in Android", PermissionWords.of("android.permission.BODY_SENSORS"))
}
