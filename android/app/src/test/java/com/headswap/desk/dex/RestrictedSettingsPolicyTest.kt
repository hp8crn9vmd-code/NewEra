package com.headswap.desk.dex

import android.app.AppOpsManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestrictedSettingsPolicyTest {
    @Test fun allowedAndDefaultModesMeanTheSwitchIsOn() {
        assertTrue(RestrictedSettingsPolicy.allowed(AppOpsManager.MODE_ALLOWED))
        assertTrue(RestrictedSettingsPolicy.allowed(AppOpsManager.MODE_DEFAULT))
        assertFalse(RestrictedSettingsPolicy.allowed(AppOpsManager.MODE_ERRORED))
        assertFalse(RestrictedSettingsPolicy.allowed(AppOpsManager.MODE_IGNORED))
    }

    @Test fun onlyBlocksWhileNotificationAccessIsStillMissing() {
        assertTrue(RestrictedSettingsPolicy.blocking(allowed = false, notificationAccessGranted = false))
        assertFalse(RestrictedSettingsPolicy.blocking(allowed = false, notificationAccessGranted = true))
        assertFalse(RestrictedSettingsPolicy.blocking(allowed = true, notificationAccessGranted = false))
        assertFalse(RestrictedSettingsPolicy.blocking(allowed = null, notificationAccessGranted = false))
    }

    @Test fun allowedOpWithoutNotificationAccessIsUnknownNotDone() {
        assertTrue(RestrictedSettingsPolicy.status(allowed = true, notificationAccessGranted = true) == true)
        assertTrue(RestrictedSettingsPolicy.status(allowed = true, notificationAccessGranted = false) == null)
        assertTrue(RestrictedSettingsPolicy.status(allowed = null, notificationAccessGranted = false) == null)
        assertTrue(RestrictedSettingsPolicy.status(allowed = false, notificationAccessGranted = false) == false)
    }
}
