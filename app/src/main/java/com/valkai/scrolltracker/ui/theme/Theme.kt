package com.valkai.scrolltracker.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.valkai.scrolltracker.domain.model.HealthBand

object ScrollTrackerColors {
    val HealthGreen = Color(0xFF2E8B63)
    val HealthGreenContainerLight = Color(0xFFD8F0E5)
    val HealthGreenContainerDark = Color(0xFF1A3A2D)

    val HealthAmber = Color(0xFFD9822B)
    val HealthAmberContainerLight = Color(0xFFFAEAD6)
    val HealthAmberContainerDark = Color(0xFF422C15)

    val HealthRed = Color(0xFFC94A4A)
    val HealthRedContainerLight = Color(0xFFF9DEDE)
    val HealthRedContainerDark = Color(0xFF421C1C)

    val MainFeedAccent = Color(0xFF3E7BFA)
    val ReelsAccent = Color(0xFFD9644A)
}

fun HealthBand.color(): Color = when (this) {
    HealthBand.HEALTHY -> ScrollTrackerColors.HealthGreen
    HealthBand.CAUTION -> ScrollTrackerColors.HealthAmber
    HealthBand.CRITICAL -> ScrollTrackerColors.HealthRed
}

@Composable
fun HealthBand.containerColor(): Color {
    val dark = isSystemInDarkTheme()
    return when (this) {
        HealthBand.HEALTHY -> if (dark) ScrollTrackerColors.HealthGreenContainerDark else ScrollTrackerColors.HealthGreenContainerLight
        HealthBand.CAUTION -> if (dark) ScrollTrackerColors.HealthAmberContainerDark else ScrollTrackerColors.HealthAmberContainerLight
        HealthBand.CRITICAL -> if (dark) ScrollTrackerColors.HealthRedContainerDark else ScrollTrackerColors.HealthRedContainerLight
    }
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF1A6B54),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB5EED8),
    onPrimaryContainer = Color(0xFF002117),
    secondary = Color(0xFF4B6359),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCDE9DC),
    onSecondaryContainer = Color(0xFF082018),
    tertiary = Color(0xFF3D6473),
    background = Color(0xFFF5F8F6),
    onBackground = Color(0xFF171D1A),
    surface = Color(0xFFF5F8F6),
    onSurface = Color(0xFF171D1A),
    surfaceVariant = Color(0xFFDCE5DF),
    onSurfaceVariant = Color(0xFF404944),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEFF4F1),
    surfaceContainer = Color(0xFFE9EFEC),
    surfaceContainerHigh = Color(0xFFE3EAE6),
    surfaceContainerHighest = Color(0xFFDDE4E0),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF83D6B8),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF00513D),
    onPrimaryContainer = Color(0xFFB5EED8),
    secondary = Color(0xFFB2CCC0),
    onSecondary = Color(0xFF1D352C),
    secondaryContainer = Color(0xFF344C42),
    onSecondaryContainer = Color(0xFFCDE9DC),
    tertiary = Color(0xFFA5CCDC),
    background = Color(0xFF0F1512),
    onBackground = Color(0xFFDFE4E0),
    surface = Color(0xFF0F1512),
    onSurface = Color(0xFFDFE4E0),
    surfaceVariant = Color(0xFF404944),
    onSurfaceVariant = Color(0xFFBFC9C3),
    surfaceContainerLowest = Color(0xFF0A0F0D),
    surfaceContainerLow = Color(0xFF171D1A),
    surfaceContainer = Color(0xFF1B211E),
    surfaceContainerHigh = Color(0xFF252C28),
    surfaceContainerHighest = Color(0xFF303733),
)

@Composable
fun ScrollTrackerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
