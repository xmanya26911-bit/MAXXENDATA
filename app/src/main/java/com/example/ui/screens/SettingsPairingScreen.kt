package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.crypto.KdfAlgorithm
import com.example.ui.VaultViewModel
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.LocalVaultCustomization
import com.example.ui.theme.LocalVaultGlassStyle
import com.example.ui.theme.VaultSectionTitle
import com.example.ui.theme.VaultStatusBadge
import com.example.ui.theme.densityPaddingDp
import com.example.ui.theme.formatHeadingText
import com.example.ui.theme.vaultChipColors
import com.example.ui.theme.vaultSliderColors
import com.example.ui.theme.vaultSwitchColors
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPairingScreen(
    viewModel: VaultViewModel,
    onOpenQrScanner: () -> Unit,
    onRequestBiometricEnroll: () -> Unit,
    onOpenThemeStudio: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val themeConfig by viewModel.themeConfig.collectAsStateWithLifecycle()
    val customization by viewModel.customization.collectAsStateWithLifecycle()
    val savedProfiles by viewModel.savedProfiles.collectAsStateWithLifecycle()
    val activeProfileId by viewModel.activeProfileId.collectAsStateWithLifecycle()
    val glass = LocalVaultGlassStyle.current
    val cfg = LocalVaultCustomization.current
    val screenPad = cfg.screenPaddingDp.dp
    val listGap = densityPaddingDp(cfg, 16)

    var showCustomImportDialog by remember { mutableStateOf(false) }
    var customImportText by remember { mutableStateOf("") }

    // Local editable states synced when QR pairing updates settings
    var pcUrl by remember(settings.pcServerUrl) { mutableStateOf(settings.pcServerUrl) }
    var pcToken by remember(settings.pcAuthToken) { mutableStateOf(settings.pcAuthToken) }
    var edgeUrl by remember(settings.edgeServerUrl) { mutableStateOf(settings.edgeServerUrl) }
    var edgeToken by remember(settings.edgeAuthToken) { mutableStateOf(settings.edgeAuthToken) }
    var renderBackupUrl by remember(settings.renderBackupUrl) { mutableStateOf(settings.renderBackupUrl) }
    var offlineThreshold by remember(settings.pcOfflineThresholdMinutes) {
        mutableFloatStateOf(settings.pcOfflineThresholdMinutes.toFloat())
    }

    var kdfAlgo by remember(settings.kdfParams.algorithm) { mutableStateOf(settings.kdfParams.algorithm) }
    var saltHex by remember(settings.kdfParams.saltHex) { mutableStateOf(settings.kdfParams.saltHex) }
    var pbkdf2Iter by remember(settings.kdfParams.pbkdf2Iterations) {
        mutableStateOf(settings.kdfParams.pbkdf2Iterations.toString())
    }
    var argonMem by remember(settings.kdfParams.argon2MemoryKiB) {
        mutableStateOf(settings.kdfParams.argon2MemoryKiB.toString())
    }
    var argonIter by remember(settings.kdfParams.argon2Iterations) {
        mutableStateOf(settings.kdfParams.argon2Iterations.toString())
    }

    var hfEndpoint by remember(settings.hfEndpoint) { mutableStateOf(settings.hfEndpoint) }
    var hfBucket by remember(settings.hfBucket) { mutableStateOf(settings.hfBucket) }
    var hfPrefix by remember(settings.hfPrefix) { mutableStateOf(settings.hfPrefix) }
    var hfRegion by remember(settings.hfRegion) { mutableStateOf(settings.hfRegion) }
    var hfAccessKey by remember(settings.hfAccessKey) { mutableStateOf(settings.hfAccessKey) }
    var hfSecretKey by remember(settings.hfSecretKey) { mutableStateOf(settings.hfSecretKey) }
    var instantCloud by remember(settings.instantCloudBackup) { mutableStateOf(settings.instantCloudBackup) }

    var otaUrl by remember(settings.otaServerUrl) { mutableStateOf(settings.otaServerUrl) }
    var otaKey by remember(settings.otaAccessKey) { mutableStateOf(settings.otaAccessKey) }
    var autoCheckUpdates by remember(settings.autoCheckUpdates) { mutableStateOf(settings.autoCheckUpdates) }
    val otaState by viewModel.otaState.collectAsStateWithLifecycle()

    var aiEnabled by remember(settings.aiEnabled) { mutableStateOf(settings.aiEnabled) }
    var aiBaseUrl by remember(settings.aiApiBaseUrl) { mutableStateOf(settings.aiApiBaseUrl) }
    var aiModel by remember(settings.aiModel) { mutableStateOf(settings.aiModel) }
    var aiApiKey by remember(settings.aiApiKey) { mutableStateOf(settings.aiApiKey) }

    var showPairingJsonDialog by remember { mutableStateOf(false) }
    var pairingJsonText by remember { mutableStateOf("") }

    // SAF Folder Watcher Picker (zero broad storage permissions)
    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            viewModel.setWatchedFolderUri(uri)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = screenPad,
            top = screenPad,
            end = screenPad,
            bottom = screenPad + 32.dp
        ),
        verticalArrangement = Arrangement.spacedBy(listGap)
    ) {
        if (cfg.headerStyle != "hidden") {
            item {
                Column(modifier = Modifier.widthIn(max = 720.dp)) {
                    Text(
                        text = formatHeadingText("Pairing & Settings", cfg),
                        style = if (cfg.headerStyle == "compact") MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (cfg.headerStyle != "minimal") {
                        Text(
                            text = "QR Pairing • Theme • Hybrid Sync",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Orderable & visibility-controlled Settings sections
        val orderedSections = cfg.settingsSectionOrder.filter { section ->
            section == "studio" || !cfg.hiddenWidgets.contains(section)
        }
        orderedSections.forEach { sectionKey ->
            when (sectionKey) {
                "studio" -> item(key = "section_studio") {
                    SectionCard(
                        title = formatHeadingText("Appearance & Layout", cfg),
                        icon = {
                            Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    ) {
                        val activeProfileName = savedProfiles.firstOrNull { it.id == activeProfileId }?.name ?: "Obsidian Monochrome"
                        Text(
                            text = "Customize monochrome finish, navigation position, typography, and layout profiles.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            VaultStatusBadge(text = activeProfileName, isHighlight = true)
                            VaultStatusBadge(text = customization.appearanceMode.uppercase())
                            VaultStatusBadge(text = customization.navPosition.replace('_', ' '))
                        }
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onOpenThemeStudio,
                            shape = RoundedCornerShape(glass.buttonRadius),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = glass.buttonHeight)
                                .testTag("open_theme_studio_button")
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Open Appearance Studio", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(viewModel.exportCustomizationBundleJson()))
                                },
                                shape = RoundedCornerShape(glass.buttonRadius),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = glass.buttonHeight)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Export", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { showCustomImportDialog = true },
                                shape = RoundedCornerShape(glass.buttonRadius),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = glass.buttonHeight)
                            ) {
                                Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Import", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                "pairing" -> item(key = "section_pairing") {
                    SectionCard(
                        title = formatHeadingText("Device Pairing (QR)", cfg),
                        icon = {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    ) {
                        Text(
                            text = "Scan the QR code from your Windows PC Vault app to sync PC URL, shared salt, and HF Bucket keys.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onOpenQrScanner,
                                shape = RoundedCornerShape(glass.buttonRadius),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = glass.buttonHeight)
                                    .testTag("scan_qr_button")
                            ) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Scan QR", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { showPairingJsonDialog = true },
                                shape = RoundedCornerShape(glass.buttonRadius),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = glass.buttonHeight)
                                    .testTag("paste_pairing_json_button")
                            ) {
                                Text("Paste JSON", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                "crypto" -> item(key = "section_crypto") {
                    SectionCard(
                        title = formatHeadingText("Security & Biometrics", cfg),
                        icon = {
                            Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = kdfAlgo == KdfAlgorithm.PBKDF2_SHA256,
                                onClick = { kdfAlgo = KdfAlgorithm.PBKDF2_SHA256 },
                                shape = RoundedCornerShape(glass.buttonRadius),
                                colors = vaultChipColors(),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = kdfAlgo == KdfAlgorithm.PBKDF2_SHA256,
                                    borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                                    selectedBorderColor = MaterialTheme.colorScheme.primary
                                ),
                                label = { Text("PBKDF2-SHA256", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                            FilterChip(
                                selected = kdfAlgo == KdfAlgorithm.ARGON2ID,
                                onClick = { kdfAlgo = KdfAlgorithm.ARGON2ID },
                                shape = RoundedCornerShape(glass.buttonRadius),
                                colors = vaultChipColors(),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = kdfAlgo == KdfAlgorithm.ARGON2ID,
                                    borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                                    selectedBorderColor = MaterialTheme.colorScheme.primary
                                ),
                                label = { Text("Argon2id", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = saltHex,
                            onValueChange = { saltHex = it },
                            label = { Text("Shared Salt (Hex)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            shape = RoundedCornerShape(glass.buttonRadius),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        if (kdfAlgo == KdfAlgorithm.PBKDF2_SHA256) {
                            OutlinedTextField(
                                value = pbkdf2Iter,
                                onValueChange = { pbkdf2Iter = it.filter { c -> c.isDigit() } },
                                label = { Text("PBKDF2 Iterations", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                shape = RoundedCornerShape(glass.buttonRadius),
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = argonMem,
                                    onValueChange = { argonMem = it.filter { c -> c.isDigit() } },
                                    label = { Text("Memory (KiB)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(glass.buttonRadius),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = argonIter,
                                    onValueChange = { argonIter = it.filter { c -> c.isDigit() } },
                                    label = { Text("Iterations", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(glass.buttonRadius),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                viewModel.updateKdfSettings(
                                    algorithm = kdfAlgo,
                                    saltHex = saltHex,
                                    pbkdf2Iterations = pbkdf2Iter.toIntOrNull() ?: 310_000,
                                    argon2MemoryKiB = argonMem.toIntOrNull() ?: 65_536,
                                    argon2Iterations = argonIter.toIntOrNull() ?: 3
                                )
                            },
                            shape = RoundedCornerShape(glass.buttonRadius),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = glass.buttonHeight)
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save KDF & Salt", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).padding(end = 10.dp)
                            ) {
                                Icon(Icons.Default.Fingerprint, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("Biometric Unlock", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "Unlock session key with fingerprint or face",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = settings.biometricEnabled,
                                enabled = viewModel.isBiometricHardwareReady(),
                                colors = vaultSwitchColors(),
                                onCheckedChange = { enable ->
                                    if (enable) onRequestBiometricEnroll() else viewModel.disableBiometric()
                                },
                                modifier = Modifier.testTag("biometric_toggle")
                            )
                        }
                    }
                }
                "pc" -> item(key = "section_pc") {
                    SectionCard(
                        title = formatHeadingText("Windows PC (Primary)", cfg),
                        icon = {
                            Icon(Icons.Default.Computer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        },
                        trailing = {
                            VaultStatusBadge(
                                text = if (settings.isPcConfigured) "Paired" else "Not Set",
                                isHighlight = settings.isPcConfigured
                            )
                        }
                    ) {
                        Text(
                            text = "Target folder: D:\\MAXXENDATA",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = pcUrl,
                            onValueChange = { pcUrl = it },
                            label = { Text("PC Server URL (LAN / Tailscale)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            placeholder = { Text("http://192.168.1.50:4800") },
                            singleLine = true,
                            shape = RoundedCornerShape(glass.buttonRadius),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pc_url_input")
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = pcToken,
                            onValueChange = { pcToken = it },
                            label = { Text("Pairing Token (optional)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            shape = RoundedCornerShape(glass.buttonRadius),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Offline fallback after ${offlineThreshold.roundToInt()} min",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = offlineThreshold,
                            onValueChange = { offlineThreshold = it },
                            valueRange = 5f..180f,
                            colors = vaultSliderColors()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { viewModel.updatePcConfig(pcUrl, pcToken, offlineThreshold.roundToInt()) },
                                shape = RoundedCornerShape(glass.buttonRadius),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = glass.buttonHeight)
                                    .testTag("save_pc_button")
                            ) {
                                Text("Save PC", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { viewModel.testPcConnection() },
                                shape = RoundedCornerShape(glass.buttonRadius),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = glass.buttonHeight)
                                    .testTag("test_pc_button")
                            ) {
                                Text("Test PC", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Cloudflare Edge D1 & Render Backup (Auto Fallback)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Falls back automatically: PC LAN → Edge D1 → Render Backup → HF S3.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = edgeUrl,
                            onValueChange = { edgeUrl = it },
                            label = { Text("Cloudflare Edge D1 URL", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            placeholder = { Text("https://maxxendata-edge.maxxen-brain.workers.dev") },
                            singleLine = true,
                            shape = RoundedCornerShape(glass.buttonRadius),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = edgeToken,
                            onValueChange = { edgeToken = it },
                            label = { Text("Edge Companion Token", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            shape = RoundedCornerShape(glass.buttonRadius),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = renderBackupUrl,
                            onValueChange = { renderBackupUrl = it },
                            label = { Text("Render Backup URL (optional)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            placeholder = { Text("https://maxxendata-backup.onrender.com") },
                            singleLine = true,
                            shape = RoundedCornerShape(glass.buttonRadius),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { viewModel.updateEdgeConfig(edgeUrl, edgeToken, renderBackupUrl) },
                                shape = RoundedCornerShape(glass.buttonRadius),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = glass.buttonHeight)
                            ) {
                                Text("Save Edge", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { viewModel.testEdgeConnection() },
                                shape = RoundedCornerShape(glass.buttonRadius),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = glass.buttonHeight)
                            ) {
                                Text("Test Edge", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                "hf" -> item(key = "section_hf") {
                    SectionCard(
                        title = formatHeadingText("Cloud Backup (HF S3)", cfg),
                        icon = {
                            Icon(Icons.Default.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        },
                        trailing = {
                            VaultStatusBadge(
                                text = if (settings.isHfConfigured) "Ready" else "Not Set",
                                isHighlight = settings.isHfConfigured
                            )
                        }
                    ) {
                        OutlinedTextField(
                            value = hfEndpoint,
                            onValueChange = { hfEndpoint = it },
                            label = { Text("S3 Endpoint", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            shape = RoundedCornerShape(glass.buttonRadius),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = hfBucket,
                                onValueChange = { hfBucket = it },
                                label = { Text("Bucket", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                shape = RoundedCornerShape(glass.buttonRadius),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = hfPrefix,
                                onValueChange = { hfPrefix = it },
                                label = { Text("Prefix", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                shape = RoundedCornerShape(glass.buttonRadius),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = hfAccessKey,
                            onValueChange = { hfAccessKey = it },
                            label = { Text("Access Key (HFAK…)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            shape = RoundedCornerShape(glass.buttonRadius),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = hfSecretKey,
                            onValueChange = { hfSecretKey = it },
                            label = { Text("Secret Key (Encrypted)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            shape = RoundedCornerShape(glass.buttonRadius),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        Spacer(Modifier.height(6.dp))
                        PolicySwitchRow(
                            title = "Instant Cloud Backup",
                            subtitle = "Upload to HF Bucket without waiting for PC offline threshold",
                            checked = instantCloud,
                            onCheckedChange = { instantCloud = it }
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    viewModel.updateHfConfig(
                                        hfEndpoint, hfBucket, hfPrefix, hfRegion,
                                        hfAccessKey, hfSecretKey, instantCloud
                                    )
                                },
                                shape = RoundedCornerShape(glass.buttonRadius),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = glass.buttonHeight)
                            ) {
                                Text("Save Keys", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { viewModel.testHfConnection() },
                                shape = RoundedCornerShape(glass.buttonRadius),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = glass.buttonHeight)
                            ) {
                                Text("Test Bucket", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                "policies" -> item(key = "section_policies") {
                    SectionCard(
                        title = formatHeadingText("Sync & Folder Watcher", cfg),
                        icon = {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    ) {
                        PolicySwitchRow(
                            title = "Background Auto-Sync",
                            subtitle = "Periodic 15m hybrid sync across PC & HF Bucket",
                            checked = settings.autoSyncEnabled,
                            onCheckedChange = {
                                viewModel.updateSyncPolicies(
                                    it, settings.wifiOnly, settings.requireCharging, settings.useExternalAppStorage
                                )
                            }
                        )
                        PolicySwitchRow(
                            title = "Unmetered Wi-Fi Only",
                            subtitle = "Prevent large 4K encrypted uploads on cellular data",
                            checked = settings.wifiOnly,
                            onCheckedChange = {
                                viewModel.updateSyncPolicies(
                                    settings.autoSyncEnabled, it, settings.requireCharging, settings.useExternalAppStorage
                                )
                            }
                        )
                        PolicySwitchRow(
                            title = "Require Charging",
                            subtitle = "Only run scheduled background uploads while plugged in",
                            checked = settings.requireCharging,
                            onCheckedChange = {
                                viewModel.updateSyncPolicies(
                                    settings.autoSyncEnabled, settings.wifiOnly, it, settings.useExternalAppStorage
                                )
                            }
                        )
                        PolicySwitchRow(
                            title = "External /storages",
                            subtitle = "Keep blobs/thumbs in app-scoped external storage",
                            checked = settings.useExternalAppStorage,
                            onCheckedChange = {
                                viewModel.updateSyncPolicies(
                                    settings.autoSyncEnabled, settings.wifiOnly, settings.requireCharging, it
                                )
                            }
                        )

                        Spacer(Modifier.height(8.dp))
                        VaultStatusBadge(
                            text = if (settings.watchedFolderUri.isBlank()) {
                                "Folder Watcher: Disabled"
                            } else {
                                "Watching: ${settings.watchedFolderUri.substringAfterLast('/')}"
                            },
                            isHighlight = settings.watchedFolderUri.isNotBlank()
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { folderPickerLauncher.launch(null) },
                                shape = RoundedCornerShape(glass.buttonRadius),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = glass.buttonHeight)
                            ) {
                                Text("Pick Camera Folder", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (settings.watchedFolderUri.isNotBlank()) {
                                OutlinedButton(
                                    onClick = { viewModel.setWatchedFolderUri(null) },
                                    shape = RoundedCornerShape(glass.buttonRadius),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = glass.buttonHeight)
                                ) {
                                    Text("Clear", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                "ota" -> item(key = "section_ota") {
                    Column(verticalArrangement = Arrangement.spacedBy(listGap)) {
                        SectionCard(
                            title = formatHeadingText("AI Memories (Nemotron)", cfg),
                            icon = {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            },
                            trailing = {
                                VaultStatusBadge(
                                    text = if (aiEnabled && aiApiKey.isNotBlank()) "Active" else "Off",
                                    isHighlight = aiEnabled && aiApiKey.isNotBlank()
                                )
                            }
                        ) {
                            PolicySwitchRow(
                                title = "Nemotron Omni Vision",
                                subtitle = "Analyze 384px stripped thumbnails for search & reels",
                                checked = aiEnabled,
                                onCheckedChange = { aiEnabled = it }
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = aiBaseUrl,
                                onValueChange = { aiBaseUrl = it },
                                label = { Text("API Base URL", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                shape = RoundedCornerShape(glass.buttonRadius),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = aiModel,
                                onValueChange = { aiModel = it },
                                label = { Text("Vision Model ID", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                shape = RoundedCornerShape(glass.buttonRadius),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = aiApiKey,
                                onValueChange = { aiApiKey = it },
                                label = { Text("API Key (Encrypted)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                shape = RoundedCornerShape(glass.buttonRadius),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { viewModel.updateAiConfig(aiEnabled, aiBaseUrl, aiModel, aiApiKey) },
                                    shape = RoundedCornerShape(glass.buttonRadius),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = glass.buttonHeight)
                                ) {
                                    Text("Save AI", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = {
                                        viewModel.updateAiConfig(aiEnabled, aiBaseUrl, aiModel, aiApiKey)
                                        viewModel.testAiConnection()
                                    },
                                    shape = RoundedCornerShape(glass.buttonRadius),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = glass.buttonHeight)
                                ) {
                                    Text("Test AI", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }

                        SectionCard(
                            title = formatHeadingText("App Updates (OTA)", cfg),
                            icon = {
                                Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            },
                            trailing = {
                                VaultStatusBadge(text = "v${BuildConfig.VERSION_NAME} • ${BuildConfig.VERSION_CODE}")
                            }
                        ) {
                            OutlinedTextField(
                                value = otaUrl,
                                onValueChange = { otaUrl = it },
                                label = { Text("Vercel OTA URL", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                placeholder = { Text("https://maxxendata-ota.vercel.app") },
                                singleLine = true,
                                shape = RoundedCornerShape(glass.buttonRadius),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = otaKey,
                                onValueChange = { otaKey = it },
                                label = { Text("Access Key (optional)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                shape = RoundedCornerShape(glass.buttonRadius),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(6.dp))
                            PolicySwitchRow(
                                title = "Auto-Check on Launch",
                                subtitle = "Notify when a new signed APK is published",
                                checked = autoCheckUpdates,
                                onCheckedChange = { autoCheckUpdates = it }
                            )
                            if (!otaState.error.isNullOrBlank()) {
                                Spacer(Modifier.height(6.dp))
                                VaultStatusBadge(text = otaState.error!!, isError = true)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { viewModel.updateOtaConfig(otaUrl, otaKey, autoCheckUpdates) },
                                    shape = RoundedCornerShape(glass.buttonRadius),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = glass.buttonHeight)
                                ) {
                                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Save OTA", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    enabled = !otaState.checking && !otaState.downloading,
                                    onClick = {
                                        viewModel.updateOtaConfig(otaUrl, otaKey, autoCheckUpdates)
                                        viewModel.checkForAppUpdate(silent = false)
                                    },
                                    shape = RoundedCornerShape(glass.buttonRadius),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = glass.buttonHeight)
                                ) {
                                    if (otaState.checking) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(if (otaState.checking) "Checking…" else "Check Update", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomImportDialog) {
        AlertDialog(
            onDismissRequest = { showCustomImportDialog = false },
            title = { Text("Import Customization JSON") },
            text = {
                OutlinedTextField(
                    value = customImportText,
                    onValueChange = { customImportText = it },
                    label = { Text("Customization Config / Bundle JSON") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.importCustomizationBundleJson(customImportText)
                        showCustomImportDialog = false
                    }
                ) {
                    Text("Import & Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomImportDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showPairingJsonDialog) {
        AlertDialog(
            onDismissRequest = { showPairingJsonDialog = false },
            title = { Text("Paste PC Vault Pairing JSON") },
            text = {
                OutlinedTextField(
                    value = pairingJsonText,
                    onValueChange = { pairingJsonText = it },
                    label = { Text("JSON Payload") },
                    placeholder = { Text("{\"pcUrl\":\"http://192.168.1.50:4800\",\"saltHex\":\"...\"}") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.applyPairingJson(pairingJsonText)
                        showPairingJsonDialog = false
                    }
                ) {
                    Text("Apply Pairing")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPairingJsonDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    icon: @Composable () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    LiquidGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp)
    ) {
        VaultSectionTitle(title = title, icon = icon, trailing = trailing)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun PolicySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            colors = vaultSwitchColors(),
            onCheckedChange = onCheckedChange
        )
    }
}
