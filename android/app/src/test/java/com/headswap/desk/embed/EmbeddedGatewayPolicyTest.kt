package com.headswap.desk.embed

import com.headswap.desk.dex.DesktopModePolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class EmbeddedGatewayPolicyTest {
    @Test fun panelLaunchCanOnlyUseTheHostsDistinctAndroidDesktopChild() {
        val mode = DesktopModePolicy.ANDROID_DESKTOP
        EmbeddedGatewayPolicy.requireComponentChild(mode, false, 8, 8, 9)
        for (badMode in listOf(DesktopModePolicy.DRIVEDECK, DesktopModePolicy.SAMSUNG_DEX))
            rejected { EmbeddedGatewayPolicy.requireComponentChild(badMode, false, 8, 8, 9) }
        org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            EmbeddedGatewayPolicy.requireComponentChild(mode, true, 8, 8, 9)
        }
        rejected { EmbeddedGatewayPolicy.requireComponentChild(mode, false, 7, 8, 9) }
        rejected { EmbeddedGatewayPolicy.requireComponentChild(mode, false, 0, 0, 9) }
        for (child in listOf(-1, 0, 8)) org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            EmbeddedGatewayPolicy.requireComponentChild(mode, false, 8, 8, child)
        }
    }

    @Test fun settingsLauncherIsEligibleButNeitherDesktopCanEmbedItself() {
        val host = "com.headswap.desk"
        assertTrue(EmbeddedGatewayPolicy.allowsLauncherPackage("com.android.settings", host))
        assertTrue(EmbeddedGatewayPolicy.allowsLauncherPackage("org.example.music", host))
        assertFalse(EmbeddedGatewayPolicy.allowsLauncherPackage(host, host))
        assertFalse(EmbeddedGatewayPolicy.allowsLauncherPackage(DesktopModePolicy.DRIVEDECK_PACKAGE, host))
    }

    @Test fun onlyTheHostUidMayOpenFullscreenUnderEitherManagedProfile() {
        for (mode in listOf(DesktopModePolicy.DRIVEDECK, DesktopModePolicy.ANDROID_DESKTOP)) {
            EmbeddedGatewayPolicy.requireFullscreenCaller(mode, 10111, 10111)
            for (uid in listOf(0, 2000, 10112)) org.junit.Assert.assertThrows(SecurityException::class.java) {
                EmbeddedGatewayPolicy.requireFullscreenCaller(mode, uid, 10111)
            }
        }
        for (mode in listOf(DesktopModePolicy.SAMSUNG_DEX, -1, 3, Int.MAX_VALUE)) {
            org.junit.Assert.assertThrows(SecurityException::class.java) {
                EmbeddedGatewayPolicy.requireFullscreenCaller(mode, 10111, 10111)
            }
        }
    }
    @Test fun onlyCurrentPositiveDriveDeckParentCanHostEmbeddedApps() {
        EmbeddedGatewayPolicy.requireParent(DesktopModePolicy.DRIVEDECK, 12, 12)
        for ((requested, owned) in listOf(0 to 0, 0 to 12, -1 to 12, 12 to -1, 12 to 0, 12 to 13)) {
            rejected { EmbeddedGatewayPolicy.requireParent(DesktopModePolicy.DRIVEDECK, requested, owned) }
        }
        for (mode in listOf(DesktopModePolicy.ANDROID_DESKTOP, DesktopModePolicy.SAMSUNG_DEX, -1, 3)) {
            rejected { EmbeddedGatewayPolicy.requireParent(mode, 12, 12) }
        }
    }

    @Test fun headswapPaneCannotBorrowDriveDeckOrPhoneDisplay() {
        val mode = DesktopModePolicy.ANDROID_DESKTOP
        EmbeddedGatewayPolicy.requireParent(mode, 12, 12, ownDesktop = true)
        rejected { EmbeddedGatewayPolicy.requireParent(mode, 0, 0, ownDesktop = true) }
        rejected { EmbeddedGatewayPolicy.requireParent(mode, 11, 12, ownDesktop = true) }
        rejected { EmbeddedGatewayPolicy.requireParent(DesktopModePolicy.DRIVEDECK, 12, 12, ownDesktop = true) }
        rejected { EmbeddedGatewayPolicy.requireParent(DesktopModePolicy.SAMSUNG_DEX, 12, 12, ownDesktop = true) }
    }

    @Test fun usableTileAndBoundarySizesRemainAccepted() {
        EmbeddedGatewayPolicy.requireGeometry(128, 128, 120)
        EmbeddedGatewayPolicy.requireGeometry(1600, 900, 320)
        EmbeddedGatewayPolicy.requireGeometry(960, 800, 160)
        EmbeddedGatewayPolicy.requireGeometry(640, 800, 160)
        EmbeddedGatewayPolicy.requireGeometry(1884, 1752, 316)
        EmbeddedGatewayPolicy.requireGeometry(3200, 1800, 640)
        EmbeddedGatewayPolicy.requireGeometry(3840, 2160, 1280)
        EmbeddedGatewayPolicy.requireGeometry(2160, 3840, 1280) // An upright car screen: as many pixels, the other way round.
        EmbeddedGatewayPolicy.requireGeometry(128, 128, 96)
    }

    @Test fun eachGeometryAxisRejectsOversizedOrInvalidSurfaceRequests() {
        for (width in listOf(Int.MIN_VALUE, -1, 0, 127, 3841, Int.MAX_VALUE)) {
            rejected { EmbeddedGatewayPolicy.requireGeometry(width, 800, 160) }
        }
        for (height in listOf(Int.MIN_VALUE, -1, 0, 127, 3841, Int.MAX_VALUE)) {
            rejected { EmbeddedGatewayPolicy.requireGeometry(640, height, 160) }
        }
        for ((width, height) in listOf(2161 to 2161, 3840 to 2161, 2161 to 3840)) {
            rejected { EmbeddedGatewayPolicy.requireGeometry(width, height, 160) }
        }
        for (density in listOf(-1, 0, 95, 1281, Int.MAX_VALUE)) {
            rejected { EmbeddedGatewayPolicy.requireGeometry(640, 800, density) }
        }
    }

    @Test fun thirdOrUnaccountedLeaseCannotBeAllocated() {
        EmbeddedGatewayPolicy.requireCanAllocate(0)
        EmbeddedGatewayPolicy.requireCanAllocate(1)
        for (count in listOf(-1, 2, 3, Int.MAX_VALUE)) {
            rejected { EmbeddedGatewayPolicy.requireCanAllocate(count) }
        }
    }

    @Test fun renamedApkAndNestedActivityClassDoNotNeedMatchingNamespaces() {
        EmbeddedGatewayPolicy.requireComponent("ru.drivedeck.headswap", "ru.drivedeck.launcher.MainActivity")
        EmbeddedGatewayPolicy.requireComponent("org.example.maps", "org.example.ui.Main\$Directions")
    }

    @Test fun everyNameThatAndroidInstallsCanBeOpened() {
        for (cls in listOf("org.example.Icon2.1", "org.example.Main-Dark", "org.example.alias.2024",
            "org.example.\u0413\u043b\u0430\u0432\u043d\u0430\u044f", "o.\u4e3b\u9875", "a.\u0627", "o.\ud83d\ude97", "o.a\$b._c")) {
            EmbeddedGatewayPolicy.requireComponent("org.example.maps", cls)
            assertTrue(cls, com.headswap.desk.dex.EmbeddedDisplayPolicy.launchCommand(9, 8, 0, "org.example.maps", cls)
                .last() == "org.example.maps/$cls")
        }
    }

    @Test fun componentArgumentsCannotContainOptionsOrImplicitTargets() {
        for (pkg in listOf("", " org.example.maps", "org.example.maps ", "--user", "org.example/maps",
            "org.example;id", "org.example\nother")) {
            rejected { EmbeddedGatewayPolicy.requireComponent(pkg, "org.example.Main") }
        }
        for (cls in listOf("", ".Main", "Main", "org.example/.Main", "org.example.Main --display 0",
            "org.example.Main;id", "org.example.Main\nother", "org.example.Main\u00a0x", "org.example.Main\u2028x",
            "org.example.Main\u3000x", "org.example.\ud83d", "-org.example.Main", "org..Main", "org.example.")) {
            rejected { EmbeddedGatewayPolicy.requireComponent("org.example.maps", cls) }
        }
    }

    private fun rejected(block: () -> Unit) {
        try {
            block()
            fail("Unsafe embedded display request was accepted")
        } catch (_: IllegalArgumentException) { }
    }
}
