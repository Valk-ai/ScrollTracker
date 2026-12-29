package com.valkai.scrolltracker.domain.engine

import com.valkai.scrolltracker.domain.model.DetectedSurface
import com.valkai.scrolltracker.domain.model.UiNodeSnapshot
import com.valkai.scrolltracker.domain.model.ViewIdConfig

data class SurfaceClassification(
    val surface: DetectedSurface,
    val reason: String,
    val matchedIds: List<String> = emptyList(),
)

object InstagramSurfaceClassifier {

    private val IGNORED_NAV_LABELS = setOf(
        "search",
        "explore",
        "create",
        "profile",
        "direct",
        "messages",
        "messenger",
        "stories",
        "story",
    )

    private val FULLSCREEN_STORY_IDS = setOf(
        "reel_viewer_root",
        "story_viewer_root",
    )

    private val REELS_ID_PREFIXES = listOf(
        "clips_viewer",
        "clips_ufi",
        "clips_author",
    )

    fun classify(root: UiNodeSnapshot, config: ViewIdConfig): SurfaceClassification {
        val hasViewport = root.width > 0 && root.height > 0
        val screenLeft = if (hasViewport) root.boundsLeft else 0
        val screenTop = if (hasViewport) root.boundsTop else 0
        val screenRight = if (hasViewport) root.boundsRight else 0
        val screenBottom = if (hasViewport) root.boundsBottom else 0
        val viewportWidth = root.width.coerceAtLeast(1)
        val viewportHeight = root.height.coerceAtLeast(1)

        val onScreenNodes = collectOnScreenNodes(
            root = root,
            hasViewport = hasViewport,
            screenLeft = screenLeft,
            screenTop = screenTop,
            screenRight = screenRight,
            screenBottom = screenBottom,
        )

        fun isNotWideContainer(node: UiNodeSnapshot): Boolean =
            !hasViewport || node.width == 0 || node.width < viewportWidth * 0.50f

        // 1. Ignored screens take priority, but ONLY when meaningfully on-screen so
        // off-screen ViewPager pages (Camera on the left, DMs on the right) and small
        // Stories trays never falsely block Main Feed or Reels detection.
        val matchedIgnoredIds = onScreenNodes
            .filter { node ->
                val id = node.viewIdEntry ?: return@filter false
                if (id !in config.ignoredScreenIds) return@filter false
                hasMeaningfulScreenPresence(
                    node = node,
                    id = id,
                    hasViewport = hasViewport,
                    screenLeft = screenLeft,
                    screenTop = screenTop,
                    screenRight = screenRight,
                    screenBottom = screenBottom,
                    viewportWidth = viewportWidth,
                    viewportHeight = viewportHeight,
                )
            }
            .mapNotNull { it.viewIdEntry }
            .distinct()
        if (matchedIgnoredIds.isNotEmpty()) {
            return SurfaceClassification(
                surface = DetectedSurface.IGNORED,
                reason = "Ignored screen detected (${matchedIgnoredIds.first()})",
                matchedIds = matchedIgnoredIds,
            )
        }

        val selectedIgnoredTabs = onScreenNodes.filter { node ->
            node.isSelected && isNotWideContainer(node) && (
                node.viewIdEntry in config.ignoredTabIds ||
                    node.navLabelHint?.lowercase() in IGNORED_NAV_LABELS
                )
        }
        if (selectedIgnoredTabs.isNotEmpty()) {
            val ids = selectedIgnoredTabs.mapNotNull { it.viewIdEntry }.distinct()
            val label = ids.firstOrNull() ?: selectedIgnoredTabs.first().navLabelHint ?: "tab"
            return SurfaceClassification(
                surface = DetectedSurface.IGNORED,
                reason = "Ignored navigation tab selected ($label)",
                matchedIds = ids,
            )
        }

        // 2. Reels detection (viewer IDs, selected Reels tab, prefix heuristic, or full-screen pager).
        val matchedReelsIds = onScreenNodes
            .mapNotNull { it.viewIdEntry }
            .filter { it in config.reelsViewerIds }
            .distinct()
        if (matchedReelsIds.isNotEmpty()) {
            return SurfaceClassification(
                surface = DetectedSurface.REELS,
                reason = "Reels viewer ID matched (${matchedReelsIds.first()})",
                matchedIds = matchedReelsIds,
            )
        }

        val selectedReelsTab = onScreenNodes.firstOrNull { node ->
            node.isSelected && isNotWideContainer(node) && (
                node.viewIdEntry in config.reelsTabIds ||
                    node.navLabelHint.equals("Reels", ignoreCase = true)
                )
        }
        if (selectedReelsTab != null) {
            return SurfaceClassification(
                surface = DetectedSurface.REELS,
                reason = "Reels tab selected (${selectedReelsTab.viewIdEntry ?: "Reels"})",
                matchedIds = listOfNotNull(selectedReelsTab.viewIdEntry),
            )
        }

        val reelsPrefixIds = onScreenNodes
            .mapNotNull { it.viewIdEntry }
            .filter { id -> REELS_ID_PREFIXES.any { prefix -> id.startsWith(prefix) } }
            .distinct()
        if (reelsPrefixIds.isNotEmpty()) {
            return SurfaceClassification(
                surface = DetectedSurface.REELS,
                reason = "Reels ID prefix matched (${reelsPrefixIds.first()})",
                matchedIds = reelsPrefixIds,
            )
        }

        val fullScreenPager = onScreenNodes.firstOrNull { node ->
            val cls = node.className.orEmpty()
            val isPager = cls.contains("ViewPager", ignoreCase = true)
            val occupiesViewport = node.width >= viewportWidth * 0.8f && node.height >= viewportHeight * 0.75f
            isPager && node.isScrollable && occupiesViewport &&
                node.navLabelHint.equals("Reels", ignoreCase = true)
        }
        if (fullScreenPager != null) {
            return SurfaceClassification(
                surface = DetectedSurface.REELS,
                reason = "Full-screen Reels pager heuristic matched",
                matchedIds = listOfNotNull(fullScreenPager.viewIdEntry),
            )
        }

        // 3. Main Feed detection (Home tab, post header IDs + list, prefix fallback, or Home tab fallback).
        val matchedFeedPostIds = onScreenNodes
            .mapNotNull { it.viewIdEntry }
            .filter { it in config.feedPostHeaderIds }
            .distinct()
        val hasVerticalFeedList = onScreenNodes.any { node ->
            val cls = node.className.orEmpty()
            val isList = cls.contains("RecyclerView", ignoreCase = true) ||
                cls.contains("ListView", ignoreCase = true) ||
                cls.contains("LazyColumn", ignoreCase = true) ||
                node.viewIdEntry == "IgLazyColumn" ||
                node.viewIdEntry in config.feedContainerIds
            val largeEnough = node.height >= viewportHeight * 0.4f || root.height == 0
            node.isScrollable && isList && largeEnough
        }

        val selectedFeedTab = onScreenNodes.firstOrNull { node ->
            node.isSelected && isNotWideContainer(node) && (
                node.viewIdEntry in config.feedTabIds ||
                    node.navLabelHint.equals("Home", ignoreCase = true)
                )
        }

        if (selectedFeedTab != null && hasVerticalFeedList) {
            val ids = (listOfNotNull(selectedFeedTab.viewIdEntry) + matchedFeedPostIds).distinct()
            return SurfaceClassification(
                surface = DetectedSurface.MAIN_FEED,
                reason = "Home tab selected with scrollable feed container",
                matchedIds = ids,
            )
        }

        if (matchedFeedPostIds.isNotEmpty() && hasVerticalFeedList) {
            return SurfaceClassification(
                surface = DetectedSurface.MAIN_FEED,
                reason = "Main Feed post header IDs matched (${matchedFeedPostIds.first()})",
                matchedIds = matchedFeedPostIds,
            )
        }

        val feedPrefixIds = onScreenNodes
            .mapNotNull { it.viewIdEntry }
            .filter { it.startsWith("row_feed_") }
            .distinct()
        if (feedPrefixIds.isNotEmpty()) {
            return SurfaceClassification(
                surface = DetectedSurface.MAIN_FEED,
                reason = "Main Feed ID prefix matched (${feedPrefixIds.first()})",
                matchedIds = feedPrefixIds,
            )
        }

        if (selectedFeedTab != null) {
            return SurfaceClassification(
                surface = DetectedSurface.MAIN_FEED,
                reason = "Home tab selected (${selectedFeedTab.viewIdEntry ?: "Home"})",
                matchedIds = listOfNotNull(selectedFeedTab.viewIdEntry),
            )
        }

        return SurfaceClassification(
            surface = DetectedSurface.UNKNOWN,
            reason = "No matching Main Feed or Reels identifiers",
            matchedIds = emptyList(),
        )
    }

