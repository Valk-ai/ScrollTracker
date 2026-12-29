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

    @Test
    fun countsSinglePostOnceWhenHeaderContainsNestedAvatarAndUsernameIds() {
        val counter = HybridFeedCounter(debounceMs = 100L)

        fun nestedHeaderPost(authorHash: Long): UiNodeSnapshot = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    children = listOf(
                        UiNodeSnapshot(
                            viewIdEntry = "feed_header_avatar_tap_target",
                            contentDescHash = authorHash + 1L,
                        ),
                        UiNodeSnapshot(
                            viewIdEntry = "row_feed_photo_profile_name",
                            contentDescHash = authorHash,
                        ),
                    ),
                ),
            ),
        )

        assertTrue(counter.onFeedSnapshot(nestedHeaderPost(100L), config, nowMs = 1000L).isEmpty())
        val nextPost = counter.onFeedSnapshot(nestedHeaderPost(200L), config, nowMs = 1400L)
        assertEquals(1, nextPost.size)
        assertEquals(CountingMethod.POST_FINGERPRINT, nextPost[0].method)
    }

    @Test
    fun skipsSponsoredMainFeedPosts() {
        val counter = HybridFeedCounter(debounceMs = 100L)

        fun postHeader(authorHash: Long, sponsored: Boolean): UiNodeSnapshot = UiNodeSnapshot(
            viewIdEntry = "row_feed_profile_header",
            children = listOfNotNull(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_photo_profile_name",
                    contentDescHash = authorHash,
                ),
                if (sponsored) {
                    UiNodeSnapshot(
                        viewIdEntry = "secondary_label",
                        isSponsoredMarker = true,
                    )
                } else {
                    null
                },
            ),
        )

        val initial = UiNodeSnapshot(children = listOf(postHeader(10L, sponsored = false)))
        assertTrue(counter.onFeedSnapshot(initial, config, nowMs = 1000L).isEmpty())

        // Sponsored post must not count (nor fall back to its child username node).
        val onlyAd = UiNodeSnapshot(children = listOf(postHeader(20L, sponsored = true)))
        assertTrue(counter.onFeedSnapshot(onlyAd, config, nowMs = 1500L).isEmpty())

        // Next real post counts exactly +1.
        val nextReal = UiNodeSnapshot(children = listOf(postHeader(30L, sponsored = false)))
        val counted = counter.onFeedSnapshot(nextReal, config, nowMs = 2000L)
        assertEquals(1, counted.size)
        assertEquals(CountingMethod.POST_FINGERPRINT, counted[0].method)
    }

    @Test
    fun doesNotCountUfiActionButtonsWhenHeaderScrollsOffScreen() {
        val counter = HybridFeedCounter(debounceMs = 100L)

        val withHeader = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 200,
                    boundsBottom = 320,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = 100L),
                    ),
                ),
            ),
        )
        counter.seedIfNeeded(withHeader, config)

        val onlyUfiButtons = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(viewIdEntry = "row_feed_button_like", contentDescHash = 1L),
                UiNodeSnapshot(viewIdEntry = "row_feed_button_comment", contentDescHash = 2L),
                UiNodeSnapshot(viewIdEntry = "row_feed_button_share", contentDescHash = 3L),
                UiNodeSnapshot(viewIdEntry = "row_feed_button_save", contentDescHash = 4L),
            ),
        )
        val result = counter.onFeedScrolled(
            scrollDeltaY = 740,
            scrollDeltaX = 0,
            fromIndex = 12,
            toIndex = 15,
            viewportHeightPx = 2200,
            nowMs = 1500L,
            root = onlyUfiButtons,
            config = config,
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun ignoresVolatileHeaderSiblingChangesWhenUsernameIsUnchanged() {
        val counter = HybridFeedCounter(debounceMs = 100L)

        fun postWithAudio(audioHash: Long): UiNodeSnapshot = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 200,
                    boundsBottom = 320,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = 100L),
                        UiNodeSnapshot(viewIdEntry = "audio_marquee", boundsRight = 500, contentDescHash = audioHash),
                    ),
                ),
            ),
        )

        counter.seedIfNeeded(postWithAudio(1L), config)
        val result = counter.onFeedScrolled(
            scrollDeltaY = 200,
            scrollDeltaX = 0,
            fromIndex = 1,
            toIndex = 2,
            viewportHeightPx = 2200,
            nowMs = 1500L,
            root = postWithAudio(2L),
            config = config,
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun ignoresTinyDownwardScrollNudgeUntilMeaningfulScroll() {
        val counter = HybridFeedCounter(debounceMs = 100L)

        fun postTree(authorHash: Long): UiNodeSnapshot = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 300,
                    boundsBottom = 420,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = authorHash),
                    ),
                ),
            ),
        )

        counter.seedIfNeeded(postTree(100L), config)

        // Small nudge (dy = 40, no fromIndex advance) must not count yet.
        val tiny = counter.onFeedScrolled(
            scrollDeltaY = 40,
            scrollDeltaX = 0,
            fromIndex = 5,
            toIndex = 8,
            viewportHeightPx = 2200,
            nowMs = 1200L,
            root = postTree(200L),
            config = config,
        )
        assertTrue(tiny.isEmpty())

        // Scrolling another dy = 120 (total 160 >= 120px) emits exactly 1 post.
        val meaningful = counter.onFeedScrolled(
            scrollDeltaY = 120,
            scrollDeltaX = 0,
            fromIndex = 5,
            toIndex = 8,
            viewportHeightPx = 2200,
            nowMs = 1600L,
            root = postTree(200L),
            config = config,
        )
        assertEquals(1, meaningful.size)
        assertEquals(CountingMethod.POST_FINGERPRINT, meaningful[0].method)
    }

    @Test
    fun skipsMainFeedAdsWhenSponsoredLabelIsSiblingBelowHeader() {
        val counter = HybridFeedCounter(debounceMs = 100L)

        val initial = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 200,
                    boundsBottom = 320,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = 10L),
                    ),
                ),
            ),
        )
        counter.seedIfNeeded(initial, config)

        // Sponsored post where the "Sponsored" badge is a sibling below row_feed_profile_header.
        val adPost = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 200,
                    boundsBottom = 320,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = 20L),
                    ),
                ),
                UiNodeSnapshot(
                    viewIdEntry = "ad_badge_container",
                    boundsRight = 400,
                    boundsTop = 330,
                    boundsBottom = 380,
                    isSponsoredMarker = true,
                ),
            ),
        )
        assertTrue(
            counter.onFeedScrolled(
                scrollDeltaY = 500,
                scrollDeltaX = 0,
                fromIndex = 1,
                toIndex = 3,
                viewportHeightPx = 2200,
                nowMs = 1500L,
                root = adPost,
                config = config,
            ).isEmpty(),
        )

        // Next real post counts exactly +1.
        val realPost = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 200,
                    boundsBottom = 320,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = 30L),
                    ),
                ),
            ),
        )
        val counted = counter.onFeedScrolled(
            scrollDeltaY = 500,
            scrollDeltaX = 0,
            fromIndex = 3,
            toIndex = 5,
            viewportHeightPx = 2200,
            nowMs = 2000L,
            root = realPost,
            config = config,
        )
        assertEquals(1, counted.size)
        assertEquals(CountingMethod.POST_FINGERPRINT, counted[0].method)
    }

    @Test
    fun skipsPeopleYouMayKnowAndThreadsInlineCards() {
        assertTrue(com.valkai.scrolltracker.service.NodeSnapshotMapper.isFeedPromoLabel("People you may know"))
        assertTrue(com.valkai.scrolltracker.service.NodeSnapshotMapper.isFeedPromoLabel("Threads"))
        assertTrue(com.valkai.scrolltracker.service.NodeSnapshotMapper.isFeedPromoLabel("Discover people"))
        assertTrue(com.valkai.scrolltracker.service.NodeSnapshotMapper.isFeedPromoLabel("Brand · Threads"))
        assertTrue(!com.valkai.scrolltracker.service.NodeSnapshotMapper.isFeedPromoLabel("Suggested for you"))
        assertTrue(!com.valkai.scrolltracker.service.NodeSnapshotMapper.isFeedPromoLabel("Regular caption"))

        val counter = HybridFeedCounter(debounceMs = 100L)
        val seed = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 200,
                    boundsBottom = 320,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = 1L),
                    ),
                ),
            ),
        )
        counter.seedIfNeeded(seed, config)

        val promoTree = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 200,
                    boundsBottom = 320,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = 2L),
                    ),
                ),
                UiNodeSnapshot(
                    viewIdEntry = "netego_card",
                    boundsRight = 1080,
                    boundsTop = 340,
                    boundsBottom = 700,
                    isFeedPromoMarker = true,
                ),
            ),
        )
        assertTrue(
            counter.onFeedScrolled(
                scrollDeltaY = 500,
                scrollDeltaX = 0,
                fromIndex = 2,
                toIndex = 4,
                viewportHeightPx = 2200,
                nowMs = 1500L,
                root = promoTree,
                config = config,
            ).isEmpty(),
        )
    }

    @Test
    fun doesNotDoubleCountWhenHeaderTransitionsFromAvatarOnlyToUsername() {
        val counter = HybridFeedCounter(debounceMs = 100L)

        // Seed normal post with row_feed_photo_profile_name -> sets sawProfileNameInSession = true.
        val initialPost = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 200,
                    boundsBottom = 320,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "feed_header_avatar_tap_target", boundsRight = 120, contentDescHash = 11L),
                        UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = 10L),
                    ),
                ),
            ),
        )
        counter.seedIfNeeded(initialPost, config)

        // Next post enters partially: avatar present, username not mounted yet -> must NOT emit!
        val partialPost2 = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 200,
                    boundsBottom = 320,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "feed_header_avatar_tap_target", boundsRight = 120, contentDescHash = 21L),
                    ),
                ),
            ),
        )
        assertTrue(
            counter.onFeedScrolled(
                scrollDeltaY = 400,
                scrollDeltaX = 0,
                fromIndex = 2,
                toIndex = 4,
                viewportHeightPx = 2200,
                nowMs = 1400L,
                root = partialPost2,
                config = config,
            ).isEmpty(),
        )

        // Next frame mounts username -> counts post 2 ONCE (total = 1, not 2!).
        val fullPost2 = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 200,
                    boundsBottom = 320,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "feed_header_avatar_tap_target", boundsRight = 120, contentDescHash = 21L),
                        UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = 20L),
                    ),
                ),
            ),
        )
        val counted = counter.onFeedScrolled(
            scrollDeltaY = 400,
            scrollDeltaX = 0,
            fromIndex = 2,
            toIndex = 4,
            viewportHeightPx = 2200,
            nowMs = 1900L,
            root = fullPost2,
            config = config,
        )
        assertEquals(1, counted.size)
        assertEquals(CountingMethod.POST_FINGERPRINT, counted[0].method)
    }

    @Test
    fun waitsUntilHeaderScrollsOutOfBottomPeekZoneSoAdMarkersBelowAreVisible() {
        val counter = HybridFeedCounter(debounceMs = 100L)

        fun headerNode(authorHash: Long, top: Int, bottom: Int): UiNodeSnapshot = UiNodeSnapshot(
            viewIdEntry = "row_feed_profile_header",
            boundsRight = 1080,
            boundsTop = top,
            boundsBottom = bottom,
            children = listOf(
                UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = authorHash),
            ),
        )

        // Seed Post 1 near the top of a 2400px viewport.
        val initial = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(headerNode(1L, top = 200, bottom = 320)),
        )
        counter.seedIfNeeded(initial, config)

        // Ad header peeks at bottom (cy=2110 > 0.84 * 2400 = 2016) with no ad marker visible yet -> must NOT count.
        val peekingAd = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(headerNode(2L, top = 2050, bottom = 2170)),
        )
        assertTrue(
            counter.onFeedScrolled(
                scrollDeltaY = 400,
                scrollDeltaX = 0,
                fromIndex = 1,
                toIndex = 3,
                viewportHeightPx = 2400,
                nowMs = 1400L,
                root = peekingAd,
                config = config,
            ).isEmpty(),
        )

        // Scroll further so Ad header moves into view AND ad_cta_button enters below it -> skipped as ad!
        val revealedAd = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                headerNode(2L, top = 600, bottom = 720),
                UiNodeSnapshot(
                    viewIdEntry = "ad_cta_button",
                    boundsRight = 1080,
                    boundsTop = 1400,
                    boundsBottom = 1520,
                ),
            ),
        )
        assertTrue(
            counter.onFeedScrolled(
                scrollDeltaY = 600,
                scrollDeltaX = 0,
                fromIndex = 2,
                toIndex = 4,
                viewportHeightPx = 2400,
                nowMs = 1900L,
                root = revealedAd,
                config = config,
            ).isEmpty(),
        )

        // Scroll onto real Post 2 well inside the viewport -> counts exactly +1.
        val realPost2 = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(headerNode(3L, top = 400, bottom = 520)),
        )
        val counted = counter.onFeedScrolled(
            scrollDeltaY = 600,
            scrollDeltaX = 0,
            fromIndex = 4,
            toIndex = 6,
            viewportHeightPx = 2400,
            nowMs = 2400L,
            root = realPost2,
            config = config,
        )
        assertEquals(1, counted.size)
        assertEquals(CountingMethod.POST_FINGERPRINT, counted[0].method)
    }

    @Test
    fun doesNotFallBackToScrollDistanceWhenAdOrPromoHeaderIsSkipped() {
        val counter = HybridFeedCounter(debounceMs = 100L, screenHeightThresholdFraction = 0.85f)

        // Fresh session landing directly on a Sponsored Ad (simulating Reels -> Main Feed onto an ad).
        val sponsoredAdTree = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 300,
                    boundsBottom = 420,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = 99L),
                        UiNodeSnapshot(viewIdEntry = "sponsored_label", boundsRight = 300, isSponsoredMarker = true),
                    ),
                ),
            ),
        )

        // Scroll downward 700px x 3 = 2100px over the ad -> must NEVER trigger SCROLL_DISTANCE.
        for (i in 0 until 3) {
            val result = counter.onFeedScrolled(
                scrollDeltaY = 700,
                scrollDeltaX = 0,
                fromIndex = i,
                toIndex = i + 2,
                viewportHeightPx = 2200,
                nowMs = 1000L + i * 400L,
                root = sponsoredAdTree,
                config = config,
            )
            assertTrue(result.isEmpty())
        }

        // First real organic post seeds the session (or if already seeded, counts cleanly as POST_FINGERPRINT).
        val realPost1 = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 300,
                    boundsBottom = 420,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = 101L),
                    ),
                ),
            ),
        )
        assertTrue(
            counter.onFeedScrolled(
                scrollDeltaY = 500,
                scrollDeltaX = 0,
                fromIndex = 3,
                toIndex = 5,
                viewportHeightPx = 2200,
                nowMs = 2600L,
                root = realPost1,
                config = config,
            ).isEmpty(),
        )

        val realPost2 = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsTop = 300,
                    boundsBottom = 420,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = 202L),
                    ),
                ),
            ),
        )
        val counted = counter.onFeedScrolled(
            scrollDeltaY = 500,
            scrollDeltaX = 0,
            fromIndex = 5,
            toIndex = 7,
            viewportHeightPx = 2200,
            nowMs = 3100L,
            root = realPost2,
            config = config,
        )
        assertEquals(1, counted.size)
        assertEquals(CountingMethod.POST_FINGERPRINT, counted[0].method)
    }

    @Test
    fun doesNotPoisonOrganicPostWhenAdPeeksBelowIt() {
        val counter = HybridFeedCounter(debounceMs = 100L)

        fun headerNode(authorHash: Long, top: Int, bottom: Int): UiNodeSnapshot = UiNodeSnapshot(
            viewIdEntry = "row_feed_profile_header",
            boundsRight = 1080,
            boundsTop = top,
            boundsBottom = bottom,
            children = listOf(
                UiNodeSnapshot(viewIdEntry = "row_feed_photo_profile_name", boundsRight = 500, contentDescHash = authorHash),
            ),
        )

        // Seed Post 0.
        val seed = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(headerNode(1L, top = 200, bottom = 320)),
        )
        counter.seedIfNeeded(seed, config)

        // Organic Post 1 occupies the main viewport while a Sponsored Ad peeks at the bottom.
        // The peeking ad header MUST cap Post 1's bandBottom so the ad does NOT poison Post 1.
        val post1WithPeekingAdBelow = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                headerNode(2L, top = 200, bottom = 320),
                headerNode(99L, top = 2050, bottom = 2170),
                UiNodeSnapshot(
                    viewIdEntry = "sponsored_label",
                    boundsRight = 300,
                    boundsTop = 2120,
                    boundsBottom = 2160,
                    isSponsoredMarker = true,
                ),
            ),
        )
        val counted = counter.onFeedScrolled(
            scrollDeltaY = 500,
            scrollDeltaX = 0,
            fromIndex = 2,
            toIndex = 5,
            viewportHeightPx = 2400,
            nowMs = 1500L,
            root = post1WithPeekingAdBelow,
            config = config,
        )
        assertEquals(1, counted.size)
        assertEquals(CountingMethod.POST_FINGERPRINT, counted[0].method)
    }
}
