package com.valkai.scrolltracker.domain.engine

import com.valkai.scrolltracker.domain.model.FocusSchedule
import com.valkai.scrolltracker.domain.model.RuleConfig

/**
 * Determines whether a settings edit relaxes protection and therefore requires
 * the 30-second Strict mode countdown hold-screen. Tightening is always instant.
 */
object StrictFrictionPolicy {

    const val COOLDOWN_SECONDS = 30

    /**
     * Returns a human-readable explanation if the change relaxes limits, or null if instant.
     */
    fun requiresCooldownForRuleChange(old: RuleConfig, new: RuleConfig): String? {
        if (!old.trackingPaused && new.trackingPaused) {
            return "Pausing tracking"
        }
        if (isCapRelaxed(old.mainFeedDailyCap, new.mainFeedDailyCap)) {
            return "Relaxing Main Feed daily limit"
        }
        if (isCapRelaxed(old.reelsDailyCap, new.reelsDailyCap)) {
            return "Relaxing Reels daily limit"
        }
        if (old.sessionLimitsEnabled && !new.sessionLimitsEnabled) {
            return "Disabling per-session limits"
        }
        if (old.sessionLimitsEnabled && new.sessionLimitsEnabled) {
            if (new.sessionMainFeedCap > old.sessionMainFeedCap) {
                return "Raising Main Feed session cap"
            }
            if (new.sessionReelsCap > old.sessionReelsCap) {
                return "Raising Reels session cap"
            }
            if (new.sessionCooldownMinutes < old.sessionCooldownMinutes) {
                return "Shortening session cooldown"
            }
        }
        if (new.smartFeedGraceFraction > old.smartFeedGraceFraction + 0.001f) {
            return "Relaxing Smart Feed Lock sensitivity"
        }
        return null
    }

    fun requiresCooldownForScheduleToggle(wasEnabled: Boolean, willBeEnabled: Boolean): Boolean =
        wasEnabled && !willBeEnabled

    fun requiresCooldownForScheduleDelete(schedule: FocusSchedule): Boolean =
        schedule.enabled

    fun requiresCooldownForScheduleEdit(old: FocusSchedule, new: FocusSchedule): Boolean {
        if (!old.enabled) return false
        if (!new.enabled) return true
        if (old.blockMainFeed && !new.blockMainFeed) return true
        if (old.blockReels && !new.blockReels) return true

        // Check if any previously covered day bit was removed.
        val removedDays = old.daysOfWeekMask and new.daysOfWeekMask.inv()
        if (removedDays != 0) return true

        // Check if duration covered shrunk.
        if (coveredMinutes(new) < coveredMinutes(old)) return true

        return false
    }

    private fun isCapRelaxed(oldCap: Int, newCap: Int): Boolean {
        if (oldCap == newCap) return false
        if (oldCap == RuleConfig.CAP_DISABLED) return false // Already unlimited; anything else tightens.
        if (newCap == RuleConfig.CAP_DISABLED) return true  // Disabling a cap relaxes.
        return newCap > oldCap
    }

    private fun coveredMinutes(schedule: FocusSchedule): Int {
        val start = schedule.startMinutesOfDay
        val end = schedule.endMinutesOfDay
        return when {
            start == end -> 24 * 60
            start < end -> end - start
            else -> (24 * 60 - start) + end
        }
    }
}
