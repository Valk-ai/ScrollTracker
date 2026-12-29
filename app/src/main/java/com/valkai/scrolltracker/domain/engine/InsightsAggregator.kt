package com.valkai.scrolltracker.domain.engine

import com.valkai.scrolltracker.domain.model.RuleConfig
import com.valkai.scrolltracker.domain.model.ScrollEventRecord
import com.valkai.scrolltracker.domain.model.TrackedSurface
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

data class DailyBucket(
    val date: LocalDate,
    val mainFeedCount: Int,
    val reelsCount: Int,
    val underLimit: Boolean,
) {
    val totalCount: Int get() = mainFeedCount + reelsCount
}

data class HourlyBucket(
    val hour: Int,
    val totalCount: Int,
)

data class InsightsSummary(
    val days7: List<DailyBucket>,
    val days30: List<DailyBucket>,
    val hourlyBuckets: List<HourlyBucket>,
    val peakHour: Int?,
    val avgDailyFeed: Float,
    val avgDailyReels: Float,
    val currentStreakDays: Int,
    val bestStreakDays: Int,
    val totalEvents30d: Int,
    val daysWithinBudget30d: Int,
)

object InsightsAggregator {

    fun aggregate(
        events: List<ScrollEventRecord>,
        now: ZonedDateTime,
        dailyResetHour: Int,
        mainFeedDailyCap: Int,
        reelsDailyCap: Int,
        zoneId: ZoneId = now.zone,
    ): InsightsSummary {
        val todayLogical = LimitEvaluator.computeResetDayBounds(now, dailyResetHour).logicalDate
        val feedByDate = mutableMapOf<LocalDate, Int>()
        val reelsByDate = mutableMapOf<LocalDate, Int>()
        val hourCounts = IntArray(24)

        val oldestDate = todayLogical.minusDays(29)

        for (event in events) {
            val zdt = Instant.ofEpochMilli(event.timestampMs).atZone(zoneId)
            val logicalDate = LimitEvaluator.computeResetDayBounds(zdt, dailyResetHour).logicalDate
            if (logicalDate.isBefore(oldestDate) || logicalDate.isAfter(todayLogical)) continue

            when (event.surface) {
                TrackedSurface.MAIN_FEED -> feedByDate[logicalDate] = (feedByDate[logicalDate] ?: 0) + 1
                TrackedSurface.REELS -> reelsByDate[logicalDate] = (reelsByDate[logicalDate] ?: 0) + 1
            }
            hourCounts[zdt.hour]++
        }

        val days30 = (29 downTo 0).map { daysAgo ->
            val date = todayLogical.minusDays(daysAgo.toLong())
            val feed = feedByDate[date] ?: 0
            val reels = reelsByDate[date] ?: 0
            DailyBucket(
                date = date,
                mainFeedCount = feed,
                reelsCount = reels,
                underLimit = isUnderLimit(feed, reels, mainFeedDailyCap, reelsDailyCap),
            )
        }

        val days7 = days30.takeLast(7)
        val hourlyBuckets = (0..23).map { hour -> HourlyBucket(hour, hourCounts[hour]) }
        val peakBucket = hourlyBuckets.maxByOrNull { it.totalCount }
        val peakHour = if (peakBucket != null && peakBucket.totalCount > 0) peakBucket.hour else null

        val totalFeed30 = days30.sumOf { it.mainFeedCount }
        val totalReels30 = days30.sumOf { it.reelsCount }

        // Only count active window averages over days that have data (or 1 to avoid div-by-zero).
        val activeDays = days30.count { it.totalCount > 0 }.coerceAtLeast(1)

        var currentStreak = 0
        for (bucket in days30.asReversed()) {
            if (bucket.underLimit) currentStreak++ else break
        }

        var bestStreak = 0
        var running = 0
        for (bucket in days30) {
            if (bucket.underLimit) {
                running++
                if (running > bestStreak) bestStreak = running
            } else {
                running = 0
            }
        }

        return InsightsSummary(
            days7 = days7,
            days30 = days30,
            hourlyBuckets = hourlyBuckets,
            peakHour = peakHour,
            avgDailyFeed = totalFeed30.toFloat() / activeDays,
            avgDailyReels = totalReels30.toFloat() / activeDays,
            currentStreakDays = currentStreak,
            bestStreakDays = bestStreak,
            totalEvents30d = totalFeed30 + totalReels30,
            daysWithinBudget30d = days30.count { it.underLimit },
        )
    }

    private fun isUnderLimit(feedCount: Int, reelsCount: Int, feedCap: Int, reelsCap: Int): Boolean {
        val feedOk = when {
            feedCap == RuleConfig.CAP_DISABLED -> true
            feedCap == RuleConfig.CAP_ALWAYS_BLOCK -> feedCount == 0
            else -> feedCount <= feedCap
        }
        val reelsOk = when {
            reelsCap == RuleConfig.CAP_DISABLED -> true
            reelsCap == RuleConfig.CAP_ALWAYS_BLOCK -> reelsCount == 0
            else -> reelsCount <= reelsCap
        }
        return feedOk && reelsOk
    }
}
