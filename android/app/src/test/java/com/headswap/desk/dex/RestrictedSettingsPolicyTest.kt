package com.headswap.desk.dex

import android.app.AppOpsManager
import com.headswap.desk.dex.RestrictedSettingsPolicy.At
import com.headswap.desk.dex.RestrictedSettingsPolicy.Hold
import com.headswap.desk.dex.RestrictedSettingsPolicy.Next
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestrictedSettingsPolicyTest {
    @Test fun whatAndroidReports() {
        assertEquals(Hold.NONE, RestrictedSettingsPolicy.hold(AppOpsManager.MODE_ALLOWED))
        assertEquals(Hold.NONE, RestrictedSettingsPolicy.hold(AppOpsManager.MODE_DEFAULT))
        assertEquals(Hold.NONE, RestrictedSettingsPolicy.hold(null))
        assertEquals(Hold.SILENT, RestrictedSettingsPolicy.hold(AppOpsManager.MODE_ERRORED))
        assertEquals(Hold.REFUSED, RestrictedSettingsPolicy.hold(AppOpsManager.MODE_IGNORED))
    }

    /** Android's menu item is there only after a refusal, so App info is never the first page. */
    @Test fun theAccessPageComesFirst() {
        assertEquals(Next.PAGE, RestrictedSettingsPolicy.next(At.ASKED, false, Hold.NONE))
        assertEquals(Next.PAGE, RestrictedSettingsPolicy.next(At.ASKED, false, Hold.SILENT))
        assertEquals(Next.GUIDE, RestrictedSettingsPolicy.next(At.ASKED, false, Hold.REFUSED))
    }

    @Test fun comingBackWithoutTheAccessShowsTheWayOut() {
        Hold.entries.forEach { assertEquals(Next.GUIDE, RestrictedSettingsPolicy.next(At.PAGE, false, it)) }
        assertEquals(Next.PAGE, RestrictedSettingsPolicy.next(At.APP_INFO, false, Hold.NONE))
        assertEquals(Next.GUIDE, RestrictedSettingsPolicy.next(At.APP_INFO, false, Hold.REFUSED))
    }

    @Test fun aGrantedAccessEndsIt() {
        for (at in At.entries) for (hold in Hold.entries) assertEquals(Next.DONE, RestrictedSettingsPolicy.next(at, true, hold))
    }

    @Test fun theNoticeIsOnlyForSomebodyWhoNeedsIt() {
        assertTrue(RestrictedSettingsPolicy.notice(wanted = true, granted = false, hidden = false))
        assertFalse(RestrictedSettingsPolicy.notice(wanted = false, granted = false, hidden = false))
        assertFalse(RestrictedSettingsPolicy.notice(wanted = true, granted = true, hidden = false))
        assertFalse(RestrictedSettingsPolicy.notice(wanted = true, granted = false, hidden = true))
    }
}
