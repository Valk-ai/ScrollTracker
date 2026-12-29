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
    private var consecutiveScrollsWithoutFingerprints = 0

    private var accumulatedDownwardPx = 0
    private var lastFromIndex: Int? = null
    private var lastScrollY: Int? = null
    private var lastCountTimestampMs = 0L

    fun resetSession() {
        seenPostFingerprints.clear()
        hasSeededInitialPosts = false
        sawFingerprintNodesInSession = false
        consecutiveScrollsWithoutFingerprints = 0
        accumulatedDownwardPx = 0
        lastFromIndex = null
        lastScrollY = null
        lastCountTimestampMs = 0L
    }

    fun onFeedSnapshot(
        root: UiNodeSnapshot,
        config: ViewIdConfig,
        nowMs: Long,
    ): List<CountedScroll> {
        val fingerprints = extractPostFingerprints(root, config)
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
            return emptyList()
        }

        // Ignore explicit upward scrolls.
        val previousIndex = lastFromIndex
        val indexMovedDown = fromIndex >= 0 && previousIndex != null && fromIndex > previousIndex
        val indexMovedUp = fromIndex >= 0 && previousIndex != null && fromIndex < previousIndex
        if (effectiveDeltaY < 0 || (effectiveDeltaY == 0 && indexMovedUp)) {
            if (fromIndex >= 0) {
                lastFromIndex = fromIndex
            }
            return emptyList()
        }

        // Try primary post-fingerprint counting first when we have a node tree snapshot.
        val hasMovingDown = effectiveDeltaY > 0 || indexMovedDown || (effectiveDeltaY == 0 && previousIndex == null && toIndex > fromIndex)
        if (root != null) {
            val fingerprints = extractPostFingerprints(root, config)
            if (fingerprints.isNotEmpty()) {
                consecutiveScrollsWithoutFingerprints = 0
                if (fromIndex >= 0) {
                    lastFromIndex = fromIndex
                }
                if (!hasSeededInitialPosts) {
                    sawFingerprintNodesInSession = true
                    fingerprints.forEach { rememberPost(it) }
                    hasSeededInitialPosts = true
                    return emptyList()
                }
                if (!hasMovingDown && !sawFingerprintNodesInSession) {
                    return emptyList()
                }
                sawFingerprintNodesInSession = true
                return emitUnseenFingerprints(fingerprints, nowMs)
            }
        }

        if (effectiveDeltaY > 0 || indexMovedDown) {
            consecutiveScrollsWithoutFingerprints++
        }

        // Allow fallback immediately when fingerprints were never seen, OR after 3 consecutive
        // downward scrolls without fingerprints (e.g., very tall posts or renamed IDs).
        if (sawFingerprintNodesInSession && consecutiveScrollsWithoutFingerprints < 3) {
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
    ): List<Long> {
        val primaryIds = setOf(
            "row_feed_profile_header",
            "row_feed_photo_profile_name",
            "feed_header_avatar_tap_target",
        ).intersect(config.feedPostHeaderIds) + (config.feedPostHeaderIds - ViewIdConfig.DEFAULT_FEED_POST_HEADER_IDS)

        val candidates = mutableListOf<Long>()
        val seenInPass = HashSet<Long>()

        for (node in root.walkVisible()) {
            val id = node.viewIdEntry ?: continue
            val isPrimaryHeader = id in primaryIds ||
                id == "row_feed_profile_header" ||
                id == "row_feed_photo_profile_name" ||
                id == "feed_header_avatar_tap_target"
            if (!isPrimaryHeader) continue

            val fingerprint = computeSubtreeHash(id, node, maxDepth = 5)
            if (fingerprint != 0L && seenInPass.add(fingerprint)) {
                candidates += fingerprint
            }
        }

        // Fallback to any configured feed post header ID if specific header rows aren't present.
        if (candidates.isEmpty()) {
            for (node in root.walkVisible()) {
                val id = node.viewIdEntry ?: continue
                if (id in config.feedPostHeaderIds && node.contentDescHash != null) {
                    val fingerprint = mixHash(fnv1a64(id), node.contentDescHash)
                    if (seenInPass.add(fingerprint)) {
                        candidates += fingerprint
                    }
                }
            }
        }

        return candidates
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
