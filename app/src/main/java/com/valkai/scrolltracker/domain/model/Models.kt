package com.valkai.scrolltracker.domain.model

enum class TrackedSurface {
    MAIN_FEED,
    REELS,
}

enum class DetectedSurface {
    MAIN_FEED,
    REELS,
    IGNORED,
    UNKNOWN,
}

enum class CountingMethod {
    POST_FINGERPRINT,
    SCROLL_DISTANCE,
    REEL_TRANSITION,
    SIMULATED,
}

enum class HealthBand {
    HEALTHY,
    CAUTION,
    CRITICAL,
}

enum class LockReason {
    DAILY_CAP,
    SESSION_COOLDOWN,
    FOCUS_SCHEDULE,
}

enum class SyncStatus {
    LOCAL_ONLY,
    SYNCED,
    PENDING_DELETE,
}

data class CustomIdOverrides(
    val feedContainerIds: String = "",
    val feedPostHeaderIds: String = "",
    val reelsViewerIds: String = "",
    val feedTabIds: String = "",
    val reelsTabIds: String = "",
    val dmInboxButtonIds: String = "",
    val ignoredScreenIds: String = "",
) {
    fun isEmpty(): Boolean =
        feedContainerIds.isBlank() &&
            feedPostHeaderIds.isBlank() &&
            reelsViewerIds.isBlank() &&
            feedTabIds.isBlank() &&
            reelsTabIds.isBlank() &&
            dmInboxButtonIds.isBlank() &&
            ignoredScreenIds.isBlank()
}

data class ViewIdConfig(
    val feedTabIds: Set<String> = DEFAULT_FEED_TAB_IDS,
    val reelsTabIds: Set<String> = DEFAULT_REELS_TAB_IDS,
    val ignoredTabIds: Set<String> = DEFAULT_IGNORED_TAB_IDS,
    val reelsViewerIds: Set<String> = DEFAULT_REELS_VIEWER_IDS,
    val feedContainerIds: Set<String> = DEFAULT_FEED_CONTAINER_IDS,
    val feedPostHeaderIds: Set<String> = DEFAULT_FEED_POST_HEADER_IDS,
    val ignoredScreenIds: Set<String> = DEFAULT_IGNORED_SCREEN_IDS,
    val dmInboxButtonIds: Set<String> = DEFAULT_DM_INBOX_BUTTON_IDS,
) {
    fun mergeOverrides(overrides: CustomIdOverrides): ViewIdConfig = copy(
        feedTabIds = mergeCsv(feedTabIds, overrides.feedTabIds),
        reelsTabIds = mergeCsv(reelsTabIds, overrides.reelsTabIds),
        reelsViewerIds = mergeCsv(reelsViewerIds, overrides.reelsViewerIds),
        feedContainerIds = mergeCsv(feedContainerIds, overrides.feedContainerIds),
        feedPostHeaderIds = mergeCsv(feedPostHeaderIds, overrides.feedPostHeaderIds),
        ignoredScreenIds = mergeCsv(ignoredScreenIds, overrides.ignoredScreenIds),
        dmInboxButtonIds = mergeCsv(dmInboxButtonIds, overrides.dmInboxButtonIds),
    )

    companion object {
        private fun mergeCsv(base: Set<String>, csv: String): Set<String> {
            val extras = csv.split(',', '\n', ';')
                .map { it.trim().substringAfter(":id/") }
                .filter { it.isNotEmpty() }
            return if (extras.isEmpty()) base else base + extras
        }

        val DEFAULT_FEED_TAB_IDS = setOf(
            "feed_tab",
            "tab_home",
            "home_tab",
            "tab_feed",
            "home_tab_button",
        )

        val DEFAULT_REELS_TAB_IDS = setOf(
            "clips_tab",
            "reels_tab",
            "tab_reels",
            "clips_tab_icon",
            "reels_tab_button",
        )

        val DEFAULT_IGNORED_TAB_IDS = setOf(
            "search_tab",
            "explore_tab",
            "creation_tab",
            "profile_tab",
            "direct_tab",
            "tab_search",
            "tab_profile",
            "tab_creation",
            "tab_direct",
        )

        val DEFAULT_REELS_VIEWER_IDS = setOf(
            "clips_viewer_view_pager",
            "clips_viewer_pager",
            "reel_recycler",
            "clips_video_container",
            "clips_author_username",
            "clips_ufi_component",
            "clips_viewer_root",
            "clips_swipe_refresh_container",
            "clips_viewer_video_layout",
            "clips_author_info_component",
            "clips_media_component",
            "clips_caption_component",
            "clips_viewer_fragment_container",
        )

        val DEFAULT_FEED_CONTAINER_IDS = setOf(
            "recycler_view",
            "feed_recycler_view",
            "main_feed_recycler_view",
            "list",
            "refreshable_container",
            "sticky_header_list",
            "IgLazyColumn",
        )

        val DEFAULT_FEED_POST_HEADER_IDS = setOf(
            "row_feed_profile_header",
            "row_feed_photo_profile_name",
            "row_feed_photo_profile_imageview",
            "feed_carousel_indicator",
            "media_group",
            "row_feed_button_like",
            "row_feed_textview_likes",
            "row_feed_media_feedback_group",
            "row_feed_photo_imageview",
            "row_feed_view_group_buttons",
            "row_feed_button_comment",
            "row_feed_button_share",
            "zoomable_view_container",
            "feed_header_avatar_tap_target",
            "reposts_ufi_icon",
            "row_feed_button_save",
        )

        val DEFAULT_IGNORED_SCREEN_IDS = setOf(
            "direct_inbox_recycler_view",
            "direct_inbox_header",
            "direct_thread_recycler_view",
            "direct_thread_content",
            "thread_fragment_container",
            "row_thread_composer_edittext",
            "reel_viewer_root",
            "story_viewer_root",
            "reel_viewer_message_composer",
            "profile_header_container",
            "profile_header_full_name",
            "profile_tabs_container",
            "search_edit_text",
            "action_bar_search_edit_text",
            "explore_recycler_view",
            "discovery_grid_recycler_view",
            "camera_container",
            "quick_capture_root_container",
            "comment_composer_edittext",
            "layout_comment_thread_edittext",
            "layout_comment_thread_recyclerview",
            "comment_composer_parent",
        )

        val DEFAULT_DM_INBOX_BUTTON_IDS = setOf(
            "action_bar_inbox_button",
            "direct_inbox_button",
            "action_bar_direct_button",
            "direct_tab",
            "tab_direct",
        )
    }
}

