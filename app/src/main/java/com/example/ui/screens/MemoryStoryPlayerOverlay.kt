package com.example.ui.screens

import android.graphics.RenderEffect
import android.graphics.Shader
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.data.ai.AiDirectorEdl
import com.example.data.ai.MusicTrackCatalog
import com.example.data.ai.ReelMotion
import com.example.data.db.MediaItemEntity
import com.example.ui.VaultViewModel
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MemoryStoryPlayerOverlay(
    edl: AiDirectorEdl,
    itemsByDedup: Map<String, MediaItemEntity>,
    viewModel: VaultViewModel,
    isExporting: Boolean,
    exportProgress: Float,
    onClose: () -> Unit,
    onExportMp4: (AiDirectorEdl) -> Unit
) {
    val context = LocalContext.current
    val clips = remember(edl, itemsByDedup) {
        edl.clips.filter { itemsByDedup.containsKey(it.dedupId) }
    }
    var currentIndex by remember(edl) { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var selectedTrackId by remember(edl) { mutableStateOf(edl.trackId) }
    var showTrackMenu by remember { mutableStateOf(false) }

    val activeTrack = remember(selectedTrackId) { MusicTrackCatalog.getOrDefault(selectedTrackId) }
    val currentClip = clips.getOrNull(currentIndex)
    val currentItem = currentClip?.let { itemsByDedup[it.dedupId] }

    // Bundled MP3 background soundtrack player
    val audioPlayer = remember(selectedTrackId) {
        runCatching {
            MediaPlayer().apply {
                setDataSource(
                    context,
                    Uri.parse("android.resource://${context.packageName}/${activeTrack.rawResId}")
                )
                isLooping = true
                prepare()
            }
        }.getOrNull()
    }

    DisposableEffect(audioPlayer) {
        onDispose {
            runCatching { audioPlayer?.stop() }
            runCatching { audioPlayer?.release() }
        }
    }

    LaunchedEffect(audioPlayer, paused, muted) {
        audioPlayer ?: return@LaunchedEffect
        val vol = if (muted) 0f else 0.85f
        runCatching { audioPlayer.setVolume(vol, vol) }
        if (paused) {
            if (audioPlayer.isPlaying) runCatching { audioPlayer.pause() }
        } else {
            if (!audioPlayer.isPlaying) runCatching { audioPlayer.start() }
        }
    }

    // Auto-advance clips synced to clip duration (beat-snapped)
    LaunchedEffect(currentIndex, paused, clips.size) {
        if (paused || clips.isEmpty()) return@LaunchedEffect
        val waitMs = (currentClip?.durationMs ?: 2400L).coerceAtLeast(1200L)
        delay(waitMs)
        currentIndex = (currentIndex + 1) % clips.size
    }

    if (currentClip == null || currentItem == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            Text("No clips in memory", color = Color.White)
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Media Content (Photo w/ Ken Burns & 3D Parallax OR Video highlight slice)
        if (currentItem.isVideo) {
            StoryVideoSlicePlayer(
                item = currentItem,
                startMs = currentClip.trimStartMs,
                paused = paused,
                viewModel = viewModel
            )
        } else {
            val previewBmp by produceState<ImageBitmap?>(initialValue = null, currentItem.uuid) {
                value = viewModel.loadFullBitmapOrThumbnail(currentItem)
            }
            StoryAnimatedPhotoLayer(
                bitmap = previewBmp,
                motion = currentClip.motion,
                is3D = currentClip.motion == ReelMotion.PARALLAX_3D || currentItem.is3DCapable,
                durationMs = currentClip.durationMs.toInt()
            )
        }

        // Top & Bottom Dark Scrims
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.65f),
                        0.22f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.88f)
                    )
                )
        )

        // Left & Right Tap Navigation Zones
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 110.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(0.32f)
                    .fillMaxHeight()
                    .clickable {
                        currentIndex = if (currentIndex == 0) clips.lastIndex else currentIndex - 1
                    }
            )
            Box(
                modifier = Modifier
                    .weight(0.36f)
                    .fillMaxHeight()
                    .clickable { paused = !paused }
            )
            Box(
                modifier = Modifier
                    .weight(0.32f)
                    .fillMaxHeight()
                    .clickable { currentIndex = (currentIndex + 1) % clips.size }
            )
        }

        // Top Story Bars & Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                clips.forEachIndexed { idx, _ ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.3f))
                    ) {
                        val fill = when {
                            idx < currentIndex -> 1f
                            idx == currentIndex -> 0.85f
                            else -> 0f
                        }
                        if (fill > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fill)
                                    .fillMaxHeight()
                                    .background(Color.White)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            edl.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val dateStr = remember(currentItem.captureTimestamp) {
                        SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(currentItem.captureTimestamp))
                    }
                    Text(
                        buildString {
                            append(if (currentItem.placeName.isNotBlank()) "${currentItem.placeName} · " else "")
                            append(dateStr)
                            if (currentClip.motion == ReelMotion.PARALLAX_3D || currentItem.is3DCapable) append(" · 3D Depth")
                            if (currentItem.burstGroupId.isNotBlank()) append(" · Burst")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { muted = !muted }) {
                        Icon(
                            if (muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                            contentDescription = "Mute",
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = { paused = !paused }) {
                        Icon(
                            if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = "Pause/Play",
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                    }
                }
            }
        }

        // Bottom Controls: AI Caption + Song Switcher + Export Encrypted MP4
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .align(Alignment.BottomCenter),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val caption = currentClip.caption.ifBlank { currentItem.aiCaption }
            if (caption.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Black.copy(alpha = 0.55f)
                ) {
                    Text(
                        caption,
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isExporting) {
                LinearProgressIndicator(
                    progress = { exportProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { showTrackMenu = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "${activeTrack.title} (${activeTrack.bpm} BPM)",
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    DropdownMenu(
                        expanded = showTrackMenu,
                        onDismissRequest = { showTrackMenu = false }
                    ) {
                        MusicTrackCatalog.tracks.forEach { t ->
                            DropdownMenuItem(
                                text = {
                                    Text("${t.title} — ${t.artist} (${t.vibe})")
                                },
                                onClick = {
                                    selectedTrackId = t.id
                                    showTrackMenu = false
                                }
                            )
                        }
                    }
                }

                Button(
                    onClick = { onExportMp4(edl.copy(trackId = selectedTrackId)) },
                    enabled = !isExporting,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isExporting) "${(exportProgress * 100).toInt()}%" else "Save MP4")
                }
            }
        }
    }
}

