package com.valkai.scrolltracker

import com.valkai.scrolltracker.domain.engine.BrainHealthCalculator
import com.valkai.scrolltracker.domain.engine.LimitEvaluator
import com.valkai.scrolltracker.domain.engine.SessionTracker
import com.valkai.scrolltracker.domain.model.FocusSchedule
import com.valkai.scrolltracker.domain.model.HealthBand
import com.valkai.scrolltracker.domain.model.LockReason
import com.valkai.scrolltracker.domain.model.RuleConfig
import com.valkai.scrolltracker.domain.model.TrackedSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class BrainHealthAndLimitsTest {

    private val zone = ZoneId.of("UTC")

    @Test
    fun calculates6040WeightedBrainHealthAndHandlesCapZeroAndDisabled() {
        // Both caps active: Reels 100% full (15/15 -> 0.60 drain), Feed 0% (0/30 -> 0.00 drain) => 40% health.
        val reelsFull = BrainHealthCalculator.calculate(
            mainFeedCount = 0,
            reelsCount = 15,
            mainFeedCap = 30,
            reelsCap = 15,
        )
        assertEquals(40, reelsFull.scorePercent)

        // Feed full (30/30 -> 0.40 drain), Reels empty => 60% health.
        val feedFull = BrainHealthCalculator.calculate(
            mainFeedCount = 30,
            reelsCount = 0,
            mainFeedCap = 30,
            reelsCap = 15,
        )
        assertEquals(60, feedFull.scorePercent)

        // Reels always-blocked (0) with 0 watched must NOT penalize Brain Health!
        val reelsBlockedClean = BrainHealthCalculator.calculate(
            mainFeedCount = 0,
            reelsCount = 0,
            mainFeedCap = 30,
            reelsCap = 0,
        )
        assertEquals(100, reelsBlockedClean.scorePercent)
        assertEquals(HealthBand.HEALTHY, reelsBlockedClean.band)

        // Reels disabled (-1) -> 100% driven by Main Feed (15/30 = 50%).
        val feedOnly = BrainHealthCalculator.calculate(
            mainFeedCount = 15,
            reelsCount = 99,
            mainFeedCap = 30,
            reelsCap = -1,
        )
        assertEquals(50, feedOnly.scorePercent)
    }

    @Test
    fun usageBandThresholdsMatch75And100Percent() {
        assertEquals(HealthBand.HEALTHY, BrainHealthCalculator.usageBand(22, 30)) // 73.3%
        assertEquals(HealthBand.CAUTION, BrainHealthCalculator.usageBand(23, 30)) // 76.7%
        assertEquals(HealthBand.CRITICAL, BrainHealthCalculator.usageBand(30, 30)) // 100%
        assertEquals(HealthBand.CRITICAL, BrainHealthCalculator.usageBand(0, 0)) // always block
        assertEquals(HealthBand.HEALTHY, BrainHealthCalculator.usageBand(100, -1)) // disabled
    }

    @Test
    fun customResetHourAssignsEarlyMorningToPreviousLogicalDay() {
        val twoAm = ZonedDateTime.of(2026, 5, 10, 2, 0, 0, 0, zone)
        val bounds = LimitEvaluator.computeResetDayBounds(twoAm, resetHour = 4)
        assertEquals(LocalDate.of(2026, 5, 9), bounds.logicalDate)

        val fiveAm = ZonedDateTime.of(2026, 5, 10, 5, 0, 0, 0, zone)
        val bounds2 = LimitEvaluator.computeResetDayBounds(fiveAm, resetHour = 4)
        assertEquals(LocalDate.of(2026, 5, 10), bounds2.logicalDate)
    }

    @Test
    fun overnightFocusScheduleMatchesAcrossMidnightUsingPreviousDayMask() {
        // Active Monday night 22:00 -> Tuesday 07:00
        val mondayOnlyBedtime = FocusSchedule(
            id = "bed",
            name = "Monday Bedtime",
            enabled = true,
            startMinutesOfDay = 22 * 60,
            endMinutesOfDay = 7 * 60,
            daysOfWeekMask = LimitEvaluator.dayOfWeekBit(DayOfWeek.MONDAY),
            blockMainFeed = true,
            blockReels = true,
        )

        val tuesday2Am = ZonedDateTime.of(2026, 5, 12, 2, 0, 0, 0, zone) // 2026-05-12 is Tuesday
        assertEquals(DayOfWeek.TUESDAY, tuesday2Am.dayOfWeek)
        assertNotNull(LimitEvaluator.findActiveSchedule(TrackedSurface.MAIN_FEED, listOf(mondayOnlyBedtime), tuesday2Am))

        val tuesday8Am = ZonedDateTime.of(2026, 5, 12, 8, 0, 0, 0, zone)
        assertNull(LimitEvaluator.findActiveSchedule(TrackedSurface.MAIN_FEED, listOf(mondayOnlyBedtime), tuesday8Am))

        val wednesday2Am = ZonedDateTime.of(2026, 5, 13, 2, 0, 0, 0, zone)
        assertNull(LimitEvaluator.findActiveSchedule(TrackedSurface.MAIN_FEED, listOf(mondayOnlyBedtime), wednesday2Am))
    }

    @Test
    fun sessionTrackerTriggersCooldownAndResetsAfterExpiry() {
        val rules = RuleConfig(
            mainFeedDailyCap = 100,
            sessionLimitsEnabled = true,
            sessionMainFeedCap = 3,
            sessionCooldownMinutes = 10,
        )
        val tracker = SessionTracker()
        val t0 = ZonedDateTime.of(2026, 5, 12, 12, 0, 0, 0, zone)
        val t0Ms = t0.toInstant().toEpochMilli()

        tracker.recordScroll(TrackedSurface.MAIN_FEED, t0Ms, rules)
        tracker.recordScroll(TrackedSurface.MAIN_FEED, t0Ms + 5_000L, rules)
        assertEquals(0L, tracker.getCooldownUntilMs(TrackedSurface.MAIN_FEED))

        tracker.recordScroll(TrackedSurface.MAIN_FEED, t0Ms + 10_000L, rules)
        val cooldownUntil = tracker.getCooldownUntilMs(TrackedSurface.MAIN_FEED)
        assertTrue(cooldownUntil > t0Ms)

        val duringCooldown = LimitEvaluator.evaluateLock(
            surface = TrackedSurface.MAIN_FEED,
            dailyCount = 3,
            config = rules,
            schedules = emptyList(),
            sessionCooldownUntilMs = cooldownUntil,
            now = t0.plusMinutes(2),
        )
        assertTrue(duringCooldown.isLocked)
        assertEquals(LockReason.SESSION_COOLDOWN, duringCooldown.reason)

        val afterCooldown = LimitEvaluator.evaluateLock(
            surface = TrackedSurface.MAIN_FEED,
            dailyCount = 3,
            config = rules,
            schedules = emptyList(),
            sessionCooldownUntilMs = cooldownUntil,
            now = t0.plusMinutes(15),
        )
        assertFalse(afterCooldown.isLocked)
    }
}
