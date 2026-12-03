package com.example

import androidx.compose.ui.graphics.Color
import com.example.storage.VaultThemeConfig
import com.example.ui.theme.buildDynamicVaultColorScheme
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.parseHexColorOrDefault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
}
