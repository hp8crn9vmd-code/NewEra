package com.headswap.desk.dex

import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherEntryTest {
    private fun entry(inManifest: Boolean = true, exported: Boolean = true, app: Boolean = true) = ActivityInfo().also {
        it.enabled = inManifest
        it.exported = exported
        it.applicationInfo = ApplicationInfo().also { info -> info.enabled = app }
    }

    @Test fun `an icon that its app switched on later can be opened`() {
        assertTrue(entry(inManifest = false).canBeStarted())
        assertTrue(entry().canBeStarted())
    }

    @Test fun `a private entry and a switched off app stay closed`() {
        assertFalse(entry(exported = false).canBeStarted())
        assertFalse(entry(app = false).canBeStarted())
    }
}
