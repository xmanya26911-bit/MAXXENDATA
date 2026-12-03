package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.MediaItemEntity
import com.example.data.db.SyncLogEntity
import com.example.storage.StorageBreakdown
import com.example.ui.VaultViewModel
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.AzureCloud
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldShield
import com.example.ui.theme.VioletLedger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupStatusScreen(
    viewModel: VaultViewModel,
    modifier: Modifier = Modifier
) {
    val allMedia by viewModel.allMedia.collectAsStateWithLifecycle()
    val recentLogs by viewModel.recentLogs.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val syncMessage by viewModel.syncStatusMessage.collectAsStateWithLifecycle()
    val breakdown by viewModel.storageBreakdown.collectAsStateWithLifecycle()
    val freeUpEligible by viewModel.freeUpEligible.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var showFreeUpConfirm by remember { mutableStateOf(false) }

    val pendingQueue = remember(allMedia) {
        allMedia.filter { !it.pcSynced || !it.hfSynced || !it.githubLedgerSynced }
    }
    val reclaimableBytes = remember(freeUpEligible) {
        freeUpEligible.sumOf { it.originalSizeBytes }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(modifier = Modifier.widthIn(max = 720.dp)) {
                Text(
                    text = "Backup & /storages",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "Hybrid WorkManager Queue • 2 MB Resumable Chunks",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 1. Hybrid Sync Engine Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Hybrid Sync Engine", style = MaterialTheme.typography.titleLarge)
                        if (isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = ElectricCyan
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = syncMessage,
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan
                    )
                    Spacer(Modifier.height(12.dp))

                    // 3 Remote Target Pills
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TargetStatusPill(
                            label = "PC D:\\",
                            configured = settings.isPcConfigured,
                            syncedCount = allMedia.count { it.pcSynced },
                            totalCount = allMedia.size,
                            color = EmeraldShield,
                            modifier = Modifier.weight(1f)
                        )
                        TargetStatusPill(
                            label = "HF Bucket",
                            configured = settings.isHfConfigured,
                            syncedCount = allMedia.count { it.hfSynced },
                            totalCount = allMedia.size,
                            color = AzureCloud,
                            modifier = Modifier.weight(1f)
                        )
                        TargetStatusPill(
                            label = "GitHub",
                            configured = settings.isGithubConfigured,
                            syncedCount = allMedia.count { it.githubLedgerSynced },
                            totalCount = allMedia.size,
                            color = VioletLedger,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { viewModel.triggerSyncNow(forceCloudFallback = false) },
                            enabled = !isSyncing,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sync_now_button")
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sync Now")
                        }
                        OutlinedButton(
                            onClick = { viewModel.triggerSyncNow(forceCloudFallback = true) },
                            enabled = !isSyncing && settings.isHfConfigured,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("force_hf_sync_button")
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Cloud Push", maxLines = 1)
                        }
                    }

                    if (settings.isGithubConfigured) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { viewModel.restoreFromGithubLedger() },
                            enabled = !isSyncing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("restore_github_ledger_button")
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Fetch & Decrypt GitHub manifest.enc")
                        }
                    }
                }
            }
        }

        // 2. /storages Disk Usage Breakdown Card
        item {
            StoragesBreakdownCard(
                breakdown = breakdown,
                onPurgeStaging = { viewModel.purgeStaging() }
            )
        }

        // 3. Safe Free-Up Space Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .border(
                        1.dp,
                        if (freeUpEligible.isNotEmpty()) EmeraldShield.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline,
                        RoundedCornerShape(18.dp)
                    )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = null,
                            tint = EmeraldShield
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Safe Free-Up Space", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "Deletes phone camera originals ONLY when confirmed on PC D:\\ + HF Bucket + GitHub Ledger",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${freeUpEligible.size} triple-verified item(s)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = formatBytes(reclaimableBytes),
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldShield
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { showFreeUpConfirm = true },
                        enabled = freeUpEligible.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldShield,
                            contentColor = Color.Black
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("safe_free_up_button")
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Safe Free-Up Space (${formatBytes(reclaimableBytes)})")
                    }
                }
            }
        }

        // 4. Live Upload Queue
        item {
            Text(
                text = "Upload Queue (${pendingQueue.size} pending)",
                style = MaterialTheme.typography.titleLarge
            )
        }

        if (pendingQueue.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "All vaulted items are synchronized across configured targets.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(pendingQueue.take(25), key = { it.uuid }) { item ->
                PendingQueueRow(item)
            }
        }

        // 5. Recent Sync Logs
        if (recentLogs.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Sync Audit Log",
                    style = MaterialTheme.typography.titleLarge
                )
            }
            items(recentLogs.take(20), key = { it.id }) { log ->
                SyncLogRow(log)
            }
        }
    }

    if (showFreeUpConfirm) {
        AlertDialog(
            onDismissRequest = { showFreeUpConfirm = false },
            title = { Text("Confirm Safe Free-Up Space") },
            text = {
                Text(
                    "MAXXENDATA verified that ${freeUpEligible.size} original camera item(s) (${formatBytes(reclaimableBytes)}) are encrypted and confirmed on ALL 3 targets:\n\n" +
                        "1. Windows PC (D:\\MAXXENDATA)\n" +
                        "2. Private Hugging Face Bucket\n" +
                        "3. Private GitHub Ledger (manifest.enc)\n\n" +
                        "Only those original unencrypted copies will be removed from your phone's gallery/DCIM folder. Encrypted .mxd vault copies stay safe."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFreeUpConfirm = false
                        viewModel.executeSafeFreeUpSpace()
                    }
                ) {
                    Text("Delete Originals")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFreeUpConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun TargetStatusPill(
    label: String,
    configured: Boolean,
    syncedCount: Int,
    totalCount: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.border(
            1.dp,
            if (configured) color.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline,
            RoundedCornerShape(12.dp)
        )
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (configured) color else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (configured) "$syncedCount / $totalCount" else "Unpaired",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun StoragesBreakdownCard(
    breakdown: StorageBreakdown,
    onPurgeStaging: () -> Unit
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Storage, contentDescription = null, tint = ElectricCyan)
                    Spacer(Modifier.width(8.dp))
                    Text("/storages Usage", style = MaterialTheme.typography.titleLarge)
                }
                Text(
                    text = formatBytes(breakdown.totalBytes),
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = breakdown.rootPath,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(12.dp))

            val total = breakdown.totalBytes.coerceAtLeast(1L).toFloat()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (breakdown.blobsBytes > 0) {
                    Box(
                        Modifier
                            .weight((breakdown.blobsBytes / total).coerceAtLeast(0.02f))
                            .fillMaxHeight()
                            .background(ElectricCyan)
                    )
                }
                if (breakdown.thumbsBytes > 0) {
                    Box(
                        Modifier
                            .weight((breakdown.thumbsBytes / total).coerceAtLeast(0.02f))
                            .fillMaxHeight()
                            .background(AzureCloud)
                    )
                }
                if (breakdown.dbBytes > 0) {
                    Box(
                        Modifier
                            .weight((breakdown.dbBytes / total).coerceAtLeast(0.02f))
                            .fillMaxHeight()
                            .background(VioletLedger)
                    )
                }
                if (breakdown.stagingBytes > 0) {
                    Box(
                        Modifier
                            .weight((breakdown.stagingBytes / total).coerceAtLeast(0.02f))
                            .fillMaxHeight()
                            .background(AmberFallback)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            StorageLegendRow("storages/blobs/ (.mxd)", breakdown.blobsBytes, ElectricCyan)
            StorageLegendRow("storages/thumbs/ (.thumb.mxd)", breakdown.thumbsBytes, AzureCloud)
            StorageLegendRow("storages/db/ (Room SQLite)", breakdown.dbBytes, VioletLedger)
            StorageLegendRow("storages/staging/ (ephemeral)", breakdown.stagingBytes, AmberFallback)

            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onPurgeStaging,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("purge_staging_button")
            ) {
                Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Wipe /storages/staging Cache")
            }
        }
    }
}

@Composable
private fun StorageLegendRow(label: String, bytes: Long, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(Modifier.width(8.dp))
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            text = formatBytes(bytes),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PendingQueueRow(item: MediaItemEntity) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.originalFilename,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${item.protectionCount}/4",
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "PC:${if (item.pcSynced) "✓" else "…"}  HF:${if (item.hfSynced) "✓" else "…"}  GH:${if (item.githubLedgerSynced) "✓" else "…"}  •  ${formatBytes(item.encryptedSizeBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (item.uploadProgress in 1..99) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { item.uploadProgress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = ElectricCyan
                )
            }
            if (!item.lastSyncError.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.lastSyncError,
                    style = MaterialTheme.typography.labelSmall,
                    color = CrimsonAlert,
                    maxLines = 2
                )
            }
        }
    }
}

@Composable
private fun SyncLogRow(log: SyncLogEntity) {
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "${fmt.format(Date(log.timestamp))} [${log.target}]",
            style = MaterialTheme.typography.labelSmall,
            color = if (log.isError) CrimsonAlert else ElectricCyan
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = log.message,
            style = MaterialTheme.typography.bodyMedium,
            color = if (log.isError) CrimsonAlert else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        kb >= 1.0 -> String.format(Locale.US, "%.1f KB", kb)
        else -> "$bytes B"
    }
}
