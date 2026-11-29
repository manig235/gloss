package io.github.manig235.gloss.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingLogicTest {

    @Test fun stepOrderFollowsSpec() {
        assertEquals(listOf(Step.WELCOME, Step.SOURCES, Step.TOPICS, Step.NOTIFY, Step.LOGIN), Step.entries.toList())
        assertEquals(Step.SOURCES, OnboardingLogic.next(Step.WELCOME))
        assertNull(OnboardingLogic.next(Step.LOGIN))
        assertNull(OnboardingLogic.previous(Step.WELCOME))
        assertEquals(Step.TOPICS, OnboardingLogic.previous(Step.NOTIFY))
    }

    @Test fun progressGrowsToOne() {
        assertEquals(0.2f, OnboardingLogic.progress(Step.WELCOME), 1e-6f)
        assertEquals(1f, OnboardingLogic.progress(Step.LOGIN), 1e-6f)
    }

    @Test fun needsAtLeastOneSourceAndTopic() {
        assertFalse(OnboardingLogic.canProceed(Step.SOURCES, emptySet(), setOf("world")))
        assertTrue(OnboardingLogic.canProceed(Step.SOURCES, setOf("bbc"), emptySet()))
        assertFalse(OnboardingLogic.canProceed(Step.TOPICS, setOf("bbc"), emptySet()))
        assertTrue(OnboardingLogic.canProceed(Step.TOPICS, emptySet(), setOf("science")))
        assertTrue(OnboardingLogic.canProceed(Step.NOTIFY, emptySet(), emptySet()))
    }

    @Test fun formatTime() {
        assertEquals("오전 7:30", OnboardingLogic.formatTime(7 * 60 + 30))
        assertEquals("오전 12:00", OnboardingLogic.formatTime(0))
        assertEquals("오후 12:05", OnboardingLogic.formatTime(12 * 60 + 5))
        assertEquals("오후 11:59", OnboardingLogic.formatTime(23 * 60 + 59))
    }

    @Test fun twelveHourRoundTrip() {
        for (m in listOf(0, 30, 7 * 60 + 30, 12 * 60, 12 * 60 + 1, 13 * 60, 23 * 60 + 59)) {
            val (am, h, min) = OnboardingLogic.toTwelveHour(m)
            assertEquals(m, OnboardingLogic.fromTwelveHour(am, h, min))
        }
        assertEquals(Triple(true, 12, 0), OnboardingLogic.toTwelveHour(0))
        assertEquals(Triple(false, 12, 0), OnboardingLogic.toTwelveHour(12 * 60))
        assertEquals(Triple(true, 7, 30), OnboardingLogic.toTwelveHour(7 * 60 + 30))
    }
}
