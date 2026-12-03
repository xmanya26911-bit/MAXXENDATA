package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.crypto.KdfAlgorithm
import com.example.ui.VaultViewModel
import com.example.ui.theme.AzureCloud
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldShield
import com.example.ui.theme.VioletLedger
import kotlin.math.roundToInt

@Composable
fun SettingsPairingScreen(
    viewModel: VaultViewModel,
    onOpenQrScanner: () -> Unit,
    onRequestBiometricEnroll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    // Local editable states synced when QR pairing updates settings
    var pcUrl by remember(settings.pcServerUrl) { mutableStateOf(settings.pcServerUrl) }
    var pcToken by remember(settings.pcAuthToken) { mutableStateOf(settings.pcAuthToken) }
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

    var ghOwner by remember(settings.githubOwner) { mutableStateOf(settings.githubOwner) }
    var ghRepo by remember(settings.githubRepo) { mutableStateOf(settings.githubRepo) }
    var ghBranch by remember(settings.githubBranch) { mutableStateOf(settings.githubBranch) }
    var ghManifestPath by remember(settings.githubManifestPath) { mutableStateOf(settings.githubManifestPath) }
    var ghPat by remember(settings.githubPat) { mutableStateOf(settings.githubPat) }

    var otaUrl by remember(settings.otaServerUrl) { mutableStateOf(settings.otaServerUrl) }
    var otaKey by remember(settings.otaAccessKey) { mutableStateOf(settings.otaAccessKey) }
    var autoCheckUpdates by remember(settings.autoCheckUpdates) { mutableStateOf(settings.autoCheckUpdates) }
    val otaState by viewModel.otaState.collectAsStateWithLifecycle()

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
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(modifier = Modifier.widthIn(max = 720.dp)) {
                Text(
                    text = "Pairing & Settings",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "One-Tap QR Pairing • Shared Crypto Salt • Hybrid Targets",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 1. QR Code Pairing Card
        item {
            SectionCard(title = "Device Pairing (PC Vault QR)", icon = {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = ElectricCyan)
            }) {
                Text(
                    text = "Scan the pairing QR code from your Windows PC Vault app to auto-fill PC URL, shared salt, HF Bucket S3 keys, and GitHub Ledger.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onOpenQrScanner,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("scan_qr_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan QR Code")
                    }
                    OutlinedButton(
                        onClick = { showPairingJsonDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("paste_pairing_json_button")
                    ) {
                        Text("Paste JSON")
                    }
                }
            }
        }

        // 2. Shared Cryptography & Biometrics Card
        item {
            SectionCard(title = "Shared Cryptography & Biometrics", icon = {
                Icon(Icons.Default.Key, contentDescription = null, tint = ElectricCyan)
            }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = kdfAlgo == KdfAlgorithm.PBKDF2_SHA256,
                        onClick = { kdfAlgo = KdfAlgorithm.PBKDF2_SHA256 },
                        label = { Text("PBKDF2-SHA256") }
                    )
                    FilterChip(
                        selected = kdfAlgo == KdfAlgorithm.ARGON2ID,
                        onClick = { kdfAlgo = KdfAlgorithm.ARGON2ID },
                        label = { Text("Argon2id") }
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = saltHex,
                    onValueChange = { saltHex = it },
                    label = { Text("Shared Salt (Hex)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                if (kdfAlgo == KdfAlgorithm.PBKDF2_SHA256) {
                    OutlinedTextField(
                        value = pbkdf2Iter,
                        onValueChange = { pbkdf2Iter = it.filter { c -> c.isDigit() } },
                        label = { Text("PBKDF2 Iterations") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = argonMem,
                            onValueChange = { argonMem = it.filter { c -> c.isDigit() } },
                            label = { Text("Memory (KiB)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = argonIter,
                            onValueChange = { argonIter = it.filter { c -> c.isDigit() } },
                            label = { Text("Iterations") },
                            singleLine = true,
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save KDF & Salt")
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Fingerprint, contentDescription = null, tint = ElectricCyan)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Biometric Session Unlock", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Keystore-wrapped key unlocked via fingerprint/face",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = settings.biometricEnabled,
                        enabled = viewModel.isBiometricHardwareReady(),
                        onCheckedChange = { enable ->
                            if (enable) onRequestBiometricEnroll() else viewModel.disableBiometric()
                        },
                        modifier = Modifier.testTag("biometric_toggle")
                    )
                }
            }
        }

        // 3. Windows PC (D:\MAXXENDATA) Card
        item {
            SectionCard(title = "Primary: Windows PC (D:\\MAXXENDATA)", icon = {
                Icon(Icons.Default.Computer, contentDescription = null, tint = EmeraldShield)
            }) {
                OutlinedTextField(
                    value = pcUrl,
                    onValueChange = { pcUrl = it },
                    label = { Text("PC Server URL (LAN or Tailscale)") },
                    placeholder = { Text("http://192.168.1.50:4800") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pc_url_input")
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pcToken,
                    onValueChange = { pcToken = it },
                    label = { Text("Pairing Bearer Token (optional)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Offline Fallback Threshold: ${offlineThreshold.roundToInt()} min before switching to HF Bucket",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = offlineThreshold,
                    onValueChange = { offlineThreshold = it },
                    valueRange = 5f..180f
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { viewModel.updatePcConfig(pcUrl, pcToken, offlineThreshold.roundToInt()) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("save_pc_button")
                    ) {
                        Text("Save PC")
                    }
                    OutlinedButton(
                        onClick = { viewModel.testPcConnection() },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("test_pc_button")
                    ) {
                        Text("Test PC")
                    }
                }
            }
        }

        // 4. Private Hugging Face Storage Bucket (S3)
        item {
            SectionCard(title = "Fallback: Hugging Face S3 Bucket", icon = {
                Icon(Icons.Default.Cloud, contentDescription = null, tint = AzureCloud)
            }) {
                OutlinedTextField(
                    value = hfEndpoint,
                    onValueChange = { hfEndpoint = it },
                    label = { Text("S3 Endpoint") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hfBucket,
                        onValueChange = { hfBucket = it },
                        label = { Text("Private Bucket") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = hfPrefix,
                        onValueChange = { hfPrefix = it },
                        label = { Text("Prefix") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = hfAccessKey,
                    onValueChange = { hfAccessKey = it },
                    label = { Text("Access Key (HFAK...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = hfSecretKey,
                    onValueChange = { hfSecretKey = it },
                    label = { Text("Secret Key (EncryptedSharedPreferences)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Instant Cloud Backup", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Upload to HF Bucket immediately without waiting for PC offline threshold",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = instantCloud,
                        onCheckedChange = { instantCloud = it }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            viewModel.updateHfConfig(
                                hfEndpoint, hfBucket, hfPrefix, hfRegion,
                                hfAccessKey, hfSecretKey, instantCloud
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Save HF Keys")
                    }
                    OutlinedButton(
                        onClick = { viewModel.testHfConnection() },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Test Bucket")
                    }
                }
            }
        }

        // 5. GitHub Ledger (`manifest.enc`)
        item {
            SectionCard(title = "Disaster Recovery: GitHub Ledger", icon = {
                Icon(Icons.Default.Code, contentDescription = null, tint = VioletLedger)
            }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = ghOwner,
                        onValueChange = { ghOwner = it },
                        label = { Text("GitHub Owner") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = ghRepo,
                        onValueChange = { ghRepo = it },
                        label = { Text("Private Repo") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = ghBranch,
                        onValueChange = { ghBranch = it },
                        label = { Text("Branch") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = ghManifestPath,
                        onValueChange = { ghManifestPath = it },
                        label = { Text("Manifest File") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = ghPat,
                    onValueChange = { ghPat = it },
                    label = { Text("GitHub PAT (Fine-Grained Contents R/W)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            viewModel.updateGithubConfig(ghOwner, ghRepo, ghBranch, ghManifestPath, ghPat)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Save GitHub")
                    }
                    OutlinedButton(
                        onClick = { viewModel.testGithubConnection() },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Test Repo")
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { viewModel.restoreFromGithubLedger() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Restore Timeline from manifest.enc")
                }
            }
        }

        // 6. WorkManager & /storages Watcher Policies
        item {
            SectionCard(title = "WorkManager & Folder Watcher", icon = {
                Icon(Icons.Default.FolderOpen, contentDescription = null, tint = ElectricCyan)
            }) {
                PolicySwitchRow(
                    title = "Background Auto-Sync (WorkManager)",
                    subtitle = "Periodic 15m hybrid sync across PC, HF & GitHub",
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
                    title = "App-Scoped External /storages",
                    subtitle = "Store blobs/thumbs in external app-scoped /storages directory",
                    checked = settings.useExternalAppStorage,
                    onCheckedChange = {
                        viewModel.updateSyncPolicies(
                            settings.autoSyncEnabled, settings.wifiOnly, settings.requireCharging, it
                        )
                    }
                )

                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (settings.watchedFolderUri.isBlank()) {
                        "Folder Watcher: Disabled"
                    } else {
                        "Watching SAF Folder: ${settings.watchedFolderUri}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { folderPickerLauncher.launch(null) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Pick DCIM/Camera")
                    }
                    if (settings.watchedFolderUri.isNotBlank()) {
                        OutlinedButton(
                            onClick = { viewModel.setWatchedFolderUri(null) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Clear Watcher")
                        }
                    }
                }
            }
        }

        // 7. Vercel OTA App Auto-Updater
        item {
            SectionCard(title = "App Auto-Updates (Vercel OTA)", icon = {
                Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = EmeraldShield)
            }) {
                Text(
                    text = "Installed: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = otaUrl,
                    onValueChange = { otaUrl = it },
                    label = { Text("Vercel OTA Server URL") },
                    placeholder = { Text("https://maxxendata-ota.vercel.app") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = otaKey,
                    onValueChange = { otaKey = it },
                    label = { Text("Optional OTA Access Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                PolicySwitchRow(
                    title = "Auto-Check Updates on Launch",
                    subtitle = "Automatically notify when a new GitHub Actions APK is published",
                    checked = autoCheckUpdates,
                    onCheckedChange = { autoCheckUpdates = it }
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { viewModel.updateOtaConfig(otaUrl, otaKey, autoCheckUpdates) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save OTA")
                    }
                    OutlinedButton(
                        enabled = !otaState.checking && !otaState.downloading,
                        onClick = {
                            viewModel.updateOtaConfig(otaUrl, otaKey, autoCheckUpdates)
                            viewModel.checkForAppUpdate(silent = false)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text(if (otaState.checking) "Checking…" else "Check Update")
                    }
                }
            }
        }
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
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon()
                Spacer(Modifier.width(10.dp))
                Text(text = title, style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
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
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
