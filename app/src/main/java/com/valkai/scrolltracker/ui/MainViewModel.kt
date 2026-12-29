package com.valkai.scrolltracker.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.valkai.scrolltracker.data.diagnostics.LiveDiagnosticsBus
import com.valkai.scrolltracker.data.prefs.UserSettingsRepository
import com.valkai.scrolltracker.data.repository.ScrollRepository
import com.valkai.scrolltracker.domain.engine.BrainHealthCalculator
import com.valkai.scrolltracker.domain.engine.InsightsAggregator
import com.valkai.scrolltracker.domain.engine.InsightsSummary
import com.valkai.scrolltracker.domain.engine.LimitEvaluator
import com.valkai.scrolltracker.domain.engine.StrictFrictionPolicy
import com.valkai.scrolltracker.domain.model.BrainHealthResult
import com.valkai.scrolltracker.domain.model.CustomIdOverrides
import com.valkai.scrolltracker.domain.model.DiagnosticSnapshot
import com.valkai.scrolltracker.domain.model.FocusSchedule
import com.valkai.scrolltracker.domain.model.HealthBand
import com.valkai.scrolltracker.domain.model.LockDecision
import com.valkai.scrolltracker.domain.model.RuleConfig
import com.valkai.scrolltracker.domain.model.ServiceTelemetry
import com.valkai.scrolltracker.domain.model.TrackedSurface
import com.valkai.scrolltracker.domain.model.UserSettings
import com.valkai.scrolltracker.service.ScrollTrackerAccessibilityService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZonedDateTime
import java.util.UUID

data class PendingStrictAction(
    val description: String,
    val execute: () -> Unit,
)

