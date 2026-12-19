package com.headswap.desk.gemini

import android.app.Notification
import com.headswap.desk.gemini.GeminiLivePolicy.ControlKind
import com.headswap.desk.gemini.GeminiLivePolicy.Provider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiLivePolicyTest {
    private val ongoing = Notification.FLAG_ONGOING_EVENT
    private val gemini = GeminiLivePolicy.GEMINI_PACKAGE
    private val google = GeminiLivePolicy.GOOGLE_PACKAGE

    @Test fun callStyleGeminiNotificationIsLive() {
        assertTrue(GeminiLivePolicy.isLiveNotification(gemini, ongoing, Notification.CATEGORY_CALL, null, "Gemini", "Listening", 2))
        assertTrue(GeminiLivePolicy.isLiveNotification(gemini, ongoing, null, "android.app.Notification\$CallStyle", "Gemini", null, 2))
        assertTrue(GeminiLivePolicy.isLiveNotification(gemini, ongoing, null, null, "Live", "", 1))
    }

    @Test fun ordinaryOrDismissibleNotificationsAreNotLive() {
        assertFalse(GeminiLivePolicy.isLiveNotification(gemini, 0, Notification.CATEGORY_CALL, null, "Live", null, 2))
        assertFalse(GeminiLivePolicy.isLiveNotification(gemini, ongoing, null, null, "Gemini", "Your image is ready", 1))
        assertFalse(GeminiLivePolicy.isLiveNotification(gemini, ongoing, Notification.CATEGORY_CALL, null, "Live", null, 0))
        assertFalse(GeminiLivePolicy.isLiveNotification("com.whatsapp", ongoing, Notification.CATEGORY_CALL, null, "Live", null, 2))
    }

    @Test fun googleAppNeedsGeminiOrLiveWording() {
        assertTrue(GeminiLivePolicy.isLiveNotification(google, ongoing, null, null, "Gemini Live", null, 2))
        assertTrue(GeminiLivePolicy.isLiveNotification(google, ongoing, Notification.CATEGORY_CALL, null, "Gemini", null, 2))
        assertFalse(GeminiLivePolicy.isLiveNotification(google, ongoing, Notification.CATEGORY_CALL, null, "Sound search", null, 1))
    }

    @Test fun providersPreferGeminiAppAndLive() {
        val list = listOf(
            Provider(google, "com.google.SearchWidget", "Google search"),
            Provider(google, "com.google.GeminiWidget", "Gemini"),
            Provider(gemini, "x.Small", "Gemini"),
            Provider(gemini, "x.Live", "Gemini Live"),
            Provider("other", "x.Gemini", "Gemini clone"),
        )
        assertEquals(listOf("x.Live", "x.Small", "com.google.GeminiWidget"),
            GeminiLivePolicy.geminiProviders(list).map { it.className })
    }

    @Test fun controlKinds() {
        assertEquals(ControlKind.END, GeminiLivePolicy.controlKind("End"))
        assertEquals(ControlKind.END, GeminiLivePolicy.controlKind("Hang up"))
        assertEquals(ControlKind.PAUSE, GeminiLivePolicy.controlKind("Hold"))
        assertEquals(ControlKind.RESUME, GeminiLivePolicy.controlKind("Resume"))
        assertEquals(ControlKind.OTHER, GeminiLivePolicy.controlKind("Share screen"))
    }

    @Test fun dimsOnlyOnNewSessionDuringCarDrive() {
        assertTrue(GeminiLivePolicy.shouldDim(false, true, true, true))
        assertFalse(GeminiLivePolicy.shouldDim(true, true, true, true))
        assertFalse(GeminiLivePolicy.shouldDim(false, true, false, true))
        assertFalse(GeminiLivePolicy.shouldDim(false, true, true, false))
        assertFalse(GeminiLivePolicy.shouldDim(false, false, true, true))
    }
}
