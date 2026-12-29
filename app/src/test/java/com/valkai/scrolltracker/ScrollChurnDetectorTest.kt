package com.valkai.scrolltracker

import com.valkai.scrolltracker.domain.engine.ScrollChurnDetector
import com.valkai.scrolltracker.domain.model.TrackedSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScrollChurnDetectorTest {

    @Test
    fun detectsBurstAboveThresholdAndRespectsCooldown() {
        val detector = ScrollChurnDetector(
            windowMs = 3_000L,
            burstThreshold = 5,
            alertCooldownMs = 60_000L,
        )

        // Normal pace: 5 events inside 3s stays at threshold (no alert).
        for (i in 0 until 5) {
            assertNull(detector.recordAndCheckBurst(TrackedSurface.MAIN_FEED, nowMs = 1_000L + i * 200L))
        }

        // 6th event inside 3s triggers burst alert.
        assertEquals(6, detector.recordAndCheckBurst(TrackedSurface.MAIN_FEED, nowMs = 2_200L))

        // Cooldown suppresses repeated alerts inside 60s.
        assertNull(detector.recordAndCheckBurst(TrackedSurface.MAIN_FEED, nowMs = 2_400L))
        assertNull(detector.recordAndCheckBurst(TrackedSurface.MAIN_FEED, nowMs = 20_000L))

        // After 60s cooldown, a new burst alerts again.
        for (i in 0 until 5) {
            assertNull(detector.recordAndCheckBurst(TrackedSurface.MAIN_FEED, nowMs = 65_000L + i * 100L))
        }
        assertEquals(6, detector.recordAndCheckBurst(TrackedSurface.MAIN_FEED, nowMs = 65_600L))
    }
}
