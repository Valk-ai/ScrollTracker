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
}
