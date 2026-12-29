package com.valkai.scrolltracker.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.valkai.scrolltracker.domain.engine.HybridFeedCounter
import com.valkai.scrolltracker.domain.model.DiagnosticNode
import com.valkai.scrolltracker.domain.model.UiNodeSnapshot
import com.valkai.scrolltracker.domain.model.ViewIdConfig

data class SnapshotBuildResult(
    val snapshot: UiNodeSnapshot,
    val totalNodesVisited: Int,
    val maxDepthSeen: Int,
)

/**
 * Converts Android AccessibilityNodeInfo trees into privacy-safe pure-Kotlin snapshots.
 * - Uses breadth-first traversal (max depth 48, max 1200 nodes) so deep Instagram hierarchies
 *   aren't silently truncated.
 * - Descends through intermediate containers even when isVisibleToUser == false.
 * - Prunes off-screen ViewPager side-pages (Camera/DMs) AND collapsed zero-width/zero-height
 *   inactive tab pages (e.g., 0x2047, 0x66, 153x0) that Instagram keeps mounted in
 *   swipeable_tab_view_pager.
 * - Runs direct native findAccessibilityNodeInfosByViewId probes for critical ID sets so nodes
 *   at ANY depth are always discovered.
 * - Propagates tab selection only on individual tab items (never wide containers like tab_bar).
 * - Hashes contentDescription/text transiently in memory (never stores raw strings).
 * - Only exposes navLabelHint if it matches a strict allowlist of generic tab labels.
 */
object NodeSnapshotMapper {

    private const val MAX_DEPTH = 48
    private const val MAX_NODES = 1200
    private const val MAX_DM_SEARCH_NODES = 400

    private val NAV_LABEL_ALLOWLIST = setOf(
        "home",
        "reels",
        "direct",
        "messages",
        "messenger",
        "search",
        "explore",
        "profile",
        "create",
        "stories",
        "story",
    )

    private class MutableNode(
        val snapshotBase: UiNodeSnapshot,
        val depth: Int,
        val children: MutableList<MutableNode> = ArrayList(),
    )

    fun toSnapshot(
        root: AccessibilityNodeInfo?,
        screenWidthPx: Int = 0,
        screenHeightPx: Int = 0,
        packageName: String? = null,
        config: ViewIdConfig? = null,
    ): SnapshotBuildResult? {
        root ?: return null
        val hasScreen = screenWidthPx > 0 && screenHeightPx > 0
        val capturedIds = HashSet<String>()
        var visited = 0
        var maxDepthSeen = 0

        fun buildBase(node: AccessibilityNodeInfo): Pair<UiNodeSnapshot, Rect> {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val rawId = node.viewIdResourceName
            val idEntry = rawId?.substringAfter(":id/")?.takeIf { it.isNotBlank() }
            if (idEntry != null) capturedIds += idEntry

            val contentDesc = node.contentDescription?.toString()
            val text = node.text?.toString()
            val transientHash = computeTransientHash(contentDesc, text)
            val navHint = extractAllowlistedNavLabel(contentDesc) ?: extractAllowlistedNavLabel(text)

            val snap = UiNodeSnapshot(
                viewIdEntry = idEntry,
                className = node.className?.toString(),
                contentDescHash = transientHash,
                navLabelHint = navHint,
                boundsLeft = rect.left,
                boundsTop = rect.top,
                boundsRight = rect.right,
                boundsBottom = rect.bottom,
                isSelected = node.isSelected,
                isScrollable = node.isScrollable,
                isVisibleToUser = node.isVisibleToUser,
            )
            return snap to rect
        }

        val (rootBase, _) = buildBase(root)
        val rootMutable = MutableNode(rootBase, depth = 0)
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, MutableNode>>()
        queue.add(root to rootMutable)
        visited++

        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val (androidNode, mutableParent) = queue.removeFirst()
            val nextDepth = mutableParent.depth + 1
            if (nextDepth > MAX_DEPTH) continue

            val childCount = androidNode.childCount
            for (i in 0 until childCount) {
                if (visited >= MAX_NODES) break
                val child = androidNode.getChild(i) ?: continue
                val rect = Rect()
                child.getBoundsInScreen(rect)

                // Prune collapsed zero-width/zero-height inactive tabs & off-screen ViewPager pages.
                if (hasScreen) {
                    val w = rect.width()
                    val h = rect.height()
                    val isCollapsedAxis = (w <= 0 && h > 0) || (h <= 0 && w > 0)
                    if (isCollapsedAxis) continue
                    if (w <= 0 && h <= 0 && child.childCount == 0) continue
                    if (w > 0 && h > 0 && isCompletelyOffScreen(rect, screenWidthPx, screenHeightPx)) {
                        continue
                    }
                }

                val (childBase, _) = buildBase(child)
                visited++
                if (nextDepth > maxDepthSeen) maxDepthSeen = nextDepth

                val childMutable = MutableNode(childBase, depth = nextDepth)
                mutableParent.children += childMutable
                queue.add(child to childMutable)
            }
        }

