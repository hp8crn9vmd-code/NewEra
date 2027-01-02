package com.headswap.desk.link.carlink

import carlinkpro.Step
import carlinkpro.sdk.Reason
import com.headswap.desk.aa.DesktopResolution
import com.headswap.desk.aa.DesktopVideoSelection
import org.aionlink.iccoa.NetworkMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KnownHeadUnitsTest {
    private val byd = KnownHeadUnit("wifi:1", "0a0b", "11:22:33:44:55:66", "BYD CarLink", NetworkMode.ACCESS_POINT, paired = true)
    private val toyota = KnownHeadUnit("wifi:2", null, "AA:BB:CC:DD:EE:FF", "RAV4", NetworkMode.P2P, paired = true)

    @Test fun aHeadUnitIsKnownByItsTokenAlthoughItsAddressIsNew() {
        assertEquals(byd, HeadUnitBook.find(listOf(toyota, byd), "0a0b", "77:77:77:77:77:77", ""))
    }

    @Test fun withoutATokenTheAddressDecidesAndThenAnUnmistakableName() {
        val units = listOf(byd, toyota)
        assertEquals(toyota, HeadUnitBook.find(units, null, "aa:bb:cc:dd:ee:ff", "another name"))
        assertEquals(toyota, HeadUnitBook.find(units, null, "77:77:77:77:77:77", " RAV4 "))
        assertNull(HeadUnitBook.find(units, null, "77:77:77:77:77:77", ""))
        assertNull("two cars of one name", HeadUnitBook.find(units + toyota.copy(id = "wifi:3", address = "00"), null, "77:77:77:77:77:77", "RAV4"))
        assertNull("another car of the same brand", HeadUnitBook.find(units, "ffff", "77:77:77:77:77:77", "BYD CarLink"))
    }

    @Test fun theBookSurvivesTheEndOfTheAppAndDoesNotGrowForever() {
        assertEquals(listOf(byd, toyota), HeadUnitBook.read(HeadUnitBook.write(listOf(byd, toyota))))
        assertTrue(HeadUnitBook.read(null).isEmpty() && HeadUnitBook.read("no json").isEmpty() && HeadUnitBook.read("[1,{}]").isEmpty())
        var units = listOf(byd)
        repeat(20) { units = HeadUnitBook.put(units, toyota.copy(id = "wifi:x$it")) }
        assertEquals(HeadUnitBook.MOST, units.size)
        assertEquals("wifi:x19", units.first().id)
        assertEquals(1, HeadUnitBook.put(listOf(byd), byd.copy(name = "new")).size)
    }

    /** The driver closes CarLink on the car screen; the head unit goes on announcing itself. */
    @Test fun aHeadUnitThatWasLeftComesBackOnlyAfterItWasSilent() {
        val atHand = CarLinkAtHand()
        assertTrue(atHand.heard("a", 0))
        atHand.hold("a", 1_000)
        for (at in 2_000L..120_000L step 2_000L) assertFalse(atHand.heard("a", at))
        assertTrue("another head unit", atHand.heard("b", 120_000))
        assertTrue(atHand.heard("a", 120_000 + CarLinkAtHand.AWAY_MS))
        assertTrue(atHand.heard("a", 121_000 + CarLinkAtHand.AWAY_MS))
        atHand.hold("a", 200_000)
        atHand.clear() // Connect, or the car has come anew.
        assertTrue(atHand.heard("a", 200_001))
    }

    @Test fun theEndOfAWirelessConnectionSaysWhereToLook() {
        assertEquals(CarLinkText.end(Reason.LOST), CarLinkText.end(Reason.LOST, Step.BLUETOOTH))
        val texts = listOf(Step.BLUETOOTH, Step.NETWORK, Step.PICTURE).map { CarLinkText.end(Reason.TIMEOUT, it, air = true) }
        assertEquals(3, texts.distinct().size)
        assertEquals(CarLinkText.end(Reason.TIMEOUT), texts.last())
        assertNotEquals(CarLinkText.end(Reason.DENIED), texts.first())
    }

    @Test fun aPinForAWirelessConnectionHasSixDigits() {
        assertTrue(HeadUnitPin.accepts("012345"))
        for (bad in listOf("", "12345", "1234567", "12345a", "\u0660\u0661\u0662\u0663\u0664\u0665")) assertFalse(bad, HeadUnitPin.accepts(bad))
    }

    private fun selection(resolution: DesktopResolution) = DesktopVideoSelection(resolution, 0)

    @Test fun thePictureHasTheShapeOfTheCarScreen() {
        val auto = selection(DesktopResolution.AUTO)
        assertEquals(1280 to 800, CarLinkPictureSize.size(1280, 800, auto, 0)) // BYD Qin PLUS DM-i 2023, DiLink 4.0
        assertEquals(1920 to 1080, CarLinkPictureSize.size(1920, 1080, auto, 0))
        assertEquals(1080 to 1920, CarLinkPictureSize.size(1080, 1920, auto, 1)) // A turned screen
        assertNull("no usable size", CarLinkPictureSize.size(0, 0, auto, 0))
        assertEquals(1280 to 720, CarLinkPictureSize.size(1920, 1080, selection(DesktopResolution.R1280_720), 0))
    }

    @Test fun aHeadUnitThatHangsUpOnItsOwnSizeGetsTheAgreedOne() {
        fun end(reason: Reason, steady: Boolean = false) = CarLinkEnd(reason, "", steady)
        var count = 0
        count = CarLinkPictureSize.hangUps(count, end(Reason.LOST), true, 4)
        count = CarLinkPictureSize.hangUps(count, end(Reason.DISCONNECTED), true, 4) // the driver
        count = CarLinkPictureSize.hangUps(count, null, true, 4)
        count = CarLinkPictureSize.hangUps(count, end(Reason.LOST), false, 4)
        count = CarLinkPictureSize.hangUps(count, end(Reason.LOST), true, 300)
        assertEquals(1, count)
        assertEquals(0, CarLinkPictureSize.hangUps(count, end(Reason.LOST, steady = true), true, 300))
        count = CarLinkPictureSize.hangUps(count, end(Reason.INVALID), true, 2)
        assertNull(CarLinkPictureSize.size(1920, 1080, selection(DesktopResolution.AUTO), count))
    }
}
