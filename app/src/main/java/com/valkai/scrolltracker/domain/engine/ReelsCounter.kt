package com.valkai.scrolltracker.domain.engine

import com.valkai.scrolltracker.domain.model.CountedScroll
import com.valkai.scrolltracker.domain.model.CountingMethod
import com.valkai.scrolltracker.domain.model.TrackedSurface
import com.valkai.scrolltracker.domain.model.UiNodeSnapshot
import com.valkai.scrolltracker.domain.model.ViewIdConfig

/**
 * Counts discrete Instagram Reels transitions with a 300 ms dwell debounce.
 * - Uses authoritative vertical pager index when available so noisy video/UFI mutations
 *   never reset the dwell timer.
 * - Falls back to synthetic swipe counting on full vertical pager scrolls or stable
 *   nested author/caption text hashes (ignoring noisy dynamic containers).
 * - Commits an elapsed pending reel before switching to a new one so rapid swipes (>300 ms)
 *   aren't dropped.
 * - Returning immediately to the last committed reel does not double-count.
 * - Tracks dwell duration capped at maxReelDurationMs.
 */
class ReelsCounter(
    private val dwellDebounceMs: Long = 300L,
    private val maxReelDurationMs: Long = 10 * 60 * 1000L,
) {
    private var pendingKey: Long? = null
    private var pendingSinceMs: Long = 0L

    private var committedKey: Long? = null
    private var previousCommittedKey: Long? = null
    private var committedStartedMs: Long = 0L

    private var lastSeenPagerIndex: Int = -1
    private var hasSeenPagerIndex: Boolean = false
    private var syntheticSwipeCounter: Int = 0

    fun resetSession() {
        pendingKey = null
        pendingSinceMs = 0L
        committedKey = null
        previousCommittedKey = null
        committedStartedMs = 0L
        lastSeenPagerIndex = -1
        hasSeenPagerIndex = false
        syntheticSwipeCounter = 0
    }

    fun onReelsState(
        root: UiNodeSnapshot?,
        config: ViewIdConfig,
        pagerIndex: Int = -1,
        nowMs: Long,
        isVerticalPagerScroll: Boolean = false,
        scrollDeltaY: Int = 0,
        viewportHeightPx: Int = 0,
    ): List<CountedScroll> {
        val currentKey = resolveReelKey(
            root = root,
            config = config,
            pagerIndex = pagerIndex,
            isVerticalPagerScroll = isVerticalPagerScroll,
            scrollDeltaY = scrollDeltaY,
            viewportHeightPx = viewportHeightPx,
        ) ?: return pollPendingCommit(nowMs)

        if (currentKey == committedKey) {
            // Still watching the currently committed reel; cancel any stray pending switch.
            pendingKey = null
            return emptyList()
        }

        val emitted = mutableListOf<CountedScroll>()
        if (pendingKey == currentKey) {
            if (nowMs - pendingSinceMs >= dwellDebounceMs) {
                commitPending(nowMs)?.let { emitted += it }
            }
        } else {
            // If the user already dwelled >= dwellDebounceMs on the previous pending reel before
            // swiping to the next one, commit it now so rapid (>300 ms) swipes never drop counts.
            if (pendingKey != null && nowMs - pendingSinceMs >= dwellDebounceMs) {
                commitPending(nowMs)?.let { emitted += it }
            }
            pendingKey = currentKey
            pendingSinceMs = nowMs
        }
        return emitted
    }

    fun pollPendingCommit(nowMs: Long): List<CountedScroll> {
        val pending = pendingKey ?: return emptyList()
        if (pending == committedKey) {
            pendingKey = null
            return emptyList()
        }
        return if (nowMs - pendingSinceMs >= dwellDebounceMs) {
            listOfNotNull(commitPending(nowMs))
        } else {
            emptyList()
        }
    }

    fun onLeftReels(nowMs: Long): Long {
        pendingKey = null
        val duration = if (committedKey != null && committedStartedMs > 0L) {
            (nowMs - committedStartedMs).coerceIn(0L, maxReelDurationMs)
        } else {
            0L
        }
        committedStartedMs = 0L
        return duration
    }

    private fun resolveReelKey(
        root: UiNodeSnapshot?,
        config: ViewIdConfig,
        pagerIndex: Int,
        isVerticalPagerScroll: Boolean,
        scrollDeltaY: Int,
        viewportHeightPx: Int,
    ): Long? {
        // 1. Authoritative vertical pager index from TYPE_VIEW_SCROLLED.
        if (isVerticalPagerScroll && pagerIndex >= 0) {
            hasSeenPagerIndex = true
            lastSeenPagerIndex = pagerIndex
            return PAGER_KEY_PREFIX xor pagerIndex.toLong()
        }

        // 2. Keep sticky pager key across noisy content-changed events while the same reel plays.
        if (hasSeenPagerIndex && lastSeenPagerIndex >= 0) {
            return PAGER_KEY_PREFIX xor lastSeenPagerIndex.toLong()
        }

        // 3. Synthetic swipe counter when vertical pager scrolls >= 45% viewport without fromIndex.
        if (isVerticalPagerScroll && viewportHeightPx > 0 && scrollDeltaY >= (viewportHeightPx * 0.45f).toInt()) {
            syntheticSwipeCounter++
            return SYNTHETIC_KEY_PREFIX xor syntheticSwipeCounter.toLong()
        }

        // 4. Stable author/caption descendant hash (strictly excluding dynamic video/UFI containers).
        val authorCaptionHash = root?.let { extractStableAuthorCaptionHash(it) }
        if (authorCaptionHash != null) {
            return authorCaptionHash
        }

        // 5. Fallback to non-negative pager index if provided directly (e.g., unit tests/events).
        if (pagerIndex >= 0) {
            hasSeenPagerIndex = true
            lastSeenPagerIndex = pagerIndex
            return PAGER_KEY_PREFIX xor pagerIndex.toLong()
        }

        // Suppress unused param warning while keeping public signature stable for callers/tests.
        @Suppress("UNUSED_EXPRESSION")
        config
        return null
    }

    private fun commitPending(nowMs: Long): CountedScroll? {
        val newKey = pendingKey ?: return null
        pendingKey = null

        // Ignore bounce-back to the immediately previous committed reel.
        if (newKey == previousCommittedKey || newKey == committedKey) {
            committedKey = newKey
            committedStartedMs = nowMs
            return null
        }

        val priorDuration = if (committedKey != null && committedStartedMs > 0L) {
            (nowMs - committedStartedMs).coerceIn(0L, maxReelDurationMs)
        } else {
            0L
        }

        previousCommittedKey = committedKey
        committedKey = newKey
        committedStartedMs = nowMs

        return CountedScroll(
            surface = TrackedSurface.REELS,
            method = CountingMethod.REEL_TRANSITION,
            timestampMs = nowMs,
            durationMs = priorDuration,
        )
    }

    private fun extractStableAuthorCaptionHash(root: UiNodeSnapshot): Long? {
        var hash = FNV_OFFSET
        var hasSignal = false

        fun walkDescendants(node: UiNodeSnapshot, depth: Int) {
            node.contentDescHash?.let {
                hash = (hash xor it) * FNV_PRIME
                hasSignal = true
            }
            if (depth >= 4) return
            for (child in node.children) {
                walkDescendants(child, depth + 1)
            }
        }

        for (node in root.walkVisible()) {
            val id = node.viewIdEntry ?: continue
            if (id in NOISY_DYNAMIC_IDS) continue
            val isStableAuthorOrCaption = id in STABLE_AUTHOR_CAPTION_IDS ||
                id.contains("author", ignoreCase = true) ||
                id.contains("caption", ignoreCase = true)
            if (!isStableAuthorOrCaption) continue

            walkDescendants(node, depth = 0)
        }

        return if (hasSignal) hash else null
    }

    companion object {
        private const val FNV_OFFSET = -0x340d631b7bdddcdbL
        private const val FNV_PRIME = 0x100000001b3L
        private const val PAGER_KEY_PREFIX = 0x5245454c00000000L
        private const val SYNTHETIC_KEY_PREFIX = 0x5245454d00000000L

        private val STABLE_AUTHOR_CAPTION_IDS = setOf(
            "clips_author_username",
            "clips_author_info_component",
            "clips_caption_component",
        )

        private val NOISY_DYNAMIC_IDS = setOf(
            "clips_video_container",
            "clips_media_component",
            "clips_viewer_video_layout",
            "clips_ufi_component",
            "clips_swipe_refresh_container",
            "clips_viewer_view_pager",
        )
    }
}