        fun freeze(node: MutableNode): UiNodeSnapshot {
            val frozenChildren = ArrayList<UiNodeSnapshot>(node.children.size)
            for (c in node.children) {
                frozenChildren += freeze(c)
            }

            var isSelected = node.snapshotBase.isSelected
            var navHint = node.snapshotBase.navLabelHint

            // Propagate tab selection/nav label ONLY on individual tab-sized items
            // (never wide containers like the 1080x196 tab_bar, which poisoned nav=Home [selected]).
            val isIndividualTabCandidate = hasScreen &&
                node.snapshotBase.boundsTop >= screenHeightPx * 0.80f &&
                node.snapshotBase.height in 1 until (screenHeightPx * 0.20f).toInt() &&
                node.snapshotBase.width in 1 until (screenWidthPx * 0.35f).toInt()
            if (isIndividualTabCandidate && frozenChildren.isNotEmpty()) {
                val selectedChild = frozenChildren.firstOrNull { it.isSelected }
                if (!isSelected && selectedChild != null) {
                    isSelected = true
                }
                if (navHint == null && isSelected) {
                    navHint = selectedChild?.navLabelHint
                        ?: frozenChildren.firstNotNullOfOrNull { it.navLabelHint }
                }
                val parentNav = navHint
                if (parentNav != null) {
                    for (idx in frozenChildren.indices) {
                        val child = frozenChildren[idx]
                        if (child.navLabelHint == null && child.isSelected) {
                            frozenChildren[idx] = child.copy(navLabelHint = parentNav)
                        }
                    }
                }
            }

            return node.snapshotBase.copy(
                isSelected = isSelected,
                navLabelHint = navHint,
                children = frozenChildren,
            )
        }

        val frozenRoot = freeze(rootMutable)
        val probeExtras = if (!packageName.isNullOrBlank() && config != null) {
            findDirectMatchedIds(
                root = root,
                packageName = packageName,
                config = config,
                screenWidthPx = screenWidthPx,
                screenHeightPx = screenHeightPx,
                alreadyCaptured = capturedIds,
            )
        } else {
            emptyList()
        }

        val finalRoot = if (probeExtras.isNotEmpty()) {
            frozenRoot.copy(children = frozenRoot.children + probeExtras)
        } else {
            frozenRoot
        }

