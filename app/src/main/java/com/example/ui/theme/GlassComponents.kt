package com.example.ui.theme

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.storage.VaultCustomizationConfig

fun vaultAnimMs(baseMs: Int, cfg: VaultCustomizationConfig): Int {
    if (cfg.reducedMotion) return 0
    return (baseMs / cfg.animationSpeed.coerceIn(0.25f, 2.0f)).toInt().coerceIn(50, 900)
}

fun densityPaddingDp(cfg: VaultCustomizationConfig, baseDp: Int = 16): Dp {
    val factor = when (cfg.contentDensity) {
        "compact" -> 0.72f
        "spacious" -> 1.28f
        else -> 1.0f
    }
    return (baseDp * factor).dp
}

fun formatHeadingText(raw: String, cfg: VaultCustomizationConfig): String {
    return if (cfg.headingUppercase) raw.uppercase() else raw
}

fun Modifier.vaultPressableScale(
    interactionSource: MutableInteractionSource
): Modifier = composed {
    val cfg = LocalVaultCustomization.current
    val hostView = LocalView.current
    val isPressed by interactionSource.collectIsPressedAsState()

    LaunchedEffect(isPressed) {
        if (isPressed && cfg.hapticFeedback) {
            hostView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    val targetScale = if (isPressed && cfg.pressScaleEffect && !cfg.reducedMotion) {
        1f - (0.045f * cfg.motionIntensity.coerceIn(0.2f, 1f))
    } else {
        1f
    }
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = tween(durationMillis = vaultAnimMs(120, cfg)),
        label = "press_scale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Architectural multi-layer grid + Liquid Glass ambient backdrop driven by the user's
 * full customization profile (appearanceMode, colors, gradients, blur, motion, AMOLED black).
 */
@Composable
fun LiquidGlassBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val glass = LocalVaultGlassStyle.current
    val cfg = LocalVaultCustomization.current

    val baseBg = when {
        glass.isAmoled -> PureBlack
        glass.isDark -> lerp(Color(0xFF030305), glass.surfaceTint, 0.45f)
        else -> lerp(LightBg, PureWhite, 0.35f)
    }

    val glowAlpha = if (glass.isAmoled) {
        0.045f
    } else {
        (0.08f + glass.glassIntensity * 0.14f).coerceIn(0.06f, 0.24f)
    } * (if (cfg.reducedMotion) 0.6f else (0.5f + cfg.motionIntensity * 0.5f))

    val blurDp = (22f + glass.blurIntensity * 44f).dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg)
            .drawBehind {
                val centerX = size.width * 0.5f
                val centerY = size.height * 0.42f
                val outerR = maxOf(size.width, size.height) * 0.85f

                // Layer 1: Subtle obsidian depth gradient beneath the grid
                if (glass.gradientEnabled && !glass.isAmoled) {
                    val mistTint = if (glass.isDark) PureWhite else PureBlack
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                lerp(baseBg, mistTint, glowAlpha * 0.18f),
                                baseBg,
                                if (glass.isDark) PureBlack else baseBg
                            ),
                            center = Offset(centerX, centerY),
                            radius = outerR
                        )
                    )
                }

                // Layer 2: Multi-scale architectural grid (28dp minor + 112dp major + node ticks)
                val gridLineColor = if (glass.isDark) PureWhite else PureBlack
                val minorAlpha = when {
                    glass.isAmoled -> 0.016f
                    glass.isDark -> 0.026f
                    else -> 0.022f
                }
                val majorAlpha = when {
                    glass.isAmoled -> 0.032f
                    glass.isDark -> 0.048f
                    else -> 0.040f
                }
                val minorStep = 28.dp.toPx()
                val majorStep = minorStep * 4f
                val minorStroke = 0.85.dp.toPx()
                val majorStroke = 1.1.dp.toPx()

                if (minorStep > 0f) {
                    var x = 0f
                    var xi = 0
                    while (x <= size.width) {
                        val isMajor = xi % 4 == 0
                        drawLine(
                            color = gridLineColor.copy(alpha = if (isMajor) majorAlpha else minorAlpha),
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = if (isMajor) majorStroke else minorStroke
                        )
                        x += minorStep
                        xi++
                    }

                    var y = 0f
                    var yi = 0
                    while (y <= size.height) {
                        val isMajor = yi % 4 == 0
                        drawLine(
                            color = gridLineColor.copy(alpha = if (isMajor) majorAlpha else minorAlpha),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = if (isMajor) majorStroke else minorStroke
                        )
                        y += minorStep
                        yi++
                    }

                    // Crisp intersection ticks on major 112dp grid vertices
                    val tickHalf = 2.0.dp.toPx()
                    val nodeColor = gridLineColor.copy(alpha = majorAlpha * 1.1f)
                    var gx = 0f
                    while (gx <= size.width) {
                        var gy = 0f
                        while (gy <= size.height) {
                            drawLine(nodeColor, Offset(gx - tickHalf, gy), Offset(gx + tickHalf, gy), strokeWidth = majorStroke)
                            drawLine(nodeColor, Offset(gx, gy - tickHalf), Offset(gx, gy + tickHalf), strokeWidth = majorStroke)
                            gy += majorStep
                        }
                        gx += majorStep
                    }
                }
            }
    ) {
        // Layer 3: Soft ambient monochrome depth glows behind/over grid so translucent glass catches light
        if (glass.gradientEnabled && !glass.isAmoled) {
            val orbModifierBase = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.blur(blurDp)
            } else {
                Modifier
            }
            val mistColor = if (glass.isDark) PureWhite else PureBlack
            val mistAlpha = if (glass.isDark) glowAlpha * 0.28f else glowAlpha * 0.10f

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = (-70).dp, y = (-60).dp)
                    .size(280.dp)
                    .then(orbModifierBase)
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                mistColor.copy(alpha = mistAlpha),
                                Color.Transparent
                            )
                        ),
                        shape = CircleShape
                    )
            )

            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = 90.dp, y = (-40).dp)
                    .size(260.dp)
                    .then(orbModifierBase)
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                ChromeSilver.copy(alpha = mistAlpha * 0.85f),
                                Color.Transparent
                            )
                        ),
                        shape = CircleShape
                    )
            )
        }

        content()
    }
}

