package com.valkai.scrolltracker.ui.limits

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.valkai.scrolltracker.domain.model.FocusSchedule
import com.valkai.scrolltracker.domain.model.RuleConfig
import com.valkai.scrolltracker.ui.ScrollTrackerUiState

@Composable
fun LimitsScreen(
    uiState: ScrollTrackerUiState,
    onUpdateRuleConfig: (RuleConfig) -> Unit,
    onToggleSchedule: (FocusSchedule, Boolean) -> Unit,
    onSaveSchedule: (existing: FocusSchedule?, updated: FocusSchedule) -> Unit,
    onDeleteSchedule: (FocusSchedule) -> Unit,
) {
    val rules = uiState.settings.ruleConfig
    var editingSchedule by remember { mutableStateOf<FocusSchedule?>(null) }
    var showScheduleDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(
            text = "Limits & Schedules",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Tightening applies instantly. Relaxing requires a 30s Strict pause.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(18.dp))

        Text(
            text = "Daily caps",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))

        DailyCapCard(
            title = "Main Feed daily cap",
            cap = rules.mainFeedDailyCap,
            onCapChange = { onUpdateRuleConfig(rules.copy(mainFeedDailyCap = it)) },
        )
        Spacer(Modifier.height(10.dp))
        DailyCapCard(
            title = "Reels daily cap",
            cap = rules.reelsDailyCap,
            onCapChange = { onUpdateRuleConfig(rules.copy(reelsDailyCap = it)) },
        )
        Spacer(Modifier.height(10.dp))

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Daily reset hour",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Counts reset each day at ${"%02d:00".format(rules.dailyResetHour)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            onUpdateRuleConfig(rules.copy(dailyResetHour = (rules.dailyResetHour + 23) % 24))
                        },
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = "Earlier hour")
                    }
                    Text(
                        text = "%02d:00".format(rules.dailyResetHour),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    IconButton(
                        onClick = {
                            onUpdateRuleConfig(rules.copy(dailyResetHour = (rules.dailyResetHour + 1) % 24))
                        },
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Later hour")
                    }
                }
            }
        }

        Spacer(Modifier.height(22.dp))

        Text(
            text = "Per-session caps",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))

        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Enforce sitting breaks",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Trigger a cooldown after scrolling too many items in one sitting.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = rules.sessionLimitsEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateRuleConfig(rules.copy(sessionLimitsEnabled = enabled))
                        },
                    )
                }

                if (rules.sessionLimitsEnabled) {
                    Spacer(Modifier.height(12.dp))
                    SimpleStepperRow(
                        label = "Feed posts per sitting",
                        valueText = "${rules.sessionMainFeedCap}",
                        onDecrease = {
                            onUpdateRuleConfig(
                                rules.copy(sessionMainFeedCap = (rules.sessionMainFeedCap - 1).coerceAtLeast(1)),
                            )
                        },
                        onIncrease = {
                            onUpdateRuleConfig(
                                rules.copy(sessionMainFeedCap = (rules.sessionMainFeedCap + 1).coerceAtMost(100)),
                            )
                        },
                    )
                    SimpleStepperRow(
                        label = "Reels per sitting",
                        valueText = "${rules.sessionReelsCap}",
                        onDecrease = {
                            onUpdateRuleConfig(
                                rules.copy(sessionReelsCap = (rules.sessionReelsCap - 1).coerceAtLeast(1)),
                            )
                        },
                        onIncrease = {
                            onUpdateRuleConfig(
                                rules.copy(sessionReelsCap = (rules.sessionReelsCap + 1).coerceAtMost(100)),
                            )
                        },
                    )
                    SimpleStepperRow(
                        label = "Cooldown break",
                        valueText = "${rules.sessionCooldownMinutes} min",
                        onDecrease = {
                            onUpdateRuleConfig(
                                rules.copy(sessionCooldownMinutes = (rules.sessionCooldownMinutes - 5).coerceAtLeast(5)),
                            )
                        },
                        onIncrease = {
                            onUpdateRuleConfig(
                                rules.copy(sessionCooldownMinutes = (rules.sessionCooldownMinutes + 5).coerceAtMost(120)),
                            )
                        },
                    )
                }
            }
        }

        Spacer(Modifier.height(22.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Focus schedules",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedButton(
                onClick = {
                    editingSchedule = null
                    showScheduleDialog = true
                },
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Add")
            }
        }

        Spacer(Modifier.height(8.dp))

        if (uiState.schedules.isEmpty()) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "No focus windows yet. Add bedtime or deep-work blocks to lock Main Feed and/or Reels automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            uiState.schedules.forEach { schedule ->
                ScheduleCard(
                    schedule = schedule,
                    onToggle = { onToggleSchedule(schedule, it) },
                    onEdit = {
                        editingSchedule = schedule
                        showScheduleDialog = true
                    },
                    onDelete = { onDeleteSchedule(schedule) },
                )
                Spacer(Modifier.height(10.dp))
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    if (showScheduleDialog) {
        FocusScheduleDialog(
            initial = editingSchedule,
            onDismiss = { showScheduleDialog = false },
            onSave = { updated ->
                onSaveSchedule(editingSchedule, updated)
                showScheduleDialog = false
            },
        )
    }
}

