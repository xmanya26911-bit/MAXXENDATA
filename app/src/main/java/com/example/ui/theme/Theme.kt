package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = ObsidianBg,
    primaryContainer = DeepTeal.copy(alpha = 0.28f),
    onPrimaryContainer = MintGlow,
    secondary = AzureCloud,
    onSecondary = ObsidianBg,
    secondaryContainer = CarbonElevated,
    onSecondaryContainer = SlateTextPrimary,
    tertiary = VioletLedger,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = SlateTextPrimary,
    surface = CarbonSurface,
    onSurface = SlateTextPrimary,
    surfaceVariant = CarbonElevated,
    onSurfaceVariant = SlateTextSecondary,
    outline = CarbonOutline,
    error = CrimsonAlert,
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = LightPrimaryTeal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF042F2E),
    secondary = Color(0xFF0284C7),
    onSecondary = Color.White,
    secondaryContainer = LightSurfaceVariant,
    onSecondaryContainer = LightTextPrimary,
    tertiary = Color(0xFF6D28D9),
    onTertiary = Color.White,
    background = LightBg,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    outline = LightOutline,
    error = CrimsonAlert,
    onError = Color.White
)

@Composable
fun MaxxendataTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = MaxxendataTypography,
        content = content
    )
}