    /**
     * Descends through all children even when an intermediate container reports
     * isVisibleToUser == false (common on CoordinatorLayout/ViewPager wrappers),
     * pruning subtrees that are collapsed along either axis (0x2047, 153x0) or whose
     * non-empty bounds lie completely outside the viewport.
     */
    private fun collectOnScreenNodes(
        root: UiNodeSnapshot,
        hasViewport: Boolean,
        screenLeft: Int,
        screenTop: Int,
        screenRight: Int,
        screenBottom: Int,
    ): List<UiNodeSnapshot> {
        val result = ArrayList<UiNodeSnapshot>()

        fun visit(node: UiNodeSnapshot) {
            val isCollapsedAxis = (node.width <= 0 && node.height > 0) || (node.height <= 0 && node.width > 0)
            if (hasViewport && isCollapsedAxis) {
                return
            }
            val nodeHasBounds = node.width > 0 && node.height > 0
            if (hasViewport && nodeHasBounds && !intersectsViewport(node, screenLeft, screenTop, screenRight, screenBottom)) {
                return
            }
            if (node.isVisibleToUser) {
                result += node
            }
            for (child in node.children) {
                visit(child)
            }
        }

        visit(root)
        return result
    }

    private fun intersectsViewport(
        node: UiNodeSnapshot,
        screenLeft: Int,
        screenTop: Int,
        screenRight: Int,
        screenBottom: Int,
    ): Boolean = node.boundsRight > screenLeft &&
        node.boundsLeft < screenRight &&
        node.boundsBottom > screenTop &&
        node.boundsTop < screenBottom

    private fun hasMeaningfulScreenPresence(
        node: UiNodeSnapshot,
        id: String,
        hasViewport: Boolean,
        screenLeft: Int,
        screenTop: Int,
        screenRight: Int,
        screenBottom: Int,
        viewportWidth: Int,
        viewportHeight: Int,
    ): Boolean {
        if (!hasViewport || node.width == 0 || node.height == 0) return true

        val visLeft = maxOf(node.boundsLeft, screenLeft)
        val visTop = maxOf(node.boundsTop, screenTop)
        val visRight = minOf(node.boundsRight, screenRight)
        val visBottom = minOf(node.boundsBottom, screenBottom)
        val visW = (visRight - visLeft).coerceAtLeast(0)
        val visH = (visBottom - visTop).coerceAtLeast(0)

        if (visW < viewportWidth * 0.25f || visH < 40) return false
        if (id in FULLSCREEN_STORY_IDS && visH < viewportHeight * 0.50f) return false
        return true
    }
}