data class ScrollTrackerUiState(
    val isLoaded: Boolean = false,
    val settings: UserSettings = UserSettings(),
    val schedules: List<FocusSchedule> = emptyList(),
    val todayFeedCount: Int = 0,
    val todayReelsCount: Int = 0,
    val brainHealth: BrainHealthResult = BrainHealthResult(100, HealthBand.HEALTHY, 0f, 0f),
    val feedBand: HealthBand = HealthBand.HEALTHY,
    val reelsBand: HealthBand = HealthBand.HEALTHY,
    val feedLockDecision: LockDecision = LockDecision.UNLOCKED,
    val reelsLockDecision: LockDecision = LockDecision.UNLOCKED,
    val insights: InsightsSummary = InsightsAggregator.aggregate(
        events = emptyList(),
        now = ZonedDateTime.now(),
        dailyResetHour = 0,
        mainFeedDailyCap = RuleConfig.DEFAULT_MAIN_FEED_DAILY_CAP,
        reelsDailyCap = RuleConfig.DEFAULT_REELS_DAILY_CAP,
    ),
    val serviceEnabled: Boolean = false,
    val serviceRunning: Boolean = false,
    val latestDiagnostics: DiagnosticSnapshot = DiagnosticSnapshot(),
    val recentDiagnostics: List<DiagnosticSnapshot> = emptyList(),
    val serviceTelemetry: ServiceTelemetry = ServiceTelemetry(),
    val pendingStrictAction: PendingStrictAction? = null,
    val showBlockerPreview: Boolean = false,
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val appContext: Context,
    private val settingsRepository: UserSettingsRepository,
    private val scrollRepository: ScrollRepository,
) : ViewModel() {

    private val _serviceEnabled = MutableStateFlow(ScrollTrackerAccessibilityService.isEnabledInSettings(appContext))
    private val _pendingStrictAction = MutableStateFlow<PendingStrictAction?>(null)
    private val _showBlockerPreview = MutableStateFlow(false)
    private val _clockTick = MutableStateFlow(System.currentTimeMillis())

    val pendingStrictAction: StateFlow<PendingStrictAction?> = _pendingStrictAction.asStateFlow()

    init {
        viewModelScope.launch {
            while (true) {
                _serviceEnabled.value = ScrollTrackerAccessibilityService.isEnabledInSettings(appContext)
                _clockTick.value = System.currentTimeMillis()
                delay(1_000L)
            }
        }
    }

    private val events30dFlow = settingsRepository.settingsFlow
        .map { it.ruleConfig.dailyResetHour }
        .distinctUntilChanged()
        .flatMapLatest { resetHour ->
            val now = ZonedDateTime.now()
            val todayBounds = LimitEvaluator.computeResetDayBounds(now, resetHour)
            val thirtyDaysAgo = todayBounds.logicalDate.minusDays(30)
                .atStartOfDay(now.zone)
                .toInstant()
                .toEpochMilli()
            scrollRepository.observeEventsSince(thirtyDaysAgo)
        }

    private val baseDataFlow = combine(
        settingsRepository.settingsFlow,
        scrollRepository.observeSchedules(),
        events30dFlow,
        _serviceEnabled,
        ScrollTrackerAccessibilityService.isRunning,
    ) { settings, schedules, events, enabled, running ->
        BaseData(settings, schedules, events, enabled, running)
    }

    private val diagnosticsBundleFlow = combine(
        LiveDiagnosticsBus.latestSnapshot,
        LiveDiagnosticsBus.recentSnapshots,
        LiveDiagnosticsBus.telemetry,
    ) { latest, recent, telemetry ->
        DiagnosticsBundle(latest, recent, telemetry)
    }

    val uiState: StateFlow<ScrollTrackerUiState> = combine(
        baseDataFlow,
        diagnosticsBundleFlow,
        _pendingStrictAction,
        _showBlockerPreview,
        _clockTick,
    ) { base, diagBundle, pendingStrict, showPreview, nowMs ->
        val settings = base.settings
        val rules = settings.ruleConfig
        val zone = ZonedDateTime.now().zone
        val nowZdt = Instant.ofEpochMilli(nowMs).atZone(zone)
        val todayBounds = LimitEvaluator.computeResetDayBounds(nowZdt, rules.dailyResetHour)

        val todayFeed = base.events.count {
            it.surface == TrackedSurface.MAIN_FEED && it.timestampMs >= todayBounds.startEpochMs
        }
        val todayReels = base.events.count {
            it.surface == TrackedSurface.REELS && it.timestampMs >= todayBounds.startEpochMs
        }

        val brainHealth = BrainHealthCalculator.calculate(
            mainFeedCount = todayFeed,
            reelsCount = todayReels,
            mainFeedCap = rules.mainFeedDailyCap,
            reelsCap = rules.reelsDailyCap,
        )
        val feedBand = BrainHealthCalculator.usageBand(todayFeed, rules.mainFeedDailyCap)
        val reelsBand = BrainHealthCalculator.usageBand(todayReels, rules.reelsDailyCap)

        val feedLock = LimitEvaluator.evaluateLock(
            surface = TrackedSurface.MAIN_FEED,
            dailyCount = todayFeed,
            config = rules,
            schedules = base.schedules,
            sessionCooldownUntilMs = 0L,
            now = nowZdt,
        )
        val reelsLock = LimitEvaluator.evaluateLock(
            surface = TrackedSurface.REELS,
            dailyCount = todayReels,
            config = rules,
            schedules = base.schedules,
            sessionCooldownUntilMs = 0L,
            now = nowZdt,
        )

        val insights = InsightsAggregator.aggregate(
            events = base.events,
            now = nowZdt,
            dailyResetHour = rules.dailyResetHour,
            mainFeedDailyCap = rules.mainFeedDailyCap,
            reelsDailyCap = rules.reelsDailyCap,
            zoneId = zone,
        )

        ScrollTrackerUiState(
            isLoaded = true,
            settings = settings,
            schedules = base.schedules,
            todayFeedCount = todayFeed,
            todayReelsCount = todayReels,
            brainHealth = brainHealth,
            feedBand = feedBand,
            reelsBand = reelsBand,
            feedLockDecision = feedLock,
            reelsLockDecision = reelsLock,
            insights = insights,
            serviceEnabled = base.serviceEnabled,
            serviceRunning = base.serviceRunning,
            latestDiagnostics = diagBundle.latest,
            recentDiagnostics = diagBundle.recent,
            serviceTelemetry = diagBundle.telemetry,
            pendingStrictAction = pendingStrict,
            showBlockerPreview = showPreview,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ScrollTrackerUiState(),
    )

    fun refreshServiceStatus() {
        _serviceEnabled.value = ScrollTrackerAccessibilityService.isEnabledInSettings(appContext)
    }

    fun completeOnboarding(initialFeedCap: Int, initialReelsCap: Int) {
        viewModelScope.launch {
            val current = uiState.value.settings.ruleConfig
            settingsRepository.updateRuleConfig(
                current.copy(
                    mainFeedDailyCap = initialFeedCap,
                    reelsDailyCap = initialReelsCap,
                ),
            )
            settingsRepository.setOnboardingCompleted(true)
        }
    }

    fun requestRuleConfigUpdate(newConfig: RuleConfig) {
        val current = uiState.value.settings.ruleConfig
        val relaxReason = StrictFrictionPolicy.requiresCooldownForRuleChange(current, newConfig)
        if (relaxReason != null) {
            _pendingStrictAction.value = PendingStrictAction(
                description = relaxReason,
                execute = {
                    viewModelScope.launch { settingsRepository.updateRuleConfig(newConfig) }
                },
            )
        } else {
            viewModelScope.launch { settingsRepository.updateRuleConfig(newConfig) }
        }
    }

    fun requestScheduleToggle(schedule: FocusSchedule, willBeEnabled: Boolean) {
        if (StrictFrictionPolicy.requiresCooldownForScheduleToggle(schedule.enabled, willBeEnabled)) {
            _pendingStrictAction.value = PendingStrictAction(
                description = "Disabling \"${schedule.name}\"",
                execute = {
                    viewModelScope.launch {
                        scrollRepository.upsertSchedule(schedule.copy(enabled = false))
                    }
                },
            )
        } else {
            viewModelScope.launch {
                scrollRepository.upsertSchedule(schedule.copy(enabled = willBeEnabled))
            }
        }
    }

    fun requestScheduleSave(existing: FocusSchedule?, updated: FocusSchedule) {
        val scheduleToSave = if (existing == null && updated.id.isBlank()) {
            updated.copy(id = UUID.randomUUID().toString())
        } else {
            updated
        }
        val needsCooldown = existing != null &&
            StrictFrictionPolicy.requiresCooldownForScheduleEdit(existing, scheduleToSave)
        if (needsCooldown) {
            _pendingStrictAction.value = PendingStrictAction(
                description = "Relaxing \"${existing!!.name}\"",
                execute = {
                    viewModelScope.launch { scrollRepository.upsertSchedule(scheduleToSave) }
                },
            )
        } else {
            viewModelScope.launch { scrollRepository.upsertSchedule(scheduleToSave) }
        }
    }

    fun requestScheduleDelete(schedule: FocusSchedule) {
        if (StrictFrictionPolicy.requiresCooldownForScheduleDelete(schedule)) {
            _pendingStrictAction.value = PendingStrictAction(
                description = "Deleting active schedule \"${schedule.name}\"",
                execute = {
                    viewModelScope.launch { scrollRepository.deleteSchedule(schedule.id) }
                },
            )
        } else {
            viewModelScope.launch { scrollRepository.deleteSchedule(schedule.id) }
        }
    }

    fun confirmPendingStrictAction() {
        val action = _pendingStrictAction.value
        _pendingStrictAction.value = null
        action?.execute?.invoke()
    }

    fun cancelPendingStrictAction() {
        _pendingStrictAction.value = null
    }

    fun setOverlayEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setOverlayEnabled(enabled) }
    }

    fun resetOverlayPosition() {
        viewModelScope.launch { settingsRepository.resetOverlayPosition() }
    }

    fun saveCustomIdOverrides(overrides: CustomIdOverrides) {
        viewModelScope.launch { settingsRepository.saveCustomIdOverrides(overrides) }
    }

    fun simulateScrolls(surface: TrackedSurface, count: Int) {
        viewModelScope.launch { scrollRepository.recordSimulatedScrolls(surface, count) }
    }

    fun seedSimulatedHistory() {
        viewModelScope.launch { scrollRepository.seedSimulatedHistory(days = 14) }
    }

    fun clearSimulatedData() {
        viewModelScope.launch { scrollRepository.clearSimulatedData() }
    }

    fun setBlockerPreviewVisible(visible: Boolean) {
        _showBlockerPreview.value = visible
    }

    fun requestTestPill() {
        ScrollTrackerAccessibilityService.requestTestPill()
    }

    fun buildDiagnosticReport(): String = LiveDiagnosticsBus.formatPlainTextReport(
        serviceEnabled = uiState.value.serviceEnabled,
        rules = uiState.value.settings.ruleConfig,
    )

    private data class DiagnosticsBundle(
        val latest: DiagnosticSnapshot,
        val recent: List<DiagnosticSnapshot>,
        val telemetry: ServiceTelemetry,
    )

    private data class BaseData(
        val settings: UserSettings,
        val schedules: List<FocusSchedule>,
        val events: List<com.valkai.scrolltracker.domain.model.ScrollEventRecord>,
        val serviceEnabled: Boolean,
        val serviceRunning: Boolean,
    )
}
