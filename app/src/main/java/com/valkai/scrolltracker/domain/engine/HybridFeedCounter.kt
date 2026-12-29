package com.valkai.scrolltracker.domain.engine

import com.valkai.scrolltracker.domain.model.CountedScroll
import com.valkai.scrolltracker.domain.model.CountingMethod
import com.valkai.scrolltracker.domain.model.TrackedSurface
import com.valkai.scrolltracker.domain.model.UiNodeSnapshot
import com.valkai.scrolltracker.domain.model.ViewIdConfig
import kotlin.math.abs

/**
 * Hybrid Instagram Main Feed counter:
 * - Primary: counts distinct posts passed using transient in-memory node fingerprint hashes.
 * - Fallback: accumulates downward scroll distance (~0.85 * viewport height = 1 post) when
 *   Instagram's post header IDs are absent, renamed, or missing across consecutive scrolls.
 *
 * Ignores upward scrolls and horizontal carousel swipes.
 */
class HybridFeedCounter(
    private val debounceMs: Long = 150L,
    private val screenHeightThresholdFraction: Float = 0.85f,
    private val maxRememberedPosts: Int = 40,
) {
    private val seenPostFingerprints = LinkedHashSet<Long>()
    private var hasSeededInitialPosts = false
    private var sawFingerprintNodesInSession = false
    private var sawProfileNameInSession = false
    private var consecutiveScrollsWithoutFingerprints = 0

    private var accumulatedDownwardPx = 0
    private var downwardPxSinceLastCount = 0
    private var lastFromIndex: Int? = null
    private var lastScrollY: Int? = null
    private var lastCountTimestampMs = 0L

    var lastDebugReason: String = ""
        private set

    fun resetSession() {
        seenPostFingerprints.clear()
        hasSeededInitialPosts = false
        sawFingerprintNodesInSession = false
        sawProfileNameInSession = false
        consecutiveScrollsWithoutFingerprints = 0
        accumulatedDownwardPx = 0
        downwardPxSinceLastCount = 0
        lastFromIndex = null
        lastScrollY = null
        lastCountTimestampMs = 0L
        lastDebugReason = ""
    }

    private data class HeaderExtractionResult(
        val sawAnyHeaderNode: Boolean,
        val sawSkippedAdOrPromo: Boolean,
        val fingerprints: List<Long>,
        val debugHint: String = "",
    )

    /**
     * Seeds initial post fingerprints without emitting any counts.
     * Used on TYPE_WINDOW_CONTENT_CHANGED so idle or upward mutations never overcount Main Feed.
     */
    fun seedIfNeeded(
        root: UiNodeSnapshot,
        config: ViewIdConfig,
    ) {
        if (hasSeededInitialPosts) return
        val res = extractPostFingerprints(root, config)
        if (res.sawAnyHeaderNode || res.sawSkippedAdOrPromo) {
            sawFingerprintNodesInSession = true
            consecutiveScrollsWithoutFingerprints = 0
        }
        if (res.fingerprints.isEmpty()) return
        res.fingerprints.forEach { rememberPost(it) }
        hasSeededInitialPosts = true
    }

    fun onFeedSnapshot(
        root: UiNodeSnapshot,
        config: ViewIdConfig,
        nowMs: Long,
    ): List<CountedScroll> {
        val fingerprints = extractPostFingerprints(root, config).fingerprints
        if (fingerprints.isEmpty()) return emptyList()

        sawFingerprintNodesInSession = true
        consecutiveScrollsWithoutFingerprints = 0
        if (!hasSeededInitialPosts) {
            fingerprints.forEach { rememberPost(it) }
            hasSeededInitialPosts = true
            return emptyList()
        }

        return emitUnseenFingerprints(fingerprints, nowMs)
    }

    fun onFeedScrolled(
        scrollDeltaY: Int,
        scrollDeltaX: Int,
        fromIndex: Int,
        toIndex: Int,
        viewportHeightPx: Int,
        nowMs: Long,
        root: UiNodeSnapshot?,
        config: ViewIdConfig,
        scrollY: Int = -1,
    ): List<CountedScroll> {
        val effectiveDeltaY = when {
            scrollDeltaY != 0 -> scrollDeltaY
            scrollY >= 0 && lastScrollY != null -> scrollY - lastScrollY!!
            else -> 0
        }
        if (scrollY >= 0) {
            lastScrollY = scrollY
        }

        // Ignore horizontal carousel swipes.
        if (scrollDeltaX != 0 && abs(scrollDeltaX) > abs(effectiveDeltaY)) {
            lastDebugReason = "horiz"
            return emptyList()
        }

        // Ignore explicit upward scrolls.
        val previousIndex = lastFromIndex
        val indexMovedDown = fromIndex >= 0 && previousIndex != null && fromIndex > previousIndex
        val indexMovedUp = fromIndex >= 0 && previousIndex != null && fromIndex < previousIndex
        if (effectiveDeltaY < 0 || (effectiveDeltaY == 0 && indexMovedUp)) {
            downwardPxSinceLastCount = 0
            lastDebugReason = "upward"
            if (fromIndex >= 0) {
                lastFromIndex = fromIndex
            }
            return emptyList()
        }

        if (effectiveDeltaY > 0) {
            downwardPxSinceLastCount += effectiveDeltaY
        }

        // Try primary post-fingerprint counting first when we have a node tree snapshot.
        if (root != null) {
            val res = extractPostFingerprints(root, config)
            if (res.fingerprints.isNotEmpty()) {
                consecutiveScrollsWithoutFingerprints = 0
                if (fromIndex >= 0) {
                    lastFromIndex = fromIndex
                }
                if (!hasSeededInitialPosts) {
                    sawFingerprintNodesInSession = true
                    res.fingerprints.forEach { rememberPost(it) }
                    hasSeededInitialPosts = true
                    lastDebugReason = "seeded"
                    return emptyList()
                }
                val meaningfulDownward = indexMovedDown ||
                    downwardPxSinceLastCount >= 120 ||
                    (effectiveDeltaY == 0 && previousIndex == null && toIndex > fromIndex)
                if (!meaningfulDownward) {
                    lastDebugReason = "skip=minScroll(${downwardPxSinceLastCount}px)"
                    return emptyList()
                }
                sawFingerprintNodesInSession = true
                val emitted = emitUnseenFingerprints(res.fingerprints, nowMs)
                if (emitted.isNotEmpty()) {
                    downwardPxSinceLastCount = 0
                    lastDebugReason = "emit=${emitted.size}"
                } else {
                    lastDebugReason = "seen"
                }
                return emitted
            } else if (res.sawAnyHeaderNode || res.sawSkippedAdOrPromo) {
                // Header node(s) or ad/promo markers are present but intentionally skipped:
                // NEVER fall through to SCROLL_DISTANCE and accidentally count an ad or promo card!
                sawFingerprintNodesInSession = true
                consecutiveScrollsWithoutFingerprints = 0
                accumulatedDownwardPx = 0
                lastDebugReason = "skip=ad_or_peek(${res.debugHint})"
                if (fromIndex >= 0) {
                    lastFromIndex = fromIndex
                }
                return emptyList()
            }
        }

        if (effectiveDeltaY > 0 || indexMovedDown) {
            consecutiveScrollsWithoutFingerprints++
        }
        lastDebugReason = "noHeaders($consecutiveScrollsWithoutFingerprints)"

        // Allow fallback immediately when fingerprints were never seen, OR after 12 consecutive
        // downward scrolls without fingerprints (so tall single posts never trigger early fallback).
        if (sawFingerprintNodesInSession && consecutiveScrollsWithoutFingerprints < 12) {
            if (fromIndex >= 0) lastFromIndex = fromIndex
            return emptyList()
        }

        val thresholdPx = (viewportHeightPx.coerceAtLeast(1) * screenHeightThresholdFraction)
            .toInt()
            .coerceAtLeast(1)

        val addedPx = when {
            effectiveDeltaY > 0 -> effectiveDeltaY
            indexMovedDown -> (fromIndex - previousIndex!!) * (thresholdPx / 2).coerceAtLeast(1)
            else -> 0
        }

        if (fromIndex >= 0) {
            lastFromIndex = fromIndex
        }

        if (addedPx <= 0) {
            return emptyList()
        }

        accumulatedDownwardPx += addedPx
        val count = accumulatedDownwardPx / thresholdPx
        if (count <= 0) {
            return emptyList()
        }

        if (nowMs - lastCountTimestampMs < debounceMs) {
            return emptyList()
        }

        accumulatedDownwardPx %= thresholdPx
        lastCountTimestampMs = nowMs
        return List(count) {
            CountedScroll(
                surface = TrackedSurface.MAIN_FEED,
                method = CountingMethod.SCROLL_DISTANCE,
                timestampMs = nowMs,
            )
        }
    }

    private fun emitUnseenFingerprints(
        fingerprints: List<Long>,
        nowMs: Long,
    ): List<CountedScroll> {
        val emitted = mutableListOf<CountedScroll>()
        for (hash in fingerprints) {
            if (hash !in seenPostFingerprints) {
                rememberPost(hash)
                if (nowMs - lastCountTimestampMs >= debounceMs || emitted.isNotEmpty()) {
                    emitted += CountedScroll(
                        surface = TrackedSurface.MAIN_FEED,
                        method = CountingMethod.POST_FINGERPRINT,
                        timestampMs = nowMs,
                    )
                    lastCountTimestampMs = nowMs
                }
            }
        }
        return emitted
    }

    private fun rememberPost(hash: Long) {
        seenPostFingerprints.remove(hash)
        seenPostFingerprints.add(hash)
        while (seenPostFingerprints.size > maxRememberedPosts) {
            val iterator = seenPostFingerprints.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
    }

    private fun extractPostFingerprints(
        root: UiNodeSnapshot,
        config: ViewIdConfig,
    ): HeaderExtractionResult {
        val customIds = config.feedPostHeaderIds - ViewIdConfig.DEFAULT_FEED_POST_HEADER_IDS

        // Strict priority passes prevent nested elements inside a single post header
        // (e.g., row_feed_profile_header containing feed_header_avatar_tap_target and
        // row_feed_photo_profile_name) from being counted as separate posts.
        val priorityPasses = listOf(
            setOf("row_feed_profile_header") + customIds,
            setOf("row_feed_photo_profile_name"),
            setOf("feed_header_avatar_tap_target"),
        )
        var anySkippedAdOrPromo = false
        for (targetIds in priorityPasses) {
            val res = collectHeaderFingerprints(root, targetIds)
            if (res.sawSkippedAdOrPromo) anySkippedAdOrPromo = true
            if (res.sawAnyHeaderNode) return res
        }

        val hasScreenAdOrPromo = anySkippedAdOrPromo || root.walkVisible().any {
            it.isSponsoredMarker || it.isFeedPromoMarker || isAdOrPromoViewId(it.viewIdEntry)
        }
        // Never fall back to UFI action buttons (like/comment/share/save): when a tall post's
        // header scrolls off the top edge, its buttons would falsely count as 4 separate posts.
        return HeaderExtractionResult(
            sawAnyHeaderNode = false,
            sawSkippedAdOrPromo = hasScreenAdOrPromo,
            fingerprints = emptyList(),
            debugHint = if (hasScreenAdOrPromo) "screen_ad_promo" else "none",
        )
    }

    private fun collectHeaderFingerprints(
        root: UiNodeSnapshot,
        targetIds: Set<String>,
    ): HeaderExtractionResult {
        val headers = mutableListOf<UiNodeSnapshot>()
        val allHeaderTops = mutableListOf<Int>()
        var sawAnyHeaderNode = false

        fun visit(node: UiNodeSnapshot) {
            val isCollapsedAxis = (node.width <= 0 && node.height > 0) || (node.height <= 0 && node.width > 0)
            if (isCollapsedAxis) return

            val id = node.viewIdEntry
            if (node.isVisibleToUser && id != null && id in targetIds) {
                sawAnyHeaderNode = true
                if (node.height > 0) {
                    allHeaderTops += node.boundsTop
                }
                val hasMeaningfulPresence = if (root.height > 0 && node.height > 0) {
                    val cy = (node.boundsTop + node.boundsBottom) / 2
                    val maxHeaderCenterY = root.boundsTop + (root.height * 0.84f).toInt()
                    node.height >= 40 && cy in (root.boundsTop + 20)..maxHeaderCenterY
                } else {
                    true
                }
                if (hasMeaningfulPresence) {
                    headers += node
                }
                // Do not recurse into matched header children so nested avatar/username IDs
                // never duplicate this same post.
                return
            }

            for (child in node.children) {
                visit(child)
            }
        }

        visit(root)
        if (headers.isEmpty()) {
            return HeaderExtractionResult(
                sawAnyHeaderNode = sawAnyHeaderNode,
                sawSkippedAdOrPromo = false,
                fingerprints = emptyList(),
                debugHint = if (sawAnyHeaderNode) "peek" else "",
            )
        }

        val sortedHeaders = if (root.height > 0) {
            headers.sortedBy { it.boundsTop }
        } else {
            headers
        }
        allHeaderTops.sort()

        val contentBottom = if (root.height > 0) {
            root.boundsTop + (root.height * 0.90f).toInt()
        } else {
            Int.MAX_VALUE
        }
        val adNodes = if (root.height > 0) {
            root.walkVisible()
                .filter { node ->
                    val cy = (node.boundsTop + node.boundsBottom) / 2
                    node.height > 0 && cy < contentBottom && (
                        node.isSponsoredMarker || isAdViewId(node.viewIdEntry)
                        )
                }
                .toList()
        } else {
            emptyList()
        }
        val promoNodes = if (root.height > 0) {
            root.walkVisible()
                .filter { node ->
                    val cy = (node.boundsTop + node.boundsBottom) / 2
                    node.height > 0 && cy < contentBottom && (
                        node.isFeedPromoMarker || isPromoViewId(node.viewIdEntry)
                        )
                }
                .toList()
        } else {
            emptyList()
        }

        var sawSkippedAdOrPromo = false
        var lastSkipHint = ""
        val candidates = mutableListOf<Long>()
        val seenInPass = HashSet<Long>()
        for (header in sortedHeaders) {
            val id = header.viewIdEntry ?: continue

            val nextHeaderTop = if (root.height > 0 && header.height > 0) {
                allHeaderTops.firstOrNull { it > header.boundsTop + 20 } ?: contentBottom
            } else {
                contentBottom
            }

            val bandAdMarker = if (root.height > 0 && header.height > 0 && adNodes.isNotEmpty()) {
                val bandTop = (header.boundsTop - 40).coerceAtLeast(root.boundsTop)
                val bandBottom = minOf(nextHeaderTop, header.boundsBottom + 1400, contentBottom)
                adNodes.firstOrNull { marker ->
                    marker.boundsBottom >= bandTop && marker.boundsTop <= bandBottom
                }
            } else {
                null
            }
            if (bandAdMarker != null) {
                sawSkippedAdOrPromo = true
                lastSkipHint = "band_ad(${bandAdMarker.viewIdEntry ?: "text"})"
                continue
            }

            val bandPromoMarker = if (root.height > 0 && header.height > 0 && promoNodes.isNotEmpty()) {
                val bandTop = (header.boundsTop - 80).coerceAtLeast(root.boundsTop)
                val bandBottom = minOf(nextHeaderTop, header.boundsBottom + 120, contentBottom)
                promoNodes.firstOrNull { marker ->
                    marker.boundsBottom >= bandTop && marker.boundsTop <= bandBottom
                }
            } else {
                null
            }
            if (bandPromoMarker != null) {
                sawSkippedAdOrPromo = true
                lastSkipHint = "band_promo(${bandPromoMarker.viewIdEntry ?: "text"})"
                continue
            }

            if (hasSponsoredOrPromoMarker(header, maxDepth = 10)) {
                sawSkippedAdOrPromo = true
                lastSkipHint = "hdr_ad_promo"
                continue
            }

            val fingerprint = if (id == "row_feed_profile_header") {
                computeStableHeaderHash(id, header)
            } else {
                computeSubtreeHash(id, header, maxDepth = 5)
            }
            if (fingerprint == 0L) {
                lastSkipHint = "noProfileName"
            } else if (seenInPass.add(fingerprint)) {
                candidates += fingerprint
            }
        }

        return HeaderExtractionResult(
            sawAnyHeaderNode = sawAnyHeaderNode,
            sawSkippedAdOrPromo = sawSkippedAdOrPromo,
            fingerprints = candidates,
            debugHint = lastSkipHint,
        )
    }

    private fun computeStableHeaderHash(id: String, node: UiNodeSnapshot): Long {
        fun findDescendantById(current: UiNodeSnapshot, targetId: String, depth: Int): UiNodeSnapshot? {
            if (depth > 0 && current.viewIdEntry == targetId) return current
            if (depth >= 6) return null
            for (child in current.children) {
                val found = findDescendantById(child, targetId, depth + 1)
                if (found != null) return found
            }
            return null
        }

        val nameNode = findDescendantById(node, "row_feed_photo_profile_name", depth = 0)
        if (nameNode != null) {
            val h = computeSubtreeHash("row_feed_photo_profile_name", nameNode, maxDepth = 3)
            if (h != 0L) {
                sawProfileNameInSession = true
                return h
            }
        }
        // Once we know this Instagram build exposes row_feed_photo_profile_name on normal posts,
        // skip half-loaded or non-post headers missing it so keys never flip and double-count.
        if (sawProfileNameInSession) {
            return 0L
        }
        val avatarNode = findDescendantById(node, "feed_header_avatar_tap_target", depth = 0)
        if (avatarNode != null) {
            val h = computeSubtreeHash("feed_header_avatar_tap_target", avatarNode, maxDepth = 3)
            if (h != 0L) return h
        }
        return computeSubtreeHash(id, node, maxDepth = 5)
    }

    private fun hasSponsoredOrPromoMarker(node: UiNodeSnapshot, maxDepth: Int = 10): Boolean {
        fun check(current: UiNodeSnapshot, depth: Int): Boolean {
            if (current.isSponsoredMarker || current.isFeedPromoMarker || isAdOrPromoViewId(current.viewIdEntry)) {
                return true
            }
            if (depth >= maxDepth) return false
            for (child in current.children) {
                if (check(child, depth + 1)) return true
            }
            return false
        }
        return check(node, depth = 0)
    }

    private fun computeSubtreeHash(viewId: String, node: UiNodeSnapshot, maxDepth: Int): Long {
        var hash = fnv1a64(viewId)
        var foundContentHash = false

        fun walk(current: UiNodeSnapshot, depth: Int) {
            current.contentDescHash?.let {
                hash = mixHash(hash, it)
                foundContentHash = true
            }
            if (depth > 0 && current.viewIdEntry != null) {
                hash = mixHash(hash, fnv1a64(current.viewIdEntry))
            }
            if (depth >= maxDepth) return
            for (child in current.children) {
                walk(child, depth + 1)
            }
        }

        walk(node, depth = 0)
        // Do not hash purely structural nodes with zero distinguishing metadata.
        return if (foundContentHash) hash else 0L
    }

    companion object {
        private const val FNV_OFFSET = -0x340d631b7bdddcdbL
        private const val FNV_PRIME = 0x100000001b3L

        private val AD_VIEW_ID_SUBSTRINGS = listOf(
            "sponsored",
            "ad_label",
            "ad_badge",
            "ad_cta",
            "feed_ad",
            "ad_banner",
        )

        private val PROMO_VIEW_ID_SUBSTRINGS = listOf(
            "netego",
            "pymk",
            "suggested_user",
        )

        fun isAdViewId(id: String?): Boolean {
            id ?: return false
            return AD_VIEW_ID_SUBSTRINGS.any { id.contains(it, ignoreCase = true) }
        }

        fun isPromoViewId(id: String?): Boolean {
            id ?: return false
            return PROMO_VIEW_ID_SUBSTRINGS.any { id.contains(it, ignoreCase = true) }
        }

        fun isAdOrPromoViewId(id: String?): Boolean = isAdViewId(id) || isPromoViewId(id)

        fun fnv1a64(input: String): Long {
            var hash = FNV_OFFSET
            for (ch in input) {
                hash = hash xor ch.code.toLong()
                hash *= FNV_PRIME
            }
            return hash
        }

        private fun mixHash(a: Long, b: Long): Long {
            var h = a xor b
            h *= FNV_PRIME
            return h
        }
    }
}
