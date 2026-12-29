package com.valkai.scrolltracker.domain.engine

import com.valkai.scrolltracker.domain.model.FocusSchedule
import com.valkai.scrolltracker.domain.model.LockDecision
import com.valkai.scrolltracker.domain.model.LockReason
import com.valkai.scrolltracker.domain.model.RuleConfig
import com.valkai.scrolltracker.domain.model.TrackedSurface
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

data class TrackingDayBounds(
    val logicalDate: LocalDate,
    val startEpochMs: Long,
    val endEpochMs: Long,
)

class SessionTracker {
    private var feedSessionCount = 0
    private var reelsSessionCount = 0
    private var lastFeedActivityMs = 0L
    private var lastReelsActivityMs = 0L
    private var feedCooldownUntilMs = 0L
    private var reelsCooldownUntilMs = 0L

    fun getCooldownUntilMs(surface: TrackedSurface): Long = when (surface) {
        TrackedSurface.MAIN_FEED -> feedCooldownUntilMs
        TrackedSurface.REELS -> reelsCooldownUntilMs
    }

    fun getCurrentSessionCount(surface: TrackedSurface, nowMs: Long, config: RuleConfig): Int {
        val gapMs = config.sessionCooldownMinutes.coerceAtLeast(1) * 60_000L
        return when (surface) {
            TrackedSurface.MAIN_FEED -> {
                if (lastFeedActivityMs > 0L && nowMs - lastFeedActivityMs >= gapMs) 0 else feedSessionCount
            }
            TrackedSurface.REELS -> {
                if (lastReelsActivityMs > 0L && nowMs - lastReelsActivityMs >= gapMs) 0 else reelsSessionCount
            }
        }
    }

    fun recordScroll(surface: TrackedSurface, nowMs: Long, config: RuleConfig) {
        val cooldownMs = config.sessionCooldownMinutes.coerceAtLeast(1) * 60_000L
        when (surface) {
            TrackedSurface.MAIN_FEED -> {
                if (lastFeedActivityMs > 0L && nowMs - lastFeedActivityMs >= cooldownMs) {
                    feedSessionCount = 0
                }
                if (nowMs >= feedCooldownUntilMs && feedCooldownUntilMs > 0L) {
                    feedCooldownUntilMs = 0L
                    feedSessionCount = 0
                }
                feedSessionCount++
                lastFeedActivityMs = nowMs
                if (config.sessionLimitsEnabled && config.sessionMainFeedCap > 0 &&
                    feedSessionCount >= config.sessionMainFeedCap
                ) {
                    feedCooldownUntilMs = nowMs + cooldownMs
                }
            }

            TrackedSurface.REELS -> {
                if (lastReelsActivityMs > 0L && nowMs - lastReelsActivityMs >= cooldownMs) {
                    reelsSessionCount = 0
                }
                if (nowMs >= reelsCooldownUntilMs && reelsCooldownUntilMs > 0L) {
                    reelsCooldownUntilMs = 0L
                    reelsSessionCount = 0
                }
                reelsSessionCount++
                lastReelsActivityMs = nowMs
                if (config.sessionLimitsEnabled && config.sessionReelsCap > 0 &&
                    reelsSessionCount >= config.sessionReelsCap
                ) {
                    reelsCooldownUntilMs = nowMs + cooldownMs
                }
            }
        }
    }

    fun clearExpiredCooldowns(nowMs: Long) {
        if (feedCooldownUntilMs > 0L && nowMs >= feedCooldownUntilMs) {
            feedCooldownUntilMs = 0L
            feedSessionCount = 0
        }
        if (reelsCooldownUntilMs > 0L && nowMs >= reelsCooldownUntilMs) {
            reelsCooldownUntilMs = 0L
            reelsSessionCount = 0
        }
    }

    fun reset() {
        feedSessionCount = 0
        reelsSessionCount = 0
        lastFeedActivityMs = 0L
        lastReelsActivityMs = 0L
        feedCooldownUntilMs = 0L
        reelsCooldownUntilMs = 0L
    }
}

object LimitEvaluator {

    private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun computeResetDayBounds(now: ZonedDateTime, resetHour: Int): TrackingDayBounds {
        val clampedReset = resetHour.coerceIn(0, 23)
        val logicalDate = if (now.hour < clampedReset) {
            now.toLocalDate().minusDays(1)
        } else {
            now.toLocalDate()
        }
        val zone = now.zone
        val start = logicalDate.atTime(LocalTime.of(clampedReset, 0)).atZone(zone)
        val end = logicalDate.plusDays(1).atTime(LocalTime.of(clampedReset, 0)).atZone(zone)
        return TrackingDayBounds(
            logicalDate = logicalDate,
            startEpochMs = start.toInstant().toEpochMilli(),
            endEpochMs = end.toInstant().toEpochMilli(),
        )
    }

