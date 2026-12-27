package com.headswap.desk.dex

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionAnswerTest {
    @Test fun afterTheFirstRefusalAndroidStillAsks() =
        assertFalse(PermissionAnswer.onlyInSettings(granted = false, mayExplain = true))

    @Test fun afterTheSecondRefusalOnlyTheSettingsHelp() {
        assertTrue(PermissionAnswer.onlyInSettings(granted = false, mayExplain = false))
        assertFalse("The driver has just answered a question", PermissionAnswer.withoutQuestion(false, mightExplain = true, mayExplain = false))
        assertTrue("From then on Android doesn't ask", PermissionAnswer.withoutQuestion(false, mightExplain = false, mayExplain = false))
    }

    @Test fun whatIsAllowedNeedsNoSettings() {
        assertFalse(PermissionAnswer.onlyInSettings(granted = true, mayExplain = false))
        assertFalse(PermissionAnswer.withoutQuestion(true, mightExplain = false, mayExplain = false))
    }

    @Test fun aQuestionNobodySawIsNoRefusal() {
        assertTrue(PermissionAnswer.interrupted(intArrayOf()))
        assertFalse(PermissionAnswer.interrupted(intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED)))
    }
}
