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
import androidx.compose.material3.HorizontalDivider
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
import com.example.ui.theme.ChromeSilver
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.DimZinc
import com.example.ui.theme.GraphiteMuted
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.LocalVaultCustomization
import com.example.ui.theme.LocalVaultGlassStyle
import com.example.ui.theme.PureBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.VaultActionButton
import com.example.ui.theme.VaultOutlinedActionButton
import com.example.ui.theme.VaultStatusBadge
import com.example.ui.theme.densityPaddingDp
import com.example.ui.theme.formatHeadingText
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
    val cfg = LocalVaultCustomization.current
    val screenPad = cfg.screenPaddingDp.dp
    val listGap = densityPaddingDp(cfg, 16)

    var showFreeUpConfirm by remember { mutableStateOf(false) }

    val pendingQueue = remember(allMedia) {
        allMedia.filter { !it.pcSynced || !it.hfSynced }
    }
    val reclaimableBytes = remember(freeUpEligible) {
        freeUpEligible.sumOf { it.originalSizeBytes }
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
                        text = formatHeadingText("Backup & /storages", cfg),
                        style = if (cfg.headerStyle == "compact") MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (cfg.headerStyle != "minimal") {
                        Text(
                            text = "Hybrid Queue • 2 MB Resumable Chunks",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        val visibleOrder = cfg.backupWidgetOrder.filterNot { cfg.hiddenWidgets.contains(it) }
        visibleOrder.forEach { widgetKey ->
            when (widgetKey) {
                "sync_engine" -> item(key = "widget_sync_engine") {
                    LiquidGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                formatHeadingText("Hybrid Sync Engine", cfg),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            if (isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                VaultStatusBadge(
                                    text = syncMessage,
                                    isHighlight = syncMessage.contains("sync", ignoreCase = true) ||
                                        syncMessage.contains("ok", ignoreCase = true) ||
                                        syncMessage.contains("complete", ignoreCase = true),
                                    isError = syncMessage.contains("fail", ignoreCase = true) ||
                                        syncMessage.contains("error", ignoreCase = true)
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TargetStatusPill(
                                label = "PC Vault (D:\\)",
                                configured = settings.isPcConfigured,
                                syncedCount = allMedia.count { it.pcSynced },
                                totalCount = allMedia.size,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            TargetStatusPill(
                                label = "HF Bucket",
                                configured = settings.isHfConfigured,
                                syncedCount = allMedia.count { it.hfSynced },
                                totalCount = allMedia.size,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            VaultActionButton(
                                onClick = { viewModel.triggerSyncNow(forceCloudFallback = false) },
                                enabled = !isSyncing,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("sync_now_button")
                            ) {
                                Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sync Now", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            VaultOutlinedActionButton(
                                onClick = { viewModel.triggerSyncNow(forceCloudFallback = true) },
                                enabled = !isSyncing && settings.isHfConfigured,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("force_hf_sync_button")
                            ) {
                                Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Cloud Push", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        if (settings.isPcConfigured || settings.isHfConfigured) {
                            Spacer(Modifier.height(10.dp))
                            VaultOutlinedActionButton(
                                onClick = { viewModel.syncRemoteTimeline() },
                                enabled = !isSyncing,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pull_remote_timeline_button")
                            ) {
                                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Pull Existing Photos", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                "storages" -> item(key = "widget_storages") {
                    StoragesBreakdownCard(
                        breakdown = breakdown,
                        onPurgeStaging = { viewModel.purgeStaging() }
                    )
                }
                "free_up" -> item(key = "widget_free_up") {
                    LiquidGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(formatHeadingText("Safe Free-Up Space", cfg), style = MaterialTheme.typography.titleLarge)
                                Text(
                                    text = "Deletes phone camera originals ONLY when confirmed on PC D:\\ + HF Bucket",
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
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        VaultActionButton(
                            onClick = { showFreeUpConfirm = true },
                            enabled = freeUpEligible.isNotEmpty(),
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("safe_free_up_button")
                        ) {
                            Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Free Up Space (${formatBytes(reclaimableBytes)})",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                "queue" -> {
                    item(key = "widget_queue_header") {
                        Text(
                            text = formatHeadingText("Upload Queue (${pendingQueue.size} pending)", cfg),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    if (pendingQueue.isEmpty()) {
                        item(key = "widget_queue_empty") {
                            LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "All vaulted items are synchronized across configured targets.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(pendingQueue.take(25), key = { it.uuid }) { item ->
                            PendingQueueRow(item)
                        }
                    }
                }
                "logs" -> {
                    if (recentLogs.isNotEmpty()) {
                        item(key = "widget_logs_header") {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = formatHeadingText("Sync Audit Log", cfg),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        item(key = "widget_logs_card") {
                            LiquidGlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 720.dp),
                                contentPadding = 12.dp
                            ) {
                                val displayLogs = recentLogs.take(20)
                                displayLogs.forEachIndexed { idx, log ->
                                    SyncLogRow(log)
                                    if (idx < displayLogs.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(vertical = 8.dp),
                                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFreeUpConfirm) {
        AlertDialog(
            onDismissRequest = { showFreeUpConfirm = false },
            title = { Text("Confirm Safe Free-Up Space") },
            text = {
                Text(
                    "MAXXENDATA verified that ${freeUpEligible.size} original camera item(s) (${formatBytes(reclaimableBytes)}) are encrypted and confirmed on ALL remote targets:\n\n" +
                        "1. Windows PC (D:\\MAXXENDATA)\n" +
                        "2. Private Hugging Face Bucket\n\n" +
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
    val pct = if (configured && totalCount > 0) (syncedCount * 100 / totalCount).coerceIn(0, 100) else 0
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.border(
            1.dp,
            if (configured) color.copy(alpha = 0.30f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
            RoundedCornerShape(12.dp)
        )
    ) {
        Column(modifier = Modifier.padding(11.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (configured) color else MaterialTheme.colorScheme.outline)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    configured && totalCount > 0 -> "$syncedCount / $totalCount • $pct%"
                    configured -> "Ready"
                    else -> "Unpaired"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (configured && totalCount > 0) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (syncedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = color,
                    trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                )
            }
        }
    }
}

@Composable
private fun StoragesBreakdownCard(
    breakdown: StorageBreakdown,
    onPurgeStaging: () -> Unit
) {
    val glass = LocalVaultGlassStyle.current
    // Theme-aware monochrome segment palette so blobs bar is never invisible white-on-white in Light mode!
    val blobsColor = if (glass.isDark) PureWhite else PureBlack
    val thumbsColor = if (glass.isDark) ChromeSilver else Color(0xFF52525B)
    val dbColor = if (glass.isDark) GraphiteMuted else Color(0xFF71717A)
    val stagingColor = if (glass.isDark) DimZinc else Color(0xFFA1A1AA)

    LiquidGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("/storages Usage", style = MaterialTheme.typography.titleMedium)
            }
            VaultStatusBadge(text = formatBytes(breakdown.totalBytes), isHighlight = true)
        }

        Spacer(Modifier.height(8.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = breakdown.rootPath,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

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
                        .background(blobsColor)
                )
            }
            if (breakdown.thumbsBytes > 0) {
                Box(
                    Modifier
                        .weight((breakdown.thumbsBytes / total).coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .background(thumbsColor)
                )
            }
            if (breakdown.dbBytes > 0) {
                Box(
                    Modifier
                        .weight((breakdown.dbBytes / total).coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .background(dbColor)
                )
            }
            if (breakdown.stagingBytes > 0) {
                Box(
                    Modifier
                        .weight((breakdown.stagingBytes / total).coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .background(stagingColor)
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        StorageLegendRow("storages/blobs/ (.mxd)", breakdown.blobsBytes, blobsColor)
        StorageLegendRow("storages/thumbs/ (.thumb.mxd)", breakdown.thumbsBytes, thumbsColor)
        StorageLegendRow("storages/db/ (Room SQLite)", breakdown.dbBytes, dbColor)
        StorageLegendRow("storages/staging/ (ephemeral)", breakdown.stagingBytes, stagingColor)

        Spacer(Modifier.height(12.dp))
        VaultOutlinedActionButton(
            onClick = onPurgeStaging,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("purge_staging_button")
        ) {
            Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Wipe Staging Cache", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = formatBytes(bytes),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun PendingQueueRow(item: MediaItemEntity) {
    LiquidGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp),
        contentPadding = 12.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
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
                    text = "${item.protectionCount}/3",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VaultStatusBadge(
                    text = if (item.pcSynced) "PC ✓" else "PC Pending",
                    isHighlight = item.pcSynced
                )
                VaultStatusBadge(
                    text = if (item.hfSynced) "HF ✓" else "HF Pending",
                    isHighlight = item.hfSynced
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = formatBytes(item.encryptedSizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            val barCfg = LocalVaultCustomization.current
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = {
                    if (item.uploadProgress in 1..99) item.uploadProgress / 100f
                    else (item.protectionCount / 3f).coerceIn(0f, 1f)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (barCfg.progressStyle == "thin_glow") 2.dp else 5.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
            )
            if (!item.lastSyncError.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = CrimsonAlert.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = item.lastSyncError,
                        style = MaterialTheme.typography.labelSmall,
                        color = CrimsonAlert,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncLogRow(log: SyncLogEntity) {
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (log.isError) CrimsonAlert else MaterialTheme.colorScheme.primary)
            )
            Text(
                text = fmt.format(Date(log.timestamp)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            VaultStatusBadge(
                text = log.target.uppercase(),
                isError = log.isError,
                isHighlight = !log.isError
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = formatFriendlySyncMessage(log.message),
            style = MaterialTheme.typography.bodySmall,
            color = if (log.isError) CrimsonAlert else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 15.dp)
        )
    }
}

private fun formatFriendlySyncMessage(raw: String): String {
    if (raw.contains("failed to connect to", ignoreCase = true) ||
        raw.contains("ETIMEDOUT", ignoreCase = true)
    ) {
        val hostPort = Regex("""/(\d+\.\d+\.\d+\.\d+)(?:\s*\(port\s*(\d+)\)|:(\d+))""")
            .find(raw)
        val addr = if (hostPort != null) {
            val ip = hostPort.groupValues[1]
            val port = hostPort.groupValues[2].ifBlank { hostPort.groupValues[3] }
            "$ip:$port"
        } else null
        return when {
            addr != null && raw.contains("ETIMEDOUT", ignoreCase = true) ->
                "PC unreachable ($addr timed out)"
            addr != null -> "PC unreachable ($addr)"
            else -> "PC unreachable (connection failed)"
        }
    }
    return raw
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
