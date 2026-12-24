package com.example.storage

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.crypto.KdfAlgorithm
import com.example.crypto.KdfParams
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

@JsonClass(generateAdapter = true)
data class VaultPairingPayload(
    val pcUrl: String? = null,
    val pcToken: String? = null,
    val saltHex: String? = null,
    val kdf: String? = null,
    val pbkdf2Iterations: Int? = null,
    val argon2MemoryKiB: Int? = null,
    val argon2Iterations: Int? = null,
    val argon2Parallelism: Int? = null,
    val hfEndpoint: String? = null,
    val hfBucket: String? = null,
    val hfPrefix: String? = null,
    val hfRegion: String? = null,
    val hfAccessKey: String? = null,
    val hfSecretKey: String? = null,
    val githubOwner: String? = null,
    val githubRepo: String? = null,
    val githubBranch: String? = null,
    val githubManifestPath: String? = null,
    val githubPat: String? = null,
    val otaUrl: String? = null,
    val otaAccessKey: String? = null,
    val aiEnabled: Boolean? = null,
    val aiApiBaseUrl: String? = null,
    val aiApiKey: String? = null,
    val aiModel: String? = null,
    val edgeUrl: String? = null,
    val edgeToken: String? = null,
    val renderBackupUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class VaultThemeConfig(
    val primaryHex: String = DEFAULT_PRIMARY_HEX,
    val secondaryHex: String = DEFAULT_SECONDARY_HEX,
    val surfaceTintHex: String = DEFAULT_SURFACE_TINT_HEX,
    val glassIntensity: Float = 0.78f,
    val cornerRadiusDp: Int = 20,
    val blurIntensity: Float = 0.85f,
    val darkMode: String = "dark"
) {
    fun normalized(): VaultThemeConfig = copy(
        primaryHex = normalizeHex(primaryHex, DEFAULT_PRIMARY_HEX),
        secondaryHex = normalizeHex(secondaryHex, DEFAULT_SECONDARY_HEX),
        surfaceTintHex = normalizeHex(surfaceTintHex, DEFAULT_SURFACE_TINT_HEX),
        glassIntensity = glassIntensity.coerceIn(0f, 1f),
        cornerRadiusDp = cornerRadiusDp.coerceIn(10, 28),
        blurIntensity = blurIntensity.coerceIn(0f, 1f),
        darkMode = when (darkMode.lowercase()) {
            "light", "system", "dark" -> darkMode.lowercase()
            else -> "dark"
        }
    )

    companion object {
        const val DEFAULT_PRIMARY_HEX = "#FFFFFF"
        const val DEFAULT_SECONDARY_HEX = "#D4D4D4"
        const val DEFAULT_SURFACE_TINT_HEX = "#090909"

        fun normalizeHex(raw: String?, fallback: String): String {
            return VaultCustomizationConfig.normalizeMonochromeHex(raw, fallback)
        }
    }
}

data class VaultSettingsSnapshot(
    val kdfParams: KdfParams,
    val isVaultInitialized: Boolean,
    val biometricEnabled: Boolean,
    val hasWrappedBiometricKey: Boolean,
    val pcServerUrl: String,
    val pcAuthToken: String,
    val pcOfflineThresholdMinutes: Int,
    val lastPcReachableAt: Long,
    val lastPcFailedAt: Long,
    val hfEndpoint: String,
    val hfBucket: String,
    val hfPrefix: String,
    val hfRegion: String,
    val hfAccessKey: String,
    val hfSecretKey: String,
    val instantCloudBackup: Boolean,
    val githubOwner: String,
    val githubRepo: String,
    val githubBranch: String,
    val githubManifestPath: String,
    val githubPat: String,
    val lastLedgerSyncAt: Long,
    val wifiOnly: Boolean,
    val requireCharging: Boolean,
    val autoSyncEnabled: Boolean,
    val watchedFolderUri: String,
    val useExternalAppStorage: Boolean,
    val otaServerUrl: String,
    val otaAccessKey: String,
    val autoCheckUpdates: Boolean,
    val aiEnabled: Boolean = true,
    val aiApiBaseUrl: String = EncryptedVaultPreferences.DEFAULT_AI_BASE_URL,
    val aiApiKey: String = "",
    val aiModel: String = EncryptedVaultPreferences.DEFAULT_AI_MODEL,
    val themeConfig: VaultThemeConfig = VaultThemeConfig(),
    val edgeServerUrl: String = EncryptedVaultPreferences.DEFAULT_EDGE_URL,
    val edgeAuthToken: String = "",
    val renderBackupUrl: String = ""
) {
    val isPcConfigured: Boolean get() = pcServerUrl.isNotBlank()
    val isEdgeConfigured: Boolean get() = edgeServerUrl.isNotBlank() && edgeAuthToken.isNotBlank()
    val isRenderConfigured: Boolean get() = renderBackupUrl.isNotBlank()
    val isHfConfigured: Boolean get() = hfBucket.isNotBlank() && hfAccessKey.isNotBlank() && hfSecretKey.isNotBlank()
    val isGithubConfigured: Boolean get() = githubOwner.isNotBlank() && githubRepo.isNotBlank() && githubPat.isNotBlank()
    val isOtaConfigured: Boolean get() = otaServerUrl.isNotBlank()
    val isAiConfigured: Boolean get() = aiEnabled && aiApiKey.isNotBlank() && aiApiBaseUrl.isNotBlank()
}

class EncryptedVaultPreferences(context: Context) {

    private val prefs: SharedPreferences = createEncryptedPrefs(context)
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val pairingAdapter = moshi.adapter(VaultPairingPayload::class.java)
    private val themeAdapter = moshi.adapter(VaultThemeConfig::class.java)
    private val customAdapter = moshi.adapter(VaultCustomizationConfig::class.java)
    private val bundleAdapter = moshi.adapter(CustomizationBundleExport::class.java)

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "maxxendata_vault_secrets_v1",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Throwable) {
            // Fallback only if keystore recovery is needed on corrupted backup restore
            context.getSharedPreferences("maxxendata_vault_secrets_fallback", Context.MODE_PRIVATE)
        }
    }

    var keyVerifier: String
        get() = prefs.getString(KEY_VERIFIER, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_VERIFIER, value).apply()

    val isVaultInitialized: Boolean
        get() = keyVerifier.isNotBlank()

    var kdfAlgorithm: KdfAlgorithm
        get() = KdfAlgorithm.fromWireName(prefs.getString(KEY_KDF_ALGO, KdfAlgorithm.PBKDF2_SHA256.wireName))
        set(value) = prefs.edit().putString(KEY_KDF_ALGO, value.wireName).apply()

    var saltHex: String
        get() = prefs.getString(KEY_SALT_HEX, KdfParams.DEFAULT_SALT_HEX) ?: KdfParams.DEFAULT_SALT_HEX
        set(value) = prefs.edit().putString(KEY_SALT_HEX, value.trim().lowercase()).apply()

    var pbkdf2Iterations: Int
        get() = prefs.getInt(KEY_PBKDF2_ITERATIONS, 310_000)
        set(value) = prefs.edit().putInt(KEY_PBKDF2_ITERATIONS, value).apply()

    var argon2MemoryKiB: Int
        get() = prefs.getInt(KEY_ARGON2_MEMORY, 65_536)
        set(value) = prefs.edit().putInt(KEY_ARGON2_MEMORY, value).apply()

    var argon2Iterations: Int
        get() = prefs.getInt(KEY_ARGON2_ITERATIONS, 3)
        set(value) = prefs.edit().putInt(KEY_ARGON2_ITERATIONS, value).apply()

    var argon2Parallelism: Int
        get() = prefs.getInt(KEY_ARGON2_PARALLELISM, 1)
        set(value) = prefs.edit().putInt(KEY_ARGON2_PARALLELISM, value).apply()

    fun getKdfParams(): KdfParams = KdfParams(
        algorithm = kdfAlgorithm,
        saltHex = saltHex,
        pbkdf2Iterations = pbkdf2Iterations,
        argon2MemoryKiB = argon2MemoryKiB,
        argon2Iterations = argon2Iterations,
        argon2Parallelism = argon2Parallelism
    )

    var biometricEnabled: Boolean
        get() = prefs.getBoolean(KEY_BIOMETRIC_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, value).apply()

    fun saveWrappedBiometricKey(encryptedKey: ByteArray, iv: ByteArray) {
        prefs.edit()
            .putString(KEY_WRAPPED_MASTER_KEY, Base64.encodeToString(encryptedKey, Base64.NO_WRAP))
            .putString(KEY_WRAPPED_MASTER_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .apply()
    }

    fun getWrappedBiometricKey(): Pair<ByteArray, ByteArray>? {
        val enc = prefs.getString(KEY_WRAPPED_MASTER_KEY, null) ?: return null
        val iv = prefs.getString(KEY_WRAPPED_MASTER_IV, null) ?: return null
        return Base64.decode(enc, Base64.NO_WRAP) to Base64.decode(iv, Base64.NO_WRAP)
    }

    fun clearWrappedBiometricKey() {
        prefs.edit()
            .remove(KEY_WRAPPED_MASTER_KEY)
            .remove(KEY_WRAPPED_MASTER_IV)
            .apply()
    }

    var pcServerUrl: String
        get() = prefs.getString(KEY_PC_URL, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_PC_URL, value.trim().trimEnd('/')).apply()

    var pcAuthToken: String
        get() = prefs.getString(KEY_PC_TOKEN, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_PC_TOKEN, value.trim()).apply()

    var edgeServerUrl: String
        get() = prefs.getString(KEY_EDGE_URL, DEFAULT_EDGE_URL).orEmpty().ifBlank { DEFAULT_EDGE_URL }
        set(value) = prefs.edit().putString(KEY_EDGE_URL, value.trim().trimEnd('/').ifBlank { DEFAULT_EDGE_URL }).apply()

    var edgeAuthToken: String
        get() = prefs.getString(KEY_EDGE_TOKEN, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_EDGE_TOKEN, value.trim()).apply()

    var renderBackupUrl: String
        get() = prefs.getString(KEY_RENDER_BACKUP_URL, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_RENDER_BACKUP_URL, value.trim().trimEnd('/')).apply()

    var pcOfflineThresholdMinutes: Int
        get() = prefs.getInt(KEY_PC_OFFLINE_THRESHOLD_MIN, 30)
        set(value) = prefs.edit().putInt(KEY_PC_OFFLINE_THRESHOLD_MIN, value).apply()

    var lastPcReachableAt: Long
        get() = prefs.getLong(KEY_LAST_PC_REACHABLE, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_PC_REACHABLE, value).apply()

    var lastPcFailedAt: Long
        get() = prefs.getLong(KEY_LAST_PC_FAILED, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_PC_FAILED, value).apply()

    var hfEndpoint: String
        get() = prefs.getString(KEY_HF_ENDPOINT, "https://s3.hf.co") ?: "https://s3.hf.co"
        set(value) = prefs.edit().putString(KEY_HF_ENDPOINT, value.trim().trimEnd('/')).apply()

    var hfBucket: String
        get() = prefs.getString(KEY_HF_BUCKET, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_HF_BUCKET, value.trim()).apply()

    var hfPrefix: String
        get() = prefs.getString(KEY_HF_PREFIX, "maxxendata").orEmpty()
        set(value) = prefs.edit().putString(KEY_HF_PREFIX, value.trim().trim('/')).apply()

    var hfRegion: String
        get() = prefs.getString(KEY_HF_REGION, "us-east-1") ?: "us-east-1"
        set(value) = prefs.edit().putString(KEY_HF_REGION, value.trim().ifEmpty { "us-east-1" }).apply()

    var hfAccessKey: String
        get() = prefs.getString(KEY_HF_ACCESS_KEY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_HF_ACCESS_KEY, value.trim()).apply()

    var hfSecretKey: String
        get() = prefs.getString(KEY_HF_SECRET_KEY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_HF_SECRET_KEY, value.trim()).apply()

    var instantCloudBackup: Boolean
        get() = prefs.getBoolean(KEY_INSTANT_CLOUD, false)
        set(value) = prefs.edit().putBoolean(KEY_INSTANT_CLOUD, value).apply()

    var githubOwner: String
        get() = prefs.getString(KEY_GH_OWNER, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_GH_OWNER, value.trim()).apply()

    var githubRepo: String
        get() = prefs.getString(KEY_GH_REPO, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_GH_REPO, value.trim()).apply()

    var githubBranch: String
        get() = prefs.getString(KEY_GH_BRANCH, "main") ?: "main"
        set(value) = prefs.edit().putString(KEY_GH_BRANCH, value.trim().ifEmpty { "main" }).apply()

    var githubManifestPath: String
        get() = prefs.getString(KEY_GH_MANIFEST_PATH, "manifest.enc") ?: "manifest.enc"
        set(value) = prefs.edit().putString(KEY_GH_MANIFEST_PATH, value.trim().ifEmpty { "manifest.enc" }).apply()

    var githubPat: String
        get() = prefs.getString(KEY_GH_PAT, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_GH_PAT, value.trim()).apply()

    var lastLedgerSyncAt: Long
        get() = prefs.getLong(KEY_LAST_LEDGER_SYNC, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_LEDGER_SYNC, value).apply()

    var wifiOnly: Boolean
        get() = prefs.getBoolean(KEY_WIFI_ONLY, true)
        set(value) = prefs.edit().putBoolean(KEY_WIFI_ONLY, value).apply()

    var requireCharging: Boolean
        get() = prefs.getBoolean(KEY_REQUIRE_CHARGING, false)
        set(value) = prefs.edit().putBoolean(KEY_REQUIRE_CHARGING, value).apply()

    var autoSyncEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_SYNC, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_SYNC, value).apply()

    var watchedFolderUri: String
        get() = prefs.getString(KEY_WATCHED_FOLDER_URI, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_WATCHED_FOLDER_URI, value).apply()

    var useExternalAppStorage: Boolean
        get() = prefs.getBoolean(KEY_USE_EXT_STORAGE, false)
        set(value) = prefs.edit().putBoolean(KEY_USE_EXT_STORAGE, value).apply()

    var otaServerUrl: String
        get() = prefs.getString(KEY_OTA_URL, DEFAULT_OTA_URL).orEmpty()
        set(value) = prefs.edit().putString(KEY_OTA_URL, value.trim().trimEnd('/')).apply()

    var otaAccessKey: String
        get() = prefs.getString(KEY_OTA_ACCESS_KEY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_OTA_ACCESS_KEY, value.trim()).apply()

    var autoCheckUpdates: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, value).apply()

    var aiEnabled: Boolean
        get() = prefs.getBoolean(KEY_AI_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_AI_ENABLED, value).apply()

    var aiApiBaseUrl: String
        get() = prefs.getString(KEY_AI_BASE_URL, DEFAULT_AI_BASE_URL).orEmpty().ifBlank { DEFAULT_AI_BASE_URL }
        set(value) = prefs.edit().putString(KEY_AI_BASE_URL, value.trim().trimEnd('/').ifBlank { DEFAULT_AI_BASE_URL }).apply()

    var aiApiKey: String
        get() = prefs.getString(KEY_AI_API_KEY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_AI_API_KEY, value.trim()).apply()

    var aiModel: String
        get() = prefs.getString(KEY_AI_MODEL, DEFAULT_AI_MODEL).orEmpty().ifBlank { DEFAULT_AI_MODEL }
        set(value) = prefs.edit().putString(KEY_AI_MODEL, value.trim().ifBlank { DEFAULT_AI_MODEL }).apply()

    fun getThemeConfig(): VaultThemeConfig {
        val raw = prefs.getString(KEY_THEME_JSON, null)
        if (!raw.isNullOrBlank()) {
            runCatching { themeAdapter.fromJson(raw)?.normalized() }
                .getOrNull()
                ?.let { return it }
        }
        return VaultThemeConfig()
    }

    fun saveThemeConfig(config: VaultThemeConfig): VaultThemeConfig {
        val clean = config.normalized()
        prefs.edit().putString(KEY_THEME_JSON, themeAdapter.toJson(clean)).apply()
        return clean
    }

    fun parseThemeJson(rawJson: String): VaultThemeConfig? =
        runCatching { themeAdapter.fromJson(rawJson)?.normalized() }.getOrNull()

    fun serializeThemeJson(config: VaultThemeConfig): String =
        themeAdapter.toJson(config.normalized())

    fun getCustomizationConfig(): VaultCustomizationConfig {
        val raw = prefs.getString(KEY_CUSTOMIZATION_JSON, null)
        if (!raw.isNullOrBlank()) {
            runCatching { customAdapter.fromJson(raw) }
                .getOrNull()
                ?.let { loaded ->
                    val normalized = loaded.normalized()
                    if (loaded.schemaVersion < VaultCustomizationConfig.CURRENT_SCHEMA_VERSION) {
                        saveCustomizationConfig(normalized)
                    }
                    return normalized
                }
        }
        // Seamless migration from v1.0.7 VaultThemeConfig
        val legacyRaw = prefs.getString(KEY_THEME_JSON, null)
        if (!legacyRaw.isNullOrBlank()) {
            runCatching { themeAdapter.fromJson(legacyRaw)?.normalized() }
                .getOrNull()
                ?.let { legacy ->
                    val migrated = VaultCustomizationConfig.fromLegacyThemeConfig(legacy)
                    saveCustomizationConfig(migrated)
                    return migrated
                }
        }
        return VaultCustomizationConfig()
    }

    fun saveCustomizationConfig(config: VaultCustomizationConfig): VaultCustomizationConfig {
        val clean = config.copy(
            updatedAt = if (config.updatedAt > 0L) config.updatedAt else System.currentTimeMillis()
        ).normalized()
        prefs.edit()
            .putString(KEY_CUSTOMIZATION_JSON, customAdapter.toJson(clean))
            .putString(KEY_THEME_JSON, themeAdapter.toJson(clean.toLegacyThemeConfig()))
            .apply()
        return clean
    }

    fun parseCustomizationJson(rawJson: String): VaultCustomizationConfig? {
        runCatching { bundleAdapter.fromJson(rawJson) }
            .getOrNull()
            ?.let { bundle ->
                if (bundle.savedProfiles.isNotEmpty()) {
                    saveUserProfiles(bundle.savedProfiles)
                }
                return bundle.activeConfig.normalized()
            }
        return runCatching { customAdapter.fromJson(rawJson)?.normalized() }.getOrNull()
    }

    fun serializeCustomizationJson(config: VaultCustomizationConfig): String =
        customAdapter.toJson(config.normalized())

    fun getUserProfiles(): List<SavedCustomizationProfile> {
        val raw = prefs.getString(KEY_CUSTOM_PROFILES_JSON, null)
        if (!raw.isNullOrBlank()) {
            runCatching { bundleAdapter.fromJson(raw) }
                .getOrNull()
                ?.let { return it.savedProfiles }
        }
        return emptyList()
    }

    fun saveUserProfiles(profiles: List<SavedCustomizationProfile>) {
        val sanitized = profiles
            .filter { !it.isBuiltIn && it.name.isNotBlank() }
            .distinctBy { it.id }
            .map { it.copy(config = it.config.normalized()) }
        val wrapper = CustomizationBundleExport(
            activeConfig = getCustomizationConfig(),
            savedProfiles = sanitized
        )
        prefs.edit().putString(KEY_CUSTOM_PROFILES_JSON, bundleAdapter.toJson(wrapper)).apply()
    }

    fun exportFullBundleJson(): String {
        val wrapper = CustomizationBundleExport(
            exportedAt = System.currentTimeMillis(),
            activeProfileId = prefs.getString(KEY_ACTIVE_PROFILE_ID, "custom") ?: "custom",
            activeConfig = getCustomizationConfig(),
            savedProfiles = getUserProfiles()
        )
        return bundleAdapter.toJson(wrapper)
    }

    var activeProfileId: String
        get() = prefs.getString(KEY_ACTIVE_PROFILE_ID, "preset_obsidian_glass") ?: "preset_obsidian_glass"
        set(value) = prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, value).apply()

    fun getPendingPcDeletions(): Set<String> =
        prefs.getStringSet(KEY_PENDING_PC_DELETIONS, emptySet())
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()

    fun addPendingPcDeletions(dedupIds: Collection<String>) {
        if (dedupIds.isEmpty()) return
        val next = (getPendingPcDeletions() + dedupIds.map { it.trim().lowercase() }.filter { it.isNotEmpty() }).toSet()
        prefs.edit().putStringSet(KEY_PENDING_PC_DELETIONS, next).apply()
    }

    fun removePendingPcDeletions(dedupIds: Collection<String>) {
        if (dedupIds.isEmpty()) return
        val removeSet = dedupIds.map { it.trim().lowercase() }.toSet()
        val next = getPendingPcDeletions().filterNot { it in removeSet }.toSet()
        prefs.edit().putStringSet(KEY_PENDING_PC_DELETIONS, next).apply()
    }

    fun getDeletedTombstones(): Set<String> =
        prefs.getStringSet(KEY_DELETED_TOMBSTONES, emptySet())
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()

    fun addDeletedTombstones(dedupIds: Collection<String>) {
        if (dedupIds.isEmpty()) return
        val merged = (getDeletedTombstones() + dedupIds.map { it.trim().lowercase() }.filter { it.isNotEmpty() }).toList()
        val capped = if (merged.size > 2000) merged.takeLast(2000).toSet() else merged.toSet()
        prefs.edit().putStringSet(KEY_DELETED_TOMBSTONES, capped).apply()
    }

    fun removeDeletedTombstone(dedupId: String) {
        val clean = dedupId.trim().lowercase()
        if (clean.isEmpty()) return
        val next = getDeletedTombstones().filterNot { it == clean }.toSet()
        prefs.edit().putStringSet(KEY_DELETED_TOMBSTONES, next).apply()
    }

    fun applyPairingJson(rawJson: String): Result<VaultPairingPayload> {
        return runCatching {
            val payload = pairingAdapter.fromJson(rawJson.trim())
                ?: throw IllegalArgumentException("Empty pairing payload")
            payload.pcUrl?.let { if (it.isNotBlank()) pcServerUrl = it }
            payload.pcToken?.let { if (it.isNotBlank()) pcAuthToken = it }
            payload.saltHex?.let { if (it.isNotBlank()) saltHex = it }
            payload.kdf?.let { kdfAlgorithm = KdfAlgorithm.fromWireName(it) }
            payload.pbkdf2Iterations?.let { pbkdf2Iterations = it }
            payload.argon2MemoryKiB?.let { argon2MemoryKiB = it }
            payload.argon2Iterations?.let { argon2Iterations = it }
            payload.argon2Parallelism?.let { argon2Parallelism = it }
            payload.hfEndpoint?.let { if (it.isNotBlank()) hfEndpoint = it }
            payload.hfBucket?.let { if (it.isNotBlank()) hfBucket = it }
            payload.hfPrefix?.let { if (it.isNotBlank()) hfPrefix = it }
            payload.hfRegion?.let { if (it.isNotBlank()) hfRegion = it }
            payload.hfAccessKey?.let { if (it.isNotBlank()) hfAccessKey = it }
            payload.hfSecretKey?.let { if (it.isNotBlank()) hfSecretKey = it }
            payload.githubOwner?.let { if (it.isNotBlank()) githubOwner = it }
            payload.githubRepo?.let { if (it.isNotBlank()) githubRepo = it }
            payload.githubBranch?.let { if (it.isNotBlank()) githubBranch = it }
            payload.githubManifestPath?.let { if (it.isNotBlank()) githubManifestPath = it }
            payload.githubPat?.let { if (it.isNotBlank()) githubPat = it }
            payload.otaUrl?.let { if (it.isNotBlank()) otaServerUrl = it }
            payload.otaAccessKey?.let { if (it.isNotBlank()) otaAccessKey = it }
            payload.aiEnabled?.let { aiEnabled = it }
            payload.aiApiBaseUrl?.let { if (it.isNotBlank()) aiApiBaseUrl = it }
            payload.aiApiKey?.let { if (it.isNotBlank()) aiApiKey = it }
            payload.aiModel?.let { if (it.isNotBlank()) aiModel = it }
            payload.edgeUrl?.let { if (it.isNotBlank()) edgeServerUrl = it }
            payload.edgeToken?.let { if (it.isNotBlank()) edgeAuthToken = it }
            payload.renderBackupUrl?.let { if (it.isNotBlank()) renderBackupUrl = it }
            payload
        }
    }

    fun snapshot(): VaultSettingsSnapshot = VaultSettingsSnapshot(
        kdfParams = getKdfParams(),
        isVaultInitialized = isVaultInitialized,
        biometricEnabled = biometricEnabled,
        hasWrappedBiometricKey = getWrappedBiometricKey() != null,
        pcServerUrl = pcServerUrl,
        pcAuthToken = pcAuthToken,
        pcOfflineThresholdMinutes = pcOfflineThresholdMinutes,
        lastPcReachableAt = lastPcReachableAt,
        lastPcFailedAt = lastPcFailedAt,
        hfEndpoint = hfEndpoint,
        hfBucket = hfBucket,
        hfPrefix = hfPrefix,
        hfRegion = hfRegion,
        hfAccessKey = hfAccessKey,
        hfSecretKey = hfSecretKey,
        instantCloudBackup = instantCloudBackup,
        githubOwner = githubOwner,
        githubRepo = githubRepo,
        githubBranch = githubBranch,
        githubManifestPath = githubManifestPath,
        githubPat = githubPat,
        lastLedgerSyncAt = lastLedgerSyncAt,
        wifiOnly = wifiOnly,
        requireCharging = requireCharging,
        autoSyncEnabled = autoSyncEnabled,
        watchedFolderUri = watchedFolderUri,
        useExternalAppStorage = useExternalAppStorage,
        otaServerUrl = otaServerUrl,
        otaAccessKey = otaAccessKey,
        autoCheckUpdates = autoCheckUpdates,
        aiEnabled = aiEnabled,
        aiApiBaseUrl = aiApiBaseUrl,
        aiApiKey = aiApiKey,
        aiModel = aiModel,
        themeConfig = getThemeConfig(),
        edgeServerUrl = edgeServerUrl,
        edgeAuthToken = edgeAuthToken,
        renderBackupUrl = renderBackupUrl
    )

    companion object {
        private const val KEY_VERIFIER = "key_verifier"
        private const val KEY_KDF_ALGO = "kdf_algo"
        private const val KEY_SALT_HEX = "salt_hex"
        private const val KEY_PBKDF2_ITERATIONS = "pbkdf2_iterations"
        private const val KEY_ARGON2_MEMORY = "argon2_memory"
        private const val KEY_ARGON2_ITERATIONS = "argon2_iterations"
        private const val KEY_ARGON2_PARALLELISM = "argon2_parallelism"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
        private const val KEY_WRAPPED_MASTER_KEY = "wrapped_master_key"
        private const val KEY_WRAPPED_MASTER_IV = "wrapped_master_iv"
        private const val KEY_PC_URL = "pc_url"
        private const val KEY_PC_TOKEN = "pc_token"
        private const val KEY_EDGE_URL = "edge_url_v1"
        private const val KEY_EDGE_TOKEN = "edge_token_v1"
        private const val KEY_RENDER_BACKUP_URL = "render_backup_url_v1"
        const val DEFAULT_EDGE_URL = "https://maxxendata-edge.maxxen-brain.workers.dev"
        private const val KEY_PC_OFFLINE_THRESHOLD_MIN = "pc_offline_threshold_min"
        private const val KEY_LAST_PC_REACHABLE = "last_pc_reachable"
        private const val KEY_LAST_PC_FAILED = "last_pc_failed"
        private const val KEY_HF_ENDPOINT = "hf_endpoint"
        private const val KEY_HF_BUCKET = "hf_bucket"
        private const val KEY_HF_PREFIX = "hf_prefix"
        private const val KEY_HF_REGION = "hf_region"
        private const val KEY_HF_ACCESS_KEY = "hf_access_key"
        private const val KEY_HF_SECRET_KEY = "hf_secret_key"
        private const val KEY_INSTANT_CLOUD = "instant_cloud"
        private const val KEY_GH_OWNER = "gh_owner"
        private const val KEY_GH_REPO = "gh_repo"
        private const val KEY_GH_BRANCH = "gh_branch"
        private const val KEY_GH_MANIFEST_PATH = "gh_manifest_path"
        private const val KEY_GH_PAT = "gh_pat"
        private const val KEY_LAST_LEDGER_SYNC = "last_ledger_sync"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_REQUIRE_CHARGING = "require_charging"
        private const val KEY_AUTO_SYNC = "auto_sync"
        private const val KEY_WATCHED_FOLDER_URI = "watched_folder_uri"
        private const val KEY_USE_EXT_STORAGE = "use_ext_storage"
        private const val KEY_OTA_URL = "ota_url"
        private const val DEFAULT_OTA_URL = "https://maxxendata-ota.vercel.app"
        private const val KEY_OTA_ACCESS_KEY = "ota_access_key"
        private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
        private const val KEY_THEME_JSON = "vault_theme_glass_v1"
        private const val KEY_CUSTOMIZATION_JSON = "vault_customization_v2"
        private const val KEY_CUSTOM_PROFILES_JSON = "vault_custom_profiles_v2"
        private const val KEY_ACTIVE_PROFILE_ID = "vault_active_profile_id_v2"
        private const val KEY_PENDING_PC_DELETIONS = "pending_pc_deletions_v1"
        private const val KEY_DELETED_TOMBSTONES = "deleted_tombstones_v1"
        private const val KEY_AI_ENABLED = "ai_enabled_v1"
        private const val KEY_AI_BASE_URL = "ai_base_url_v1"
        private const val KEY_AI_API_KEY = "ai_api_key_v1"
        private const val KEY_AI_MODEL = "ai_model_v1"
        const val DEFAULT_AI_BASE_URL = "https://api.bluesminds.com/v1"
        const val DEFAULT_AI_MODEL = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"
    }
}
