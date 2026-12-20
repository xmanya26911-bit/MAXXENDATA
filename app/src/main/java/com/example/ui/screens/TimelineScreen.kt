package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Brush
import com.example.data.ai.MemoryCluster
import com.example.data.ai.MemoryKind
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.db.MediaItemEntity
import com.example.storage.VaultCustomizationConfig
import com.example.ui.TimelineFilter
import com.example.ui.VaultViewModel
import com.example.ui.theme.ChromeSilver
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.LocalVaultCustomization
import com.example.ui.theme.LocalVaultGlassStyle
import com.example.ui.theme.PlatinumTint
import com.example.ui.theme.PureBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.VaultActionButton
import com.example.ui.theme.VaultOutlinedActionButton
import com.example.ui.theme.densityPaddingDp
import com.example.ui.theme.formatHeadingText
import com.example.ui.theme.vaultChipColors
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TimelineScreen(
    viewModel: VaultViewModel,
    onMediaClick: (String) -> Unit,
    onOpenThemeStudio: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val mediaItems by viewModel.filteredMedia.collectAsStateWithLifecycle()
    val allItems by viewModel.allMedia.collectAsStateWithLifecycle()
    val activeFilter by viewModel.timelineFilter.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isDeleting by viewModel.isDeleting.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val isAiIndexing by viewModel.isAiIndexing.collectAsStateWithLifecycle()
    val isBackfillingMeta by viewModel.isBackfillingMeta.collectAsStateWithLifecycle()
    val cfg = LocalVaultCustomization.current
    val glass = LocalVaultGlassStyle.current
    val screenPad = cfg.screenPaddingDp.dp
    val gridGap = cfg.timelineItemSpacingDp.dp
    val showHeader = cfg.headerStyle != "hidden"
    val showChips = !cfg.hiddenWidgets.contains("timeline_chips")
    val showFab = !cfg.hiddenWidgets.contains("timeline_fab")

    var showImportSheet by remember { mutableStateOf(false) }
    var showPromptReelDialog by remember { mutableStateOf(false) }
    var promptReelInput by remember { mutableStateOf("") }
    var pendingCaptureFile by remember { mutableStateOf<File?>(null) }
    var pendingCaptureMime by remember { mutableStateOf("image/jpeg") }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedUuids by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }

    val toggleSelect: (String) -> Unit = { uuid ->
        selectedUuids = if (uuid in selectedUuids) selectedUuids - uuid else selectedUuids + uuid
    }

    val exitSelection: () -> Unit = {
        selectionMode = false
        selectedUuids = emptySet()
        showBatchDeleteConfirm = false
    }

    LaunchedEffect(mediaItems) {
        val visibleIds = mediaItems.map { it.uuid }.toSet()
        selectedUuids = selectedUuids.filterTo(mutableSetOf()) { it in visibleIds }
    }

    BackHandler(enabled = selectionMode) {
        exitSelection()
    }

    // Zero-permission Android Photo Picker
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importMediaUris(uris)
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCaptureFile
        pendingCaptureFile = null
        if (success && file != null) {
            viewModel.importCapturedFile(
                tempFile = file,
                filename = "CAM_${System.currentTimeMillis()}.jpg",
                mimeType = "image/jpeg"
            )
        } else {
            file?.delete()
        }
    }

    val captureVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        val file = pendingCaptureFile
        pendingCaptureFile = null
        if (success && file != null) {
            viewModel.importCapturedFile(
                tempFile = file,
                filename = "VID_${System.currentTimeMillis()}.mp4",
                mimeType = "video/mp4"
            )
        } else {
            file?.delete()
        }
    }

    val groupedByDate = remember(mediaItems) {
        groupMediaByDateHeader(mediaItems)
    }

    val fullyProtectedCount = remember(allItems) {
        allItems.count { it.localStored && it.pcSynced && it.hfSynced }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Selection action bar OR standard header bar
            if (selectionMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = screenPad, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = exitSelection, enabled = !isDeleting) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel selection")
                        }
                        Text(
                            text = "${selectedUuids.size} selected",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            enabled = !isDeleting && selectedUuids.isNotEmpty(),
                            onClick = {
                                val chosen = mediaItems.filter { it.uuid in selectedUuids }
                                exitSelection()
                                viewModel.buildReelFromSelection(chosen)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.MovieCreation,
                                contentDescription = "Create Highlight Reel from selection",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(
                            enabled = !isDeleting && mediaItems.isNotEmpty(),
                            onClick = {
                                selectedUuids = if (selectedUuids.size == mediaItems.size) {
                                    emptySet()
                                } else {
                                    mediaItems.map { it.uuid }.toSet()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.SelectAll,
                                contentDescription = "Select all visible items"
                            )
                        }
                        Button(
                            enabled = !isDeleting && selectedUuids.isNotEmpty(),
                            onClick = { showBatchDeleteConfirm = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            shape = RoundedCornerShape(glass.buttonRadius),
                            modifier = Modifier.testTag("timeline_batch_delete_button")
                        ) {
                            Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isDeleting) "Deleting…" else "Delete (${selectedUuids.size})")
                        }
                    }
                }
            } else if (showHeader) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = screenPad,
                            vertical = if (cfg.headerStyle == "compact" || cfg.headerStyle == "minimal") 6.dp else 12.dp
                        ),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(PureBlack)
                                .border(0.8.dp, ChromeSilver.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_maxxen_emblem),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = formatHeadingText("MAXXENDATA", cfg),
                                style = if (cfg.headerStyle == "compact") MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (cfg.headerStyle != "minimal") {
                                Text(
                                    text = "$fullyProtectedCount / ${allItems.size} 3-Shield Protected",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (mediaItems.isNotEmpty()) {
                            IconButton(
                                onClick = { selectionMode = true },
                                modifier = Modifier.testTag("timeline_select_mode_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Checklist,
                                    contentDescription = "Select items to delete",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        IconButton(
                            onClick = onOpenThemeStudio,
                            modifier = Modifier.testTag("open_theme_studio_header_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Appearance & Layout Studio",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(
                            onClick = { viewModel.lockVault() },
                            modifier = Modifier.testTag("lock_vault_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Lock Vault",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = screenPad, vertical = 2.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    if (mediaItems.isNotEmpty()) {
                        IconButton(
                            onClick = { selectionMode = true },
                            modifier = Modifier.testTag("timeline_select_mode_button")
                        ) {
                            Icon(Icons.Default.Checklist, contentDescription = "Select items to delete")
                        }
                    }
                    IconButton(
                        onClick = onOpenThemeStudio,
                        modifier = Modifier.testTag("open_theme_studio_header_button")
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = "Appearance & Layout Studio", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(
                        onClick = { viewModel.lockVault() },
                        modifier = Modifier.testTag("lock_vault_button")
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = "Lock Vault")
                    }
                }
            }

            // Natural AI Search Bar + Memories Studio Strip
            if (!selectionMode && allItems.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = screenPad, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { viewModel.setSearchQuery(it) },
                        placeholder = {
                            Text(
                                "Search media, place or date…",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                Row {
                                    IconButton(onClick = { viewModel.expandSearchWithAi() }) {
                                        Icon(
                                            Icons.Default.AutoAwesome,
                                            contentDescription = "Expand with Nemotron AI",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear search")
                                    }
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(glass.buttonRadius),
                        modifier = Modifier.weight(1f)
                    )
                }

                if (memories.isNotEmpty()) {
                    Column(modifier = Modifier.padding(bottom = 8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = screenPad, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Icon(
                                    Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Memories & AI Reels",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    enabled = !isBackfillingMeta,
                                    onClick = { viewModel.backfillMetadata() },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Default.History,
                                        contentDescription = "Backfill EXIF dates & GPS",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    enabled = !isAiIndexing,
                                    onClick = { viewModel.runAiIndexBatch(10) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Default.AutoAwesome,
                                        contentDescription = "AI Index next 10 photos/videos",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                OutlinedButton(
                                    onClick = { showPromptReelDialog = true },
                                    shape = RoundedCornerShape(glass.buttonRadius),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.heightIn(min = 34.dp)
                                ) {
                                    Text(
                                        "Prompt Reel",
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        LazyRow(
                            contentPadding = PaddingValues(start = screenPad, end = screenPad),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(memories, key = { it.id }) { cluster ->
                                MemoryCarouselCard(
                                    cluster = cluster,
                                    viewModel = viewModel,
                                    onClick = { viewModel.openMemoryStory(cluster) }
                                )
                            }
                        }
                    }
                }
            }

            // Filter Chips
            if (showChips) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = screenPad),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    items(TimelineFilter.entries) { filter ->
                        FilterChip(
                            selected = activeFilter == filter,
                            onClick = { viewModel.setTimelineFilter(filter) },
                            label = { Text(filter.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            shape = RoundedCornerShape(glass.buttonRadius),
                            colors = vaultChipColors(),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = activeFilter == filter,
                                borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                                selectedBorderColor = MaterialTheme.colorScheme.primary
                            ),
                            leadingIcon = if (activeFilter == filter) {
                                {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            } else {
                                null
                            }
                        )
                    }
                }
            }

            if (mediaItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_empty_vault_1796274069606),
                            contentDescription = "Empty encrypted vault",
                            contentScale = ContentScale.Crop,
                            colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }),
                            modifier = Modifier
                                .size(200.dp, 150.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline,
                                    RoundedCornerShape(20.dp)
                                )
                        )
                        Spacer(Modifier.height(18.dp))
                        Text(
                            text = if (allItems.isEmpty()) "Your Zero-Knowledge Vault is Empty" else "No matching media",
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Import photos & videos from Gallery or Camera into encrypted MXD1 files, or pull existing vaulted media from your PC / HF Bucket.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            VaultActionButton(
                                onClick = { showImportSheet = true },
                                modifier = Modifier.testTag("empty_import_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Import Media")
                            }
                            if (settings.isPcConfigured || settings.isHfConfigured) {
                                VaultOutlinedActionButton(
                                    onClick = { viewModel.syncRemoteTimeline() },
                                    modifier = Modifier.testTag("empty_restore_button")
                                ) {
                                    Icon(Icons.Default.Restore, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pull Photos")
                                }
                            }
                        }
                    }
                }
            } else if (cfg.timelineLayoutMode == "list") {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = screenPad,
                        end = screenPad,
                        top = 4.dp,
                        bottom = 104.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(gridGap),
                    modifier = Modifier.fillMaxSize()
                ) {
                    groupedByDate.forEach { (dateLabel, groupItems) ->
                        item {
                            DateHeader(dateLabel, cfg)
                        }
                        items(groupItems, key = { it.uuid }, contentType = { if (it.isVideo) "video" else "photo" }) { media ->
                            EncryptedMediaListRow(
                                item = media,
                                viewModel = viewModel,
                                selectionMode = selectionMode,
                                isSelected = media.uuid in selectedUuids,
                                onClick = {
                                    if (selectionMode) toggleSelect(media.uuid)
                                    else onMediaClick(media.uuid)
                                },
                                onLongClick = {
                                    if (!selectionMode) selectionMode = true
                                    toggleSelect(media.uuid)
                                }
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cfg.timelineGridColumns),
                    contentPadding = PaddingValues(
                        start = screenPad,
                        end = screenPad,
                        top = 4.dp,
                        bottom = 104.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(gridGap),
                    verticalArrangement = Arrangement.spacedBy(gridGap),
                    modifier = Modifier.fillMaxSize()
                ) {
                    groupedByDate.forEach { (dateLabel, groupItems) ->
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            DateHeader(dateLabel, cfg)
                        }
                        items(groupItems, key = { it.uuid }, contentType = { if (it.isVideo) "video" else "photo" }) { media ->
                            EncryptedMediaGridTile(
                                item = media,
                                viewModel = viewModel,
                                selectionMode = selectionMode,
                                isSelected = media.uuid in selectedUuids,
                                onClick = {
                                    if (selectionMode) toggleSelect(media.uuid)
                                    else onMediaClick(media.uuid)
                                },
                                onLongClick = {
                                    if (!selectionMode) selectionMode = true
                                    toggleSelect(media.uuid)
                                }
                            )
                        }
                    }
                }
            }
        }

        if (showFab) {
            FloatingActionButton(
                onClick = { showImportSheet = true },
                shape = RoundedCornerShape(glass.buttonRadius),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 20.dp)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                        RoundedCornerShape(glass.buttonRadius)
                    )
                    .testTag("import_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Import media to encrypted vault")
            }
        }
    }

    if (showImportSheet) {
        ModalBottomSheet(onDismissRequest = { showImportSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = "Encrypt & Import to /storages",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                ListItem(
                    headlineContent = { Text("Pick Photos & Videos (Gallery)") },
                    supportingContent = { Text("Zero-permission Android Photo Picker • Streaming AES-256-GCM") },
                    leadingContent = {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    modifier = Modifier
                        .clickable {
                            showImportSheet = false
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        }
                        .testTag("import_gallery_option")
                )
                ListItem(
                    headlineContent = { Text("Take Encrypted Photo") },
                    supportingContent = { Text("Captures directly to /storages/staging and wipes plaintext") },
                    leadingContent = {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    modifier = Modifier
                        .clickable {
                            showImportSheet = false
                            val staging = viewModel.repo.storageManager.stagingFile("cap_${System.currentTimeMillis()}.jpg")
                            pendingCaptureFile = staging
                            pendingCaptureMime = "image/jpeg"
                            val uri: Uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                staging
                            )
                            takePictureLauncher.launch(uri)
                        }
                        .testTag("import_camera_photo_option")
                )
                ListItem(
                    headlineContent = { Text("Record Encrypted Video") },
                    supportingContent = { Text("Streaming HMAC-SHA256 dedupId prevents OOM on 4K video") },
                    leadingContent = {
                        Icon(Icons.Default.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    modifier = Modifier
                        .clickable {
                            showImportSheet = false
                            val staging = viewModel.repo.storageManager.stagingFile("vid_${System.currentTimeMillis()}.mp4")
                            pendingCaptureFile = staging
                            pendingCaptureMime = "video/mp4"
                            val uri: Uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                staging
                            )
                            captureVideoLauncher.launch(uri)
                        }
                        .testTag("import_camera_video_option")
                )
                if (settings.watchedFolderUri.isNotBlank()) {
                    ListItem(
                        headlineContent = { Text("Scan Watched Camera/DCIM Folder") },
                        supportingContent = { Text("Imports new media from your selected SAF folder") },
                        leadingContent = {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        },
                        modifier = Modifier
                            .clickable {
                                showImportSheet = false
                                viewModel.scanWatchedFolderNow()
                            }
                            .testTag("import_scan_folder_option")
                    )
                }
            }
        }
    }

    if (showBatchDeleteConfirm && selectedUuids.isNotEmpty()) {
        val chosenItems = mediaItems.filter { it.uuid in selectedUuids }
        AlertDialog(
            onDismissRequest = { if (!isDeleting) showBatchDeleteConfirm = false },
            title = { Text("Delete ${chosenItems.size} Item(s) Everywhere?") },
            text = {
                Text(
                    "Permanently delete ${chosenItems.size} selected photo(s)/video(s) from:\n\n" +
                        "• Phone Vault (/storages)\n" +
                        "• Windows PC Vault (D:\\MAXXENDATA)\n" +
                        "• Hugging Face S3 Bucket\n\n" +
                        "This removes the encrypted copies across all 3 locations."
                )
            },
            confirmButton = {
                Button(
                    enabled = !isDeleting,
                    onClick = {
                        viewModel.deleteMediaItemsEverywhere(chosenItems) { ok ->
                            showBatchDeleteConfirm = false
                            if (ok) exitSelection()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(if (isDeleting) "Deleting…" else "Delete Everywhere (${chosenItems.size})")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isDeleting,
                    onClick = { showBatchDeleteConfirm = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showPromptReelDialog) {
        AlertDialog(
            onDismissRequest = { showPromptReelDialog = false },
            title = { Text("AI Reel Director (Nemotron)") },
            text = {
                OutlinedTextField(
                    value = promptReelInput,
                    onValueChange = { promptReelInput = it },
                    label = { Text("Describe your reel") },
                    placeholder = { Text("e.g. Fast beat highlight of night rides or Goa sunset recap") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = promptReelInput.isNotBlank(),
                    onClick = {
                        val p = promptReelInput.trim()
                        showPromptReelDialog = false
                        promptReelInput = ""
                        viewModel.buildPromptHighlightReel(p)
                    }
                ) {
                    Text("Direct Story")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPromptReelDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun MemoryCarouselCard(
    cluster: MemoryCluster,
    viewModel: VaultViewModel,
    onClick: () -> Unit
) {
    val coverItem = remember(cluster.id) { cluster.items.firstOrNull() }
    var coverBitmap by remember(cluster.coverUuid) { mutableStateOf<ImageBitmap?>(null) }
    val cfg = LocalVaultCustomization.current
    val glass = LocalVaultGlassStyle.current
    val cardShape = RoundedCornerShape((cfg.cornerRadiusDp * 0.9f).dp)

    LaunchedEffect(cluster.coverUuid) {
        if (coverItem != null) {
            coverBitmap = viewModel.loadThumbnail(coverItem)
        }
    }

    Box(
        modifier = Modifier
            .size(width = 144.dp, height = 192.dp)
            .clip(cardShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(0.8.dp, glass.specularBorderBrush, cardShape)
            .clickable(onClick = onClick)
    ) {
        if (coverBitmap != null) {
            Image(
                bitmap = coverBitmap!!,
                contentDescription = cluster.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (glass.isDark) Color(0xFF18181B) else Color(0xFFE4E4E7)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.25f),
                        0.5f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.88f)
                    )
                )
        )
        Surface(
            color = Color.Black.copy(alpha = 0.65f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
        ) {
            Text(
                text = when (cluster.kind) {
                    MemoryKind.ON_THIS_DAY -> "THROWBACK"
                    MemoryKind.BURST -> "BURST"
                    MemoryKind.CINEMATIC_3D -> "3D"
                    MemoryKind.TRIP -> "TRIP"
                    else -> "MEMORY"
                },
                style = MaterialTheme.typography.labelSmall,
                color = PlatinumTint,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(26.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = "Play memory",
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp)
        ) {
            Text(
                text = formatCompactDateLabel(cluster.dateLabel),
                style = MaterialTheme.typography.labelSmall,
                color = ChromeSilver,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = cluster.title,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EncryptedMediaGridTile(
    item: MediaItemEntity,
    viewModel: VaultViewModel,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    var thumbBitmap by remember(item.uuid) { mutableStateOf<ImageBitmap?>(null) }
    val cfg = LocalVaultCustomization.current
    val glass = LocalVaultGlassStyle.current
    val tileShape = RoundedCornerShape((cfg.cornerRadiusDp * 0.55f).dp)
    val badgeShape = when (cfg.badgeStyle) {
        "square" -> RoundedCornerShape(4.dp)
        "minimal" -> RoundedCornerShape(2.dp)
        else -> RoundedCornerShape(10.dp)
    }

    LaunchedEffect(item.uuid, item.localStored, item.hfSynced) {
        thumbBitmap = viewModel.loadThumbnail(item)
    }

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(tileShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (isSelected) {
                    Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, tileShape)
                } else {
                    Modifier.border(0.6.dp, glass.specularBorderBrush, tileShape)
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("media_tile_${item.uuid}")
    ) {
        if (thumbBitmap != null) {
            Image(
                bitmap = thumbBitmap!!,
                contentDescription = item.originalFilename,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = if (item.isVideo) Icons.Default.Videocam else Icons.Default.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.originalFilename,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Media badges (top-left), laid out in a single row so they never overlap
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (item.isVideo && !cfg.hiddenWidgets.contains("timeline_video_badges")) {
                Surface(color = Color.Black.copy(alpha = 0.65f), shape = badgeShape) {
                    Row(
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Video",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                        if (item.durationMs > 0L) {
                            Spacer(Modifier.width(2.dp))
                            Text(
                                text = formatDuration(item.durationMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            if (!item.isVideo && (item.is3DCapable || item.burstGroupId.isNotBlank())) {
                Surface(color = Color.Black.copy(alpha = 0.72f), shape = badgeShape) {
                    Text(
                        text = if (item.burstGroupId.isNotBlank()) "BURST" else "3D",
                        style = MaterialTheme.typography.labelSmall,
                        color = PureWhite,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
        }

        // 3-Shield Protection Badge (bottom-right): Phone, PC D:\\, HF Bucket
        if (!cfg.hiddenWidgets.contains("timeline_shield_badges")) {
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = badgeShape,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
                    .testTag("four_shield_badge_${item.uuid}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MiniShieldDot(active = item.localStored, color = PureWhite, desc = "Phone")
                    MiniShieldDot(active = item.pcSynced, color = PlatinumTint, desc = "PC D:\\")
                    MiniShieldDot(active = item.hfSynced, color = ChromeSilver, desc = "HF Bucket")
                }
            }
        }

        if (selectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary
                        else Color.Black.copy(alpha = 0.55f)
                    )
                    .border(
                        1.5.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.8f),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EncryptedMediaListRow(
    item: MediaItemEntity,
    viewModel: VaultViewModel,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    var thumbBitmap by remember(item.uuid) { mutableStateOf<ImageBitmap?>(null) }
    val cfg = LocalVaultCustomization.current

    LaunchedEffect(item.uuid, item.localStored, item.hfSynced) {
        thumbBitmap = viewModel.loadThumbnail(item)
    }

    LiquidGlassCard(
        contentPadding = densityPaddingDp(cfg, 10),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) {
                    Modifier.border(
                        2.dp,
                        MaterialTheme.colorScheme.primary,
                        RoundedCornerShape(cfg.cornerRadiusDp.dp)
                    )
                } else {
                    Modifier
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("media_row_${item.uuid}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(RoundedCornerShape((cfg.cornerRadiusDp * 0.5f).dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (thumbBitmap != null) {
                    Image(
                        bitmap = thumbBitmap!!,
                        contentDescription = item.originalFilename,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (item.isVideo) Icons.Default.Videocam else Icons.Default.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.originalFilename,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${if (item.isVideo) "Video" else "Photo"} • ${(item.originalSizeBytes / 1024).coerceAtLeast(1)} KB",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selectionMode) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary
                            else Color.Transparent
                        )
                        .border(
                            1.5.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            } else if (!cfg.hiddenWidgets.contains("timeline_shield_badges")) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val activeCol = MaterialTheme.colorScheme.primary
                    val secondaryCol = MaterialTheme.colorScheme.onSurface
                    MiniShieldDot(active = item.localStored, color = activeCol, desc = "Phone", onDarkOverlay = false)
                    MiniShieldDot(active = item.pcSynced, color = secondaryCol, desc = "PC D:\\", onDarkOverlay = false)
                    MiniShieldDot(active = item.hfSynced, color = secondaryCol, desc = "HF Bucket", onDarkOverlay = false)
                }
            }
        }
    }
}

@Composable
private fun MiniShieldDot(
    active: Boolean,
    color: Color,
    desc: String,
    onDarkOverlay: Boolean = true
) {
    val inactiveBg = if (onDarkOverlay) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceVariant
    val inactiveTint = if (onDarkOverlay) Color.White.copy(alpha = 0.28f) else MaterialTheme.colorScheme.outline
    Box(
        modifier = Modifier
            .size(14.dp)
            .clip(CircleShape)
            .background(if (active) color.copy(alpha = 0.20f) else inactiveBg),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = when (desc) {
                "Phone" -> Icons.Default.Smartphone
                "PC D:\\" -> Icons.Default.Storage
                "HF Bucket" -> Icons.Default.Cloud
                else -> Icons.Default.CloudDone
            },
            contentDescription = "$desc: ${if (active) "Protected" else "Pending"}",
            tint = if (active) color else inactiveTint,
            modifier = Modifier.size(9.dp)
        )
    }
}

@Composable
private fun DateHeader(label: String, cfg: VaultCustomizationConfig) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = formatHeadingText(label, cfg),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        )
    }
}

private fun groupMediaByDateHeader(items: List<MediaItemEntity>): List<Pair<String, List<MediaItemEntity>>> {
    val calNow = Calendar.getInstance()
    val todayDay = calNow.get(Calendar.DAY_OF_YEAR)
    val todayYear = calNow.get(Calendar.YEAR)

    val calItem = Calendar.getInstance()
    val fmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())

    return items.groupBy { item ->
        calItem.timeInMillis = item.captureTimestamp
        val year = calItem.get(Calendar.YEAR)
        val day = calItem.get(Calendar.DAY_OF_YEAR)
        when {
            year == todayYear && day == todayDay -> "Today"
            year == todayYear && day == todayDay - 1 -> "Yesterday"
            else -> fmt.format(Date(item.captureTimestamp))
        }
    }.toList()
}

private fun formatCompactDateLabel(raw: String): String {
    // Turn verbose ranges like "Dec 18 - Dec 20, 2026" into "Dec 18–20, 2026"
    val sameMonth = Regex("""^([A-Za-z]{3})\s+(\d{1,2})\s*[-–]\s*\1\s+(\d{1,2})(,\s*\d{4})?$""")
    val match = sameMonth.matchEntire(raw.trim())
    if (match != null) {
        val month = match.groupValues[1]
        val start = match.groupValues[2]
        val end = match.groupValues[3]
        val year = match.groupValues[4]
        return "$month $start–$end$year"
    }
    return raw.replace(" - ", "–")
}

private fun formatDuration(durationMs: Long): String {
    val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
