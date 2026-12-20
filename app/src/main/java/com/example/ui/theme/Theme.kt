package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.storage.VaultCustomizationConfig
import com.example.storage.VaultThemeConfig

data class VaultGlassStyle(
    val primary: Color = PureWhite,
    val secondary: Color = ChromeSilver,
    val accent: Color = GraphiteMuted,
    val surfaceTint: Color = ObsidianBg,
    val surfaceColor: Color = CarbonSurface,
    val customBorder: Color? = null,
    val glassIntensity: Float = 0.72f,
    val surfaceOpacity: Float = 0.78f,
    val cornerRadius: Dp = 20.dp,
    val buttonRadius: Dp = 14.dp,
    val buttonHeight: Dp = 48.dp,
    val borderWidth: Dp = 1.dp,
    val cardElevation: Dp = 6.dp,
    val blurIntensity: Float = 0.75f,
    val gradientEnabled: Boolean = true,
    val gradientAngleDeg: Int = 135,
    val highContrastMode: Boolean = false,
    val isDark: Boolean = true,
    val isAmoled: Boolean = false
) {
    val cardContainerColor: Color
        get() {
            if (highContrastMode) {
                return if (isDark || isAmoled) CarbonSurface.copy(alpha = 0.96f) else LightSurface.copy(alpha = 0.98f)
            }
            val glassWhiteAlpha = (0.035f + glassIntensity * 0.045f + (surfaceOpacity - 0.78f) * 0.14f).coerceIn(0.035f, 0.22f)
            return when {
                isAmoled -> PureWhite.copy(alpha = (glassWhiteAlpha * 0.85f).coerceIn(0.03f, 0.14f))
                isDark -> {
                    val baseTint = lerp(PureWhite, surfaceColor, 0.18f)
                    baseTint.copy(alpha = glassWhiteAlpha)
                }
                else -> PureWhite.copy(alpha = (0.86f + surfaceOpacity * 0.10f).coerceIn(0.84f, 0.96f))
            }
        }

    val elevatedContainerColor: Color
        get() = when {
            isAmoled -> Color(0xFF0A0A0C).copy(alpha = 0.92f)
            isDark -> lerp(CarbonElevated, PureWhite, 0.04f).copy(alpha = (surfaceOpacity + 0.08f).coerceIn(0.72f, 0.95f))
            else -> PureWhite.copy(alpha = 0.96f)
        }

    val specularBorderBrush: Brush
        get() {
            val fixed = customBorder
            if (fixed != null) {
                val boosted = if (highContrastMode) fixed else fixed.copy(alpha = 0.85f)
                return Brush.linearGradient(colors = listOf(boosted, boosted.copy(alpha = 0.45f), boosted))
            }
            return Brush.linearGradient(
                colors = when {
                    highContrastMode && isDark -> listOf(PureWhite.copy(alpha = 0.88f), ChromeSilver.copy(alpha = 0.75f))
                    highContrastMode && !isDark -> listOf(PureBlack.copy(alpha = 0.88f), LightTextSecondary.copy(alpha = 0.75f))
                    isDark -> listOf(
                        PureWhite.copy(alpha = (0.22f + glassIntensity * 0.12f).coerceIn(0.18f, 0.38f)),
                        PureWhite.copy(alpha = 0.12f),
                        PureWhite.copy(alpha = 0.26f),
                        ChromeSilver.copy(alpha = 0.18f)
                    )
                    else -> listOf(
                        PureBlack.copy(alpha = 0.10f),
                        PureBlack.copy(alpha = 0.06f),
                        PureBlack.copy(alpha = 0.12f)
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
    return if (background.luminance() > 0.45f) PureBlack else PureWhite
}

fun buildDynamicColorScheme(
    config: VaultCustomizationConfig,
    isDark: Boolean
): ColorScheme {
    val clean = config.normalized()
    val isAmoled = clean.appearanceMode == "amoled"

    val rawPrimary = parseHexColorOrDefault(clean.primaryHex, if (isDark) PureWhite else LightInkPrimary)
    val rawSecondary = parseHexColorOrDefault(clean.secondaryHex, if (isDark) ChromeSilver else Color(0xFF52525B))
    val rawAccent = parseHexColorOrDefault(clean.accentHex, GraphiteMuted)
    val tint = parseHexColorOrDefault(clean.backgroundHex, if (isDark) ObsidianBg else LightBg)
    val surfaceCustom = parseHexColorOrDefault(clean.surfaceHex, if (isDark) CarbonSurface else LightSurface)

    // Ensure high legibility in monochrome Light vs Dark even if preset switched modes
    val primary = if (isDark || isAmoled) {
        if (rawPrimary.luminance() < 0.35f) PureWhite else rawPrimary
    } else {
        if (rawPrimary.luminance() > 0.55f) LightInkPrimary else rawPrimary
    }
    val secondary = if (isDark || isAmoled) {
        if (rawSecondary.luminance() < 0.25f) ChromeSilver else rawSecondary
    } else {
        if (rawSecondary.luminance() > 0.7f) Color(0xFF52525B) else rawSecondary
    }

    val customTextPrimary = if (clean.textPrimaryHex != "auto") {
        parseHexColorOrDefault(clean.textPrimaryHex, if (isDark) SlateTextPrimary else LightTextPrimary)
    } else null
    val customTextSecondary = if (clean.textSecondaryHex != "auto") {
        parseHexColorOrDefault(clean.textSecondaryHex, if (isDark) SlateTextSecondary else LightTextSecondary)
    } else null
    val customBorder = if (clean.borderHex != "auto") {
        parseHexColorOrDefault(clean.borderHex, if (isDark) CarbonOutline else LightOutline)
    } else null

    val surfaceAlpha = if (clean.highContrastMode) 0.96f else (clean.surfaceOpacity - clean.glassIntensity * 0.12f).coerceIn(0.50f, 0.96f)

    return if (isDark || isAmoled) {
        val bgBase = if (isAmoled) PureBlack else lerp(PureBlack, tint, 0.55f)
        val surfaceBase = (if (isAmoled) Color(0xFF060608) else lerp(CarbonSurface, surfaceCustom, 0.45f)).copy(alpha = surfaceAlpha)
        val surfaceVar = (if (isAmoled) Color(0xFF101013) else CarbonElevated).copy(alpha = (surfaceAlpha + 0.08f).coerceAtMost(0.96f))
        val textPrim = customTextPrimary ?: PureWhite
        val textSec = customTextSecondary ?: if (clean.highContrastMode) ChromeSilver else SlateTextSecondary
        val outlineCol = customBorder ?: if (clean.highContrastMode) PureWhite.copy(alpha = 0.72f) else CarbonOutline

        darkColorScheme(
            primary = primary,
            onPrimary = contrastForeground(primary),
            primaryContainer = Color(0xFF232329),
            onPrimaryContainer = PureWhite,
            secondary = secondary,
            onSecondary = contrastForeground(secondary),
            secondaryContainer = surfaceVar,
            onSecondaryContainer = textPrim,
            tertiary = rawAccent,
            onTertiary = contrastForeground(rawAccent),
            background = bgBase,
            onBackground = textPrim,
            surface = surfaceBase,
            onSurface = textPrim,
            surfaceVariant = surfaceVar,
            onSurfaceVariant = textSec,
            outline = outlineCol,
            error = CrimsonAlert,
            onError = PureWhite
        )
    } else {
        val lightBgBase = lerp(LightBg, PureWhite, 0.4f)
        val lightSurfaceBase = PureWhite.copy(alpha = (surfaceAlpha + 0.14f).coerceIn(0.76f, 0.99f))
        val textPrim = customTextPrimary ?: LightTextPrimary
        val textSec = customTextSecondary ?: LightTextSecondary
        val outlineCol = customBorder ?: if (clean.highContrastMode) PureBlack else LightOutline

        lightColorScheme(
            primary = primary,
            onPrimary = contrastForeground(primary),
            primaryContainer = Color(0xFFE4E4E7),
            onPrimaryContainer = PureBlack,
            secondary = secondary,
            onSecondary = contrastForeground(secondary),
            secondaryContainer = LightSurfaceVariant.copy(alpha = 0.94f),
            onSecondaryContainer = textPrim,
            tertiary = rawAccent,
            onTertiary = contrastForeground(rawAccent),
            background = lightBgBase,
            onBackground = textPrim,
            surface = lightSurfaceBase,
            onSurface = textPrim,
            surfaceVariant = LightSurfaceVariant.copy(alpha = 0.94f),
            onSurfaceVariant = textSec,
            outline = outlineCol,
            error = CrimsonAlert,
            onError = PureWhite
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
    val colorScheme = buildDynamicColorScheme(clean, useDark)
    val typography = buildDynamicTypography(clean)
    val bgTint = parseHexColorOrDefault(clean.backgroundHex, if (useDark) ObsidianBg else LightBg)
    val surfColor = parseHexColorOrDefault(clean.surfaceHex, if (useDark) CarbonSurface else LightSurface)
    val customBorder = if (clean.borderHex != "auto") parseHexColorOrDefault(clean.borderHex, CarbonOutline) else null

    val effectiveBtnHeight = if (clean.largeTouchTargets) maxOf(clean.buttonHeightDp, 54) else clean.buttonHeightDp

    val glassStyle = VaultGlassStyle(
        primary = colorScheme.primary,
        secondary = colorScheme.secondary,
        accent = colorScheme.tertiary,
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

    // Keep system status bar & navigation bar icons readable when toggling Light / Dark / AMOLED inside the app.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !useDark
            insetsController.isAppearanceLightNavigationBars = !useDark
        }
    }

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
