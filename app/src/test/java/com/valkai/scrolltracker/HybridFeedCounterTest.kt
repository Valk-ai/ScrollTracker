package com.valkai.scrolltracker

import com.valkai.scrolltracker.domain.engine.HybridFeedCounter
import com.valkai.scrolltracker.domain.model.CountingMethod
import com.valkai.scrolltracker.domain.model.UiNodeSnapshot
import com.valkai.scrolltracker.domain.model.ViewIdConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridFeedCounterTest {

    private val config = ViewIdConfig()

    private fun feedWithPosts(vararg postHashes: Long): UiNodeSnapshot = UiNodeSnapshot(
        boundsRight = 1080,
        boundsBottom = 2400,
        children = postHashes.map { hash ->
            UiNodeSnapshot(
                viewIdEntry = "row_feed_profile_header",
                contentDescHash = hash,
            )
        },
    )

    @Test
    fun countsDistinctNewPostsWithoutDoubleCounting() {
        val counter = HybridFeedCounter(debounceMs = 100L)

        // Initial seed does not count.
        assertTrue(counter.onFeedSnapshot(feedWithPosts(1L, 2L), config, nowMs = 1000L).isEmpty())

        // Duplicate snapshot does not double-count.
        assertTrue(counter.onFeedSnapshot(feedWithPosts(1L, 2L), config, nowMs = 1300L).isEmpty())

        // Post 3 enters viewport -> counts +1 via POST_FINGERPRINT.
        val firstNew = counter.onFeedSnapshot(feedWithPosts(2L, 3L), config, nowMs = 1700L)
        assertEquals(1, firstNew.size)
        assertEquals(CountingMethod.POST_FINGERPRINT, firstNew[0].method)

        // Slight jitter back to post 2 and 3 does not double-count.
        assertTrue(counter.onFeedSnapshot(feedWithPosts(2L, 3L), config, nowMs = 2000L).isEmpty())
    }

    @Test
    fun ignoresUpwardScrolls() {
        val counter = HybridFeedCounter()
        val result = counter.onFeedScrolled(
            scrollDeltaY = -900,
            scrollDeltaX = 0,
            fromIndex = 1,
            toIndex = 2,
            viewportHeightPx = 1000,
            nowMs = 1000L,
            root = null,
            config = config,
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun ignoresHorizontalCarouselSwipes() {
        val counter = HybridFeedCounter()
        val result = counter.onFeedScrolled(
            scrollDeltaY = 80,
            scrollDeltaX = 650,
            fromIndex = 0,
            toIndex = 1,
            viewportHeightPx = 1000,
            nowMs = 1000L,
            root = null,
            config = config,
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun fallsBackToScrollDistanceWhenFingerprintsAbsent() {
        val counter = HybridFeedCounter(debounceMs = 100L, screenHeightThresholdFraction = 0.85f)
        val noPostIdsRoot = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2000,
            children = listOf(UiNodeSnapshot(viewIdEntry = "unknown_renamed_view")),
        )

        // 500px < 850px threshold -> 0 yet.
        val partial = counter.onFeedScrolled(
            scrollDeltaY = 500,
            scrollDeltaX = 0,
            fromIndex = -1,
            toIndex = -1,
            viewportHeightPx = 1000,
            nowMs = 1000L,
            root = noPostIdsRoot,
            config = config,
        )
        assertTrue(partial.isEmpty())

        // +450px = 950px -> crosses 850px, emits 1 SCROLL_DISTANCE, carries over 100px.
        val crossed = counter.onFeedScrolled(
            scrollDeltaY = 450,
            scrollDeltaX = 0,
            fromIndex = -1,
            toIndex = -1,
            viewportHeightPx = 1000,
            nowMs = 1500L,
            root = noPostIdsRoot,
            config = config,
        )
        assertEquals(1, crossed.size)
        assertEquals(CountingMethod.SCROLL_DISTANCE, crossed[0].method)
    }

    @Test
    fun hashesDeeplyNestedPostHeaderDescendants() {
        val counter = HybridFeedCounter(debounceMs = 100L)

        fun nestedPost(authorHash: Long): UiNodeSnapshot = UiNodeSnapshot(
            viewIdEntry = "row_feed_profile_header",
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "level_1",
                    children = listOf(
                        UiNodeSnapshot(
                            viewIdEntry = "level_2",
                            children = listOf(
                                UiNodeSnapshot(
                                    viewIdEntry = "level_3_username",
                                    contentDescHash = authorHash,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val root1 = UiNodeSnapshot(children = listOf(nestedPost(101L)))
        val root2 = UiNodeSnapshot(children = listOf(nestedPost(202L)))

        assertTrue(counter.onFeedSnapshot(root1, config, nowMs = 1000L).isEmpty())
        val counted = counter.onFeedSnapshot(root2, config, nowMs = 1400L)
        assertEquals(1, counted.size)
        assertEquals(CountingMethod.POST_FINGERPRINT, counted[0].method)
    }

    @Test
    fun usesScrollYDeltaWhenScrollDeltaYIsZero() {
        val counter = HybridFeedCounter(debounceMs = 100L, screenHeightThresholdFraction = 0.85f)
        val noIdsRoot = UiNodeSnapshot(children = listOf(UiNodeSnapshot(viewIdEntry = "generic_view")))

        // Initial baseline scrollY = 100 -> delta 0.
        assertTrue(
            counter.onFeedScrolled(
                scrollDeltaY = 0,
                scrollDeltaX = 0,
                fromIndex = -1,
                toIndex = -1,
                viewportHeightPx = 1000,
                nowMs = 1000L,
                root = noIdsRoot,
                config = config,
                scrollY = 100,
            ).isEmpty(),
        )

        // scrollY advances by +900 (100 -> 1000) crossing 850px threshold.
        val result = counter.onFeedScrolled(
            scrollDeltaY = 0,
            scrollDeltaX = 0,
            fromIndex = -1,
            toIndex = -1,
            viewportHeightPx = 1000,
            nowMs = 1500L,
            root = noIdsRoot,
            config = config,
            scrollY = 1000,
        )
        assertEquals(1, result.size)
        assertEquals(CountingMethod.SCROLL_DISTANCE, result[0].method)
    }
}
