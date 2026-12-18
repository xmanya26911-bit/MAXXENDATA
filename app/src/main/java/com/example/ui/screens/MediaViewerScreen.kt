package com.example.ui.screens

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.crypto.KdfParams
import com.example.crypto.VaultCrypto
import com.example.data.db.MediaItemEntity
import com.example.data.repository.VaultRepository
import com.example.ui.VaultViewModel
import com.example.ui.theme.ChromeSilver
import com.example.ui.theme.PlatinumTint
import com.example.ui.theme.PureWhite
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.AEADBadTagException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    uuid: String,
    viewModel: VaultViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val item by viewModel.repo.observeMedia(uuid).collectAsStateWithLifecycle(initialValue = null)
    val isDeleting by viewModel.isDeleting.collectAsStateWithLifecycle()
    val isAiIndexing by viewModel.isAiIndexing.collectAsStateWithLifecycle()
    var showMetadataSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingExportUri by remember { mutableStateOf<Uri?>(null) }
    var showExportPasswordDialog by remember { mutableStateOf(false) }
    var exportPassphrase by remember { mutableStateOf("") }
    var exportBusy by remember { mutableStateOf(false) }
    var exportError by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            pendingExportUri = uri
            exportError = null
            exportPassphrase = ""
            showExportPasswordDialog = true
        }
    }

    Scaffold(
        containerColor = Color.Black,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = item?.originalFilename ?: "Decrypting…",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = Color.White
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("viewer_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Timeline",
                            tint = Color.White
                        )
                    }
                },
                actions = {
                    if (item != null && !item!!.localStored) {
                        IconButton(
                            onClick = { viewModel.downloadItemLocally(item!!) },
                            modifier = Modifier.testTag("viewer_download_local_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDownload,
                                contentDescription = "Save encrypted blob locally",
                                tint = PureWhite
                            )
                        }
                    }
                    if (item != null) {
                        IconButton(
                            enabled = !isDeleting,
                            onClick = { exportLauncher.launch(item!!.originalFilename) },
                            modifier = Modifier.testTag("viewer_save_file_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.SaveAlt,
                                contentDescription = "Download decrypted file to device",
                                tint = PureWhite
                            )
                        }
                        IconButton(
                            enabled = !isAiIndexing,
                            onClick = { viewModel.indexSingleItem(item!!.uuid) },
                            modifier = Modifier.testTag("viewer_ai_tag_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = "Index with Nemotron AI",
                                tint = PureWhite
                            )
                        }
                        IconButton(
                            enabled = !isDeleting,
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.testTag("viewer_delete_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteForever,
                                contentDescription = "Delete everywhere (Phone, PC & HF Bucket)",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    IconButton(
                        onClick = { showMetadataSheet = true },
                        modifier = Modifier.testTag("viewer_info_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "Zero-Knowledge Metadata",
                            tint = Color.White
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.72f)
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            val media = item
            if (media == null) {
                CircularProgressIndicator(color = PureWhite)
            } else if (media.isVideo) {
                DecryptedVideoPlayer(media = media, viewModel = viewModel)
            } else {
                PinchToZoomDecryptedImage(media = media, viewModel = viewModel)
            }
        }
    }

    if (showMetadataSheet && item != null) {
        val media = item!!
        ModalBottomSheet(onDismissRequest = { showMetadataSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(
                    text = media.originalFilename,
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(Modifier.height(6.dp))
                val dateFmt = remember { SimpleDateFormat("MMM d, yyyy • HH:mm:ss", Locale.getDefault()) }
                Text(
                    text = "${dateFmt.format(Date(media.captureTimestamp))} • ${media.mimeType}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))

                Text(
                    text = "3-SHIELD PROTECTION STATUS (${media.protectionCount}/3)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(10.dp))

                ShieldRow("Phone (/storages)", media.localStored, MaterialTheme.colorScheme.primary)
                ShieldRow("Windows PC (D:\\MAXXENDATA)", media.pcSynced, PlatinumTint)
                ShieldRow("Hugging Face Bucket", media.hfSynced, ChromeSilver)

                Spacer(Modifier.height(16.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        if (media.placeName.isNotBlank() || media.cameraModel.isNotBlank()) {
                            Text(
                                text = listOfNotNull(
                                    media.placeName.takeIf { it.isNotBlank() },
                                    media.cameraModel.takeIf { it.isNotBlank() }
                                ).joinToString(" • "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                        if (media.aiCaption.isNotBlank()) {
                            Text(
                                text = "${media.aiCategory}: ${media.aiCaption}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                        val tags = media.aiTagsList()
                        if (tags.isNotEmpty()) {
                            Text(
                                text = "Tags: ${tags.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                        Text(
                            text = "UUID: ${media.uuid}",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Dedup HMAC-SHA256: ${media.dedupId}",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Blob SHA-256: ${media.blobSha256}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }

                if (!media.localStored) {
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            viewModel.downloadItemLocally(media)
                            showMetadataSheet = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Download Encrypted Blob to /storages")
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    enabled = !isDeleting,
                    onClick = {
                        showMetadataSheet = false
                        showDeleteConfirm = true
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Delete Everywhere (Phone + PC + HF Bucket)")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showExportPasswordDialog && item != null) {
        val exportMedia = item!!
        AlertDialog(
            onDismissRequest = {
                if (!exportBusy) {
                    showExportPasswordDialog = false
                    exportPassphrase = ""
                    exportError = null
                    pendingExportUri = null
                }
            },
            title = { Text("Download Decrypted File") },
            text = {
                Column {
                    Text(
                        "Enter your Master Passphrase to save a normal, unencrypted copy of " +
                            "\"${exportMedia.originalFilename}\" to the location you selected."
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = exportPassphrase,
                        onValueChange = { exportPassphrase = it },
                        label = { Text("Master Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("export_passphrase_input")
                    )
                    exportError?.let { err ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = err,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !exportBusy && exportPassphrase.isNotBlank(),
                    onClick = {
                        val target = pendingExportUri
                        if (target != null) {
                            exportBusy = true
                            exportError = null
                            scope.launch {
                                val res = saveDecryptedCopyToUri(
                                    context = context,
                                    repo = viewModel.repo,
                                    item = exportMedia,
                                    kdfParams = viewModel.repo.getSettingsSnapshot().kdfParams,
                                    passphrase = exportPassphrase.toCharArray(),
                                    targetUri = target
                                )
                                exportBusy = false
                                res.onSuccess { bytes ->
                                    showExportPasswordDialog = false
                                    exportPassphrase = ""
                                    pendingExportUri = null
                                    Toast.makeText(
                                        context,
                                        "Saved decrypted copy (${bytes} bytes) to device",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }.onFailure { err ->
                                    exportError = err.message ?: "Failed to save decrypted file."
                                }
                            }
                        }
                    }
                ) {
                    Text(if (exportBusy) "Saving…" else "Download")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !exportBusy,
                    onClick = {
                        showExportPasswordDialog = false
                        exportPassphrase = ""
                        exportError = null
                        pendingExportUri = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDeleteConfirm && item != null) {
        val targetMedia = item!!
        AlertDialog(
            onDismissRequest = { if (!isDeleting) showDeleteConfirm = false },
            title = { Text("Delete from All 3 Vaults?") },
            text = {
                Text(
                    "Permanently delete \"${targetMedia.originalFilename}\" from:\n\n" +
                        "• Phone Vault (/storages)\n" +
                        "• Windows PC Vault (D:\\MAXXENDATA)\n" +
                        "• Hugging Face S3 Bucket\n\n" +
                        "This removes the encrypted copy across all 3 locations."
                )
            },
            confirmButton = {
                Button(
                    enabled = !isDeleting,
                    onClick = {
                        viewModel.deleteMediaItemsEverywhere(listOf(targetMedia)) { ok ->
                            showDeleteConfirm = false
                            if (ok) onBack()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(if (isDeleting) "Deleting…" else "Delete Everywhere")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isDeleting,
                    onClick = { showDeleteConfirm = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ShieldRow(label: String, confirmed: Boolean, activeColor: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Shield,
                contentDescription = null,
                tint = if (confirmed) activeColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            text = if (confirmed) "VERIFIED" else "PENDING",
            style = MaterialTheme.typography.labelMedium,
            color = if (confirmed) activeColor else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PinchToZoomDecryptedImage(
    media: MediaItemEntity,
    viewModel: VaultViewModel
) {
    var bitmap by remember(media.uuid) { mutableStateOf<ImageBitmap?>(null) }
    var errorMsg by remember(media.uuid) { mutableStateOf<String?>(null) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(media.uuid) {
        bitmap = null
        errorMsg = null
        val res = viewModel.repo.decryptImageForViewer(media)
        res.onSuccess { bitmap = it }
            .onFailure { errorMsg = it.message ?: "Failed to decrypt MXD1 image" }
    }

    when {
        errorMsg != null -> {
            Text(
                text = errorMsg!!,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(24.dp)
            )
        }
        bitmap == null -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = PureWhite)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Decrypting MXD1 AES-256-GCM…",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
        else -> {
            Image(
                bitmap = bitmap!!,
                contentDescription = media.originalFilename,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 6f)
                            scale = newScale
                            if (newScale > 1f) {
                                offset += pan
                            } else {
                                offset = Offset.Zero
                            }
                        }
                    }
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
            )
        }
    }
}

@Composable
private fun DecryptedVideoPlayer(
    media: MediaItemEntity,
    viewModel: VaultViewModel
) {
    val context = LocalContext.current
    var tempVideoFile by remember(media.uuid) { mutableStateOf<File?>(null) }
    var errorMsg by remember(media.uuid) { mutableStateOf<String?>(null) }

    LaunchedEffect(media.uuid) {
        errorMsg = null
        val res = viewModel.repo.prepareDecryptedVideoTempFile(media)
        res.onSuccess { tempVideoFile = it }
            .onFailure { errorMsg = it.message ?: "Unable to decrypt video stream" }
    }

    when {
        errorMsg != null -> {
            Text(
                text = errorMsg!!,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(24.dp)
            )
        }
        tempVideoFile == null -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = PureWhite)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Streaming MXD1 decryption to ephemeral buffer…",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
        else -> {
            val fileRef = tempVideoFile!!
            val player = remember(fileRef) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(fileRef)))
                    prepare()
                    playWhenReady = true
                }
            }
            // Always release player and wipe decrypted temp bytes immediately on close
            DisposableEffect(fileRef) {
                onDispose {
                    player.release()
                    viewModel.repo.wipeStagingFile(fileRef)
                }
            }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = true
                    }
                },
                update = { view ->
                    if (view.player !== player) {
                        view.player = player
                    }
                }
            )
        }
    }
}

/**
 * Re-derives the Master Key from the entered passphrase and writes a normal,
 * unencrypted copy of the item to the user-chosen SAF Uri. The AES-GCM auth tag
 * authenticates the passphrase: a wrong passphrase fails decryption.
 */
private suspend fun saveDecryptedCopyToUri(
    context: Context,
    repo: VaultRepository,
    item: MediaItemEntity,
    kdfParams: KdfParams,
    passphrase: CharArray,
    targetUri: Uri
): Result<Long> = withContext(Dispatchers.IO) {
    val ext = item.originalFilename.substringAfterLast('.', "bin").ifBlank { "bin" }
    val tempFile = File(context.cacheDir, "mxd_export_${item.uuid}_${System.nanoTime()}.$ext")
    var candidateKey: ByteArray? = null
    try {
        val blobFile = repo.ensureBlobAvailableLocally(item).getOrThrow()
        candidateKey = withContext(Dispatchers.Default) {
            VaultCrypto.deriveMasterKey(passphrase, kdfParams)
        }
        VaultCrypto.decryptMxdFileToFile(blobFile, tempFile, candidateKey)
        val out = context.contentResolver.openOutputStream(targetUri)
            ?: error("Unable to open the selected destination file.")
        out.use { output ->
            tempFile.inputStream().use { input -> input.copyTo(output) }
        }
        Result.success(tempFile.length())
    } catch (t: Throwable) {
        val message = if (t is AEADBadTagException || t.cause is AEADBadTagException) {
            "Incorrect Master Passphrase."
        } else {
            t.message ?: "Failed to save decrypted file."
        }
        Result.failure(IllegalStateException(message, t))
    } finally {
        passphrase.fill('\u0000')
        VaultCrypto.secureZero(candidateKey)
        VaultCrypto.secureWipeFile(tempFile)
    }
}
