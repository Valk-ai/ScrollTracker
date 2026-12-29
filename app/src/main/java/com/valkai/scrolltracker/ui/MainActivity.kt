package com.valkai.scrolltracker.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.valkai.scrolltracker.ScrollTrackerApplication
import com.valkai.scrolltracker.ui.components.StrictCooldownDialog
import com.valkai.scrolltracker.ui.insights.InsightsScreen
import com.valkai.scrolltracker.ui.limits.LimitsScreen
import com.valkai.scrolltracker.ui.onboarding.OnboardingScreen
import com.valkai.scrolltracker.ui.settings.DiagnosticsScreen
import com.valkai.scrolltracker.ui.settings.SettingsScreen
import com.valkai.scrolltracker.ui.theme.ScrollTrackerTheme
import com.valkai.scrolltracker.ui.today.TodayScreen

private enum class AppTab(val label: String, val icon: ImageVector) {
    TODAY("Today", Icons.Rounded.Home),
    INSIGHTS("Insights", Icons.Rounded.BarChart),
    LIMITS("Limits", Icons.Rounded.Tune),
    SETTINGS("Settings", Icons.Rounded.Settings),
}

class MainActivity : ComponentActivity() {

    private lateinit var mainViewModel: MainViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as ScrollTrackerApplication
        setContent {
            val vm: MainViewModel = viewModel(factory = app.container.viewModelFactory)
            mainViewModel = vm
            ScrollTrackerTheme {
                ScrollTrackerRoot(vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::mainViewModel.isInitialized) {
            mainViewModel.refreshServiceStatus()
        }
    }
}

@Composable
private fun ScrollTrackerRoot(viewModel: MainViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableStateOf(AppTab.TODAY) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var showServiceSetupWizard by remember { mutableStateOf(false) }

    if (!uiState.isLoaded) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    if (!uiState.settings.onboardingCompleted || showServiceSetupWizard) {
        OnboardingScreen(
            serviceEnabled = uiState.serviceEnabled,
            initialStep = if (showServiceSetupWizard) 1 else 0,
            onFinish = { feedCap, reelsCap ->
                if (!uiState.settings.onboardingCompleted) {
                    viewModel.completeOnboarding(feedCap, reelsCap)
                }
                showServiceSetupWizard = false
            },
        )
        return
    }

    if (showDiagnostics) {
        DiagnosticsScreen(
            uiState = uiState,
            onBack = { showDiagnostics = false },
            onSimulateScrolls = viewModel::simulateScrolls,
            onSeedHistory = viewModel::seedSimulatedHistory,
            onClearSimulated = viewModel::clearSimulatedData,
            onSaveOverrides = viewModel::saveCustomIdOverrides,
            onToggleBlockerPreview = viewModel::setBlockerPreviewVisible,
            onTestPill = viewModel::requestTestPill,
            onBuildDiagnosticReport = viewModel::buildDiagnosticReport,
        )
        return
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                AppTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (selectedTab) {
                AppTab.TODAY -> TodayScreen(
                    uiState = uiState,
                    onOpenServiceSetup = { showServiceSetupWizard = true },
                    onOpenLimits = { selectedTab = AppTab.LIMITS },
                )

                AppTab.INSIGHTS -> InsightsScreen(uiState = uiState)

                AppTab.LIMITS -> LimitsScreen(
                    uiState = uiState,
                    onUpdateRuleConfig = viewModel::requestRuleConfigUpdate,
                    onToggleSchedule = viewModel::requestScheduleToggle,
                    onSaveSchedule = viewModel::requestScheduleSave,
                    onDeleteSchedule = viewModel::requestScheduleDelete,
                )

                AppTab.SETTINGS -> SettingsScreen(
                    uiState = uiState,
                    onUpdateRuleConfig = viewModel::requestRuleConfigUpdate,
                    onSetOverlayEnabled = viewModel::setOverlayEnabled,
                    onResetOverlayPosition = viewModel::resetOverlayPosition,
                    onOpenDiagnostics = { showDiagnostics = true },
                    onOpenServiceSetup = { showServiceSetupWizard = true },
                )
            }
        }
    }

    uiState.pendingStrictAction?.let { pending ->
        StrictCooldownDialog(
            actionDescription = pending.description,
            onConfirm = viewModel::confirmPendingStrictAction,
            onCancel = viewModel::cancelPendingStrictAction,
        )
    }
}