        return SnapshotBuildResult(
            snapshot = finalRoot,
            totalNodesVisited = visited,
            maxDepthSeen = maxDepthSeen,
        )
    }

    /**
     * Uses Android's native findAccessibilityNodeInfosByViewId so critical tabs, Reels viewer
     * containers, and ignored screens are discovered even deeper than MAX_DEPTH / MAX_NODES.
     */
    fun findDirectMatchedIds(
        root: AccessibilityNodeInfo,
        packageName: String,
        config: ViewIdConfig,
        screenWidthPx: Int,
        screenHeightPx: Int,
        alreadyCaptured: Set<String> = emptySet(),
    ): List<UiNodeSnapshot> {
        val hasScreen = screenWidthPx > 0 && screenHeightPx > 0
        val probeIds = config.feedTabIds +
            config.reelsTabIds +
            config.ignoredTabIds +
            config.reelsViewerIds +
            config.ignoredScreenIds

        val extras = mutableListOf<UiNodeSnapshot>()
        val rect = Rect()

        for (entry in probeIds) {
            if (entry in alreadyCaptured) continue
            val matches = try {
                root.findAccessibilityNodeInfosByViewId("$packageName:id/$entry")
            } catch (_: Throwable) {
                null
            } ?: continue

            for (node in matches) {
                node.getBoundsInScreen(rect)
                val hasBounds = rect.width() > 0 && rect.height() > 0
                if (!hasBounds) continue
                if (hasScreen && isCompletelyOffScreen(rect, screenWidthPx, screenHeightPx)) continue

                val desc = node.contentDescription?.toString()
                val text = node.text?.toString()
                extras += UiNodeSnapshot(
                    viewIdEntry = entry,
                    className = node.className?.toString(),
                    contentDescHash = computeTransientHash(desc, text),
                    navLabelHint = extractAllowlistedNavLabel(desc) ?: extractAllowlistedNavLabel(text),
                    boundsLeft = rect.left,
                    boundsTop = rect.top,
                    boundsRight = rect.right,
                    boundsBottom = rect.bottom,
                    isSelected = node.isSelected || node.parent?.isSelected == true,
                    isScrollable = node.isScrollable,
                    isVisibleToUser = node.isVisibleToUser,
                )
            }
        }
        return extras
    }

    fun toDiagnosticNodes(snapshot: UiNodeSnapshot, limit: Int = 80): List<DiagnosticNode> {
        val all = ArrayList<UiNodeSnapshot>()
        fun collect(node: UiNodeSnapshot) {
            if (node.isVisibleToUser || node.viewIdEntry != null || node.isSelected || node.isScrollable) {
                all += node
            }
            for (child in node.children) {
                collect(child)
            }
        }
        collect(snapshot)

        val prioritized = all
            .filter { it.viewIdEntry != null || it.isSelected || it.isScrollable || it.navLabelHint != null }
            .sortedByDescending { node ->
                (if (node.isSelected) 4 else 0) +
                    (if (node.viewIdEntry != null) 2 else 0) +
                    (if (node.isScrollable) 1 else 0)
            }
            .take(limit)

        return prioritized.map { node ->
            DiagnosticNode(
                viewIdEntry = node.viewIdEntry,
                className = node.className?.substringAfterLast('.'),
                navLabelHint = node.navLabelHint,
                isSelected = node.isSelected,
                isScrollable = node.isScrollable,
                boundsSummary = "${node.width}x${node.height}",
            )
        }
    }

    fun collectDistinctViewIds(snapshot: UiNodeSnapshot, limit: Int = 60): List<String> {
        val seen = LinkedHashSet<String>()
        fun collect(node: UiNodeSnapshot) {
            if (seen.size >= limit) return
            node.viewIdEntry?.let { seen += it }
            for (child in node.children) {
                collect(child)
                if (seen.size >= limit) return
            }
        }
        collect(snapshot)
        return seen.toList()
    }

    fun findDmButtonNode(
        root: AccessibilityNodeInfo?,
        config: ViewIdConfig,
    ): AccessibilityNodeInfo? {
        root ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_DM_SEARCH_NODES) {
            val node = queue.removeFirst()
            visited++
            val idEntry = node.viewIdResourceName?.substringAfter(":id/")
            val desc = node.contentDescription?.toString()?.trim()?.lowercase()
            val isDmId = idEntry != null && idEntry in config.dmInboxButtonIds
            val isDmLabel = desc == "direct" || desc == "messages" || desc == "messenger" ||
                desc?.startsWith("messages") == true || desc?.contains("unread message") == true
            if (node.isVisibleToUser && (isDmId || isDmLabel)) {
                return if (node.isClickable) node else node.parent ?: node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun isCompletelyOffScreen(rect: Rect, screenWidthPx: Int, screenHeightPx: Int): Boolean =
        rect.right <= 0 || rect.left >= screenWidthPx || rect.bottom <= 0 || rect.top >= screenHeightPx

    private fun computeTransientHash(contentDesc: String?, text: String?): Long? {
        val combined = when {
            !contentDesc.isNullOrBlank() && !text.isNullOrBlank() -> "$contentDesc|$text"
            !contentDesc.isNullOrBlank() -> contentDesc
            !text.isNullOrBlank() -> text
            else -> return null
        }
        return HybridFeedCounter.fnv1a64(combined)
    }

    private fun extractAllowlistedNavLabel(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.length > 24) return null
        val firstWord = trimmed.lowercase().substringBefore(' ').substringBefore(',')
        return if (firstWord in NAV_LABEL_ALLOWLIST) {
            firstWord.replaceFirstChar { it.uppercase() }
        } else {
            null
        }
    }
}
