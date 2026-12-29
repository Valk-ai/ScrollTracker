package com.valkai.scrolltracker

import com.valkai.scrolltracker.domain.engine.ReelsCounter
import com.valkai.scrolltracker.domain.model.CountingMethod
import com.valkai.scrolltracker.domain.model.UiNodeSnapshot
import com.valkai.scrolltracker.domain.model.ViewIdConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReelsCounterTest {

    private val config = ViewIdConfig()

    private fun reelSnapshot(authorHash: Long, dynamicHash: Long = 0L): UiNodeSnapshot = UiNodeSnapshot(
        children = listOf(
            UiNodeSnapshot(viewIdEntry = "clips_video_container", contentDescHash = dynamicHash),
            UiNodeSnapshot(viewIdEntry = "clips_ufi_component", contentDescHash = dynamicHash + 1L),
            UiNodeSnapshot(viewIdEntry = "clips_author_username", contentDescHash = authorHash),
        ),
    )

    @Test
    fun ignoresReelsSkippedUnderDebounceAndCommitsAfterDwell() {
        val counter = ReelsCounter(dwellDebounceMs = 300L)

        // Reel A arrives at t=0 -> pending.
        assertTrue(counter.onReelsState(reelSnapshot(100L), config, nowMs = 0L).isEmpty())

        // Still under 300ms -> not committed.
        assertTrue(counter.pollPendingCommit(nowMs = 200L).isEmpty())

        // User skips Reel A at 220ms to Reel B -> Reel A never counted!
        assertTrue(counter.onReelsState(reelSnapshot(200L), config, nowMs = 220L).isEmpty())

        // Stays on Reel B for >= 300ms -> commits Reel B once.
        val committed = counter.pollPendingCommit(nowMs = 550L)
        assertEquals(1, committed.size)
        assertEquals(CountingMethod.REEL_TRANSITION, committed[0].method)
    }

    @Test
    fun suppressesBounceBackToImmediatelyPreviousReel() {
        val counter = ReelsCounter(dwellDebounceMs = 300L)

        // Commit Reel 1
        counter.onReelsState(reelSnapshot(1L), config, nowMs = 0L)
        assertEquals(1, counter.pollPendingCommit(nowMs = 400L).size)

        // Commit Reel 2
        counter.onReelsState(reelSnapshot(2L), config, nowMs = 1000L)
        assertEquals(1, counter.pollPendingCommit(nowMs = 1400L).size)

        // Bounce back to Reel 1 -> suppressed!
        counter.onReelsState(reelSnapshot(1L), config, nowMs = 2000L)
        assertTrue(counter.pollPendingCommit(nowMs = 2500L).isEmpty())

        // Move to fresh Reel 3 -> counted!
        counter.onReelsState(reelSnapshot(3L), config, nowMs = 3000L)
        assertEquals(1, counter.pollPendingCommit(nowMs = 3400L).size)
    }

    @Test
    fun countsEveryVerticalPagerIndexAdvanceEvenWithNoisyDynamicContainers() {
        val counter = ReelsCounter(dwellDebounceMs = 300L)

        // Reel 0 starts
        assertTrue(
            counter.onReelsState(
                root = reelSnapshot(authorHash = 10L, dynamicHash = 1000L),
                config = config,
                pagerIndex = 0,
                nowMs = 0L,
                isVerticalPagerScroll = true,
            ).isEmpty(),
        )
        // Dynamic video/UFI mutations every 100ms MUST NOT reset the dwell timer!
        assertTrue(
            counter.onReelsState(
                root = reelSnapshot(authorHash = 10L, dynamicHash = 2000L),
                config = config,
                pagerIndex = -1,
                nowMs = 100L,
            ).isEmpty(),
        )
        assertTrue(
            counter.onReelsState(
                root = reelSnapshot(authorHash = 10L, dynamicHash = 3000L),
                config = config,
                pagerIndex = -1,
                nowMs = 200L,
            ).isEmpty(),
        )
        // At 350ms, swiping directly to Reel 1 commits Reel 0 immediately!
        val swipeTo1 = counter.onReelsState(
            root = reelSnapshot(authorHash = 20L, dynamicHash = 4000L),
            config = config,
            pagerIndex = 1,
            nowMs = 350L,
            isVerticalPagerScroll = true,
        )
        assertEquals(1, swipeTo1.size)

        // Rapid chain: swipe to Reel 2 at 700ms commits Reel 1; swipe to Reel 3 at 1050ms commits Reel 2!
        assertEquals(
            1,
            counter.onReelsState(
                root = reelSnapshot(authorHash = 30L, dynamicHash = 5000L),
                config = config,
                pagerIndex = 2,
                nowMs = 700L,
                isVerticalPagerScroll = true,
            ).size,
        )
        assertEquals(
            1,
            counter.onReelsState(
                root = reelSnapshot(authorHash = 40L, dynamicHash = 6000L),
                config = config,
                pagerIndex = 3,
                nowMs = 1050L,
                isVerticalPagerScroll = true,
            ).size,
        )
        assertEquals(1, counter.pollPendingCommit(nowMs = 1400L).size)
    }

    @Test
    fun hashesNestedAuthorDescendantsWhenPagerIndexUnavailable() {
        val counter = ReelsCounter(dwellDebounceMs = 300L)

        fun nestedReel(hash: Long): UiNodeSnapshot = UiNodeSnapshot(
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "clips_author_username",
                    children = listOf(
                        UiNodeSnapshot(
                            viewIdEntry = "level_1",
                            children = listOf(
                                UiNodeSnapshot(
                                    viewIdEntry = "level_2",
                                    children = listOf(
                                        UiNodeSnapshot(viewIdEntry = "level_3_text", contentDescHash = hash),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )

        assertTrue(counter.onReelsState(nestedReel(77L), config, pagerIndex = -1, nowMs = 0L).isEmpty())
        assertEquals(1, counter.pollPendingCommit(nowMs = 350L).size)

        assertTrue(counter.onReelsState(nestedReel(88L), config, pagerIndex = -1, nowMs = 500L).isEmpty())
        assertEquals(1, counter.pollPendingCommit(nowMs = 850L).size)
    }

    @Test
    fun skipsSponsoredReelsAdsWithoutCountingTowardCap() {
        val counter = ReelsCounter(dwellDebounceMs = 300L)

        fun adReelSnapshot(authorHash: Long): UiNodeSnapshot = UiNodeSnapshot(
            children = listOf(
                UiNodeSnapshot(viewIdEntry = "clips_author_username", contentDescHash = authorHash),
                UiNodeSnapshot(viewIdEntry = "clips_sponsored_label", isSponsoredMarker = true),
            ),
        )

        // Reel 1 starts at t=0.
        assertTrue(counter.onReelsState(reelSnapshot(10L), config, pagerIndex = 0, nowMs = 0L, isVerticalPagerScroll = true).isEmpty())

        // Swiping to an ad at t=400 commits Reel 1 (total = 1) and ignores the ad.
        val onAd = counter.onReelsState(adReelSnapshot(99L), config, pagerIndex = 1, nowMs = 400L, isVerticalPagerScroll = true)
        assertEquals(1, onAd.size)
        assertTrue(counter.pollPendingCommit(nowMs = 1000L).isEmpty())

        // Swiping to Reel 2 counts Reel 2 once (total = 2).
        assertTrue(counter.onReelsState(reelSnapshot(20L), config, pagerIndex = 2, nowMs = 1200L, isVerticalPagerScroll = true).isEmpty())
        assertEquals(1, counter.pollPendingCommit(nowMs = 1600L).size)
    }

    @Test
    fun doesNotDoubleCountWhenMigratingFromAuthorHashToPagerIndex() {
        val counter = ReelsCounter(dwellDebounceMs = 300L)

        // Initial Reels entry before scrolling commits Reel 0 via authorHash.
        assertTrue(counter.onReelsState(reelSnapshot(55L), config, pagerIndex = -1, nowMs = 0L).isEmpty())
        assertEquals(1, counter.pollPendingCommit(nowMs = 400L).size)

        // First vertical pager scroll reports pagerIndex=0 -> must migrate key without double-counting.
        assertTrue(
            counter.onReelsState(
                root = reelSnapshot(55L),
                config = config,
                pagerIndex = 0,
                nowMs = 500L,
                isVerticalPagerScroll = true,
            ).isEmpty(),
        )
        assertTrue(counter.pollPendingCommit(nowMs = 900L).isEmpty())

        // Advancing to pagerIndex=1 counts +1.
        assertTrue(
            counter.onReelsState(
                root = reelSnapshot(66L),
                config = config,
                pagerIndex = 1,
                nowMs = 1000L,
                isVerticalPagerScroll = true,
            ).isEmpty(),
        )
        assertEquals(1, counter.pollPendingCommit(nowMs = 1400L).size)
    }

    @Test
    fun recognizesSponsoredReelPrefixAndStandaloneAdBadge() {
        assertTrue(
            com.valkai.scrolltracker.service.NodeSnapshotMapper.isSponsoredLabel(
                "Sponsored Reel by netflix. Watch now on Netflix and stream the new season",
            ),
        )
        assertTrue(com.valkai.scrolltracker.service.NodeSnapshotMapper.isSponsoredLabel("Ad"))
        assertTrue(com.valkai.scrolltracker.service.NodeSnapshotMapper.isSponsoredLabel("BrandName · Sponsored"))
        assertTrue(com.valkai.scrolltracker.service.NodeSnapshotMapper.isSponsoredLabel("Paid partnership"))
        assertTrue(com.valkai.scrolltracker.service.NodeSnapshotMapper.isSponsoredLabel("Paid partnership with Acme"))
        assertTrue(com.valkai.scrolltracker.service.NodeSnapshotMapper.isSponsoredLabel("Acme, Sponsored"))
        assertTrue(com.valkai.scrolltracker.service.NodeSnapshotMapper.isSponsoredLabel("Ad · Learn more"))
        assertTrue(!com.valkai.scrolltracker.service.NodeSnapshotMapper.isSponsoredLabel("This is not an ad, cool video"))
        assertTrue(!com.valkai.scrolltracker.service.NodeSnapshotMapper.isSponsoredLabel("Reel by creator_name. Some normal caption"))
    }

    @Test
    fun suppressesRevisitedReelMultipleStepsBackWithinTtl() {
        val counter = ReelsCounter(dwellDebounceMs = 300L, dedupTtlMs = 5_000L)

        // Commit Reel 1
        counter.onReelsState(reelSnapshot(10L), config, pagerIndex = 0, nowMs = 0L, isVerticalPagerScroll = true)
        assertEquals(1, counter.pollPendingCommit(nowMs = 400L).size)

        // Commit Reel 2
        counter.onReelsState(reelSnapshot(20L), config, pagerIndex = 1, nowMs = 1000L, isVerticalPagerScroll = true)
        assertEquals(1, counter.pollPendingCommit(nowMs = 1400L).size)

        // Commit Reel 3
        counter.onReelsState(reelSnapshot(30L), config, pagerIndex = 2, nowMs = 2000L, isVerticalPagerScroll = true)
        assertEquals(1, counter.pollPendingCommit(nowMs = 2400L).size)

        // Swipe back 2 steps to Reel 1 within 5s TTL -> suppressed!
        counter.onReelsState(reelSnapshot(10L), config, pagerIndex = 0, nowMs = 3000L, isVerticalPagerScroll = true)
        assertTrue(counter.pollPendingCommit(nowMs = 3400L).isEmpty())

        // Leave Reels (e.g. open comments) and return to Reel 1 within TTL -> still suppressed!
        counter.onLeftReels(nowMs = 3500L)
        counter.onReelsState(reelSnapshot(10L), config, pagerIndex = 0, nowMs = 3700L, isVerticalPagerScroll = true)
        assertTrue(counter.pollPendingCommit(nowMs = 4100L).isEmpty())

        // Move to fresh Reel 4 and Reel 5 so Reel 1 is no longer the immediately previous reel.
        counter.onReelsState(reelSnapshot(40L), config, pagerIndex = 3, nowMs = 4500L, isVerticalPagerScroll = true)
        assertEquals(1, counter.pollPendingCommit(nowMs = 4900L).size)
        counter.onReelsState(reelSnapshot(50L), config, pagerIndex = 4, nowMs = 5500L, isVerticalPagerScroll = true)
        assertEquals(1, counter.pollPendingCommit(nowMs = 5900L).size)

        // Return to Reel 1 AFTER 5s TTL expired (last refreshed at 3400 -> expired at 10_400) -> counted again!
        counter.onReelsState(reelSnapshot(10L), config, pagerIndex = 0, nowMs = 10_000L, isVerticalPagerScroll = true)
        assertEquals(1, counter.pollPendingCommit(nowMs = 10_400L).size)
    }

    @Test
    fun migratesNonZeroInitialPagerIndexOnSmallDragWithoutDoubleCounting() {
        val counter = ReelsCounter(dwellDebounceMs = 300L)

        // Initial Reels entry commits via authorHash before any pager scroll fires.
        assertTrue(counter.onReelsState(reelSnapshot(100L), config, pagerIndex = -1, nowMs = 0L).isEmpty())
        assertEquals(1, counter.pollPendingCommit(nowMs = 400L).size)

        // First vertical pager scroll reports non-zero index=15 with a small drag (dy=170 < 45% of 2400).
        // Must migrate key in-place without double-counting.
        assertTrue(
            counter.onReelsState(
                root = reelSnapshot(200L),
                config = config,
                pagerIndex = 15,
                nowMs = 600L,
                isVerticalPagerScroll = true,
                scrollDeltaY = 170,
                viewportHeightPx = 2400,
            ).isEmpty(),
        )
        assertTrue(counter.pollPendingCommit(nowMs = 1000L).isEmpty())

        // Advancing to pagerIndex=16 counts +1.
        assertTrue(
            counter.onReelsState(
                root = reelSnapshot(300L),
                config = config,
                pagerIndex = 16,
                nowMs = 1200L,
                isVerticalPagerScroll = true,
                scrollDeltaY = 1200,
                viewportHeightPx = 2400,
            ).isEmpty(),
        )
        assertEquals(1, counter.pollPendingCommit(nowMs = 1600L).size)
    }
}
