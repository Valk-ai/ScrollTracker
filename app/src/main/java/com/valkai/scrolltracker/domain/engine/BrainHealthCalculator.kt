package com.valkai.scrolltracker.domain.engine

import com.valkai.scrolltracker.domain.model.BrainHealthResult
import com.valkai.scrolltracker.domain.model.HealthBand
import com.valkai.scrolltracker.domain.model.RuleConfig
import kotlin.math.roundToInt

/**
 * Calculates combined daily Brain Health (0–100%).
 * - Weighted 60% Reels / 40% Main Feed when both caps are positive.
 * - Uses 100% of the sole active cap when the other is disabled (-1) or always-blocked (0).
 * - Always-blocked (0) with 0 watched does NOT penalize Brain Health.
 */
object BrainHealthCalculator {

    private const val REELS_WEIGHT = 0.60f
    private const val FEED_WEIGHT = 0.40f

    fun calculate(
        mainFeedCount: Int,
        reelsCount: Int,
        mainFeedCap: Int,
        reelsCap: Int,
    ): BrainHealthResult {
        val feedRatio: Float? = when {
            mainFeedCap > 0 -> (mainFeedCount.toFloat() / mainFeedCap).coerceIn(0f, 1f)
            mainFeedCap == RuleConfig.CAP_ALWAYS_BLOCK && mainFeedCount > 0 -> 1f
            else -> null
        }

        val reelsRatio: Float? = when {
            reelsCap > 0 -> (reelsCount.toFloat() / reelsCap).coerceIn(0f, 1f)
            reelsCap == RuleConfig.CAP_ALWAYS_BLOCK && reelsCount > 0 -> 1f
            else -> null
        }

        val drain = when {
            feedRatio != null && reelsRatio != null ->
                REELS_WEIGHT * reelsRatio + FEED_WEIGHT * feedRatio
            feedRatio != null -> feedRatio
            reelsRatio != null -> reelsRatio
            mainFeedCount == 0 && reelsCount == 0 -> 0f
            else -> {
                val refFeed = (mainFeedCount.toFloat() / RuleConfig.DEFAULT_MAIN_FEED_DAILY_CAP).coerceIn(0f, 1f)
                val refReels = (reelsCount.toFloat() / RuleConfig.DEFAULT_REELS_DAILY_CAP).coerceIn(0f, 1f)
                REELS_WEIGHT * refReels + FEED_WEIGHT * refFeed
            }
        }.coerceIn(0f, 1f)

        val scorePercent = ((1f - drain) * 100f).roundToInt().coerceIn(0, 100)
        val band = when {
            scorePercent >= 50 -> HealthBand.HEALTHY
            scorePercent >= 25 -> HealthBand.CAUTION
            else -> HealthBand.CRITICAL
        }

        return BrainHealthResult(
            scorePercent = scorePercent,
            band = band,
            mainFeedRatio = feedRatio,
            reelsRatio = reelsRatio,
        )
    }

    /**
     * Surface pill/progress ring band based on percentage of cap consumed:
     * - green (<75%), amber (75–99%), red (>=100% or always blocked at 0).
     */
    fun usageBand(count: Int, cap: Int): HealthBand = when {
        cap == RuleConfig.CAP_ALWAYS_BLOCK -> HealthBand.CRITICAL
        cap == RuleConfig.CAP_DISABLED -> HealthBand.HEALTHY
        else -> {
            val ratio = count.toFloat() / cap.coerceAtLeast(1)
            when {
                ratio < 0.75f -> HealthBand.HEALTHY
                ratio < 1.0f -> HealthBand.CAUTION
                else -> HealthBand.CRITICAL
            }
        }
    }
}
