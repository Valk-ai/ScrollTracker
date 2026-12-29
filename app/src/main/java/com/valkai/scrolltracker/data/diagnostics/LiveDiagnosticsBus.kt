package com.valkai.scrolltracker.data.diagnostics

import com.valkai.scrolltracker.domain.model.DiagnosticSnapshot
import com.valkai.scrolltracker.domain.model.RuleConfig
import com.valkai.scrolltracker.domain.model.ServiceTelemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * In-memory bus exposing ONLY structural Accessibility metadata (view IDs, class names,
 * allowlisted generic nav labels, selected/scrollable flags, bounds) and service telemetry
 * for the Diagnostics & Calibrator screen.
 * Never holds captions, usernames, messages, or screenshots.
 */
object LiveDiagnosticsBus {
    private const val MAX_RECENT_SNAPSHOTS = 5
    private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())

    private val _latestSnapshot = MutableStateFlow(DiagnosticSnapshot())
    val latestSnapshot: StateFlow<DiagnosticSnapshot> = _latestSnapshot.asStateFlow()

    private val _recentSnapshots = MutableStateFlow<List<DiagnosticSnapshot>>(emptyList())
    val recentSnapshots: StateFlow<List<DiagnosticSnapshot>> = _recentSnapshots.asStateFlow()

    private val _telemetry = MutableStateFlow(ServiceTelemetry())
    val telemetry: StateFlow<ServiceTelemetry> = _telemetry.asStateFlow()

    fun publish(snapshot: DiagnosticSnapshot) {
        _latestSnapshot.value = snapshot
        _recentSnapshots.update { current ->
            val previousTop = current.firstOrNull()
            val isDuplicate = previousTop != null &&
                previousTop.packageName == snapshot.packageName &&
                previousTop.detectedSurface == snapshot.detectedSurface &&
                previousTop.classificationReason == snapshot.classificationReason &&
                previousTop.distinctViewIds == snapshot.distinctViewIds
            if (isDuplicate) {
                listOf(snapshot) + current.drop(1)
            } else {
                (listOf(snapshot) + current).take(MAX_RECENT_SNAPSHOTS)
            }
        }
    }

    fun updateTelemetry(transform: (ServiceTelemetry) -> ServiceTelemetry) {
        _telemetry.update(transform)
    }

    fun clear() {
        _latestSnapshot.value = DiagnosticSnapshot()
        _recentSnapshots.value = emptyList()
        _telemetry.value = ServiceTelemetry()
    }

    fun formatPlainTextReport(
        serviceEnabled: Boolean,
        rules: RuleConfig,
    ): String {
        val t = _telemetry.value
        val snapshots = _recentSnapshots.value
        return buildString {
            appendLine("=== ScrollTracker Diagnostic Report ===")
            appendLine("Accessibility Enabled (Settings): ${if (serviceEnabled) "Yes" else "No"}")
            appendLine("Service Connected: ${if (t.serviceRunning) "Yes" else "No"}")
            appendLine("Tracking Paused: ${if (rules.trackingPaused) "Yes" else "No"}")
            appendLine("Daily Caps: Feed=${rules.mainFeedDailyCap}, Reels=${rules.reelsDailyCap}, Reset=${"%02d:00".format(rules.dailyResetHour)}")
            appendLine("Total Events: ${t.totalEvents}")
            appendLine("Instagram Events: ${t.instagramEvents}")
            appendLine("Scroll Events: ${t.scrollEvents}")
            appendLine("Root Null Count: ${t.rootNullCount}")
            appendLine("Last Package Seen: ${t.lastPackageSeen.ifBlank { "<none>" }}")
            appendLine("Last Tree Stats: nodes=${t.lastNodesVisited}, maxDepth=${t.lastMaxDepth}")
            appendLine("Overlay Status: ${t.overlayStatus}")
            if (!t.lastOverlayError.isNullOrBlank()) {
                appendLine("Overlay Error: ${t.lastOverlayError}")
            }
            appendLine()
            if (snapshots.isEmpty()) {
                appendLine("Recent Instagram Snapshots: <none captured yet>")
            } else {
                appendLine("Recent Instagram Snapshots (${snapshots.size}):")
                snapshots.forEachIndexed { idx, snap ->
                    val ts = if (snap.timestampMs > 0L) TIME_FMT.format(Instant.ofEpochMilli(snap.timestampMs)) else "?"
                    appendLine("--- Snapshot ${idx + 1} @ $ts ---")
                    appendLine("Package: ${snap.packageName}")
                    appendLine("Surface: ${snap.detectedSurface.name} (${snap.classificationReason})")
                    appendLine("Tree: nodes=${snap.nodesVisited}, maxDepth=${snap.maxDepthSeen}")
                    if (snap.matchedIds.isNotEmpty()) {
                        appendLine("Matched IDs: ${snap.matchedIds.joinToString(", ")}")
                    }
                    if (snap.distinctViewIds.isNotEmpty()) {
                        appendLine("Distinct IDs: ${snap.distinctViewIds.take(40).joinToString(", ")}")
                    }
                    snap.candidateNodes.take(25).forEach { node ->
                        val flags = buildList {
                            if (node.isSelected) add("selected")
                            if (node.isScrollable) add("scrollable")
                        }.joinToString(",")
                        val nav = node.navLabelHint?.let { " nav=$it" }.orEmpty()
                        val flagStr = if (flags.isNotEmpty()) " [$flags]" else ""
                        appendLine("  ${node.viewIdEntry ?: "<no-id>"} · ${node.className ?: "?"} · ${node.boundsSummary}$nav$flagStr")
                    }
                }
            }
            appendLine("=== End Report (structural IDs only, no private text) ===")
        }
    }
}
