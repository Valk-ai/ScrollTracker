package com.valkai.scrolltracker.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.valkai.scrolltracker.ScrollTrackerApplication
import com.valkai.scrolltracker.data.diagnostics.LiveDiagnosticsBus
import com.valkai.scrolltracker.data.prefs.UserSettingsRepository
import com.valkai.scrolltracker.data.repository.ScrollRepository
import com.valkai.scrolltracker.domain.engine.BrainHealthCalculator
import com.valkai.scrolltracker.domain.engine.HybridFeedCounter
import com.valkai.scrolltracker.domain.engine.InstagramSurfaceClassifier
import com.valkai.scrolltracker.domain.engine.LimitEvaluator
import com.valkai.scrolltracker.domain.engine.ReelsCounter
import com.valkai.scrolltracker.domain.engine.SessionTracker
import com.valkai.scrolltracker.domain.engine.SmartFeedLockController
import com.valkai.scrolltracker.domain.engine.SmartLockState
import com.valkai.scrolltracker.domain.model.CountedScroll
import com.valkai.scrolltracker.domain.model.DetectedSurface
import com.valkai.scrolltracker.domain.model.DiagnosticSnapshot
import com.valkai.scrolltracker.domain.model.FocusSchedule
import com.valkai.scrolltracker.domain.model.HealthBand
import com.valkai.scrolltracker.domain.model.LockDecision
import com.valkai.scrolltracker.domain.model.TrackedAppProfile
import com.valkai.scrolltracker.domain.model.TrackedSurface
import com.valkai.scrolltracker.domain.model.UiNodeSnapshot
import com.valkai.scrolltracker.domain.model.UserSettings
import com.valkai.scrolltracker.domain.model.ViewIdConfig
import com.valkai.scrolltracker.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.util.UUID
import kotlin.math.abs

class ScrollTrackerAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private lateinit var settingsRepository: UserSettingsRepository
    private lateinit var scrollRepository: ScrollRepository
    private lateinit var windowManager: WindowManager
    private lateinit var pillOverlay: FloatingPillOverlayController
    private lateinit var blockerOverlay: BlockerOverlayController

    private val feedCounter = HybridFeedCounter()
    private val reelsCounter = ReelsCounter()
    private val sessionTracker = SessionTracker()
    private val smartLock = SmartFeedLockController()

    @Volatile private var currentSettings = UserSettings()
    @Volatile private var currentSchedules: List<FocusSchedule> = emptyList()
    @Volatile private var todayFeedCount = 0
    @Volatile private var todayReelsCount = 0
    @Volatile private var activePackage: String? = null
    @Volatile private var activeSurface: DetectedSurface = DetectedSurface.UNKNOWN
    @Volatile private var lastKnownTrackedSurface: TrackedSurface? = null
    @Volatile private var activeSessionId: String = UUID.randomUUID().toString()

    private var reelsPollJob: Job? = null
    private var dayCountsJob: Job? = null
    private var testPillJob: Job? = null
    private var pendingPillHideJob: Job? = null
    private var lastDiagnosticPublishMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        val app = application as ScrollTrackerApplication
        settingsRepository = app.container.settingsRepository
        scrollRepository = app.container.scrollRepository

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        pillOverlay = FloatingPillOverlayController(
            context = this,
            windowManager = windowManager,
            onTapOpenApp = { openMainApp() },
            onPositionChanged = { snapRight, verticalFraction ->
                serviceScope.launch {
                    settingsRepository.saveOverlayPosition(snapRight, verticalFraction)
                }
            },
            onOverlayStatusChanged = { status, error ->
                LiveDiagnosticsBus.updateTelemetry {
                    it.copy(overlayStatus = status, lastOverlayError = error)
                }
            },
        )
        blockerOverlay = BlockerOverlayController(
            context = this,
            windowManager = windowManager,
            onLeaveInstagram = { handleLeaveInstagram() },
            onGoToDms = { handleGoToDms() },
            onLeaveReels = { handleLeaveReels() },
            onOverlayStatusChanged = { status, error ->
                LiveDiagnosticsBus.updateTelemetry {
                    it.copy(overlayStatus = status, lastOverlayError = error)
                }
            },
        )

        _isRunning.value = true
        LiveDiagnosticsBus.updateTelemetry {
            it.copy(serviceRunning = true, overlayStatus = "Ready", lastOverlayError = null)
        }
        observeState()
        startReelsDwellTicker()
    }

    private fun observeState() {
        serviceScope.launch {
            settingsRepository.settingsFlow.collectLatest { settings ->
                currentSettings = settings
                if (!settings.overlayEnabled || settings.ruleConfig.trackingPaused) {
                    cancelPendingPillHide()
                    pillOverlay.hide()
                }
                if (settings.ruleConfig.trackingPaused) {
                    blockerOverlay.hide()
                }
            }
        }
        serviceScope.launch {
            settingsRepository.settingsFlow
                .map { it.ruleConfig.dailyResetHour }
                .distinctUntilChanged()
                .collectLatest { resetHour ->
                    restartDayCountsObserver(resetHour)
                }
        }
        serviceScope.launch {
            scrollRepository.observeSchedules().collectLatest { schedules ->
                currentSchedules = schedules
            }
        }
        serviceScope.launch {
            testPillRequests.collect {
                showTestPillFor5Seconds()
            }
        }
    }

    private fun showTestPillFor5Seconds() {
        testPillJob?.cancel()
        cancelPendingPillHide()
        val settings = currentSettings
        pillOverlay.showOrUpdate(
            surface = TrackedSurface.MAIN_FEED,
            count = 7,
            cap = settings.ruleConfig.mainFeedDailyCap.takeIf { it > 0 } ?: 30,
            band = HealthBand.HEALTHY,
            savedSnapRight = settings.overlaySnapRight,
            savedVerticalFraction = settings.overlayVerticalFraction,
        )
        testPillJob = serviceScope.launch {
            delay(5_000L)
            if (activePackage == null || lastKnownTrackedSurface == null) {
                pillOverlay.hide()
            } else {
                val pkg = activePackage ?: return@launch
                refreshOverlays(pkg, activeSurface, System.currentTimeMillis())
            }
        }
    }

    private fun restartDayCountsObserver(resetHour: Int) {
        dayCountsJob?.cancel()
        dayCountsJob = serviceScope.launch {
            val bounds = LimitEvaluator.computeResetDayBounds(ZonedDateTime.now(), resetHour)
            launch {
                scrollRepository.observeCountSince(TrackedSurface.MAIN_FEED, bounds.startEpochMs)
                    .collectLatest { count -> todayFeedCount = count }
            }
            launch {
                scrollRepository.observeCountSince(TrackedSurface.REELS, bounds.startEpochMs)
                    .collectLatest { count -> todayReelsCount = count }
            }
        }
    }

    private fun startReelsDwellTicker() {
        reelsPollJob?.cancel()
        reelsPollJob = serviceScope.launch {
            while (true) {
                delay(150L)
                val nowMs = System.currentTimeMillis()
                sessionTracker.clearExpiredCooldowns(nowMs)
                if (lastKnownTrackedSurface == TrackedSurface.REELS && activePackage != null && !blockerOverlay.isShowing) {
                    val pkg = activePackage ?: continue
                    val committed = reelsCounter.pollPendingCommit(nowMs)
                    if (committed.isNotEmpty()) {
                        persistCountedScrolls(pkg, committed)
                        val reelsLock = evaluateSurfaceLock(TrackedSurface.REELS, ZonedDateTime.now())
                        if (reelsLock.isLocked) {
                            smartLock.triggerNow()
                        }
                        refreshOverlays(pkg, DetectedSurface.REELS, nowMs)
                    }
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val eventPackage = event.packageName?.toString() ?: return

        // Ignore our own overlay / app windows so we don't hide the blocker we just drew.
        if (eventPackage == packageName) return

        val isScrollEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
        LiveDiagnosticsBus.updateTelemetry {
            it.copy(
                serviceRunning = true,
                totalEvents = it.totalEvents + 1,
                scrollEvents = it.scrollEvents + if (isScrollEvent) 1 else 0,
                lastPackageSeen = eventPackage,
            )
        }

        // Ignore transient SystemUI chrome (status bar, gesture pill, volume slider)
        // when a tracked app window is still visible.
        if (eventPackage == "com.android.systemui") {
            val currentPkg = activePackage
            if (currentPkg != null && hasAppWindowInHierarchy(currentPkg)) {
                return
            }
        }

        val profile = TrackedAppProfile.find(eventPackage)
        if (profile == null) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && activePackage != null) {
                val trackedPkg = activePackage
                if (trackedPkg == null || !hasAppWindowInHierarchy(trackedPkg)) {
                    onLeftTrackedApp(System.currentTimeMillis())
                }
            }
            return
        }

        LiveDiagnosticsBus.updateTelemetry {
            it.copy(instagramEvents = it.instagramEvents + 1)
        }

        // CRITICAL BLOCKER STABILITY GUARD: once the blocker is covering a locked surface,
        // do NOT re-classify occluded Instagram views underneath it or flash/dismiss it.
        if (blockerOverlay.isShowing) {
            val lockedSurface = blockerOverlay.lockedSurface ?: lastKnownTrackedSurface ?: TrackedSurface.REELS
            val stillLocked = !currentSettings.ruleConfig.trackingPaused &&
                evaluateSurfaceLock(lockedSurface, ZonedDateTime.now()).isLocked
            if (stillLocked) {
                return
            }
            blockerOverlay.hide()
            smartLock.onLeftTrackedApp()
        }

        val nowMs = System.currentTimeMillis()
        if (activePackage != eventPackage) {
            activePackage = eventPackage
            activeSessionId = UUID.randomUUID().toString()
            lastKnownTrackedSurface = null
            feedCounter.resetSession()
            reelsCounter.resetSession()
        }

        val config = profile.defaultViewIds.mergeOverrides(currentSettings.customIdOverrides)
        val (screenW, screenH) = screenSizePx()
        val rootNode = findAppRootNode(eventPackage, event)
        if (rootNode == null) {
            LiveDiagnosticsBus.updateTelemetry { it.copy(rootNullCount = it.rootNullCount + 1) }
            val sticky = lastKnownTrackedSurface
            if (sticky != null && isScrollEvent && !currentSettings.ruleConfig.trackingPaused) {
                handleStickyScrollWithoutRoot(eventPackage, sticky, event, config, screenH, nowMs)
            }
            return
        }

        val buildResult = NodeSnapshotMapper.toSnapshot(
            root = rootNode,
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            packageName = eventPackage,
            config = config,
        ) ?: return

        val snapshot = buildResult.snapshot
        val classification = InstagramSurfaceClassifier.classify(snapshot, config)
        val previousTracked = lastKnownTrackedSurface
        activeSurface = classification.surface

        LiveDiagnosticsBus.updateTelemetry {
            it.copy(
                lastNodesVisited = buildResult.totalNodesVisited,
                lastMaxDepth = buildResult.maxDepthSeen,
            )
        }
        publishDiagnostics(
            pkg = eventPackage,
            snapshot = snapshot,
            surface = classification.surface,
            reason = classification.reason,
            matchedIds = classification.matchedIds,
            nodesVisited = buildResult.totalNodesVisited,
            maxDepthSeen = buildResult.maxDepthSeen,
            nowMs = nowMs,
        )

        val settings = currentSettings
        if (settings.ruleConfig.trackingPaused) {
            cancelPendingPillHide()
            pillOverlay.hide()
            blockerOverlay.hide()
            return
        }

        val nowZdt = ZonedDateTime.now()
        when (classification.surface) {
            DetectedSurface.IGNORED -> {
                if (previousTracked == TrackedSurface.REELS) {
                    reelsCounter.onLeftReels(nowMs)
                }
                lastKnownTrackedSurface = null
                feedCounter.resetSession()
                smartLock.onSurfaceUpdate(DetectedSurface.IGNORED, isSurfaceLocked = false, nowMs = nowMs)
                blockerOverlay.hide()
                scheduleDebouncedPillHide()
            }

            DetectedSurface.UNKNOWN -> {
                // Sticky behavior: do NOT wipe counters or hide the floating pill on transient
                // UNKNOWN frames (e.g., mid-scroll layout churn or overlay animation).
                val sticky = previousTracked
                if (sticky != null) {
                    cancelPendingPillHide()
                    val effectiveSurface = if (sticky == TrackedSurface.REELS) {
                        DetectedSurface.REELS
                    } else {
                        DetectedSurface.MAIN_FEED
                    }
                    if (isScrollEvent) {
                        processScrollForTrackedSurface(
                            eventPackage = eventPackage,
                            trackedSurface = sticky,
                            event = event,
                            snapshot = snapshot,
                            config = config,
                            viewportHeightPx = screenH,
                            nowMs = nowMs,
                            nowZdt = nowZdt,
                        )
                    }
                    refreshOverlays(eventPackage, effectiveSurface, nowMs)
                } else {
                    val mainLock = evaluateSurfaceLock(TrackedSurface.MAIN_FEED, nowZdt)
                    smartLock.onSurfaceUpdate(DetectedSurface.UNKNOWN, isSurfaceLocked = mainLock.isLocked, nowMs = nowMs)
                    if (!mainLock.isLocked) {
                        scheduleDebouncedPillHide()
                        blockerOverlay.hide()
                    }
                }
            }

            DetectedSurface.REELS -> {
                cancelPendingPillHide()
                if (previousTracked == TrackedSurface.MAIN_FEED) {
                    feedCounter.resetSession()
                }
                lastKnownTrackedSurface = TrackedSurface.REELS
                val reelsLock = evaluateSurfaceLock(TrackedSurface.REELS, nowZdt)
                smartLock.onSurfaceUpdate(DetectedSurface.REELS, isSurfaceLocked = reelsLock.isLocked, nowMs = nowMs)

                if (!reelsLock.isLocked) {
                    if (isScrollEvent) {
                        processScrollForTrackedSurface(
                            eventPackage = eventPackage,
                            trackedSurface = TrackedSurface.REELS,
                            event = event,
                            snapshot = snapshot,
                            config = config,
                            viewportHeightPx = screenH,
                            nowMs = nowMs,
                            nowZdt = nowZdt,
                        )
                    } else {
                        val counted = reelsCounter.onReelsState(
                            root = snapshot,
                            config = config,
                            pagerIndex = -1,
                            nowMs = nowMs,
                            isVerticalPagerScroll = false,
                        )
                        if (counted.isNotEmpty()) {
                            persistCountedScrolls(eventPackage, counted)
                        }
                    }
                }
                refreshOverlays(eventPackage, DetectedSurface.REELS, nowMs)
            }

            DetectedSurface.MAIN_FEED -> {
                cancelPendingPillHide()
                if (previousTracked == TrackedSurface.REELS) {
                    reelsCounter.onLeftReels(nowMs)
                    feedCounter.resetSession()
                } else if (previousTracked == null) {
                    feedCounter.resetSession()
                }
                lastKnownTrackedSurface = TrackedSurface.MAIN_FEED
                val feedLock = evaluateSurfaceLock(TrackedSurface.MAIN_FEED, nowZdt)
                smartLock.onSurfaceUpdate(DetectedSurface.MAIN_FEED, isSurfaceLocked = feedLock.isLocked, nowMs = nowMs)

                if (isScrollEvent) {
                    processScrollForTrackedSurface(
                        eventPackage = eventPackage,
                        trackedSurface = TrackedSurface.MAIN_FEED,
                        event = event,
                        snapshot = snapshot,
                        config = config,
                        viewportHeightPx = screenH,
                        nowMs = nowMs,
                        nowZdt = nowZdt,
                    )
                } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && !feedLock.isLocked) {
                    val counted = feedCounter.onFeedSnapshot(snapshot, config, nowMs)
                    if (counted.isNotEmpty()) {
                        persistCountedScrolls(eventPackage, counted)
                    }
                }
                refreshOverlays(eventPackage, DetectedSurface.MAIN_FEED, nowMs)
            }
        }
    }

    private fun processScrollForTrackedSurface(
        eventPackage: String,
        trackedSurface: TrackedSurface,
        event: AccessibilityEvent,
        snapshot: UiNodeSnapshot?,
        config: ViewIdConfig,
        viewportHeightPx: Int,
        nowMs: Long,
        nowZdt: ZonedDateTime,
    ) {
        val source = try {
            event.source
        } catch (_: Throwable) {
            null
        }
        val sourceId = source?.viewIdResourceName?.substringAfter(":id/")
        val sourceClass = source?.className?.toString().orEmpty()

        // Ignore horizontal tab-switcher scrolls across Instagram's swipeable_tab_view_pager.
        if (sourceId in TAB_SWITCHER_CONTAINER_IDS) {
            return
        }

        val deltaY = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) event.scrollDeltaY else 0
        val deltaX = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) event.scrollDeltaX else 0
        if (deltaX != 0 && abs(deltaX) > abs(deltaY)) {
            return
        }

        if (trackedSurface == TrackedSurface.REELS) {
            val reelsLock = evaluateSurfaceLock(TrackedSurface.REELS, nowZdt)
            if (!reelsLock.isLocked) {
                val isVerticalPagerScroll = sourceId in config.reelsViewerIds ||
                    sourceClass.contains("ViewPager", ignoreCase = true) ||
                    sourceId == "reel_recycler"
                val counted = reelsCounter.onReelsState(
                    root = snapshot,
                    config = config,
                    pagerIndex = event.fromIndex,
                    nowMs = nowMs,
                    isVerticalPagerScroll = isVerticalPagerScroll,
                    scrollDeltaY = deltaY,
                    viewportHeightPx = viewportHeightPx,
                )
                if (counted.isNotEmpty()) {
                    persistCountedScrolls(eventPackage, counted)
                }
            }
            return
        }

        val feedLock = evaluateSurfaceLock(TrackedSurface.MAIN_FEED, nowZdt)
        val counted = feedCounter.onFeedScrolled(
            scrollDeltaY = deltaY,
            scrollDeltaX = deltaX,
            fromIndex = event.fromIndex,
            toIndex = event.toIndex,
            viewportHeightPx = viewportHeightPx,
            nowMs = nowMs,
            root = snapshot,
            config = config,
            scrollY = event.scrollY,
        )
        if (feedLock.isLocked) {
            smartLock.onFeedDownwardScroll(
                deltaY = deltaY,
                viewportHeightPx = viewportHeightPx,
                graceFraction = currentSettings.ruleConfig.smartFeedGraceFraction,
                isMainFeedLocked = true,
                postTransitionDetected = counted.isNotEmpty(),
                nowMs = nowMs,
            )
        } else if (counted.isNotEmpty()) {
            persistCountedScrolls(eventPackage, counted)
        }
    }

    private fun handleStickyScrollWithoutRoot(
        eventPackage: String,
        sticky: TrackedSurface,
        event: AccessibilityEvent,
        config: ViewIdConfig,
        viewportHeightPx: Int,
        nowMs: Long,
    ) {
        processScrollForTrackedSurface(
            eventPackage = eventPackage,
            trackedSurface = sticky,
            event = event,
            snapshot = null,
            config = config,
            viewportHeightPx = viewportHeightPx,
            nowMs = nowMs,
            nowZdt = ZonedDateTime.now(),
        )
        refreshOverlays(
            eventPackage,
            if (sticky == TrackedSurface.REELS) DetectedSurface.REELS else DetectedSurface.MAIN_FEED,
            nowMs,
        )
    }

    private fun refreshOverlays(
        pkg: String,
        surface: DetectedSurface,
        nowMs: Long,
    ) {
        val settings = currentSettings
        if (settings.ruleConfig.trackingPaused) {
            cancelPendingPillHide()
            pillOverlay.hide()
            blockerOverlay.hide()
            return
        }

        val trackedSurface = when (surface) {
            DetectedSurface.MAIN_FEED -> TrackedSurface.MAIN_FEED
            DetectedSurface.REELS -> TrackedSurface.REELS
            else -> lastKnownTrackedSurface ?: run {
                scheduleDebouncedPillHide()
                blockerOverlay.hide()
                return
            }
        }

        val nowZdt = ZonedDateTime.now()
        val lockDecision = evaluateSurfaceLock(trackedSurface, nowZdt)
        val feedCount = todayFeedCount
        val reelsCount = todayReelsCount
        val feedCap = settings.ruleConfig.mainFeedDailyCap
        val reelsCap = settings.ruleConfig.reelsDailyCap

        if (lockDecision.isLocked && smartLock.state == SmartLockState.TRIGGERED) {
            val health = BrainHealthCalculator.calculate(feedCount, reelsCount, feedCap, reelsCap)
            cancelPendingPillHide()
            pillOverlay.hide()
            blockerOverlay.show(
                surface = trackedSurface,
                lockDecision = lockDecision,
                feedCount = feedCount,
                feedCap = feedCap,
                reelsCount = reelsCount,
                reelsCap = reelsCap,
                brainHealthPercent = health.scorePercent,
            )
            return
        }

        blockerOverlay.hide()

        if (settings.overlayEnabled && activePackage == pkg) {
            cancelPendingPillHide()
            val count = if (trackedSurface == TrackedSurface.MAIN_FEED) feedCount else reelsCount
            val cap = if (trackedSurface == TrackedSurface.MAIN_FEED) feedCap else reelsCap
            val band = BrainHealthCalculator.usageBand(count, cap)
            pillOverlay.showOrUpdate(
                surface = trackedSurface,
                count = count,
                cap = cap,
                band = band,
                savedSnapRight = settings.overlaySnapRight,
                savedVerticalFraction = settings.overlayVerticalFraction,
            )
        } else {
            cancelPendingPillHide()
            pillOverlay.hide()
        }
    }

    private fun scheduleDebouncedPillHide() {
        if (pendingPillHideJob?.isActive == true) return
        pendingPillHideJob = serviceScope.launch {
            delay(300L)
            pillOverlay.hide()
        }
    }

    private fun cancelPendingPillHide() {
        pendingPillHideJob?.cancel()
        pendingPillHideJob = null
    }

    private fun evaluateSurfaceLock(surface: TrackedSurface, nowZdt: ZonedDateTime): LockDecision =
        LimitEvaluator.evaluateLock(
            surface = surface,
            dailyCount = if (surface == TrackedSurface.MAIN_FEED) todayFeedCount else todayReelsCount,
            config = currentSettings.ruleConfig,
            schedules = currentSchedules,
            sessionCooldownUntilMs = sessionTracker.getCooldownUntilMs(surface),
            now = nowZdt,
        )

    private fun persistCountedScrolls(appPackage: String, scrolls: List<CountedScroll>) {
        val ruleConfig = currentSettings.ruleConfig
        val sessionId = activeSessionId
        val nowZdt = ZonedDateTime.now()
        for (scroll in scrolls) {
            sessionTracker.recordScroll(scroll.surface, scroll.timestampMs, ruleConfig)
            if (scroll.surface == TrackedSurface.MAIN_FEED) {
                todayFeedCount++
            } else {
                todayReelsCount++
            }
            if (evaluateSurfaceLock(scroll.surface, nowZdt).isLocked) {
                smartLock.triggerNow()
            }
            serviceScope.launch {
                scrollRepository.recordScroll(
                    appPackage = appPackage,
                    surface = scroll.surface,
                    countingMethod = scroll.method,
                    sessionId = sessionId,
                    timestampMs = scroll.timestampMs,
                    durationMs = scroll.durationMs,
                )
            }
        }
    }

    private fun handleLeaveInstagram() {
        cancelPendingPillHide()
        blockerOverlay.hide()
        pillOverlay.hide()
        smartLock.onLeftTrackedApp()
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    private fun handleLeaveReels() {
        val nowMs = System.currentTimeMillis()
        blockerOverlay.hide()
        smartLock.onGoToDmsClicked(nowMs)
        performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private fun handleGoToDms() {
        val nowMs = System.currentTimeMillis()
        blockerOverlay.hide()
        smartLock.onGoToDmsClicked(nowMs)

        val pkg = activePackage ?: TrackedAppProfile.INSTAGRAM_PACKAGE
        val profile = TrackedAppProfile.find(pkg) ?: TrackedAppProfile.SUPPORTED_PROFILES.first()
        val config = profile.defaultViewIds.mergeOverrides(currentSettings.customIdOverrides)
        val root = findAppRootNode(pkg, event = null)
        val dmNode = NodeSnapshotMapper.findDmButtonNode(root, config)
        if (dmNode != null) {
            dmNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
    }

    private fun onLeftTrackedApp(nowMs: Long) {
        if (lastKnownTrackedSurface == TrackedSurface.REELS) {
            reelsCounter.onLeftReels(nowMs)
        }
        cancelPendingPillHide()
        activePackage = null
        activeSurface = DetectedSurface.UNKNOWN
        lastKnownTrackedSurface = null
        feedCounter.resetSession()
        reelsCounter.resetSession()
        smartLock.onLeftTrackedApp()
        pillOverlay.hide()
        blockerOverlay.hide()
    }

    private fun hasAppWindowInHierarchy(targetPackage: String): Boolean {
        val windowList = try {
            windows
        } catch (_: Throwable) {
            return false
        } ?: return false
        return windowList.any { window ->
            window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                window.root?.packageName?.toString() == targetPackage
        }
    }

    private fun findAppRootNode(
        targetPackage: String,
        event: AccessibilityEvent?,
    ): AccessibilityNodeInfo? {
        val windowList = try {
            windows
        } catch (_: Throwable) {
            null
        }
        if (windowList != null) {
            var fallbackAppRoot: AccessibilityNodeInfo? = null
            for (window in windowList) {
                if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val root = try {
                    window.root
                } catch (_: Throwable) {
                    null
                } ?: continue
                if (root.packageName?.toString() == targetPackage) {
                    if (window.isActive || window.isFocused) {
                        return root
                    }
                    if (fallbackAppRoot == null) {
                        fallbackAppRoot = root
                    }
                }
            }
            if (fallbackAppRoot != null) return fallbackAppRoot
        }

        val activeRoot = try {
            rootInActiveWindow
        } catch (_: Throwable) {
            null
        }
        if (activeRoot != null && activeRoot.packageName?.toString() == targetPackage) {
            return activeRoot
        }

        var cursor = try {
            event?.source
        } catch (_: Throwable) {
            null
        }
        var hops = 0
        while (cursor != null && hops < 48) {
            val parent = try {
                cursor.parent
            } catch (_: Throwable) {
                null
            } ?: break
            cursor = parent
            hops++
        }
        return cursor
    }

    private fun screenSizePx(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && ::windowManager.isInitialized) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels.coerceAtLeast(1) to dm.heightPixels.coerceAtLeast(1)
        }
    }

    private fun publishDiagnostics(
        pkg: String,
        snapshot: UiNodeSnapshot,
        surface: DetectedSurface,
        reason: String,
        matchedIds: List<String>,
        nodesVisited: Int,
        maxDepthSeen: Int,
        nowMs: Long,
    ) {
        if (nowMs - lastDiagnosticPublishMs < 400L) return
        lastDiagnosticPublishMs = nowMs
        LiveDiagnosticsBus.publish(
            DiagnosticSnapshot(
                timestampMs = nowMs,
                packageName = pkg,
                detectedSurface = surface,
                classificationReason = reason,
                matchedIds = matchedIds,
                nodesVisited = nodesVisited,
                maxDepthSeen = maxDepthSeen,
                distinctViewIds = NodeSnapshotMapper.collectDistinctViewIds(snapshot),
                candidateNodes = NodeSnapshotMapper.toDiagnosticNodes(snapshot),
            ),
        )
    }

    private fun openMainApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    override fun onInterrupt() {
        cancelPendingPillHide()
        if (::pillOverlay.isInitialized) pillOverlay.hide()
        if (::blockerOverlay.isInitialized) blockerOverlay.hide()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        _isRunning.value = false
        cancelPendingPillHide()
        LiveDiagnosticsBus.updateTelemetry { it.copy(serviceRunning = false, overlayStatus = "Unbound") }
        if (::pillOverlay.isInitialized) pillOverlay.hide()
        if (::blockerOverlay.isInitialized) blockerOverlay.hide()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _isRunning.value = false
        cancelPendingPillHide()
        LiveDiagnosticsBus.updateTelemetry { it.copy(serviceRunning = false, overlayStatus = "Stopped") }
        if (::pillOverlay.isInitialized) pillOverlay.hide()
        if (::blockerOverlay.isInitialized) blockerOverlay.hide()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private val TAB_SWITCHER_CONTAINER_IDS = setOf(
            "swipeable_tab_view_pager",
            "swipeable_nav_view_pager_inner_recycler_view",
        )

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val testPillRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        fun requestTestPill() {
            testPillRequests.tryEmit(Unit)
        }

        fun isEnabledInSettings(context: Context): Boolean {
            val expected = ComponentName(context, ScrollTrackerAccessibilityService::class.java).flattenToString()
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
        }
    }
}
