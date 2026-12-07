package com.example

import androidx.compose.ui.graphics.Color
import com.example.storage.VaultCustomizationConfig
import com.example.storage.VaultThemeConfig
import com.example.ui.theme.buildDynamicColorScheme
import com.example.ui.theme.buildDynamicTypography
import com.example.ui.theme.buildDynamicVaultColorScheme
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.densityPaddingDp
import com.example.ui.theme.parseHexColorOrDefault
import com.example.ui.theme.vaultAnimMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultThemeConfigTest {

    @Test
    fun `normalizes monochrome hex colors and clamps glass physics ranges`() {
        val raw = VaultThemeConfig(
            primaryHex = "  ff00aa ", // chromatic falls back cleanly to monochrome B&W
            secondaryHex = "#D4D4D4",
            surfaceTintHex = "#121214",
            glassIntensity = 1.8f,
            cornerRadiusDp = 99,
            blurIntensity = -0.3f,
            darkMode = "LIGHT"
        )
        val clean = raw.normalized()

        assertEquals(VaultThemeConfig.DEFAULT_PRIMARY_HEX, clean.primaryHex)
        assertEquals("#D4D4D4", clean.secondaryHex)
        assertEquals("#121212", clean.surfaceTintHex)
        assertEquals(1.0f, clean.glassIntensity, 0.001f)
        assertEquals(28, clean.cornerRadiusDp)
        assertEquals(0.0f, clean.blurIntensity, 0.001f)
        assertEquals("light", clean.darkMode)
    }

    @Test
    fun `parses valid hex and picks readable contrast foreground`() {
        val brightWhite = parseHexColorOrDefault("#FFFFFF", Color.Black)
        val deepBlack = parseHexColorOrDefault("#09090B", Color.White)
        val invalid = parseHexColorOrDefault("zzzzzz", Color.White)

        assertEquals(Color(0xFFFFFFFF), brightWhite)
        assertEquals(Color(0xFF09090B), deepBlack)
        assertEquals(Color.White, invalid)

        assertEquals(Color.Black, contrastForeground(brightWhite))
        assertEquals(Color.White, contrastForeground(deepBlack))
    }

    @Test
    fun `dynamic monochrome color scheme reflects pure white and silver on dark`() {
        val cfg = VaultThemeConfig(
            primaryHex = "#FFFFFF",
            secondaryHex = "#D4D4D4",
            surfaceTintHex = "#090909",
            glassIntensity = 0.85f,
            cornerRadiusDp = 24,
            blurIntensity = 0.90f,
            darkMode = "dark"
        )
        val scheme = buildDynamicVaultColorScheme(cfg, isDark = true)
        assertEquals(Color(0xFFFFFFFF), scheme.primary)
        assertEquals(Color(0xFFD4D4D4), scheme.secondary)
        assertNotEquals(1.0f, scheme.surface.alpha, 0.01f)
    }

    @Test
    fun `full customization normalizes partial lists, invalid ranges, and legacy v2 colors safely`() {
        val broken = VaultCustomizationConfig(
            schemaVersion = 2,
            appearanceMode = "invalid_mode",
            primaryHex = "#00E5C3",
            navPosition = "nowhere",
            navOrder = listOf("settings", "bogus"),
            backupWidgetOrder = listOf("logs"),
            timelineGridColumns = 99,
            fontScale = 3.5f,
            buttonHeightDp = 12,
            borderWidthDp = 10f,
            animationSpeed = 9f,
            textPrimaryHex = "not-hex"
        ).normalized()

        assertEquals(VaultCustomizationConfig.CURRENT_SCHEMA_VERSION, broken.schemaVersion)
        assertEquals("dark", broken.appearanceMode)
        assertEquals("#FFFFFF", broken.primaryHex)
        assertEquals("bottom", broken.navPosition)
        assertEquals(listOf("settings", "timeline", "backup"), broken.navOrder)
        assertEquals(listOf("logs", "sync_engine", "storages", "free_up", "queue"), broken.backupWidgetOrder)
        assertEquals(5, broken.timelineGridColumns)
        assertEquals(1.35f, broken.fontScale, 0.001f)
        assertEquals(40, broken.buttonHeightDp)
        assertEquals(2.5f, broken.borderWidthDp, 0.001f)
        assertEquals(2.0f, broken.animationSpeed, 0.001f)
        assertEquals("auto", broken.textPrimaryHex)
    }

    @Test
    fun `amoled mode produces pure black background and dynamic typography scales cleanly`() {
        val amoled = VaultCustomizationConfig(
            appearanceMode = "amoled",
            primaryHex = "#FFFFFF",
            fontScale = 1.2f,
            lineHeightScale = 1.15f,
            contentDensity = "compact",
            reducedMotion = true
        )
        val scheme = buildDynamicColorScheme(amoled, isDark = true)
        val typo = buildDynamicTypography(amoled)

        assertEquals(Color.Black, scheme.background)
        assertEquals(Color.White, scheme.primary)
        assertTrue(typo.bodyLarge.fontSize.value > 17f)
        assertEquals(0, vaultAnimMs(250, amoled))
        assertTrue(densityPaddingDp(amoled, 16).value < 13f)
        assertTrue(VaultCustomizationConfig.builtInPresets().size >= 5)
    }
}