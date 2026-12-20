package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.storage.VaultCustomizationConfig

val SpaceGroteskFontFamily = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Normal),
    Font(R.font.space_grotesk, FontWeight.Medium),
    Font(R.font.space_grotesk, FontWeight.SemiBold),
    Font(R.font.space_grotesk, FontWeight.Bold)
)

val InterFontFamily = FontFamily(
    Font(R.font.inter, FontWeight.Normal),
    Font(R.font.inter, FontWeight.Medium),
    Font(R.font.inter, FontWeight.SemiBold)
)

val JetBrainsMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium)
)

fun resolveVaultFontFamily(key: String, isHeading: Boolean = false): FontFamily = when (key.lowercase()) {
    "inter" -> InterFontFamily
    "jetbrains_mono" -> JetBrainsMonoFontFamily
    "system" -> FontFamily.SansSerif
    "serif" -> FontFamily.Serif
    else -> if (isHeading) SpaceGroteskFontFamily else InterFontFamily
}

private fun shiftWeight(base: Int, shift: Int): FontWeight {
    val clamped = (base + shift).coerceIn(300, 800)
    return when {
        clamped < 350 -> FontWeight.Light
        clamped < 450 -> FontWeight.Normal
        clamped < 550 -> FontWeight.Medium
        clamped < 650 -> FontWeight.SemiBold
        else -> FontWeight.Bold
    }
}

fun buildDynamicTypography(config: VaultCustomizationConfig): Typography {
    val clean = config.normalized()
    val fs = clean.fontScale
    val lh = clean.lineHeightScale
    val ls = clean.letterSpacingSp
    val ws = clean.fontWeightShift
    val headingFont = resolveVaultFontFamily(clean.fontFamily, isHeading = true)
    val bodyFont = resolveVaultFontFamily(clean.fontFamily, isHeading = false)
    val monoFont = if (clean.fontFamily == "serif") FontFamily.Serif else JetBrainsMonoFontFamily
    val buttonWeight = when (clean.buttonFontWeight) {
        "normal" -> FontWeight.Normal
        "bold" -> FontWeight.Bold
        else -> FontWeight.SemiBold
    }

    return Typography(
        displaySmall = TextStyle(
            fontFamily = headingFont,
            fontWeight = shiftWeight(700, ws),
            fontSize = (32f * fs).sp,
            lineHeight = (38f * fs * lh).sp,
            letterSpacing = (-0.5f + ls).sp
        ),
        headlineMedium = TextStyle(
            fontFamily = headingFont,
            fontWeight = shiftWeight(600, ws),
            fontSize = (22f * fs).sp,
            lineHeight = (28f * fs * lh).sp,
            letterSpacing = (-0.2f + ls).sp
        ),
        headlineSmall = TextStyle(
            fontFamily = headingFont,
            fontWeight = shiftWeight(600, ws),
            fontSize = (20f * fs).sp,
            lineHeight = (26f * fs * lh).sp,
            letterSpacing = ls.sp
        ),
        titleLarge = TextStyle(
            fontFamily = headingFont,
            fontWeight = shiftWeight(600, ws),
            fontSize = (17f * fs).sp,
            lineHeight = (23f * fs * lh).sp,
            letterSpacing = ls.sp
        ),
        titleMedium = TextStyle(
            fontFamily = bodyFont,
            fontWeight = shiftWeight(600, ws),
            fontSize = (14f * fs).sp,
            lineHeight = (20f * fs * lh).sp,
            letterSpacing = (0.1f + ls).sp
        ),
        titleSmall = TextStyle(
            fontFamily = bodyFont,
            fontWeight = shiftWeight(600, ws),
            fontSize = (13f * fs).sp,
            lineHeight = (18f * fs * lh).sp,
            letterSpacing = (0.1f + ls).sp
        ),
        bodyLarge = TextStyle(
            fontFamily = bodyFont,
            fontWeight = shiftWeight(400, ws),
            fontSize = (15f * fs).sp,
            lineHeight = (22f * fs * lh).sp,
            letterSpacing = (0.15f + ls).sp
        ),
        bodyMedium = TextStyle(
            fontFamily = bodyFont,
            fontWeight = shiftWeight(400, ws),
            fontSize = (13f * fs).sp,
            lineHeight = (19f * fs * lh).sp,
            letterSpacing = ls.sp
        ),
        bodySmall = TextStyle(
            fontFamily = bodyFont,
            fontWeight = shiftWeight(400, ws),
            fontSize = (11.5f * fs).sp,
            lineHeight = (16f * fs * lh).sp,
            letterSpacing = (0.15f + ls).sp
        ),
        labelLarge = TextStyle(
            fontFamily = headingFont,
            fontWeight = buttonWeight,
            fontSize = (13f * fs).sp,
            lineHeight = (18f * fs * lh).sp,
            letterSpacing = (0.3f + ls).sp
        ),
        labelMedium = TextStyle(
            fontFamily = monoFont,
            fontWeight = shiftWeight(500, ws),
            fontSize = (11f * fs).sp,
            lineHeight = (15f * fs * lh).sp,
            letterSpacing = (0.2f + ls).sp
        ),
        labelSmall = TextStyle(
            fontFamily = monoFont,
            fontWeight = shiftWeight(400, ws),
            fontSize = (10f * fs).sp,
            lineHeight = (13f * fs * lh).sp,
            letterSpacing = (0.2f + ls).sp
        )
    )
}

val MaxxendataTypography: Typography = buildDynamicTypography(VaultCustomizationConfig())
