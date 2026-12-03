package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.storage.VaultThemeConfig

data class VaultGlassStyle(
    val primary: Color = ElectricCyan,
    val secondary: Color = AzureCloud,
    val surfaceTint: Color = ObsidianBg,
    val glassIntensity: Float = 0.78f,
    val cornerRadius: Dp = 20.dp,
    val blurIntensity: Float = 0.85f,
    val isDark: Boolean = true
) {
    val cardContainerColor: Color
        get() = if (isDark) {
            lerp(CarbonSurface, surfaceTint, 0.35f).copy(alpha = (0.90f - glassIntensity * 0.36f).coerceIn(0.46f, 0.94f))
        } else {
            lerp(LightSurface, surfaceTint, 0.14f).copy(alpha = (0.94f - glassIntensity * 0.28f).coerceIn(0.62f, 0.96f))
        }

    val elevatedContainerColor: Color
        get() = if (isDark) {
            lerp(CarbonElevated, primary, 0.06f).copy(alpha = (0.86f - glassIntensity * 0.28f).coerceIn(0.50f, 0.90f))
        } else {
            lerp(LightSurfaceVariant, primary, 0.05f).copy(alpha = (0.92f - glassIntensity * 0.20f).coerceIn(0.68f, 0.94f))
        }

    val specularBorderBrush: Brush
        get() = Brush.linearGradient(
            colors = if (isDark) {
                listOf(
                    Color.White.copy(alpha = 0.18f + glassIntensity * 0.16f),
                    primary.copy(alpha = 0.14f + glassIntensity * 0.14f),
                    Color.White.copy(alpha = 0.05f),
                    secondary.copy(alpha = 0.14f + glassIntensity * 0.10f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 0.85f),
                    primary.copy(alpha = 0.24f),
                    Color.Black.copy(alpha = 0.08f)
                )
            }
        )
}

val LocalVaultGlassStyle = staticCompositionLocalOf { VaultGlassStyle() }

fun parseHexColorOrDefault(rawHex: String, fallback: Color): Color {
    val cleaned = rawHex.trim().removePrefix("#")
    if (cleaned.length != 6) return fallback
    val rgb = cleaned.toLongOrNull(16) ?: return fallback
    return Color((0xFF000000L or rgb).toInt())
}

fun contrastForeground(background: Color): Color {
    return if (background.luminance() > 0.45f) Color(0xFF071018) else Color.White
}

fun buildDynamicVaultColorScheme(
    config: VaultThemeConfig,
    isDark: Boolean
): ColorScheme {
    val clean = config.normalized()
    val primary = parseHexColorOrDefault(clean.primaryHex, if (isDark) ElectricCyan else LightPrimaryTeal)
    val secondary = parseHexColorOrDefault(clean.secondaryHex, AzureCloud)
    val tint = parseHexColorOrDefault(clean.surfaceTintHex, if (isDark) ObsidianBg else LightBg)
    val glassAlpha = (0.90f - clean.glassIntensity * 0.34f).coerceIn(0.48f, 0.94f)

    return if (isDark) {
        val bgBase = lerp(ObsidianBg, tint, 0.65f)
        val surfaceBase = lerp(CarbonSurface, tint, 0.42f).copy(alpha = glassAlpha)
        val surfaceVar = lerp(CarbonElevated, primary, 0.08f).copy(alpha = (glassAlpha + 0.06f).coerceAtMost(0.95f))
        darkColorScheme(
            primary = primary,
            onPrimary = contrastForeground(primary),
            primaryContainer = lerp(bgBase, primary, 0.28f),
            onPrimaryContainer = lerp(primary, Color.White, 0.55f),
            secondary = secondary,
            onSecondary = contrastForeground(secondary),
            secondaryContainer = surfaceVar,
            onSecondaryContainer = SlateTextPrimary,
            tertiary = lerp(primary, secondary, 0.5f),
            onTertiary = contrastForeground(lerp(primary, secondary, 0.5f)),
            background = bgBase,
            onBackground = SlateTextPrimary,
            surface = surfaceBase,
            onSurface = SlateTextPrimary,
            surfaceVariant = surfaceVar,
            onSurfaceVariant = SlateTextSecondary,
            outline = lerp(CarbonOutline, primary, 0.22f).copy(alpha = 0.65f),
            error = CrimsonAlert,
            onError = Color.White
        )
    } else {
        val lightBgBase = lerp(LightBg, tint, 0.14f)
        val lightSurfaceBase = lerp(LightSurface, tint, 0.08f).copy(alpha = (0.94f - clean.glassIntensity * 0.24f).coerceIn(0.66f, 0.96f))
        val lightPrimary = lerp(primary, Color(0xFF0A2533), 0.18f)
        val lightSecondary = lerp(secondary, Color(0xFF0A2533), 0.15f)
        lightColorScheme(
            primary = lightPrimary,
            onPrimary = contrastForeground(lightPrimary),
            primaryContainer = lerp(Color.White, primary, 0.22f),
            onPrimaryContainer = Color(0xFF06232B),
            secondary = lightSecondary,
            onSecondary = contrastForeground(lightSecondary),
            secondaryContainer = LightSurfaceVariant,
            onSecondaryContainer = LightTextPrimary,
            tertiary = Color(0xFF6D28D9),
            onTertiary = Color.White,
            background = lightBgBase,
            onBackground = LightTextPrimary,
            surface = lightSurfaceBase,
            onSurface = LightTextPrimary,
            surfaceVariant = LightSurfaceVariant.copy(alpha = 0.85f),
            onSurfaceVariant = LightTextSecondary,
            outline = LightOutline,
            error = CrimsonAlert,
            onError = Color.White
        )
    }
}

@Composable
fun MaxxendataTheme(
    themeConfig: VaultThemeConfig = VaultThemeConfig(),
    systemDark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val clean = themeConfig.normalized()
    val useDark = when (clean.darkMode) {
        "light" -> false
        "dark" -> true
        else -> systemDark
    }
    val primary = parseHexColorOrDefault(clean.primaryHex, ElectricCyan)
    val secondary = parseHexColorOrDefault(clean.secondaryHex, AzureCloud)
    val surfaceTint = parseHexColorOrDefault(clean.surfaceTintHex, if (useDark) ObsidianBg else LightBg)

    val glassStyle = VaultGlassStyle(
        primary = primary,
        secondary = secondary,
        surfaceTint = surfaceTint,
        glassIntensity = clean.glassIntensity,
        cornerRadius = clean.cornerRadiusDp.dp,
        blurIntensity = clean.blurIntensity,
        isDark = useDark
    )
    val colorScheme = buildDynamicVaultColorScheme(clean, useDark)

    CompositionLocalProvider(LocalVaultGlassStyle provides glassStyle) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MaxxendataTypography,
            content = content
        )
    }
}