    fun logicalDateFor(timestampMs: Long, resetHour: Int, zoneId: java.time.ZoneId): LocalDate {
        val zdt = java.time.Instant.ofEpochMilli(timestampMs).atZone(zoneId)
        return computeResetDayBounds(zdt, resetHour).logicalDate
    }

    fun findActiveSchedule(
        surface: TrackedSurface,
        schedules: List<FocusSchedule>,
        now: ZonedDateTime,
    ): FocusSchedule? {
        val minuteOfDay = now.hour * 60 + now.minute
        val todayBit = dayOfWeekBit(now.dayOfWeek)
        val yesterdayBit = dayOfWeekBit(now.dayOfWeek.minus(1))

        return schedules.firstOrNull { schedule ->
            if (!schedule.enabled) return@firstOrNull false
            val coversSurface = when (surface) {
                TrackedSurface.MAIN_FEED -> schedule.blockMainFeed
                TrackedSurface.REELS -> schedule.blockReels
            }
            if (!coversSurface) return@firstOrNull false

            val start = schedule.startMinutesOfDay
            val end = schedule.endMinutesOfDay

            when {
                start == end -> (schedule.daysOfWeekMask and todayBit) != 0
                start < end -> {
                    // Normal daytime window (e.g., 09:00–17:00)
                    (schedule.daysOfWeekMask and todayBit) != 0 &&
                        minuteOfDay in start until end
                }
                else -> {
                    // Overnight window crossing midnight (e.g., 22:00–07:00)
                    val inEveningPortion = (schedule.daysOfWeekMask and todayBit) != 0 && minuteOfDay >= start
                    val inMorningPortion = (schedule.daysOfWeekMask and yesterdayBit) != 0 && minuteOfDay < end
                    inEveningPortion || inMorningPortion
                }
            }
        }
    }

    fun evaluateLock(
        surface: TrackedSurface,
        dailyCount: Int,
        config: RuleConfig,
        schedules: List<FocusSchedule>,
        sessionCooldownUntilMs: Long,
        now: ZonedDateTime,
    ): LockDecision {
        if (config.trackingPaused) {
            return LockDecision.UNLOCKED
        }

        val nowMs = now.toInstant().toEpochMilli()

        // 1. Focus schedules.
        val activeSchedule = findActiveSchedule(surface, schedules, now)
        if (activeSchedule != null) {
            val endHour = (activeSchedule.endMinutesOfDay / 60).coerceIn(0, 23)
            val endMin = (activeSchedule.endMinutesOfDay % 60).coerceIn(0, 59)
            return LockDecision(
                isLocked = true,
                reason = LockReason.FOCUS_SCHEDULE,
                unlockTimeLabel = LocalTime.of(endHour, endMin).format(TIME_FORMATTER),
                activeScheduleName = activeSchedule.name,
            )
        }

        // 2. Daily cap (0 = always blocked, -1 = disabled).
        val cap = when (surface) {
            TrackedSurface.MAIN_FEED -> config.mainFeedDailyCap
            TrackedSurface.REELS -> config.reelsDailyCap
        }
        val bounds = computeResetDayBounds(now, config.dailyResetHour)
        if (cap == RuleConfig.CAP_ALWAYS_BLOCK) {
            return LockDecision(
                isLocked = true,
                reason = LockReason.DAILY_CAP,
                unlockTimeLabel = "Blocked in Limits",
            )
        }
        if (cap > 0 && dailyCount >= cap) {
            val resetTime = java.time.Instant.ofEpochMilli(bounds.endEpochMs)
                .atZone(now.zone)
                .toLocalTime()
                .format(TIME_FORMATTER)
            return LockDecision(
                isLocked = true,
                reason = LockReason.DAILY_CAP,
                unlockTimeLabel = resetTime,
                unlockAtEpochMs = bounds.endEpochMs,
            )
        }

        // 3. Per-session cooldown.
        if (config.sessionLimitsEnabled && sessionCooldownUntilMs > nowMs) {
            val unlockTime = java.time.Instant.ofEpochMilli(sessionCooldownUntilMs)
                .atZone(now.zone)
                .toLocalTime()
                .format(TIME_FORMATTER)
            return LockDecision(
                isLocked = true,
                reason = LockReason.SESSION_COOLDOWN,
                unlockTimeLabel = unlockTime,
                unlockAtEpochMs = sessionCooldownUntilMs,
            )
        }

        return LockDecision.UNLOCKED
    }

    fun dayOfWeekBit(dayOfWeek: DayOfWeek): Int = 1 shl (dayOfWeek.value - 1)
}
