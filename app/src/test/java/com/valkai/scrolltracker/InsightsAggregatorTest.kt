package com.valkai.scrolltracker

import com.valkai.scrolltracker.domain.engine.InsightsAggregator
import com.valkai.scrolltracker.domain.model.CountingMethod
import com.valkai.scrolltracker.domain.model.ScrollEventRecord
import com.valkai.scrolltracker.domain.model.TrackedSurface
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class InsightsAggregatorTest {

    private val zone = ZoneId.of("UTC")

    @Test
    fun aggregates7And30DayBucketsPeakHourAveragesAndStreaks() {
        val now = ZonedDateTime.of(2026, 5, 15, 18, 0, 0, 0, zone)

        fun ev(daysAgo: Long, hour: Int, surface: TrackedSurface, idx: Int): ScrollEventRecord {
            val ts = now.minusDays(daysAgo).withHour(hour).withMinute(15).toInstant().toEpochMilli()
            return ScrollEventRecord(
                id = "e-$daysAgo-$hour-$surface-$idx",
                appPackage = "com.instagram.android",
                surface = surface,
                timestampMs = ts,
                sessionId = "s-$daysAgo",
                countingMethod = CountingMethod.POST_FINGERPRINT,
            )
        }

        val events = buildList {
            // 3 days ago: over Feed limit (cap 2) -> breaks streak before 2 days ago!
            repeat(3) { add(ev(3, 21, TrackedSurface.MAIN_FEED, it)) }
            // 2 days ago: 1 Feed + 1 Reel (under limits)
            add(ev(2, 21, TrackedSurface.MAIN_FEED, 0))
            add(ev(2, 21, TrackedSurface.REELS, 0))
            // Today: 1 Feed (under limits)
            add(ev(0, 12, TrackedSurface.MAIN_FEED, 0))
        }

        val summary = InsightsAggregator.aggregate(
            events = events,
            now = now,
            dailyResetHour = 0,
            mainFeedDailyCap = 2,
            reelsDailyCap = 2,
            zoneId = zone,
        )

        assertEquals(7, summary.days7.size)
        assertEquals(30, summary.days30.size)
        assertEquals(21, summary.peakHour) // 5 events at hour 21 vs 1 at hour 12
        assertEquals(6, summary.totalEvents30d)
        assertEquals(3, summary.currentStreakDays) // 2 days ago, 1 day ago, today
        assertEquals(26, summary.bestStreakDays) // 29 days ago..4 days ago = 26 consecutive days under limit!
        assertEquals(5f / 3f, summary.avgDailyFeed, 0.01f)
        assertEquals(1f / 3f, summary.avgDailyReels, 0.01f)
    }
}