/**
 * Translucent .glass-card optical surface:
 * - rgba(255,255,255,0.05) tinted glass over the layered grid
 * - 1dp specular border (~0.30 white) + top 1dp horizontal gleam (::before) + left 1dp vertical gleam (::after)
 * - inset top/bottom highlights honoring theme settings
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp? = null,
    contentPadding: Dp? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val glass = LocalVaultGlassStyle.current
    val cfg = LocalVaultCustomization.current
    val radius = cornerRadius ?: glass.cornerRadius
    val shape = RoundedCornerShape(radius)
    val pad = contentPadding ?: densityPaddingDp(cfg, 16)

    val borderModifier = if (glass.borderWidth > 0.dp) {
        Modifier.border(width = glass.borderWidth, brush = glass.specularBorderBrush, shape = shape)
    } else {
        Modifier
    }

    Surface(
        color = glass.cardContainerColor,
        shape = shape,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .clip(shape)
            .then(borderModifier)
            .drawWithContent {
                drawContent()
                if (!glass.highContrastMode) {
                    val hairline = 1.dp.toPx()
                    val radiusPx = radius.toPx().coerceAtMost(minOf(size.width, size.height) * 0.45f)
                    if (glass.isDark) {
                        // inset 0 1px 0 rgba(255,255,255,0.5) & ::before top horizontal specular gleam
                        drawLine(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    PureWhite.copy(alpha = if (glass.isAmoled) 0.42f else 0.80f),
                                    Color.Transparent
                                )
                            ),
                            start = Offset(radiusPx * 0.35f, hairline * 0.6f),
                            end = Offset(size.width - radiusPx * 0.35f, hairline * 0.6f),
                            strokeWidth = hairline * 1.15f
                        )
                        // ::after left vertical specular gleam (0.8 -> transparent -> 0.3)
                        drawLine(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    PureWhite.copy(alpha = if (glass.isAmoled) 0.40f else 0.80f),
                                    Color.Transparent,
                                    PureWhite.copy(alpha = if (glass.isAmoled) 0.16f else 0.30f)
                                )
                            ),
                            start = Offset(hairline * 0.6f, radiusPx * 0.35f),
                            end = Offset(hairline * 0.6f, size.height - radiusPx * 0.35f),
                            strokeWidth = hairline * 1.1f
                        )
                        // inset 0 -1px 0 rgba(255,255,255,0.1)
                        drawLine(
                            color = PureWhite.copy(alpha = 0.10f),
                            start = Offset(radiusPx * 0.35f, size.height - hairline * 0.6f),
                            end = Offset(size.width - radiusPx * 0.35f, size.height - hairline * 0.6f),
                            strokeWidth = hairline
                        )
                    } else {
                        drawLine(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    PureWhite.copy(alpha = 0.85f),
                                    Color.Transparent
                                )
                            ),
                            start = Offset(radiusPx * 0.35f, hairline * 0.6f),
                            end = Offset(size.width - radiusPx * 0.35f, hairline * 0.6f),
                            strokeWidth = hairline * 1.15f
                        )
                    }
                }
            }
    ) {
        Column(modifier = Modifier.padding(pad)) {
            content()
        }
    }
}

@Composable
fun VaultActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    content: @Composable RowScope.() -> Unit
) {
    val glass = LocalVaultGlassStyle.current
    val cfg = LocalVaultCustomization.current
    val interactionSource = remember { MutableInteractionSource() }
    val height = (glass.buttonHeight * cfg.componentScale).coerceAtLeast(if (cfg.largeTouchTargets) 54.dp else 40.dp)

    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(glass.buttonRadius),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        modifier = modifier
            .heightIn(min = height)
            .vaultPressableScale(interactionSource),
        content = content
    )
}

@Composable
fun VaultOutlinedActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val glass = LocalVaultGlassStyle.current
    val cfg = LocalVaultCustomization.current
    val interactionSource = remember { MutableInteractionSource() }
    val height = (glass.buttonHeight * cfg.componentScale).coerceAtLeast(if (cfg.largeTouchTargets) 54.dp else 40.dp)

    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(glass.buttonRadius),
        border = BorderStroke(glass.borderWidth.coerceAtLeast(1.dp), MaterialTheme.colorScheme.outline),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        modifier = modifier
            .heightIn(min = height)
            .vaultPressableScale(interactionSource),
        content = content
    )
}

@Composable
fun VaultSectionHeader(
    text: String,
    modifier: Modifier = Modifier
) {
    val cfg = LocalVaultCustomization.current
    Text(
        text = formatHeadingText(text, cfg),
        style = MaterialTheme.typography.titleLarge,
        modifier = modifier
    )
}

/** Unified vertical rhythm tokens for every screen. */
val VaultSectionGap = 16.dp
val VaultFieldGap = 10.dp

