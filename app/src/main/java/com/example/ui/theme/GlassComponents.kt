package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Apple visionOS / Liquid Glass multi-layer ambient mesh backdrop driven by the user's
 * custom primary, secondary, and surface tint palette.
 */
@Composable
fun LiquidGlassBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val glass = LocalVaultGlassStyle.current
    val baseBg = if (glass.isDark) {
        lerp(ObsidianBg, glass.surfaceTint, 0.7f)
    } else {
        lerp(LightBg, glass.surfaceTint, 0.16f)
    }
    val glowAlpha = (0.14f + glass.glassIntensity * 0.24f).coerceIn(0.10f, 0.42f)
    val blurDp = (18f + glass.blurIntensity * 42f).dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg)
            .drawBehind {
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
    ) {
        val orbModifierBase = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Modifier.blur(blurDp)
        } else {
            Modifier
        }

        // Top-left luminous primary aura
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

        // Mid-right secondary nebula orb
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

        // Bottom ambient specular orb
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(x = 20.dp, y = 80.dp)
                .size(240.dp)
                .then(orbModifierBase)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            lerp(glass.primary, glass.secondary, 0.5f).copy(alpha = glowAlpha * 0.72f),
                            Color.Transparent
                        )
                    ),
                    shape = CircleShape
                )
        )

        content()
    }
}

/**
 * Translucent Apple-inspired glassmorphic surface with specular rim border and top sheen.
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val glass = LocalVaultGlassStyle.current
    val radius = cornerRadius ?: glass.cornerRadius
    val shape = RoundedCornerShape(radius)

    Surface(
        color = glass.cardContainerColor,
        shape = shape,
        tonalElevation = 0.dp,
        shadowElevation = if (glass.isDark) 8.dp else 4.dp,
        modifier = modifier
            .clip(shape)
            .border(width = 1.dp, brush = glass.specularBorderBrush, shape = shape)
            .drawBehind {
                // Subtle diagonal specular highlight like Apple Liquid Glass
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = if (glass.isDark) 0.16f else 0.45f),
                            Color.Transparent
                        )
                    ),
                    start = Offset(0f, 1.5f),
                    end = Offset(size.width, 1.5f),
                    strokeWidth = 2f
                )
            }
    ) {
        Column(modifier = Modifier.padding(contentPadding)) {
            content()
        }
    }
}
