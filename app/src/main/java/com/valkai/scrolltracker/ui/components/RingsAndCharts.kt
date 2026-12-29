package com.valkai.scrolltracker.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.valkai.scrolltracker.domain.engine.DailyBucket
import com.valkai.scrolltracker.domain.engine.HourlyBucket
import com.valkai.scrolltracker.domain.engine.StrictFrictionPolicy
import com.valkai.scrolltracker.domain.model.HealthBand
import com.valkai.scrolltracker.domain.model.LockDecision
import com.valkai.scrolltracker.domain.model.RuleConfig
import com.valkai.scrolltracker.ui.theme.ScrollTrackerColors
import com.valkai.scrolltracker.ui.theme.color
import com.valkai.scrolltracker.ui.theme.containerColor
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter

@Composable
fun BrainHealthRing(
    scorePercent: Int,
    band: HealthBand,
    modifier: Modifier = Modifier,
) {
    val targetSweep = (scorePercent / 100f).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = targetSweep,
        animationSpec = tween(durationMillis = 550),
        label = "brainHealthSweep",
    )
    val ringColor = band.color()
    val trackColor = ringColor.copy(alpha = 0.16f)

    val statusText = when (band) {
        HealthBand.HEALTHY -> "Mindful pace"
        HealthBand.CAUTION -> "Getting heavy"
        HealthBand.CRITICAL -> "Time to pause"
    }

    Box(
        modifier = modifier.size(216.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 18.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = trackColor,
                startAngle = 140f,
                sweepAngle = 260f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            val sweep = 260f * animatedProgress
            if (sweep > 0.5f) {
                drawArc(
                    color = ringColor,
                    startAngle = 140f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "Brain Health",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "$scorePercent%",
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = band.containerColor(),
                modifier = Modifier.padding(top = 6.dp),
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = ringColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
fun SurfaceProgressCard(
    title: String,
    count: Int,
    cap: Int,
    band: HealthBand,
    lockDecision: LockDecision,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val progress = when {
        cap > 0 -> (count.toFloat() / cap).coerceIn(0f, 1f)
        cap == RuleConfig.CAP_ALWAYS_BLOCK -> 1f
        else -> 0f
    }
    val remainingLabel = when {
        lockDecision.isLocked -> lockDecision.unlockTimeLabel?.let {
            if (it == "Blocked in Limits") "Always blocked" else "Locked until $it"
        } ?: "Locked"
        cap == RuleConfig.CAP_DISABLED -> "No daily cap"
        cap == RuleConfig.CAP_ALWAYS_BLOCK -> "Always blocked"
        else -> "${(cap - count).coerceAtLeast(0)} left today"
    }

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(accentColor),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (lockDecision.isLocked) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Locked",
                        tint = ScrollTrackerColors.HealthRed,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (cap > 0) {
                    Text(
                        text = " / $cap",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 5.dp),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = band.color(),
                trackColor = band.color().copy(alpha = 0.16f),
                strokeCap = StrokeCap.Round,
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = remainingLabel,
                style = MaterialTheme.typography.bodySmall,
                color = if (lockDecision.isLocked) ScrollTrackerColors.HealthRed else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun StackedScrollBarChart(
    buckets: List<DailyBucket>,
    modifier: Modifier = Modifier,
) {
    val maxTotal = (buckets.maxOfOrNull { it.totalCount } ?: 0).coerceAtLeast(10)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val feedColor = ScrollTrackerColors.MainFeedAccent
    val reelsColor = ScrollTrackerColors.ReelsAccent
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val dayFmt = remember { DateTimeFormatter.ofPattern("E") }
    val shortDateFmt = remember { DateTimeFormatter.ofPattern("d") }

    Column(modifier = modifier) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 12.dp),
        ) {
            LegendDot(color = feedColor, label = "Main Feed")
            LegendDot(color = reelsColor, label = "Reels")
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp),
        ) {
            val chartBottom = size.height - 8.dp.toPx()
            val chartTop = 8.dp.toPx()
            val usableHeight = (chartBottom - chartTop).coerceAtLeast(1f)

            // Horizontal reference lines.
            for (frac in listOf(0f, 0.5f, 1f)) {
                val y = chartBottom - usableHeight * frac
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            if (buckets.isEmpty()) return@Canvas
            val slotWidth = size.width / buckets.size
            val barWidth = (slotWidth * if (buckets.size <= 7) 0.46f else 0.62f).coerceAtLeast(3.dp.toPx())
            val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())

            buckets.forEachIndexed { index, bucket ->
                val x = index * slotWidth + (slotWidth - barWidth) / 2f
                val feedH = usableHeight * (bucket.mainFeedCount.toFloat() / maxTotal)
                val reelsH = usableHeight * (bucket.reelsCount.toFloat() / maxTotal)

                if (feedH > 0f) {
                    drawRoundRect(
                        color = feedColor,
                        topLeft = Offset(x, chartBottom - feedH),
                        size = Size(barWidth, feedH),
                        cornerRadius = corner,
                    )
                }
                if (reelsH > 0f) {
                    drawRoundRect(
                        color = reelsColor,
                        topLeft = Offset(x, chartBottom - feedH - reelsH - if (feedH > 0f) 1.5.dp.toPx() else 0f),
                        size = Size(barWidth, reelsH),
                        cornerRadius = corner,
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        if (buckets.size <= 7) {
            Row(modifier = Modifier.fillMaxWidth()) {
                buckets.forEach { bucket ->
                    Text(
                        text = bucket.date.format(dayFmt).take(2),
                        style = MaterialTheme.typography.labelSmall,
                        color = labelColor,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = buckets.first().date.format(shortDateFmt),
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                )
                Text(
                    text = "Peak day: $maxTotal",
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                )
                Text(
                    text = "Today",
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                )
            }
        }
    }
}

@Composable
fun HourlyDistributionChart(
    hourlyBuckets: List<HourlyBucket>,
    peakHour: Int?,
    modifier: Modifier = Modifier,
) {
    val maxCount = (hourlyBuckets.maxOfOrNull { it.totalCount } ?: 0).coerceAtLeast(1)
    val normalColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    val peakColor = ScrollTrackerColors.ReelsAccent
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp),
        ) {
            if (hourlyBuckets.isEmpty()) return@Canvas
            val slotW = size.width / hourlyBuckets.size
            val barW = (slotW * 0.65f).coerceAtLeast(2.dp.toPx())
            val maxH = size.height - 6.dp.toPx()

            hourlyBuckets.forEachIndexed { idx, bucket ->
                val ratio = bucket.totalCount.toFloat() / maxCount
                val h = if (bucket.totalCount > 0) (maxH * ratio).coerceAtLeast(4.dp.toPx()) else 2.dp.toPx()
                drawRoundRect(
                    color = if (peakHour == bucket.hour && bucket.totalCount > 0) peakColor else normalColor,
                    topLeft = Offset(idx * slotW + (slotW - barW) / 2f, size.height - h),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("00:00", "06:00", "12:00", "18:00", "23:00").forEach { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                )
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun StrictCooldownDialog(
    actionDescription: String,
    secondsTotal: Int = StrictFrictionPolicy.COOLDOWN_SECONDS,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    var secondsLeft by remember(actionDescription) { mutableIntStateOf(secondsTotal) }

    LaunchedEffect(actionDescription) {
        while (secondsLeft > 0) {
            delay(1_000L)
            secondsLeft--
        }
    }

    val progress = ((secondsTotal - secondsLeft).toFloat() / secondsTotal.coerceAtLeast(1)).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 350),
        label = "cooldownSweep",
    )
    val accent = if (secondsLeft == 0) ScrollTrackerColors.HealthGreen else ScrollTrackerColors.HealthAmber

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier.size(96.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 8.dp.toPx()
                        val inset = stroke / 2f
                        drawArc(
                            color = accent.copy(alpha = 0.2f),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = Size(size.width - stroke, size.height - stroke),
                            style = Stroke(width = stroke, cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = accent,
                            startAngle = -90f,
                            sweepAngle = 360f * animatedProgress,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = Size(size.width - stroke, size.height - stroke),
                            style = Stroke(width = stroke, cap = StrokeCap.Round),
                        )
                    }
                    Text(
                        text = "${secondsLeft}s",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Spacer(Modifier.height(16.dp))

                Text(
                    text = "Strict mode cooldown",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "$actionDescription weakens your limit. Pause for ${secondsTotal} seconds before confirming.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Keep limit")
                    }
                    Button(
                        onClick = onConfirm,
                        enabled = secondsLeft == 0,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (secondsLeft == 0) "Apply" else "Wait ${secondsLeft}s")
                    }
                }
            }
        }
    }
}
