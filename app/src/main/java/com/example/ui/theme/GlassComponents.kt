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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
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
 * Apple visionOS / Liquid Glass multi-layer ambient mesh backdrop driven by the user's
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
        glass.isAmoled -> Color.Black
        glass.isDark -> lerp(ObsidianBg, glass.surfaceTint, 0.75f)
        else -> lerp(LightBg, glass.surfaceTint, 0.16f)
    }

    val glowAlpha = if (glass.isAmoled) {
        (0.06f + glass.glassIntensity * 0.12f).coerceIn(0.04f, 0.22f)
    } else {
        (0.14f + glass.glassIntensity * 0.26f).coerceIn(0.08f, 0.44f)
    } * (if (cfg.reducedMotion) 0.6f else (0.5f + cfg.motionIntensity * 0.5f))

    val blurDp = (18f + glass.blurIntensity * 42f).dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg)
            .drawBehind {
                if (glass.gradientEnabled) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                baseBg,
                                lerp(baseBg, glass.primary, glowAlpha * 0.35f),
                                baseBg
                            )
                        )
                    )
                }
            }
    ) {
        if (glass.gradientEnabled && !glass.isAmoled) {
            val orbModifierBase = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.blur(blurDp)
            } else {
                Modifier
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = (-70).dp, y = (-60).dp)
                    .size(280.dp)
                    .then(orbModifierBase)
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                glass.primary.copy(alpha = glowAlpha),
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
                                glass.secondary.copy(alpha = glowAlpha * 0.9f),
                                Color.Transparent
                            )
                        ),
                        shape = CircleShape
                    )
            )

            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = 20.dp, y = 80.dp)
                    .size(240.dp)
                    .then(orbModifierBase)
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                glass.accent.copy(alpha = glowAlpha * 0.72f),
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
 * Translucent Apple-inspired glassmorphic card honoring border width, elevation, corner radius,
 * gradient sheen, surface opacity, and content density.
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
        shadowElevation = if (glass.isAmoled) 0.dp else glass.cardElevation,
        modifier = modifier
            .clip(shape)
            .then(borderModifier)
            .drawBehind {
                if (glass.gradientEnabled && !glass.isAmoled) {
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (glass.isDark) 0.18f else 0.48f),
                                Color.Transparent
                            )
                        ),
                        start = Offset(0f, 1.5f),
                        end = Offset(size.width, 1.5f),
                        strokeWidth = 2f
                    )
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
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