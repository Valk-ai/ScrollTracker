package com.valkai.scrolltracker.ui.onboarding

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.valkai.scrolltracker.domain.model.HealthBand
import com.valkai.scrolltracker.domain.model.RuleConfig
import com.valkai.scrolltracker.ui.theme.ScrollTrackerColors
import com.valkai.scrolltracker.ui.theme.containerColor

@Composable
fun OnboardingScreen(
    serviceEnabled: Boolean,
    initialStep: Int = 0,
    onFinish: (feedCap: Int, reelsCap: Int) -> Unit,
) {
    val context = LocalContext.current
    var step by remember(initialStep) { mutableIntStateOf(initialStep.coerceIn(0, 2)) }
    var feedCap by remember { mutableIntStateOf(RuleConfig.DEFAULT_MAIN_FEED_DAILY_CAP) }
    var reelsCap by remember { mutableIntStateOf(RuleConfig.DEFAULT_REELS_DAILY_CAP) }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                LinearProgressIndicator(
                    progress = { (step + 1) / 3f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 28.dp),
                )

                when (step) {
                    0 -> WelcomePrivacyStep()
                    1 -> AccessibilitySetupStep(
                        serviceEnabled = serviceEnabled,
                        onOpenAppInfo = {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null),
                                ),
                            )
                        },
                        onOpenAccessibility = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                    )
                    else -> InitialLimitsStep(
                        feedCap = feedCap,
                        reelsCap = reelsCap,
                        onFeedCapChange = { feedCap = it },
                        onReelsCapChange = { reelsCap = it },
                        onOpenBatterySettings = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }.onFailure {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null),
                                    ),
                                )
                            }
                        },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 28.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (step > 0) {
                        OutlinedButton(
                            onClick = { step-- },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Back")
                        }
                    }
                    Button(
                        onClick = {
                            if (step < 2) step++ else onFinish(feedCap, reelsCap)
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            when (step) {
                                0 -> "Continue"
                                1 -> if (serviceEnabled) "Continue" else "Skip for now"
                                else -> "Start tracking"
                            },
                        )
                    }
                }
                if (step == 1 && !serviceEnabled) {
                    Text(
                        text = "You can finish setup later from the Today banner.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomePrivacyStep() {
    Text(
        text = "ScrollTracker",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = "Track Main Feed & Reels — leave the rest alone",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold,
    )
    Spacer(Modifier.height(12.dp))
    Text(
        text = "Built specifically for people who get stuck scrolling Instagram's home feed, not just Reels.",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(24.dp))

    FeatureRow(
        icon = Icons.Rounded.PrivacyTip,
        title = "100% local and private",
        body = "ScrollTracker has no internet permission and no accounts. It never stores captions, usernames, messages, or screenshots.",
    )
    Spacer(Modifier.height(14.dp))
    FeatureRow(
        icon = Icons.Rounded.Lock,
        title = "Smart Feed Lock",
        body = "You can still open Instagram to tap DMs or Profile. Scroll past your cap and a strict blocker stops the feed immediately.",
    )
    Spacer(Modifier.height(14.dp))
    FeatureRow(
        icon = Icons.Rounded.Tune,
        title = "DMs, Stories, Profiles & Explore ignored",
        body = "Only Main Feed and Reels on Instagram and Instagram Lite are counted or blocked.",
    )
}

@Composable
private fun AccessibilitySetupStep(
    serviceEnabled: Boolean,
    onOpenAppInfo: () -> Unit,
    onOpenAccessibility: () -> Unit,
) {
    Text(
        text = "Step 2 of 3",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = "Enable Accessibility Service",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold,
    )
    Spacer(Modifier.height(10.dp))
    Text(
        text = "Android requires Accessibility access to detect Main Feed vs Reels scrolling and display the floating counter overlay.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(20.dp))

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (serviceEnabled) {
            HealthBand.HEALTHY.containerColor()
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = if (serviceEnabled) ScrollTrackerColors.HealthGreen else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = if (serviceEnabled) {
                    "Service active — ready to continue"
                } else {
                    "Waiting for ScrollTracker Feed Monitor to be turned on"
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
        }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Spacer(Modifier.height(16.dp))
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Sideloaded on Android 13+? Restricted setting",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "If the toggle is greyed out:\n1. Tap Open App Info below\n2. Tap the ⋮ menu (top right)\n3. Choose Allow restricted settings\n4. Return and enable ScrollTracker Feed Monitor",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = onOpenAppInfo) {
                    Text("Open App Info")
                }
            }
        }
    }

    Spacer(Modifier.height(16.dp))
    FilledTonalButton(
        onClick = onOpenAccessibility,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Open Accessibility Settings")
    }
}

@Composable
private fun InitialLimitsStep(
    feedCap: Int,
    reelsCap: Int,
    onFeedCapChange: (Int) -> Unit,
    onReelsCapChange: (Int) -> Unit,
    onOpenBatterySettings: () -> Unit,
) {
    Text(
        text = "Step 3 of 3",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = "Set your daily limits",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold,
    )
    Spacer(Modifier.height(10.dp))
    Text(
        text = "Tightening caps later is always instant. Raising them requires a 30-second Strict mode pause.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(20.dp))

    CapStepperCard(
        title = "Main Feed daily cap",
        subtitle = "Posts scrolled per day",
        value = feedCap,
        onValueChange = onFeedCapChange,
    )
    Spacer(Modifier.height(12.dp))
    CapStepperCard(
        title = "Reels daily cap",
        subtitle = "Set to 0 to always block Reels",
        value = reelsCap,
        onValueChange = onReelsCapChange,
    )

    Spacer(Modifier.height(16.dp))
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.BatteryChargingFull,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Keep counting reliable",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "On Samsung, Xiaomi, or Oppo phones, set battery usage to Unrestricted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onOpenBatterySettings) {
                Text("Open")
            }
        }
    }
}

@Composable
private fun CapStepperCard(
    title: String,
    subtitle: String,
    value: Int,
    onValueChange: (Int) -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onValueChange((value - 5).coerceAtLeast(0)) }) {
                    Icon(Icons.Rounded.Remove, contentDescription = "Decrease")
                }
                Text(
                    text = "$value",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                IconButton(onClick = { onValueChange((value + 5).coerceAtMost(200)) }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Increase")
                }
            }
        }
    }
}

@Composable
private fun FeatureRow(
    icon: ImageVector,
    title: String,
    body: String,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
