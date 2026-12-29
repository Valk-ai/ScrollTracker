package com.valkai.scrolltracker

import com.valkai.scrolltracker.domain.engine.InstagramSurfaceClassifier
import com.valkai.scrolltracker.domain.model.CustomIdOverrides
import com.valkai.scrolltracker.domain.model.DetectedSurface
import com.valkai.scrolltracker.domain.model.UiNodeSnapshot
import com.valkai.scrolltracker.domain.model.ViewIdConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class InstagramSurfaceClassifierTest {

    private val config = ViewIdConfig()

    @Test
    fun classifiesMainFeedWhenHomeTabSelectedWithRecyclerView() {
        val root = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "recycler_view",
                    className = "androidx.recyclerview.widget.RecyclerView",
                    boundsRight = 1080,
                    boundsBottom = 2100,
                    isScrollable = true,
                ),
                UiNodeSnapshot(
                    viewIdEntry = "feed_tab",
                    isSelected = true,
                    boundsTop = 2200,
                    boundsRight = 200,
                    boundsBottom = 2400,
                ),
            ),
        )
        val result = InstagramSurfaceClassifier.classify(root, config)
        assertEquals(DetectedSurface.MAIN_FEED, result.surface)
    }

    @Test
    fun classifiesMainFeedByPostHeaderFallback() {
        val root = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "feed_recycler_view",
                    className = "androidx.recyclerview.widget.RecyclerView",
                    boundsRight = 1080,
                    boundsBottom = 2200,
                    isScrollable = true,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "row_feed_profile_header", contentDescHash = 111L),
                    ),
                ),
            ),
        )
        val result = InstagramSurfaceClassifier.classify(root, config)
        assertEquals(DetectedSurface.MAIN_FEED, result.surface)
    }

    @Test
    fun classifiesReelsByViewerId() {
        val root = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "clips_viewer_view_pager",
                    className = "androidx.viewpager2.widget.ViewPager2",
                    boundsRight = 1080,
                    boundsBottom = 2400,
                    isScrollable = true,
                ),
            ),
        )
        val result = InstagramSurfaceClassifier.classify(root, config)
        assertEquals(DetectedSurface.REELS, result.surface)
    }

    @Test
    fun classifiesReelsBySelectedTab() {
        val root = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(viewIdEntry = "clips_tab", isSelected = true),
            ),
        )
        val result = InstagramSurfaceClassifier.classify(root, config)
        assertEquals(DetectedSurface.REELS, result.surface)
    }

    @Test
    fun classifiesReelsByFullScreenPagerHeuristic() {
        val root = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    className = "androidx.viewpager2.widget.ViewPager2",
                    navLabelHint = "Reels",
                    boundsRight = 1080,
                    boundsBottom = 2300,
                    isScrollable = true,
                ),
            ),
        )
        val result = InstagramSurfaceClassifier.classify(root, config)
        assertEquals(DetectedSurface.REELS, result.surface)
    }

    @Test
    fun ignoresDmsStoriesProfileExploreCommentsAndCameraEvenWhenFeedTabPresent() {
        val ignoredIds = listOf(
            "direct_inbox_recycler_view",
            "direct_thread_recycler_view",
            "reel_viewer_root",
            "profile_header_container",
            "search_edit_text",
            "explore_recycler_view",
            "comment_composer_edittext",
            "camera_container",
        )
        for (ignoredId in ignoredIds) {
            val root = UiNodeSnapshot(
                boundsRight = 1080,
                boundsBottom = 2400,
                children = listOf(
                    UiNodeSnapshot(viewIdEntry = ignoredId),
                    UiNodeSnapshot(viewIdEntry = "feed_tab", isSelected = true),
                    UiNodeSnapshot(
                        viewIdEntry = "recycler_view",
                        className = "androidx.recyclerview.widget.RecyclerView",
                        boundsRight = 1080,
                        boundsBottom = 2200,
                        isScrollable = true,
                    ),
                ),
            )
            val result = InstagramSurfaceClassifier.classify(root, config)
            assertEquals("Expected IGNORED for $ignoredId", DetectedSurface.IGNORED, result.surface)
        }
    }

    @Test
    fun appliesCustomViewIdOverrides() {
        val customConfig = config.mergeOverrides(
            CustomIdOverrides(
                reelsViewerIds = "com.instagram.android:id/custom_shorts_pager",
                ignoredScreenIds = "custom_dm_root",
            ),
        )
        val reelsRoot = UiNodeSnapshot(
            children = listOf(UiNodeSnapshot(viewIdEntry = "custom_shorts_pager")),
        )
        assertEquals(DetectedSurface.REELS, InstagramSurfaceClassifier.classify(reelsRoot, customConfig).surface)

        val dmRoot = UiNodeSnapshot(
            children = listOf(
                UiNodeSnapshot(viewIdEntry = "custom_dm_root"),
                UiNodeSnapshot(viewIdEntry = "custom_shorts_pager"),
            ),
        )
        assertEquals(DetectedSurface.IGNORED, InstagramSurfaceClassifier.classify(dmRoot, customConfig).surface)
    }

    @Test
    fun ignoresOffScreenViewPagerSidePagesAndSmallStoryStrip() {
        val feedWithOffScreenSides = UiNodeSnapshot(
            boundsLeft = 0,
            boundsTop = 0,
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                // Off-screen Camera page to the left
                UiNodeSnapshot(
                    viewIdEntry = "camera_container",
                    boundsLeft = -1080,
                    boundsTop = 0,
                    boundsRight = 0,
                    boundsBottom = 2400,
                ),
                // Off-screen DM Inbox page to the right
                UiNodeSnapshot(
                    viewIdEntry = "direct_inbox_recycler_view",
                    boundsLeft = 1080,
                    boundsTop = 0,
                    boundsRight = 2160,
                    boundsBottom = 2400,
                ),
                // Small top strip should NOT trigger fullscreen story IGNORED
                UiNodeSnapshot(
                    viewIdEntry = "reel_viewer_root",
                    boundsLeft = 0,
                    boundsTop = 100,
                    boundsRight = 1080,
                    boundsBottom = 420,
                ),
                UiNodeSnapshot(
                    viewIdEntry = "feed_tab",
                    isSelected = true,
                    boundsLeft = 0,
                    boundsTop = 2200,
                    boundsRight = 216,
                    boundsBottom = 2400,
                ),
            ),
        )
        assertEquals(DetectedSurface.MAIN_FEED, InstagramSurfaceClassifier.classify(feedWithOffScreenSides, config).surface)

        // Fullscreen Story viewer MUST still trigger IGNORED
        val fullscreenStory = UiNodeSnapshot(
            boundsLeft = 0,
            boundsTop = 0,
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "reel_viewer_root",
                    boundsLeft = 0,
                    boundsTop = 0,
                    boundsRight = 1080,
                    boundsBottom = 2200,
                ),
                UiNodeSnapshot(viewIdEntry = "feed_tab", isSelected = true),
            ),
        )
        assertEquals(DetectedSurface.IGNORED, InstagramSurfaceClassifier.classify(fullscreenStory, config).surface)
    }

    @Test
    fun classifiesPrefixFallbacksAndDescendsThroughInvisibleContainers() {
        val reelsPrefixRoot = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "wrapper",
                    isVisibleToUser = false,
                    boundsRight = 1080,
                    boundsBottom = 2400,
                    children = listOf(
                        UiNodeSnapshot(
                            viewIdEntry = "clips_viewer_new_layout",
                            isVisibleToUser = true,
                            boundsRight = 1080,
                            boundsBottom = 2400,
                        ),
                    ),
                ),
            ),
        )
        assertEquals(DetectedSurface.REELS, InstagramSurfaceClassifier.classify(reelsPrefixRoot, config).surface)

        val feedPrefixRoot = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_custom_header",
                    boundsRight = 1080,
                    boundsBottom = 200,
                ),
            ),
        )
        assertEquals(DetectedSurface.MAIN_FEED, InstagramSurfaceClassifier.classify(feedPrefixRoot, config).surface)
    }

    @Test
    fun rejectsCollapsedZeroWidthTabsAndWideTabBarPoisoning() {
        // Real screenshot layout: on Reels, Main Feed stays mounted with 0x2047 / 0x39 bounds,
        // and wide tab_bar (1080x196) carries nav=Home [selected].
        val reelsWithCollapsedFeedAndPoisonedTabBar = UiNodeSnapshot(
            boundsLeft = 0,
            boundsTop = 0,
            boundsRight = 1080,
            boundsBottom = 2404,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "list",
                    className = "androidx.recyclerview.widget.RecyclerView",
                    boundsRight = 0,
                    boundsBottom = 2047,
                    isScrollable = true,
                    children = listOf(
                        UiNodeSnapshot(viewIdEntry = "row_feed_button_like", boundsRight = 0, boundsBottom = 39),
                        UiNodeSnapshot(viewIdEntry = "row_feed_profile_header", boundsRight = 0, boundsBottom = 66),
                    ),
                ),
                UiNodeSnapshot(
                    viewIdEntry = "tab_bar",
                    className = "android.widget.LinearLayout",
                    navLabelHint = "Home",
                    isSelected = true,
                    boundsTop = 2208,
                    boundsRight = 1080,
                    boundsBottom = 2404,
                ),
                UiNodeSnapshot(
                    viewIdEntry = "clips_viewer_view_pager",
                    className = "androidx.viewpager2.widget.ViewPager2",
                    boundsRight = 1080,
                    boundsBottom = 2047,
                    isScrollable = true,
                ),
            ),
        )
        assertEquals(
            DetectedSurface.REELS,
            InstagramSurfaceClassifier.classify(reelsWithCollapsedFeedAndPoisonedTabBar, config).surface,
        )

        // Reverse: on Main Feed, collapsed Reels (0x2047) must NOT steal classification!
        val feedWithCollapsedReels = UiNodeSnapshot(
            boundsLeft = 0,
            boundsTop = 0,
            boundsRight = 1080,
            boundsBottom = 2404,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "clips_viewer_view_pager",
                    boundsRight = 0,
                    boundsBottom = 2047,
                    isScrollable = true,
                ),
                UiNodeSnapshot(
                    viewIdEntry = "clips_swipe_refresh_container",
                    boundsRight = 0,
                    boundsBottom = 2047,
                ),
                UiNodeSnapshot(
                    viewIdEntry = "list",
                    className = "androidx.recyclerview.widget.RecyclerView",
                    boundsRight = 1080,
                    boundsBottom = 2047,
                    isScrollable = true,
                ),
                UiNodeSnapshot(
                    viewIdEntry = "feed_tab",
                    isSelected = true,
                    boundsTop = 2208,
                    boundsRight = 192,
                    boundsBottom = 2325,
                ),
            ),
        )
        assertEquals(
            DetectedSurface.MAIN_FEED,
            InstagramSurfaceClassifier.classify(feedWithCollapsedReels, config).surface,
        )

        // Wide tab_bar alone with no feed tab or post IDs must NOT match MAIN_FEED.
        val wideTabBarOnly = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2404,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "tab_bar",
                    navLabelHint = "Home",
                    isSelected = true,
                    boundsTop = 2208,
                    boundsRight = 1080,
                    boundsBottom = 2404,
                ),
            ),
        )
        assertEquals(DetectedSurface.UNKNOWN, InstagramSurfaceClassifier.classify(wideTabBarOnly, config).surface)
    }

    @Test
    fun recognizesIgLazyColumnAsScrollableFeedList() {
        val root = UiNodeSnapshot(
            boundsRight = 1080,
            boundsBottom = 2404,
            children = listOf(
                UiNodeSnapshot(
                    viewIdEntry = "IgLazyColumn",
                    className = "com.instagram.compose.IgLazyColumn",
                    boundsRight = 1080,
                    boundsBottom = 1005,
                    isScrollable = true,
                ),
                UiNodeSnapshot(
                    viewIdEntry = "row_feed_profile_header",
                    boundsRight = 1080,
                    boundsBottom = 120,
                ),
            ),
        )
        assertEquals(DetectedSurface.MAIN_FEED, InstagramSurfaceClassifier.classify(root, config).surface)
    }
}