/**
 * Standard section heading: 30dp icon slot + titleMedium title with 2-line
 * ellipsis so long headings never clip inside glass cards.
 */
@Composable
fun VaultSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                icon()
            }
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

/**
 * High-contrast monochrome switch colors that keep the unchecked thumb clearly
 * visible on both Paper Light and Obsidian/AMOLED Dark cards.
 */
@Composable
fun vaultSwitchColors(): SwitchColors {
    val glass = LocalVaultGlassStyle.current
    return SwitchDefaults.colors(
        checkedThumbColor = if (glass.isDark) PureBlack else PureWhite,
        checkedTrackColor = MaterialTheme.colorScheme.primary,
        checkedBorderColor = MaterialTheme.colorScheme.primary,
        uncheckedThumbColor = if (glass.isDark) ChromeSilver else Color(0xFF52525B),
        uncheckedTrackColor = if (glass.isDark) Color(0xFF1F1F23) else Color(0xFFE4E4E7),
        uncheckedBorderColor = if (glass.isDark) Color(0xFF52525B) else Color(0xFFA1A1AA),
        disabledUncheckedThumbColor = if (glass.isDark) DimZinc else Color(0xFFA1A1AA),
        disabledUncheckedTrackColor = if (glass.isDark) Color(0xFF18181B) else Color(0xFFF4F4F5),
        disabledUncheckedBorderColor = if (glass.isDark) Color(0xFF27272A) else Color(0xFFD4D4D8)
    )
}

/**
 * Unified monochrome chip colors with unmistakable active state.
 */
@Composable
fun vaultChipColors(): SelectableChipColors {
    return FilterChipDefaults.filterChipColors(
        containerColor = Color.Transparent,
        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedContainerColor = MaterialTheme.colorScheme.primary,
        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
    )
}

/**
 * Clean monochrome slider palette matching the refined B&W design system.
 */
@Composable
fun vaultSliderColors(): SliderColors {
    val glass = LocalVaultGlassStyle.current
    return SliderDefaults.colors(
        thumbColor = MaterialTheme.colorScheme.primary,
        activeTrackColor = MaterialTheme.colorScheme.primary,
        inactiveTrackColor = if (glass.isDark) Color(0xFF27272A) else Color(0xFFE4E4E7),
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent
    )
}

/**
 * Compact pill badge for status labels, target states, and metadata tags.
 */
@Composable
fun VaultStatusBadge(
    text: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    isHighlight: Boolean = false
) {
    val glass = LocalVaultGlassStyle.current
    val bgColor = when {
        isError -> CrimsonAlert.copy(alpha = if (glass.isDark) 0.18f else 0.12f)
        isHighlight -> MaterialTheme.colorScheme.primary.copy(alpha = if (glass.isDark) 0.18f else 0.10f)
        else -> if (glass.isDark) PureWhite.copy(alpha = 0.08f) else Color(0xFFF4F4F5)
    }
    val fgColor = when {
        isError -> CrimsonAlert
        isHighlight -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderCol = when {
        isError -> CrimsonAlert.copy(alpha = 0.35f)
        isHighlight -> MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = if (glass.isDark) 0.4f else 0.7f)
    }
    Surface(
        color = bgColor,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier.border(0.8.dp, borderCol, RoundedCornerShape(999.dp))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fgColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
