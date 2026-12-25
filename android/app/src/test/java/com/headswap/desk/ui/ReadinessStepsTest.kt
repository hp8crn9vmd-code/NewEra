package com.headswap.desk.ui

import com.headswap.desk.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReadinessStepsTest {
    private val ids get() = Readiness.STEPS.map { it.id }

    @Test
    fun unknownSourcesFollowsAaDev() {
        assertEquals(ids.indexOf(StepId.AA_DEV) + 1, ids.indexOf(StepId.AA_UNKNOWN))
    }

    @Test
    fun everyStepListedOnceAndKeysUnique() {
        assertEquals(StepId.values().toSet(), ids.toSet())
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(StepId.values().size, StepId.values().map { it.key }.toSet().size)
    }

    @Test
    fun unknownSourcesIsOptionalAndManual() {
        val s = Readiness.info(StepId.AA_UNKNOWN)
        assertEquals("aa_unknown", s.id.key)
        // "Already done" moves on and sets the manual mark; the step requires nothing and does not block onboarding
        assertEquals(R.string.onb_already_done, s.skip)
        assertEquals(R.string.step_aa_unknown_hint, s.hint)
        assertNull(s.extra)
        assertEquals(R.string.step_aa_unknown_short, s.short)
    }

    @Test
    fun serverStepIsManualWithoutExtra() {
        // there is no accessibility service: the step is done only by the manual "Got it" mark
        val s = Readiness.info(StepId.AUTOSTART)
        assertEquals(R.string.onb_got_it, s.skip)
        assertEquals(R.string.step_autostart_primary, s.primary)
        assertNull(s.extra)
    }

    @Test
    fun onlyCarStepHasBodyInsteadOfList() {
        for (s in Readiness.STEPS) {
            if (s.id == StepId.CAR) {
                assertNull(s.list)
                assertEquals(R.string.step_car_body, s.body)
            } else {
                assertNotNull(s.id.key, s.list)
                assertNull(s.id.key, s.body)
            }
        }
    }

    @Test
    fun extraOnlyOnBackgroundStep() {
        assertEquals(listOf(StepId.BACKGROUND), Readiness.STEPS.filter { it.extra != null }.map { it.id })
        // steps 1 and 5 without a hint
        assertNull(Readiness.info(StepId.AA_DEV).hint)
        assertNull(Readiness.info(StepId.BACKGROUND).hint)
    }

    @Test
    fun carIsLastAndSkippable() {
        assertEquals(StepId.CAR, ids.last())
        assertEquals(StepId.FIRST, ids[ids.size - 2])
        assertEquals(R.string.onb_skip, Readiness.info(StepId.CAR).skip)
    }
}