@Composable
private fun StoryAnimatedPhotoLayer(
    bitmap: ImageBitmap?,
    motion: ReelMotion,
    is3D: Boolean,
    durationMs: Int
) {
    if (bitmap == null) {
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF09090B)))
        return
    }

    val transition = rememberInfiniteTransition(label = "storyMotion")
    val animProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMs.coerceAtLeast(1800), easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "p"
    )

    if (is3D) {
        // Dual-layer 3D Parallax: soft blurred backdrop scales slower, crisp foreground layer separates in 3D space
        val blurEffect = remember {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                RenderEffect.createBlurEffect(26f, 26f, Shader.TileMode.CLAMP).asComposeRenderEffect()
            } else null
        }
        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val s = 1.04f + 0.05f * animProgress
                        scaleX = s
                        scaleY = s
                        translationX = -18f * animProgress
                        renderEffect = blurEffect
                    }
            )
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.92f)
                    .graphicsLayer {
                        val s = 1.02f + 0.14f * animProgress
                        scaleX = s
                        scaleY = s
                        translationX = 24f * (animProgress - 0.5f)
                        translationY = -16f * animProgress
                        rotationY = 2.5f * (animProgress - 0.5f)
                        cameraDistance = 16f * density
                    }
            )
        }
    } else {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    when (motion) {
                        ReelMotion.ZOOM_OUT -> {
                            val s = 1.15f - 0.14f * animProgress
                            scaleX = s; scaleY = s
                        }
                        ReelMotion.PAN_LEFT -> {
                            scaleX = 1.16f; scaleY = 1.16f
                            translationX = 36f * (0.5f - animProgress)
                        }
                        ReelMotion.PAN_RIGHT -> {
                            scaleX = 1.16f; scaleY = 1.16f
                            translationX = -36f * (0.5f - animProgress)
                        }
                        else -> {
                            val s = 1.0f + 0.15f * animProgress
                            scaleX = s; scaleY = s
                        }
                    }
                }
        )
    }
}

@Composable
private fun StoryVideoSlicePlayer(
    item: MediaItemEntity,
    startMs: Long,
    paused: Boolean,
    viewModel: VaultViewModel
) {
    val context = LocalContext.current
    var tempFile by remember(item.uuid) { mutableStateOf<File?>(null) }

    LaunchedEffect(item.uuid) {
        viewModel.repo.prepareDecryptedVideoTempFile(item).onSuccess { file ->
            tempFile = file
        }
    }

    val player = remember(tempFile) {
        tempFile?.let { file ->
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                volume = 0f // Background soundtrack carries Story mix cleanly
                prepare()
                if (startMs > 0L) seekTo(startMs)
                playWhenReady = true
            }
        }
    }

    LaunchedEffect(player, paused) {
        player?.playWhenReady = !paused
    }

    DisposableEffect(player, tempFile) {
        onDispose {
            player?.release()
            tempFile?.let { viewModel.repo.wipeStagingFile(it) }
        }
    }

    if (player != null) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    this.player = player
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    } else {
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF09090B)))
    }
}
