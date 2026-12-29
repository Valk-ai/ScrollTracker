package com.valkai.scrolltracker

import com.valkai.scrolltracker.domain.engine.SmartFeedLockController
import com.valkai.scrolltracker.domain.engine.SmartLockState
import com.valkai.scrolltracker.domain.engine.StrictFrictionPolicy
import com.valkai.scrolltracker.domain.model.DetectedSurface
import com.valkai.scrolltracker.domain.model.FocusSchedule
import com.valkai.scrolltracker.domain.model.RuleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartFeedLockAndStrictPolicyTest {

    @Test
    fun smartFeedLockStaysArmedThenTriggersOnGraceScrollAndResetsOnDms() {
        val controller = SmartFeedLockController(dmGraceWindowMs = 3_000L)

        // Arrival on Main Feed while locked stays ARMED (user can tap DMs/Profile freely).
        assertEquals(
            SmartLockState.ARMED,
            controller.onSurfaceUpdate(DetectedSurface.MAIN_FEED, isSurfaceLocked = true, nowMs = 0L),
        )

        // Small accidental scroll stays ARMED.
        assertEquals(
            SmartLockState.ARMED,
            controller.onFeedDownwardScroll(
                deltaY = 200,
                viewportHeightPx = 1000,
                graceFraction = 0.25f,
                isMainFeedLocked = true,
                nowMs = 100L,
            ),
        )

        // Crossing 250px triggers full blocker overlay.
        assertEquals(
            SmartLockState.TRIGGERED,
            controller.onFeedDownwardScroll(
                deltaY = 80,
                viewportHeightPx = 1000,
                graceFraction = 0.25f,
                isMainFeedLocked = true,
                nowMs = 200L,
            ),
        )

        // Pressing "Go to DMs" enters 3s grace window.
        assertEquals(SmartLockState.DM_NAVIGATION_GRACE, controller.onGoToDmsClicked(nowMs = 1000L))
        assertEquals(
            SmartLockState.DM_NAVIGATION_GRACE,
            controller.onSurfaceUpdate(DetectedSurface.MAIN_FEED, isSurfaceLocked = true, nowMs = 2500L),
        )

        // Reaching DMs (IGNORED) resets to IDLE.
        assertEquals(
            SmartLockState.IDLE,
            controller.onSurfaceUpdate(DetectedSurface.IGNORED, isSurfaceLocked = false, nowMs = 2600L),
        )
    }

    @Test
    fun reelsLockTriggersImmediately() {
        val controller = SmartFeedLockController()
        assertEquals(
            SmartLockState.TRIGGERED,
            controller.onSurfaceUpdate(DetectedSurface.REELS, isSurfaceLocked = true, nowMs = 0L),
        )
    }

    @Test
    fun triggerNowTransitionsDirectlyToTriggered() {
        val controller = SmartFeedLockController()
        controller.onSurfaceUpdate(DetectedSurface.MAIN_FEED, isSurfaceLocked = true, nowMs = 0L)
        assertEquals(SmartLockState.ARMED, controller.state)
        assertEquals(SmartLockState.TRIGGERED, controller.triggerNow())
        assertEquals(SmartLockState.TRIGGERED, controller.state)
    }

    @Test
    fun strictFrictionPolicyFlagsAllRelaxationsAndAllowsTighteningInstantly() {
        val base = RuleConfig(
            mainFeedDailyCap = 30,
            reelsDailyCap = 15,
            sessionLimitsEnabled = true,
            sessionMainFeedCap = 15,
            sessionReelsCap = 10,
            sessionCooldownMinutes = 20,
            smartFeedGraceFraction = 0.25f,
            trackingPaused = false,
        )

        // Relaxations require cooldown.
        assertNotNull(StrictFrictionPolicy.requiresCooldownForRuleChange(base, base.copy(mainFeedDailyCap = 35)))
        assertNotNull(StrictFrictionPolicy.requiresCooldownForRuleChange(base, base.copy(reelsDailyCap = -1)))
        assertNotNull(StrictFrictionPolicy.requiresCooldownForRuleChange(base, base.copy(trackingPaused = true)))
        assertNotNull(StrictFrictionPolicy.requiresCooldownForRuleChange(base, base.copy(sessionLimitsEnabled = false)))
        assertNotNull(StrictFrictionPolicy.requiresCooldownForRuleChange(base, base.copy(sessionCooldownMinutes = 10)))
        assertNotNull(StrictFrictionPolicy.requiresCooldownForRuleChange(base, base.copy(smartFeedGraceFraction = 0.40f)))

        // Tightening is instant.
        assertNull(StrictFrictionPolicy.requiresCooldownForRuleChange(base, base.copy(mainFeedDailyCap = 20)))
        assertNull(StrictFrictionPolicy.requiresCooldownForRuleChange(base, base.copy(reelsDailyCap = 0)))
        assertNull(StrictFrictionPolicy.requiresCooldownForRuleChange(base, base.copy(sessionCooldownMinutes = 30)))
        assertNull(StrictFrictionPolicy.requiresCooldownForRuleChange(base, base.copy(smartFeedGraceFraction = 0.15f)))

        // Schedule policies.
        val active = FocusSchedule(
            id = "s1",
            name = "Work",
            enabled = true,
            startMinutesOfDay = 9 * 60,
            endMinutesOfDay = 17 * 60,
            blockMainFeed = true,
            blockReels = true,
        )
        assertTrue(StrictFrictionPolicy.requiresCooldownForScheduleToggle(wasEnabled = true, willBeEnabled = false))
        assertFalse(StrictFrictionPolicy.requiresCooldownForScheduleToggle(wasEnabled = false, willBeEnabled = true))
        assertTrue(StrictFrictionPolicy.requiresCooldownForScheduleDelete(active))
        assertFalse(StrictFrictionPolicy.requiresCooldownForScheduleDelete(active.copy(enabled = false)))
        assertTrue(StrictFrictionPolicy.requiresCooldownForScheduleEdit(active, active.copy(blockReels = false)))
        assertFalse(StrictFrictionPolicy.requiresCooldownForScheduleEdit(active, active.copy(endMinutesOfDay = 18 * 60)))
    }
}