data class TrackedAppProfile(
    val packageName: String,
    val displayName: String,
    val defaultViewIds: ViewIdConfig = ViewIdConfig(),
) {
    companion object {
        const val INSTAGRAM_PACKAGE = "com.instagram.android"
        const val INSTAGRAM_LITE_PACKAGE = "com.instagram.lite"

        val SUPPORTED_PROFILES: List<TrackedAppProfile> = listOf(
            TrackedAppProfile(
                packageName = INSTAGRAM_PACKAGE,
                displayName = "Instagram",
            ),
            TrackedAppProfile(
                packageName = INSTAGRAM_LITE_PACKAGE,
                displayName = "Instagram Lite",
            ),
        )

        val BY_PACKAGE: Map<String, TrackedAppProfile> =
            SUPPORTED_PROFILES.associateBy { it.packageName }

        fun find(packageName: String?): TrackedAppProfile? =
            packageName?.let { BY_PACKAGE[it] }
    }
}

data class UiNodeSnapshot(
    val viewIdEntry: String? = null,
    val className: String? = null,
    val contentDescHash: Long? = null,
    val navLabelHint: String? = null,
    val boundsLeft: Int = 0,
    val boundsTop: Int = 0,
    val boundsRight: Int = 0,
    val boundsBottom: Int = 0,
    val isSelected: Boolean = false,
    val isScrollable: Boolean = false,
    val isVisibleToUser: Boolean = true,
    val isSponsoredMarker: Boolean = false,
    val isFeedPromoMarker: Boolean = false,
    val children: List<UiNodeSnapshot> = emptyList(),
) {
    val width: Int get() = (boundsRight - boundsLeft).coerceAtLeast(0)
    val height: Int get() = (boundsBottom - boundsTop).coerceAtLeast(0)

    fun walkVisible(): Sequence<UiNodeSnapshot> = sequence {
        val isCollapsedAxis = (width <= 0 && height > 0) || (height <= 0 && width > 0)
        if (isCollapsedAxis) return@sequence
        if (isVisibleToUser) {
            yield(this@UiNodeSnapshot)
        }
        for (child in children) {
            yieldAll(child.walkVisible())
        }
    }
}