@Composable
private fun DailyCapCard(
    title: String,
    cap: Int,
    onCapChange: (Int) -> Unit,
) {
    val label = when (cap) {
        RuleConfig.CAP_DISABLED -> "Off"
        RuleConfig.CAP_ALWAYS_BLOCK -> "0 (Blocked)"
        else -> "$cap / day"
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = cap == RuleConfig.CAP_ALWAYS_BLOCK,
                        onClick = { onCapChange(RuleConfig.CAP_ALWAYS_BLOCK) },
                        label = { Text("Block") },
                    )
                    FilterChip(
                        selected = cap == RuleConfig.CAP_DISABLED,
                        onClick = { onCapChange(RuleConfig.CAP_DISABLED) },
                        label = { Text("Off") },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val next = when {
                                cap <= 0 -> 0
                                cap <= 5 -> 0
                                else -> cap - 5
                            }
                            onCapChange(next)
                        },
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = "Decrease cap")
                    }
                    IconButton(
                        onClick = {
                            val next = when {
                                cap < 0 -> 15
                                else -> (cap + 5).coerceAtMost(200)
                            }
                            onCapChange(next)
                        },
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Increase cap")
                    }
                }
            }
        }
    }
}

@Composable
private fun SimpleStepperRow(
    label: String,
    valueText: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDecrease) {
                Icon(Icons.Rounded.Remove, contentDescription = "Decrease")
            }
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            IconButton(onClick = onIncrease) {
                Icon(Icons.Rounded.Add, contentDescription = "Increase")
            }
        }
    }
}

@Composable
private fun ScheduleCard(
    schedule: FocusSchedule,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val startStr = formatMinutes(schedule.startMinutesOfDay)
    val endStr = formatMinutes(schedule.endMinutesOfDay)
    val targetStr = listOfNotNull(
        if (schedule.blockMainFeed) "Feed" else null,
        if (schedule.blockReels) "Reels" else null,
    ).joinToString(" + ").ifEmpty { "None" }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = schedule.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "$startStr – $endStr · $targetStr · ${formatDaysMask(schedule.daysOfWeekMask)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = schedule.enabled, onCheckedChange = onToggle)
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit schedule")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete schedule")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FocusScheduleDialog(
    initial: FocusSchedule?,
    onDismiss: () -> Unit,
    onSave: (FocusSchedule) -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial?.name ?: "Bedtime Focus") }
    var startHour by remember(initial) { mutableIntStateOf((initial?.startMinutesOfDay ?: 22 * 60) / 60) }
    var endHour by remember(initial) { mutableIntStateOf((initial?.endMinutesOfDay ?: 7 * 60) / 60) }
    var daysMask by remember(initial) { mutableIntStateOf(initial?.daysOfWeekMask ?: FocusSchedule.ALL_DAYS_MASK) }
    var blockFeed by remember(initial) { mutableStateOf(initial?.blockMainFeed ?: true) }
    var blockReels by remember(initial) { mutableStateOf(initial?.blockReels ?: true) }

    val dayLabels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New focus schedule" else "Edit focus schedule") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                SimpleStepperRow(
                    label = "Starts at",
                    valueText = "%02d:00".format(startHour),
                    onDecrease = { startHour = (startHour + 23) % 24 },
                    onIncrease = { startHour = (startHour + 1) % 24 },
                )
                SimpleStepperRow(
                    label = "Ends at",
                    valueText = "%02d:00".format(endHour),
                    onDecrease = { endHour = (endHour + 23) % 24 },
                    onIncrease = { endHour = (endHour + 1) % 24 },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    dayLabels.forEachIndexed { idx, label ->
                        val bit = 1 shl idx
                        val selected = (daysMask and bit) != 0
                        FilterChip(
                            selected = selected,
                            onClick = { daysMask = daysMask xor bit },
                            label = { Text(label) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = blockFeed, onCheckedChange = { blockFeed = it })
                    Text("Main Feed")
                    Spacer(Modifier.width(12.dp))
                    Checkbox(checked = blockReels, onCheckedChange = { blockReels = it })
                    Text("Reels")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safeName = name.trim().ifEmpty { "Focus window" }
                    val safeMask = if (daysMask == 0) FocusSchedule.ALL_DAYS_MASK else daysMask
                    onSave(
                        FocusSchedule(
                            id = initial?.id.orEmpty(),
                            name = safeName,
                            enabled = initial?.enabled ?: true,
                            startMinutesOfDay = startHour * 60,
                            endMinutesOfDay = endHour * 60,
                            daysOfWeekMask = safeMask,
                            blockMainFeed = blockFeed || !blockReels,
                            blockReels = blockReels,
                        ),
                    )
                },
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

private fun formatMinutes(minutes: Int): String =
    "%02d:%02d".format((minutes / 60).coerceIn(0, 23), (minutes % 60).coerceIn(0, 59))

private fun formatDaysMask(mask: Int): String = when (mask) {
    FocusSchedule.ALL_DAYS_MASK -> "Every day"
    FocusSchedule.WEEKDAYS_MASK -> "Weekdays"
    FocusSchedule.WEEKENDS_MASK -> "Weekends"
    else -> {
        val labels = listOf("M", "T", "W", "T", "F", "S", "S")
        labels.indices.filter { (mask and (1 shl it)) != 0 }.joinToString("") { labels[it] }
    }
}
