package com.headswap.desk

import org.junit.Assert.*
import org.junit.Test

class SettingsSummaryTest {
    @Test fun showsTheChangedSettingsInOneLine() {
        assertEquals("SETTINGS changed: desktop_fps=FPS30, metaMusic=true, note=a b", SettingsSummary.line(mapOf(
            "aa" to mapOf("metaMusic" to true, "note" to "a\nb"), "headswap_dex" to mapOf("desktop_fps" to "FPS30"))))
        assertEquals("SETTINGS changed: none", SettingsSummary.line(mapOf("aa" to emptyMap<String, Any>())))
    }

    @Test fun nothingAboutTheNetworkAKeyOrThePersonsAppsIsWritten() {
        val hidden = listOf("host", "pairing_port", "connect_port", "has_paired", "adb_key_lifetime_before",
            "auto_reactivation_key", "app_scales", "wifiPass", "ssid", "token", "lastHuAt")
        assertEquals("SETTINGS changed: none", SettingsSummary.line(mapOf("headswap_dex" to hidden.associateWith { "secret" })))
    }
}
