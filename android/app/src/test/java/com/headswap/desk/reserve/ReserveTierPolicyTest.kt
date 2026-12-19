package com.headswap.desk.reserve

import com.headswap.desk.desktop.DesktopAppCatalog
import com.headswap.desk.dex.DexAutoConnectPolicy
import org.junit.Assert.*
import org.junit.Test

class ReserveTierPolicyTest {
    private fun app(pkg: String, cls: String = "Main", label: String = pkg, enabled: Boolean = true, exported: Boolean = true) =
        DesktopAppCatalog.Entry(pkg, cls, label, enabled, exported)
    @Test fun zeroAllowsManualButNeverAutomatic() {
        assertFalse(ReserveTierPolicy.pro(0))
        assertFalse(ReserveTierPolicy.pro(-1))
        assertFalse(ReserveTierPolicy.automatic(false, true))
        assertFalse(ReserveTierPolicy.mayStart(false, false, false))
        assertTrue(ReserveTierPolicy.mayStart(false, true, false))
    }
    @Test fun positiveUnlocksAutomaticOnlyWithConsent() {
        assertTrue(ReserveTierPolicy.pro(1))
        assertTrue(ReserveTierPolicy.automatic(true, true))
        assertFalse(ReserveTierPolicy.automatic(true, false))
        assertTrue(ReserveTierPolicy.mayStart(true, false, false))
    }
    @Test fun expiryNeverDisconnectsActiveSession() {
        assertTrue(ReserveTierPolicy.mayStart(false, false, true))
    }
    @Test fun basicEntriesAreOnlyOneMapAndDefaultDialer() {
        val map = app("com.google.android.apps.maps")
        val phone = app("com.samsung.android.dialer")
        val valid = listOf(app("fake.maps", label = "Maps"), app("com.waze"), map, phone, app("com.google.android.dialer"), app("youtube"))
        assertEquals(listOf(map, phone), ReserveTierPolicy.basicEntries(valid, phone.packageName, null, emptyMap()))
    }
    @Test fun selectsCanonicalComponentAndDoesNotTrustSpoofedLabels() {
        val map = app("com.waze", "Real")
        val dialer = app("custom.dialer")
        assertEquals(listOf(map, dialer), ReserveTierPolicy.basicEntries(
            listOf(app("com.waze", "Alias"), map, dialer, app("evil", label = "Phone")),
            dialer.packageName, "com.waze", mapOf(map.packageName to "Real")))
    }
    @Test fun unavailableAppsDoNotGetReplacedByArbitraryApps() {
        assertTrue(ReserveTierPolicy.basicEntries(listOf(app("com.waze", enabled = false),
            app("com.google.android.dialer", exported = false), app("youtube")),
            null, null, emptyMap()).isEmpty())
    }
    @Test fun earnedReserveRearmsInitialManualStateButNotExplicitStop() {
        val p = DexAutoConnectPolicy()
        p.manual = true
        assertTrue(p.stopped)
        p.manual = false
        assertFalse(p.stopped)
        p.manual = true
        p.stop()
        p.manual = false
        assertTrue(p.stopped)
    }
}
