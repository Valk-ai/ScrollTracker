package com.valkai.scrolltracker.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.valkai.scrolltracker.domain.model.CustomIdOverrides
import com.valkai.scrolltracker.domain.model.DiagnosticSnapshot
import com.valkai.scrolltracker.domain.model.TrackedSurface
import com.valkai.scrolltracker.ui.ScrollTrackerUiState
import com.valkai.scrolltracker.ui.theme.ScrollTrackerColors
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DiagnosticsScreen(
    uiState: ScrollTrackerUiState,
    onBack: () -> Unit,
    onSimulateScrolls: (TrackedSurface, Int) -> Unit,
    onSeedHistory: () -> Unit,
    onClearSimulated: () -> Unit,
    onSaveOverrides: (CustomIdOverrides) -> Unit,
    onToggleBlockerPreview: (Boolean) -> Unit,
    onTestPill: () -> Unit,
    onBuildDiagnosticReport: () -> String,
) {
    val context = LocalContext.current
    val telemetry = uiState.serviceTelemetry
    val recentSnapshots = uiState.recentDiagnostics
    val timeFmt = remember {
        DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
    }
    var overrides by remember(uiState.settings.customIdOverrides) {
        mutableStateOf(uiState.settings.customIdOverrides)
    }
    var copiedNotice by remember { mutableStateOf(false) }

    LaunchedEffect(copiedNotice) {
        if (copiedNotice) {
            delay(2_500L)
            copiedNotice = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Diagnostics & Calibrator") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Live Service Health & Remote Diagnostic Export
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Live Service Health",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(8.dp))
                    TelemetryRow(
                        label = "Accessibility enabled",
                        value = if (uiState.serviceEnabled) "Yes" else "No",
                        isError = !uiState.serviceEnabled,
                    )
                    TelemetryRow(
                        label = "Service connected",
                        value = if (uiState.serviceRunning || telemetry.serviceRunning) "Yes" else "No",
                        isError = !(uiState.serviceRunning || telemetry.serviceRunning),
                    )
                    TelemetryRow(
                        label = "Events (total / IG / scroll)",
                        value = "${telemetry.totalEvents} / ${telemetry.instagramEvents} / ${telemetry.scrollEvents}",
                    )
                    TelemetryRow(
                        label = "Root null count",
                        value = "${telemetry.rootNullCount}",
                        isError = telemetry.rootNullCount > 0 && telemetry.instagramEvents > 0 && recentSnapshots.isEmpty(),
                    )
                    TelemetryRow(
                        label = "Last package seen",
                        value = telemetry.lastPackageSeen.ifBlank { "<none>" },
                    )
                    TelemetryRow(
                        label = "Last tree stats",
                        value = "${telemetry.lastNodesVisited} nodes, depth ${telemetry.lastMaxDepth}",
                    )
                    TelemetryRow(
                        label = "Overlay status",
                        value = telemetry.overlayStatus,
                        isError = telemetry.overlayStatus.contains("error", ignoreCase = true),
                    )
                    if (!telemetry.lastOverlayError.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Overlay error: ${telemetry.lastOverlayError}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = ScrollTrackerColors.HealthRed,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onTestPill,
                            enabled = uiState.serviceRunning || telemetry.serviceRunning,
                        ) {
                            Text("Test Floating Pill (5s)")
                        }
                        FilledTonalButton(
                            onClick = {
                                val report = onBuildDiagnosticReport()
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newPlainText("ScrollTracker Diagnostic Report", report),
                                )
                                copiedNotice = true
                            },
                        ) {
                            Text(if (copiedNotice) "Copied!" else "Copy Diagnostic Report")
                        }
                    }
                }
            }

            // Scroll Simulator
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Scroll Simulator",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Feed: ${uiState.todayFeedCount} · Reels: ${uiState.todayReelsCount} · Health: ${uiState.brainHealth.scorePercent}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(onClick = { onSimulateScrolls(TrackedSurface.MAIN_FEED, 1) }) {
                            Text("+1 Feed")
                        }
                        FilledTonalButton(onClick = { onSimulateScrolls(TrackedSurface.MAIN_FEED, 5) }) {
                            Text("+5 Feed")
                        }
                        FilledTonalButton(onClick = { onSimulateScrolls(TrackedSurface.REELS, 1) }) {
                            Text("+1 Reel")
                        }
                        FilledTonalButton(onClick = { onSimulateScrolls(TrackedSurface.REELS, 5) }) {
                            Text("+5 Reels")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(onClick = onSeedHistory) {
                            Text("Seed 14-day history")
                        }
                        OutlinedButton(onClick = onClearSimulated) {
                            Text("Clear simulated")
                        }
                        Button(onClick = { onToggleBlockerPreview(true) }) {
                            Text("Preview blocker")
                        }
                    }
                }
            }

            // Live Accessibility Node Inspector (last 5 distinct Instagram captures)
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Live Accessibility Node Inspector",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Last 5 distinct Instagram captures (structural IDs & generic nav labels only — never captions or messages).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))

                    val listToShow: List<DiagnosticSnapshot> = if (recentSnapshots.isNotEmpty()) {
                        recentSnapshots
                    } else {
                        listOf(uiState.latestDiagnostics)
                    }

                    listToShow.forEachIndexed { idx, diag ->
                        if (idx > 0) {
                            Spacer(Modifier.height(12.dp))
                        }
                        val timeSuffix = if (diag.timestampMs > 0L) {
                            " @ ${timeFmt.format(Instant.ofEpochMilli(diag.timestampMs))}"
                        } else {
                            ""
                        }
                        Text(
                            text = "#${idx + 1} · ${diag.detectedSurface.name}$timeSuffix",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = diag.classificationReason,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (diag.packageName.isNotBlank()) {
                            Text(
                                text = "Package: ${diag.packageName} · ${diag.nodesVisited} nodes, depth ${diag.maxDepthSeen}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (diag.matchedIds.isNotEmpty()) {
                            Text(
                                text = "Matched: ${diag.matchedIds.joinToString()}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        if (diag.distinctViewIds.isNotEmpty() && idx == 0) {
                            Text(
                                text = "IDs: ${diag.distinctViewIds.take(30).joinToString()}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (diag.candidateNodes.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            diag.candidateNodes.take(if (idx == 0) 30 else 10).forEach { node ->
                                val flags = buildList {
                                    if (node.isSelected) add("selected")
                                    if (node.isScrollable) add("scrollable")
                                }.joinToString(",")
                                val nav = node.navLabelHint?.let { " nav=$it" }.orEmpty()
                                val flagStr = if (flags.isNotEmpty()) " [$flags]" else ""
                                Text(
                                    text = "${node.viewIdEntry ?: "<no-id>"} · ${node.className ?: "?"} · ${node.boundsSummary}$nav$flagStr",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // Custom View-ID Overrides
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Custom Instagram view-ID overrides",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Add comma-separated resource ID entry names if an Instagram update changes layout IDs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OverrideField("Feed container IDs", overrides.feedContainerIds) {
                        overrides = overrides.copy(feedContainerIds = it)
                    }
                    OverrideField("Feed post header IDs", overrides.feedPostHeaderIds) {
                        overrides = overrides.copy(feedPostHeaderIds = it)
                    }
                    OverrideField("Reels viewer IDs", overrides.reelsViewerIds) {
                        overrides = overrides.copy(reelsViewerIds = it)
                    }
                    OverrideField("Feed tab IDs", overrides.feedTabIds) {
                        overrides = overrides.copy(feedTabIds = it)
                    }
                    OverrideField("Reels tab IDs", overrides.reelsTabIds) {
                        overrides = overrides.copy(reelsTabIds = it)
                    }
                    OverrideField("DM inbox button IDs", overrides.dmInboxButtonIds) {
                        overrides = overrides.copy(dmInboxButtonIds = it)
                    }
                    OverrideField("Ignored screen IDs", overrides.ignoredScreenIds) {
                        overrides = overrides.copy(ignoredScreenIds = it)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = {
                                overrides = CustomIdOverrides()
                                onSaveOverrides(CustomIdOverrides())
                            },
                        ) {
                            Text("Reset defaults")
                        }
                        Button(onClick = { onSaveOverrides(overrides) }) {
                            Text("Save IDs")
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (uiState.showBlockerPreview) {
        BlockerPreviewDialog(
            uiState = uiState,
            onDismiss = { onToggleBlockerPreview(false) },
        )
    }
}

@Composable
private fun TelemetryRow(
    label: String,
    value: String,
    isError: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            color = if (isError) ScrollTrackerColors.HealthRed else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun OverrideField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun BlockerPreviewDialog(
    uiState: ScrollTrackerUiState,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background.copy(alpha = 0.96f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Card(
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "Main Feed locked",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ScrollTrackerColors.HealthRed,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Preview of the Smart Feed Lock overlay. When you hit your cap and start scrolling the feed, this screen blocks further scrolls while keeping DMs and Profile accessible.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = "Feed ${uiState.todayFeedCount}/${uiState.settings.ruleConfig.mainFeedDailyCap} · Reels ${uiState.todayReelsCount}/${uiState.settings.ruleConfig.reelsDailyCap} · Health ${uiState.brainHealth.scorePercent}%",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Spacer(Modifier.height(22.dp))
                        Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                            Text("Leave Instagram (close preview)")
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                            Text("Go to DMs (close preview)")
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Strict mode active — no snooze available",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