data class RuleConfig(
    val mainFeedDailyCap: Int = DEFAULT_MAIN_FEED_DAILY_CAP,
    val reelsDailyCap: Int = DEFAULT_REELS_DAILY_CAP,
    val dailyResetHour: Int = 0,
    val sessionLimitsEnabled: Boolean = false,
    val sessionMainFeedCap: Int = 15,
    val sessionReelsCap: Int = 10,
    val sessionCooldownMinutes: Int = 20,
    val smartFeedGraceFraction: Float = 0.25f,
    val trackingPaused: Boolean = false,
) {
    companion object {
        const val CAP_DISABLED = -1
        const val CAP_ALWAYS_BLOCK = 0
        const val DEFAULT_MAIN_FEED_DAILY_CAP = 30
        const val DEFAULT_REELS_DAILY_CAP = 15
    }
}

data class FocusSchedule(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val startMinutesOfDay: Int,
    val endMinutesOfDay: Int,
    /** Bit 0 = Monday .. Bit 6 = Sunday */
    val daysOfWeekMask: Int = ALL_DAYS_MASK,
    val blockMainFeed: Boolean = true,
    val blockReels: Boolean = true,
) {
    companion object {
        const val ALL_DAYS_MASK = 0b1111111
        const val WEEKDAYS_MASK = 0b0011111
        const val WEEKENDS_MASK = 0b1100000
    }
}

data class LockDecision(
    val isLocked: Boolean,
    val reason: LockReason? = null,
    val unlockTimeLabel: String? = null,
    val activeScheduleName: String? = null,
    val unlockAtEpochMs: Long? = null,
) {
    companion object {
        val UNLOCKED = LockDecision(isLocked = false)
    }
}

data class BrainHealthResult(
    val scorePercent: Int,
    val band: HealthBand,
    val mainFeedRatio: Float?,
    val reelsRatio: Float?,
)

data class CountedScroll(
    val surface: TrackedSurface,
    val method: CountingMethod,
    val timestampMs: Long,
    val durationMs: Long = 0L,
)

data class ScrollEventRecord(
    val id: String,
    val appPackage: String,
    val surface: TrackedSurface,
    val timestampMs: Long,
    val durationMs: Long = 0L,
    val sessionId: String,
    val countingMethod: CountingMethod,
)

data class UserSettings(
    val ruleConfig: RuleConfig = RuleConfig(),
    val onboardingCompleted: Boolean = false,
    val overlayEnabled: Boolean = true,
    val overlaySnapRight: Boolean = true,
    val overlayVerticalFraction: Float = 0.28f,
    val customIdOverrides: CustomIdOverrides = CustomIdOverrides(),
)

data class DiagnosticNode(
    val viewIdEntry: String?,
    val className: String?,
    val navLabelHint: String? = null,
    val isSelected: Boolean,
    val isScrollable: Boolean,
    val boundsSummary: String,
)

data class DiagnosticSnapshot(
    val timestampMs: Long = 0L,
    val packageName: String = "",
    val detectedSurface: DetectedSurface = DetectedSurface.UNKNOWN,
    val classificationReason: String = "Waiting for Instagram activity",
    val matchedIds: List<String> = emptyList(),
    val nodesVisited: Int = 0,
    val maxDepthSeen: Int = 0,
    val distinctViewIds: List<String> = emptyList(),
    val candidateNodes: List<DiagnosticNode> = emptyList(),
)

data class ServiceTelemetry(
    val serviceRunning: Boolean = false,
    val totalEvents: Long = 0L,
    val instagramEvents: Long = 0L,
    val scrollEvents: Long = 0L,
    val rootNullCount: Long = 0L,
    val lastPackageSeen: String = "",
    val lastNodesVisited: Int = 0,
    val lastMaxDepth: Int = 0,
    val overlayStatus: String = "Idle",
    val lastOverlayError: String? = null,
)
