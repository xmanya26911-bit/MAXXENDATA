package com.example.storage

import com.squareup.moshi.JsonClass
import kotlin.math.roundToInt

@JsonClass(generateAdapter = true)
data class VaultCustomizationConfig(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val updatedAt: Long = 0L,

    // 1. Monochrome Black & White Theme & Surface Finish
    val appearanceMode: String = "dark", // "system" | "light" | "dark" | "amoled"
    val primaryHex: String = "#FFFFFF",
    val secondaryHex: String = "#D4D4D4",
    val accentHex: String = "#A1A1A1",
    val backgroundHex: String = "#090909",
    val surfaceHex: String = "#111111",
    val textPrimaryHex: String = "auto", // "auto" or grayscale #VVVVVV
    val textSecondaryHex: String = "auto", // "auto" or grayscale #VVVVVV
    val borderHex: String = "auto", // "auto" or grayscale #VVVVVV
    val gradientEnabled: Boolean = true,
    val gradientAngleDeg: Int = 135,
    val glassIntensity: Float = 0.72f,
    val surfaceOpacity: Float = 0.78f,
    val blurIntensity: Float = 0.75f,

    // 2. Layout & Navigation Engine
    val navPosition: String = "bottom", // "bottom" | "top" | "left_rail" | "floating_pill"
    val navShowLabels: Boolean = true,
    val navOrder: List<String> = listOf("timeline", "backup", "settings"),
    val headerStyle: String = "standard", // "standard" | "compact" | "minimal" | "hidden"
    val timelineLayoutMode: String = "grid", // "grid" | "list"
    val timelineGridColumns: Int = 3, // 2..5
    val timelineItemSpacingDp: Int = 6, // 2..16
    val screenPaddingDp: Int = 16, // 6..28
    val contentDensity: String = "comfortable", // "compact" | "comfortable" | "spacious"
    val backupWidgetOrder: List<String> = listOf("sync_engine", "storages", "free_up", "queue", "logs"),
    val settingsSectionOrder: List<String> = listOf("studio", "pairing", "crypto", "pc", "hf", "policies", "ota"),
    val hiddenWidgets: Set<String> = emptySet(),

    // 3. Typography Engine
    val fontFamily: String = "space_grotesk", // "space_grotesk" | "inter" | "jetbrains_mono" | "system" | "serif"
    val fontScale: Float = 1.0f, // 0.80f..1.35f
    val fontWeightShift: Int = 0, // -100..200
    val lineHeightScale: Float = 1.0f, // 0.85f..1.40f
    val letterSpacingSp: Float = 0.0f, // -0.5f..2.5f
    val headingUppercase: Boolean = false,
    val buttonFontWeight: String = "semibold", // "normal" | "semibold" | "bold"

    // 4. Component Customization Engine
    val cornerRadiusDp: Int = 20, // 4..28
    val buttonRadiusDp: Int = 14, // 4..28
    val buttonHeightDp: Int = 48, // 40..60
    val cardElevationDp: Int = 6, // 0..16
    val borderWidthDp: Float = 1.0f, // 0f..2.5f
    val componentScale: Float = 1.0f, // 0.85f..1.20f
    val iconStyle: String = "filled", // "filled" | "outlined"
    val badgeStyle: String = "pill", // "pill" | "square" | "minimal"
    val inputStyle: String = "outlined", // "outlined" | "filled_glass"
    val progressStyle: String = "bar", // "bar" | "thin_glow"

    // 5. Animations & Interactions
    val animationSpeed: Float = 1.0f, // 0.25f..2.0f (higher = faster)
    val pageTransition: String = "fade", // "fade" | "slide" | "scale" | "none"
    val pressScaleEffect: Boolean = true,
    val motionIntensity: Float = 0.85f, // 0f..1f
    val reducedMotion: Boolean = false,

    // 6. Accessibility & Notifications
    val highContrastMode: Boolean = false,
    val largeTouchTargets: Boolean = false,
    val hapticFeedback: Boolean = true,
    val showStatusBanners: Boolean = true
) {
    fun normalized(): VaultCustomizationConfig {
        val defaultNav = listOf("timeline", "backup", "settings")
        val validNav = navOrder.filter { it in defaultNav }.distinct()
        val finalNav = validNav + defaultNav.filterNot { it in validNav }

        val defaultBackup = listOf("sync_engine", "storages", "free_up", "queue", "logs")
        val validBackup = backupWidgetOrder.filter { it in defaultBackup }.distinct()
        val finalBackup = validBackup + defaultBackup.filterNot { it in validBackup }

        val defaultSettings = listOf("studio", "pairing", "crypto", "pc", "hf", "policies", "ota")
        val validSettings = settingsSectionOrder.filter { it in defaultSettings }.distinct()
        val finalSettings = validSettings + defaultSettings.filterNot { it in validSettings }

        val mode = appearanceMode.lowercase().takeIf { it in setOf("system", "light", "dark", "amoled") } ?: "dark"
        val isLight = mode == "light"

        // Upgrade legacy v1/v2 cyan/blue/purple values cleanly into pure black-and-white monochrome
        val isLegacyColorful = schemaVersion < CURRENT_SCHEMA_VERSION
        val rawPrimary = if (isLegacyColorful) (if (isLight) "#090909" else "#FFFFFF") else primaryHex
        val rawSecondary = if (isLegacyColorful) (if (isLight) "#525252" else "#D4D4D4") else secondaryHex
        val rawAccent = if (isLegacyColorful) "#A1A1A1" else accentHex
        val rawBg = if (isLegacyColorful) (if (mode == "amoled") "#000000" else if (isLight) "#FAFAFA" else "#090909") else backgroundHex
        val rawSurf = if (isLegacyColorful) (if (mode == "amoled") "#070707" else if (isLight) "#FFFFFF" else "#111111") else surfaceHex

        return copy(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            appearanceMode = mode,
            primaryHex = normalizeMonochromeHex(rawPrimary, if (isLight) "#090909" else "#FFFFFF"),
            secondaryHex = normalizeMonochromeHex(rawSecondary, if (isLight) "#525252" else "#D4D4D4"),
            accentHex = normalizeMonochromeHex(rawAccent, "#A1A1A1"),
            backgroundHex = normalizeMonochromeHex(rawBg, if (mode == "amoled") "#000000" else if (isLight) "#FAFAFA" else "#090909"),
            surfaceHex = normalizeMonochromeHex(rawSurf, if (mode == "amoled") "#070707" else if (isLight) "#FFFFFF" else "#111111"),
            textPrimaryHex = normalizeAutoOrMonochromeHex(textPrimaryHex),
            textSecondaryHex = normalizeAutoOrMonochromeHex(textSecondaryHex),
            borderHex = normalizeAutoOrMonochromeHex(borderHex),
            gradientAngleDeg = gradientAngleDeg.coerceIn(0, 360),
            glassIntensity = glassIntensity.coerceIn(0f, 1f),
            surfaceOpacity = surfaceOpacity.coerceIn(0.35f, 1f),
            blurIntensity = blurIntensity.coerceIn(0f, 1f),
            navPosition = navPosition.lowercase().takeIf { it in setOf("bottom", "top", "left_rail", "floating_pill") } ?: "bottom",
            navOrder = finalNav,
            headerStyle = headerStyle.lowercase().takeIf { it in setOf("standard", "compact", "minimal", "hidden") } ?: "standard",
            timelineLayoutMode = timelineLayoutMode.lowercase().takeIf { it in setOf("grid", "list") } ?: "grid",
            timelineGridColumns = timelineGridColumns.coerceIn(2, 5),
            timelineItemSpacingDp = timelineItemSpacingDp.coerceIn(2, 16),
            screenPaddingDp = screenPaddingDp.coerceIn(6, 28),
            contentDensity = contentDensity.lowercase().takeIf { it in setOf("compact", "comfortable", "spacious") } ?: "comfortable",
            backupWidgetOrder = finalBackup,
            settingsSectionOrder = finalSettings,
            fontFamily = fontFamily.lowercase().takeIf {
                it in setOf("space_grotesk", "inter", "jetbrains_mono", "system", "serif")
            } ?: "space_grotesk",
            fontScale = fontScale.coerceIn(0.80f, 1.35f),
            fontWeightShift = fontWeightShift.coerceIn(-100, 200),
            lineHeightScale = lineHeightScale.coerceIn(0.85f, 1.40f),
            letterSpacingSp = letterSpacingSp.coerceIn(-0.5f, 2.5f),
            buttonFontWeight = buttonFontWeight.lowercase().takeIf { it in setOf("normal", "semibold", "bold") } ?: "semibold",
            cornerRadiusDp = cornerRadiusDp.coerceIn(4, 28),
            buttonRadiusDp = buttonRadiusDp.coerceIn(4, 28),
            buttonHeightDp = buttonHeightDp.coerceIn(40, 60),
            cardElevationDp = cardElevationDp.coerceIn(0, 16),
            borderWidthDp = borderWidthDp.coerceIn(0f, 2.5f),
            componentScale = componentScale.coerceIn(0.85f, 1.20f),
            iconStyle = iconStyle.lowercase().takeIf { it in setOf("filled", "outlined") } ?: "filled",
            badgeStyle = badgeStyle.lowercase().takeIf { it in setOf("pill", "square", "minimal") } ?: "pill",
            inputStyle = inputStyle.lowercase().takeIf { it in setOf("outlined", "filled_glass") } ?: "outlined",
            progressStyle = progressStyle.lowercase().takeIf { it in setOf("bar", "thin_glow") } ?: "bar",
            animationSpeed = animationSpeed.coerceIn(0.25f, 2.0f),
            pageTransition = pageTransition.lowercase().takeIf { it in setOf("fade", "slide", "scale", "none") } ?: "fade",
            motionIntensity = motionIntensity.coerceIn(0f, 1f)
        )
    }

    fun toLegacyThemeConfig(): VaultThemeConfig = VaultThemeConfig(
        primaryHex = primaryHex,
        secondaryHex = secondaryHex,
        surfaceTintHex = backgroundHex,
        glassIntensity = glassIntensity,
        cornerRadiusDp = cornerRadiusDp,
        blurIntensity = blurIntensity,
        darkMode = if (appearanceMode == "amoled") "dark" else appearanceMode
    )

    companion object {
        const val CURRENT_SCHEMA_VERSION = 3

        /**
         * Ensures a hex color belongs strictly to the pure Black & White / Monochrome Silver palette.
         * Neutral grays (channel spread <= 12) are snapped to balanced R==G==B grayscale; chromatic
         * colors (cyan, blue, purple, etc.) fall back to the crisp monochrome default.
         */
        fun normalizeMonochromeHex(raw: String?, fallback: String): String {
            val cleaned = raw?.trim()?.removePrefix("#")?.uppercase().orEmpty()
            if (cleaned.length != 6 || !cleaned.all { it in '0'..'9' || it in 'A'..'F' }) {
                return fallback
            }
            val r = cleaned.substring(0, 2).toInt(16)
            val g = cleaned.substring(2, 4).toInt(16)
            val b = cleaned.substring(4, 6).toInt(16)
            val spread = maxOf(r, g, b) - minOf(r, g, b)
            if (spread > 16) return fallback
            val lum = (0.299 * r + 0.587 * g + 0.114 * b).roundToInt().coerceIn(0, 255)
            val hx = lum.toString(16).padStart(2, '0').uppercase()
            return "#$hx$hx$hx"
        }

        fun normalizeAutoOrMonochromeHex(raw: String?): String {
            val cleaned = raw?.trim().orEmpty()
            if (cleaned.isEmpty() || cleaned.equals("auto", ignoreCase = true)) return "auto"
            val mono = normalizeMonochromeHex(cleaned, "")
            return mono.ifEmpty { "auto" }
        }

        fun normalizeAutoOrHex(raw: String?): String = normalizeAutoOrMonochromeHex(raw)

        fun fromLegacyThemeConfig(legacy: VaultThemeConfig): VaultCustomizationConfig {
            val clean = legacy.normalized()
            return VaultCustomizationConfig(
                appearanceMode = clean.darkMode,
                primaryHex = clean.primaryHex,
                secondaryHex = clean.secondaryHex,
                backgroundHex = clean.surfaceTintHex,
                glassIntensity = clean.glassIntensity,
                cornerRadiusDp = clean.cornerRadiusDp,
                blurIntensity = clean.blurIntensity
            ).normalized()
        }

        fun builtInPresets(): List<SavedCustomizationProfile> = listOf(
            SavedCustomizationProfile(
                id = "preset_obsidian_glass",
                name = "Obsidian Monochrome",
                updatedAt = 1L,
                isBuiltIn = true,
                config = VaultCustomizationConfig()
            ),
            SavedCustomizationProfile(
                id = "preset_amoled_stealth",
                name = "AMOLED Pure Black",
                updatedAt = 1L,
                isBuiltIn = true,
                config = VaultCustomizationConfig(
                    appearanceMode = "amoled",
                    primaryHex = "#FFFFFF",
                    secondaryHex = "#D4D4D4",
                    accentHex = "#A1A1A1",
                    backgroundHex = "#000000",
                    surfaceHex = "#070707",
                    glassIntensity = 0.35f,
                    surfaceOpacity = 0.92f,
                    blurIntensity = 0.30f,
                    cornerRadiusDp = 16,
                    contentDensity = "compact",
                    navPosition = "bottom"
                )
            ),
            SavedCustomizationProfile(
                id = "preset_paper_white",
                name = "Studio Paper White",
                updatedAt = 1L,
                isBuiltIn = true,
                config = VaultCustomizationConfig(
                    appearanceMode = "light",
                    primaryHex = "#090909",
                    secondaryHex = "#525252",
                    accentHex = "#717171",
                    backgroundHex = "#FAFAFA",
                    surfaceHex = "#FFFFFF",
                    glassIntensity = 0.60f,
                    surfaceOpacity = 0.88f,
                    blurIntensity = 0.75f,
                    cornerRadiusDp = 22,
                    buttonRadiusDp = 18,
                    navPosition = "floating_pill",
                    fontFamily = "inter"
                )
            ),
            SavedCustomizationProfile(
                id = "preset_chrome_graphite",
                name = "Chrome Graphite Dock",
                updatedAt = 1L,
                isBuiltIn = true,
                config = VaultCustomizationConfig(
                    appearanceMode = "dark",
                    primaryHex = "#E4E4E4",
                    secondaryHex = "#A1A1A1",
                    accentHex = "#FFFFFF",
                    backgroundHex = "#090909",
                    surfaceHex = "#141414",
                    glassIntensity = 0.82f,
                    surfaceOpacity = 0.68f,
                    blurIntensity = 0.88f,
                    cornerRadiusDp = 24,
                    buttonRadiusDp = 22,
                    navPosition = "floating_pill",
                    fontFamily = "jetbrains_mono",
                    pageTransition = "scale",
                    animationSpeed = 0.9f
                )
            ),
            SavedCustomizationProfile(
                id = "preset_accessible_pro",
                name = "High-Contrast B&W",
                updatedAt = 1L,
                isBuiltIn = true,
                config = VaultCustomizationConfig(
                    appearanceMode = "amoled",
                    primaryHex = "#FFFFFF",
                    secondaryHex = "#E4E4E4",
                    backgroundHex = "#000000",
                    surfaceHex = "#0D0D0D",
                    glassIntensity = 0.25f,
                    surfaceOpacity = 0.96f,
                    borderWidthDp = 1.8f,
                    fontFamily = "inter",
                    fontScale = 1.15f,
                    lineHeightScale = 1.18f,
                    highContrastMode = true,
                    largeTouchTargets = true,
                    reducedMotion = true,
                    pageTransition = "none"
                )
            )
        )
    }
}

@JsonClass(generateAdapter = true)
data class SavedCustomizationProfile(
    val id: String,
    val name: String,
    val updatedAt: Long,
    val isBuiltIn: Boolean = false,
    val config: VaultCustomizationConfig
)

@JsonClass(generateAdapter = true)
data class CustomizationBundleExport(
    val schemaVersion: Int = VaultCustomizationConfig.CURRENT_SCHEMA_VERSION,
    val exportedAt: Long = System.currentTimeMillis(),
    val activeProfileId: String = "default",
    val activeConfig: VaultCustomizationConfig,
    val savedProfiles: List<SavedCustomizationProfile> = emptyList()
)