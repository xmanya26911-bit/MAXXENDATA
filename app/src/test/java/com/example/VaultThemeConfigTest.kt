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
    fun `normalizes hex colors and clamps glass physics ranges`() {
        val raw = VaultThemeConfig(
            primaryHex = "  ff00aa ",
            secondaryHex = "not-a-hex",
            surfaceTintHex = "#123456",
            glassIntensity = 1.8f,
            cornerRadiusDp = 99,
            blurIntensity = -0.3f,
            darkMode = "LIGHT"
        )
        val clean = raw.normalized()

        assertEquals("#FF00AA", clean.primaryHex)
        assertEquals(VaultThemeConfig.DEFAULT_SECONDARY_HEX, clean.secondaryHex)
        assertEquals("#123456", clean.surfaceTintHex)
        assertEquals(1.0f, clean.glassIntensity, 0.001f)
        assertEquals(28, clean.cornerRadiusDp)
        assertEquals(0.0f, clean.blurIntensity, 0.001f)
        assertEquals("light", clean.darkMode)
    }

    @Test
    fun `parses valid hex and picks readable contrast foreground`() {
        val brightYellow = parseHexColorOrDefault("#FFEE55", Color.Black)
        val deepNavy = parseHexColorOrDefault("#09111E", Color.White)
        val invalid = parseHexColorOrDefault("zzzzzz", Color.Cyan)

        assertEquals(Color(0xFFFFEE55), brightYellow)
        assertEquals(Color(0xFF09111E), deepNavy)
        assertEquals(Color.Cyan, invalid)

        assertEquals(Color(0xFF071018), contrastForeground(brightYellow))
        assertEquals(Color.White, contrastForeground(deepNavy))
    }

    @Test
    fun `dynamic color scheme reflects customized primary and secondary`() {
        val cfg = VaultThemeConfig(
            primaryHex = "#A855F7",
            secondaryHex = "#F472B6",
            surfaceTintHex = "#120A21",
            glassIntensity = 0.85f,
            cornerRadiusDp = 24,
            blurIntensity = 0.90f,
            darkMode = "dark"
        )
        val scheme = buildDynamicVaultColorScheme(cfg, isDark = true)
        assertEquals(Color(0xFFA855F7), scheme.primary)
        assertEquals(Color(0xFFF472B6), scheme.secondary)
        assertNotEquals(1.0f, scheme.surface.alpha, 0.01f)
    }

    @Test
    fun `full customization normalizes partial lists and invalid ranges safely`() {
        val broken = VaultCustomizationConfig(
            appearanceMode = "invalid_mode",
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

        assertEquals("dark", broken.appearanceMode)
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
            primaryHex = "#FF2D55",
            fontScale = 1.2f,
            lineHeightScale = 1.15f,
            contentDensity = "compact",
            reducedMotion = true
        )
        val scheme = buildDynamicColorScheme(amoled, isDark = true)
        val typo = buildDynamicTypography(amoled)

        assertEquals(Color.Black, scheme.background)
        assertEquals(Color(0xFFFF2D55), scheme.primary)
        assertTrue(typo.bodyLarge.fontSize.value > 17f)
        assertEquals(0, vaultAnimMs(250, amoled))
        assertTrue(densityPaddingDp(amoled, 16).value < 13f)
        assertTrue(VaultCustomizationConfig.builtInPresets().size >= 5)
    }
}