package com.valkai.scrolltracker.domain.engine

import com.valkai.scrolltracker.domain.model.DetectedSurface

enum class SmartLockState {
    IDLE,
    ARMED,
    TRIGGERED,
    DM_NAVIGATION_GRACE,
}

/**
 * State machine for Smart Feed Lock:
 * - Main Feed while locked starts ARMED so the user can tap DMs or Profile freely.
 * - Scrolling downward past viewportHeight * graceFraction (or passing a new post) triggers TRIGGERED.
 * - Reels while locked triggers TRIGGERED immediately.
 * - Navigating to IGNORED (DMs/Profile/Stories/Explore) or leaving Instagram resets to IDLE.
 * - Tapping "Go to DMs" grants a 3-second grace window so the blocker doesn't re-pop mid-navigation.
 */
class SmartFeedLockController(
    private val dmGraceWindowMs: Long = 3_000L,
) {
    var state: SmartLockState = SmartLockState.IDLE
        private set

    private var accumulatedGraceScrollPx = 0
    private var dmGraceUntilMs = 0L

    fun onSurfaceUpdate(
        surface: DetectedSurface,
        isSurfaceLocked: Boolean,
        nowMs: Long,
    ): SmartLockState {
        if (state == SmartLockState.DM_NAVIGATION_GRACE) {
            if (nowMs < dmGraceUntilMs) {
                if (surface == DetectedSurface.IGNORED) {
                    resetToIdle()
                }
                return state
            } else {
                state = SmartLockState.IDLE
            }
        }

        when (surface) {
            DetectedSurface.IGNORED, DetectedSurface.UNKNOWN -> {
                if (surface == DetectedSurface.IGNORED) {
                    resetToIdle()
                } else if (!isSurfaceLocked) {
                    resetToIdle()
                }
            }

            DetectedSurface.REELS -> {
                if (isSurfaceLocked) {
                    state = SmartLockState.TRIGGERED
                    accumulatedGraceScrollPx = 0
                } else {
                    resetToIdle()
                }
            }

            DetectedSurface.MAIN_FEED -> {
                if (!isSurfaceLocked) {
                    resetToIdle()
                } else if (state == SmartLockState.IDLE) {
                    state = SmartLockState.ARMED
                    accumulatedGraceScrollPx = 0
                }
            }
        }
        return state
    }

    fun onFeedDownwardScroll(
        deltaY: Int,
        viewportHeightPx: Int,
        graceFraction: Float,
        isMainFeedLocked: Boolean,
        postTransitionDetected: Boolean = false,
        nowMs: Long = 0L,
    ): SmartLockState {
        if (!isMainFeedLocked) {
            resetToIdle()
            return state
        }
        if (state == SmartLockState.DM_NAVIGATION_GRACE && nowMs < dmGraceUntilMs) {
            return state
        }
        if (state == SmartLockState.TRIGGERED) {
            return state
        }
        if (state == SmartLockState.IDLE || state == SmartLockState.DM_NAVIGATION_GRACE) {
            state = SmartLockState.ARMED
            accumulatedGraceScrollPx = 0
        }

        if (postTransitionDetected) {
            state = SmartLockState.TRIGGERED
            accumulatedGraceScrollPx = 0
            return state
        }

        if (deltaY > 0) {
            accumulatedGraceScrollPx += deltaY
            val threshold = (viewportHeightPx.coerceAtLeast(1) * graceFraction.coerceIn(0.05f, 0.8f))
                .toInt()
                .coerceAtLeast(1)
            if (accumulatedGraceScrollPx >= threshold) {
                state = SmartLockState.TRIGGERED
                accumulatedGraceScrollPx = 0
            }
        }
        return state
    }

    fun triggerNow(): SmartLockState {
        state = SmartLockState.TRIGGERED
        accumulatedGraceScrollPx = 0
        return state
    }

    fun onGoToDmsClicked(nowMs: Long): SmartLockState {
        state = SmartLockState.DM_NAVIGATION_GRACE
        dmGraceUntilMs = nowMs + dmGraceWindowMs
        accumulatedGraceScrollPx = 0
        return state
    }

    fun onLeftTrackedApp() {
        resetToIdle()
    }

    private fun resetToIdle() {
        state = SmartLockState.IDLE
        accumulatedGraceScrollPx = 0
        dmGraceUntilMs = 0L
    }
}
