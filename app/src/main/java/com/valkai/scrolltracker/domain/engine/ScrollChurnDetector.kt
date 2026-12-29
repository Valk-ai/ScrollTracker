package com.valkai.scrolltracker.domain.engine

import com.valkai.scrolltracker.domain.model.TrackedSurface

/**
 * Detects abnormal burst counting (e.g. >5 counts within 3 seconds on the same surface),
 * indicating a broken selector or UI layout churn after an Instagram app update.
 */
class ScrollChurnDetector(
    private val windowMs: Long = 3_000L,
    private val burstThreshold: Int = 5,
    private val alertCooldownMs: Long = 60_000L,
) {
    private val timestampsBySurface = mutableMapOf<TrackedSurface, ArrayDeque<Long>>()
    private val lastAlertMsBySurface = mutableMapOf<TrackedSurface, Long>()

    fun recordAndCheckBurst(surface: TrackedSurface, nowMs: Long): Int? {
        val window = timestampsBySurface.getOrPut(surface) { ArrayDeque() }
        window.addLast(nowMs)
        while (window.isNotEmpty() && nowMs - window.first() > windowMs) {
            window.removeFirst()
        }
        if (window.size > burstThreshold) {
            val lastAlert = lastAlertMsBySurface[surface] ?: Long.MIN_VALUE
            if (lastAlert == Long.MIN_VALUE || nowMs - lastAlert >= alertCooldownMs) {
                lastAlertMsBySurface[surface] = nowMs
                return window.size
            }
        }
        return null
    }

    fun reset() {
        timestampsBySurface.clear()
        lastAlertMsBySurface.clear()
    }
}
