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
import com.example.storage.VaultCustomizationConfig
import com.example.storage.VaultThemeConfig

data class VaultGlassStyle(
    val primary: Color = ElectricCyan,
    val secondary: Color = AzureCloud,
    val accent: Color = VioletLedger,
    val surfaceTint: Color = ObsidianBg,
    val surfaceColor: Color = CarbonSurface,
    val customBorder: Color? = null,
    val glassIntensity: Float = 0.78f,
    val surfaceOpacity: Float = 0.68f,
    val cornerRadius: Dp = 20.dp,
    val buttonRadius: Dp = 14.dp,
    val buttonHeight: Dp = 48.dp,
    val borderWidth: Dp = 1.dp,
    val cardElevation: Dp = 6.dp,
    val blurIntensity: Float = 0.85f,
    val gradientEnabled: Boolean = true,
    val gradientAngleDeg: Int = 135,
    val highContrastMode: Boolean = false,
    val isDark: Boolean = true,
    val isAmoled: Boolean = false
) {
    val cardContainerColor: Color
        get() {
            val effectiveAlpha = if (highContrastMode) {
                0.96f
            } else {
                (surfaceOpacity - glassIntensity * 0.22f).coerceIn(0.32f, 0.96f)
            }
            return when {
                isAmoled -> lerp(Color(0xFF05070B), surfaceColor, 0.35f).copy(alpha = effectiveAlpha.coerceAtLeast(0.75f))
                isDark -> lerp(surfaceColor, surfaceTint, 0.28f).copy(alpha = effectiveAlpha)
                else -> lerp(LightSurface, surfaceColor, 0.16f).copy(alpha = (effectiveAlpha + 0.16f).coerceIn(0.62f, 0.98f))
            }
        }

    val elevatedContainerColor: Color
        get() = when {
            isAmoled -> Color(0xFF0D1117).copy(alpha = 0.92f)
            isDark -> lerp(CarbonElevated, primary, 0.08f).copy(alpha = (surfaceOpacity + 0.12f).coerceIn(0.45f, 0.96f))
            else -> lerp(LightSurfaceVariant, primary, 0.06f).copy(alpha = 0.90f)
        }

    val specularBorderBrush: Brush
        get() {
            val fixed = customBorder
            if (fixed != null) {
                val boosted = if (highContrastMode) fixed else fixed.copy(alpha = 0.85f)
                return Brush.linearGradient(colors = listOf(boosted, boosted.copy(alpha = 0.55f), boosted))
            }
            return Brush.linearGradient(
                colors = when {
                    highContrastMode -> listOf(Color.White.copy(alpha = 0.8f), primary)
                    isDark -> listOf(
                        Color.White.copy(alpha = 0.18f + glassIntensity * 0.18f),
                        primary.copy(alpha = 0.14f + glassIntensity * 0.16f),
                        Color.White.copy(alpha = 0.05f),
                        secondary.copy(alpha = 0.14f + glassIntensity * 0.12f)
                    )
                    else -> listOf(
                        Color.White.copy(alpha = 0.90f),
                        primary.copy(alpha = 0.28f),
                        Color.Black.copy(alpha = 0.10f)
                    )
                }
            )
        }
}

val LocalVaultGlassStyle = staticCompositionLocalOf { VaultGlassStyle() }
val LocalVaultCustomization = staticCompositionLocalOf { VaultCustomizationConfig() }

fun parseHexColorOrDefault(rawHex: String, fallback: Color): Color {
    val cleaned = rawHex.trim().removePrefix("#")
    if (cleaned.length != 6) return fallback
    val rgb = cleaned.toLongOrNull(16) ?: return fallback
    return Color((0xFF000000L or rgb).toInt())
}

fun contrastForeground(background: Color): Color {
    return if (background.luminance() > 0.45f) Color(0xFF071018) else Color.White
}

