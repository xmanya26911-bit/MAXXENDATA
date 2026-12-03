package com.example.storage

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class VaultCustomizationConfig(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val updatedAt: Long = 0L,

    // 1. Complete Theme & Color Engine
    val appearanceMode: String = "dark", // "system" | "light" | "dark" | "amoled"
    val primaryHex: String = "#00E5C3",
    val secondaryHex: String = "#38BDF8",
    val accentHex: String = "#A78BFA",
    val backgroundHex: String = "#0B1117",
    val surfaceHex: String = "#131B24",
    val textPrimaryHex: String = "auto", // "auto" or #RRGGBB
    val textSecondaryHex: String = "auto", // "auto" or #RRGGBB
    val borderHex: String = "auto", // "auto" or #RRGGBB
    val gradientEnabled: Boolean = true,
    val gradientAngleDeg: Int = 135,
    val glassIntensity: Float = 0.78f,
    val surfaceOpacity: Float = 0.68f,
    val blurIntensity: Float = 0.85f,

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

        return copy(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            appearanceMode = appearanceMode.lowercase().takeIf { it in setOf("system", "light", "dark", "amoled") } ?: "dark",
            primaryHex = VaultThemeConfig.normalizeHex(primaryHex, "#00E5C3"),
            secondaryHex = VaultThemeConfig.normalizeHex(secondaryHex, "#38BDF8"),
            accentHex = VaultThemeConfig.normalizeHex(accentHex, "#A78BFA"),
            backgroundHex = VaultThemeConfig.normalizeHex(backgroundHex, "#0B1117"),
            surfaceHex = VaultThemeConfig.normalizeHex(surfaceHex, "#131B24"),
            textPrimaryHex = normalizeAutoOrHex(textPrimaryHex),
            textSecondaryHex = normalizeAutoOrHex(textSecondaryHex),
            borderHex = normalizeAutoOrHex(borderHex),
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
        const val CURRENT_SCHEMA_VERSION = 2

        fun normalizeAutoOrHex(raw: String?): String {
            val cleaned = raw?.trim().orEmpty()
            if (cleaned.isEmpty() || cleaned.equals("auto", ignoreCase = true)) return "auto"
            val hex = cleaned.removePrefix("#").uppercase()
            return if (hex.length == 6 && hex.all { it in '0'..'9' || it in 'A'..'F' }) "#$hex" else "auto"
        }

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
                name = "Obsidian Liquid Glass",
                updatedAt = 1L,
                isBuiltIn = true,
                config = VaultCustomizationConfig()
            ),
            SavedCustomizationProfile(
                id = "preset_amoled_stealth",
                name = "AMOLED Stealth Black",
                updatedAt = 1L,
                isBuiltIn = true,
                config = VaultCustomizationConfig(
                    appearanceMode = "amoled",
                    primaryHex = "#00E5C3",
                    secondaryHex = "#22D3EE",
                    accentHex = "#A78BFA",
                    backgroundHex = "#000000",
                    surfaceHex = "#05070A",
                    glassIntensity = 0.45f,
                    surfaceOpacity = 0.88f,
                    blurIntensity = 0.40f,
                    cornerRadiusDp = 16,
                    contentDensity = "compact",
                    navPosition = "bottom"
                )
            ),
            SavedCustomizationProfile(
                id = "preset_apple_frost_light",
                name = "Apple Glacier Frost",
                updatedAt = 1L,
                isBuiltIn = true,
                config = VaultCustomizationConfig(
                    appearanceMode = "light",
                    primaryHex = "#0284C7",
                    secondaryHex = "#38BDF8",
                    accentHex = "#6366F1",
                    backgroundHex = "#EAF2FA",
                    surfaceHex = "#FFFFFF",
                    glassIntensity = 0.72f,
                    surfaceOpacity = 0.76f,
                    blurIntensity = 0.90f,
                    cornerRadiusDp = 24,
                    buttonRadiusDp = 20,
                    navPosition = "floating_pill",
                    fontFamily = "inter"
                )
            ),
            SavedCustomizationProfile(
                id = "preset_vision_nebula",
                name = "VisionOS Nebula Dock",
                updatedAt = 1L,
                isBuiltIn = true,
                config = VaultCustomizationConfig(
                    appearanceMode = "dark",
                    primaryHex = "#A855F7",
                    secondaryHex = "#F472B6",
                    accentHex = "#38BDF8",
                    backgroundHex = "#0E081A",
                    surfaceHex = "#1A112C",
                    glassIntensity = 0.90f,
                    surfaceOpacity = 0.52f,
                    blurIntensity = 0.95f,
                    cornerRadiusDp = 26,
                    buttonRadiusDp = 24,
                    navPosition = "floating_pill",
                    pageTransition = "scale",
                    animationSpeed = 0.9f
                )
            ),
            SavedCustomizationProfile(
                id = "preset_accessible_pro",
                name = "High-Contrast Comfort",
                updatedAt = 1L,
                isBuiltIn = true,
                config = VaultCustomizationConfig(
                    appearanceMode = "dark",
                    primaryHex = "#38BDF8",
                    secondaryHex = "#22C55E",
                    backgroundHex = "#080C12",
                    surfaceHex = "#141D29",
                    glassIntensity = 0.30f,
                    surfaceOpacity = 0.95f,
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