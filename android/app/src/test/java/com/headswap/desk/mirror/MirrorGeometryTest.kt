package com.headswap.desk.mirror

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MirrorGeometryTest {
    @Test fun portraitPhoneUsesOnlyCenterOfWidescreenVideo() {
        val geometry = MirrorGeometry(1920, 1080, 1080, 2160, 0)
        assertEquals(MirrorGeometry.Point(540f, 1080f), geometry.map(960, 540))
        assertEquals(MirrorGeometry.Point(0f, 0f), geometry.map(690, 0))
        assertNull(geometry.map(689, 540))
        assertNull(geometry.map(1230, 540))
    }

    @Test fun landscapePhoneAllowsTouchInPictureAndRejectsTopAndBottomBars() {
        val geometry = MirrorGeometry(1600, 1000, 1920, 960, 1)
        assertEquals(MirrorGeometry.Point(960f, 480f), geometry.map(800, 500))
        assertNull(geometry.map(800, 99))
        assertNull(geometry.map(800, 900))
        assertNull(geometry.map(1600, 500))
    }

    @Test fun identicalDimensionsWithDifferentRotationInvalidateAnInProgressStroke() {
        val geometry = MirrorGeometry(1920, 1080, 1080, 2160, 0)
        assertNotEquals(geometry, geometry.copy(rotation = 2))
    }
}