fun buildDynamicColorScheme(
    config: VaultCustomizationConfig,
    isDark: Boolean
): ColorScheme {
    val clean = config.normalized()
    val isAmoled = clean.appearanceMode == "amoled"
    val primary = parseHexColorOrDefault(clean.primaryHex, if (isDark) ElectricCyan else LightPrimaryTeal)
    val secondary = parseHexColorOrDefault(clean.secondaryHex, AzureCloud)
    val accent = parseHexColorOrDefault(clean.accentHex, VioletLedger)
    val tint = parseHexColorOrDefault(clean.backgroundHex, if (isDark) ObsidianBg else LightBg)
    val surfaceCustom = parseHexColorOrDefault(clean.surfaceHex, if (isDark) CarbonSurface else LightSurface)

    val customTextPrimary = if (clean.textPrimaryHex != "auto") {
        parseHexColorOrDefault(clean.textPrimaryHex, if (isDark) SlateTextPrimary else LightTextPrimary)
    } else null
    val customTextSecondary = if (clean.textSecondaryHex != "auto") {
        parseHexColorOrDefault(clean.textSecondaryHex, if (isDark) SlateTextSecondary else LightTextSecondary)
    } else null
    val customBorder = if (clean.borderHex != "auto") {
        parseHexColorOrDefault(clean.borderHex, if (isDark) CarbonOutline else LightOutline)
    } else null

    val surfaceAlpha = if (clean.highContrastMode) 0.96f else (clean.surfaceOpacity - clean.glassIntensity * 0.16f).coerceIn(0.42f, 0.96f)

    return if (isDark || isAmoled) {
        val bgBase = if (isAmoled) Color.Black else lerp(ObsidianBg, tint, 0.72f)
        val surfaceBase = (if (isAmoled) Color(0xFF06080D) else lerp(surfaceCustom, tint, 0.30f)).copy(alpha = surfaceAlpha)
        val surfaceVar = (if (isAmoled) Color(0xFF0E131B) else lerp(CarbonElevated, primary, 0.08f)).copy(alpha = (surfaceAlpha + 0.08f).coerceAtMost(0.96f))
        val textPrim = customTextPrimary ?: if (clean.highContrastMode) Color.White else SlateTextPrimary
        val textSec = customTextSecondary ?: if (clean.highContrastMode) Color(0xFFCBD5E1) else SlateTextSecondary
        val outlineCol = customBorder ?: if (clean.highContrastMode) primary.copy(alpha = 0.75f) else lerp(CarbonOutline, primary, 0.24f).copy(alpha = 0.65f)

        darkColorScheme(
            primary = primary,
            onPrimary = contrastForeground(primary),
            primaryContainer = lerp(bgBase, primary, 0.28f),
            onPrimaryContainer = lerp(primary, Color.White, 0.58f),
            secondary = secondary,
            onSecondary = contrastForeground(secondary),
            secondaryContainer = surfaceVar,
            onSecondaryContainer = textPrim,
            tertiary = accent,
            onTertiary = contrastForeground(accent),
            background = bgBase,
            onBackground = textPrim,
            surface = surfaceBase,
            onSurface = textPrim,
            surfaceVariant = surfaceVar,
            onSurfaceVariant = textSec,
            outline = outlineCol,
            error = CrimsonAlert,
            onError = Color.White
        )
    } else {
        val lightBgBase = lerp(LightBg, tint, 0.16f)
        val lightSurfaceBase = lerp(LightSurface, surfaceCustom, 0.12f).copy(alpha = (surfaceAlpha + 0.14f).coerceIn(0.66f, 0.98f))
        val lightPrimary = lerp(primary, Color(0xFF0A2533), 0.16f)
        val lightSecondary = lerp(secondary, Color(0xFF0A2533), 0.14f)
        val textPrim = customTextPrimary ?: LightTextPrimary
        val textSec = customTextSecondary ?: LightTextSecondary
        val outlineCol = customBorder ?: if (clean.highContrastMode) Color(0xFF334155) else LightOutline

        lightColorScheme(
            primary = lightPrimary,
            onPrimary = contrastForeground(lightPrimary),
            primaryContainer = lerp(Color.White, primary, 0.24f),
            onPrimaryContainer = Color(0xFF06232B),
            secondary = lightSecondary,
            onSecondary = contrastForeground(lightSecondary),
            secondaryContainer = LightSurfaceVariant.copy(alpha = 0.88f),
            onSecondaryContainer = textPrim,
            tertiary = accent,
            onTertiary = contrastForeground(accent),
            background = lightBgBase,
            onBackground = textPrim,
            surface = lightSurfaceBase,
            onSurface = textPrim,
            surfaceVariant = LightSurfaceVariant.copy(alpha = 0.88f),
            onSurfaceVariant = textSec,
            outline = outlineCol,
            error = CrimsonAlert,
            onError = Color.White
        )
    }
}

fun buildDynamicVaultColorScheme(
    config: VaultThemeConfig,
    isDark: Boolean
): ColorScheme {
    return buildDynamicColorScheme(VaultCustomizationConfig.fromLegacyThemeConfig(config), isDark)
}

@Composable
fun MaxxendataTheme(
    customization: VaultCustomizationConfig = VaultCustomizationConfig(),
    systemDark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val clean = customization.normalized()
    val isAmoled = clean.appearanceMode == "amoled"
    val useDark = when (clean.appearanceMode) {
        "light" -> false
        "dark", "amoled" -> true
        else -> systemDark
    }
    val primary = parseHexColorOrDefault(clean.primaryHex, ElectricCyan)
    val secondary = parseHexColorOrDefault(clean.secondaryHex, AzureCloud)
    val accent = parseHexColorOrDefault(clean.accentHex, VioletLedger)
    val bgTint = parseHexColorOrDefault(clean.backgroundHex, if (useDark) ObsidianBg else LightBg)
    val surfColor = parseHexColorOrDefault(clean.surfaceHex, if (useDark) CarbonSurface else LightSurface)
    val customBorder = if (clean.borderHex != "auto") parseHexColorOrDefault(clean.borderHex, CarbonOutline) else null

    val effectiveBtnHeight = if (clean.largeTouchTargets) maxOf(clean.buttonHeightDp, 54) else clean.buttonHeightDp

    val glassStyle = VaultGlassStyle(
        primary = primary,
        secondary = secondary,
        accent = accent,
        surfaceTint = bgTint,
        surfaceColor = surfColor,
        customBorder = customBorder,
        glassIntensity = clean.glassIntensity,
        surfaceOpacity = clean.surfaceOpacity,
        cornerRadius = clean.cornerRadiusDp.dp,
        buttonRadius = clean.buttonRadiusDp.dp,
        buttonHeight = effectiveBtnHeight.dp,
        borderWidth = clean.borderWidthDp.dp,
        cardElevation = clean.cardElevationDp.dp,
        blurIntensity = clean.blurIntensity,
        gradientEnabled = clean.gradientEnabled,
        gradientAngleDeg = clean.gradientAngleDeg,
        highContrastMode = clean.highContrastMode,
        isDark = useDark,
        isAmoled = isAmoled
    )

    val colorScheme = buildDynamicColorScheme(clean, useDark)
    val typography = buildDynamicTypography(clean)

    CompositionLocalProvider(
        LocalVaultGlassStyle provides glassStyle,
        LocalVaultCustomization provides clean
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}

@Composable
fun MaxxendataTheme(
    themeConfig: VaultThemeConfig,
    systemDark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaxxendataTheme(
        customization = VaultCustomizationConfig.fromLegacyThemeConfig(themeConfig),
        systemDark = systemDark,
        content = content
    )
}