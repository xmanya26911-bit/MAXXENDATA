package com.example.data.ai

import android.content.Context
import android.graphics.Matrix
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.crypto.VaultCrypto
import com.example.data.db.MediaItemEntity
import com.example.data.repository.ImportResult
import com.example.data.repository.MediaImporter
import com.example.data.repository.VaultSessionManager
import com.example.storage.VaultStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class HighlightReelExporter(
    private val context: Context,
    private val storageManager: VaultStorageManager,
    private val sessionManager: VaultSessionManager,
    private val mediaImporter: MediaImporter
) {

    @OptIn(UnstableApi::class)
    suspend fun exportEdlToVaultMp4(
        edl: AiDirectorEdl,
        itemsByDedup: Map<String, MediaItemEntity>,
        ensureLocal: suspend (MediaItemEntity) -> Result<File>,
        onProgress: (Float) -> Unit
    ): Result<MediaItemEntity> = withContext(Dispatchers.IO) {
        val masterKey = sessionManager.getMasterKeyCopy()
            ?: return@withContext Result.failure(IllegalStateException("Vault is locked"))

        val workDir = File(storageManager.stagingDir(), "reel_${System.currentTimeMillis()}").apply {
            mkdirs()
        }

        try {
            val videoEditedItems = mutableListOf<EditedMediaItem>()
            var totalDurationUs = 0L

            val clips = edl.clips.filter { itemsByDedup.containsKey(it.dedupId) }.take(16)
            require(clips.isNotEmpty()) { "No valid clips selected for reel" }

            clips.forEachIndexed { idx, clip ->
                val item = itemsByDedup[clip.dedupId]!!
                val blobFile = ensureLocal(item).getOrElse { return@forEachIndexed }
                if (!blobFile.exists()) return@forEachIndexed

                val ext = if (item.isVideo) "mp4" else "jpg"
                val plainFile = File(workDir, "src_${idx}_${clip.dedupId.take(8)}.$ext")
                VaultCrypto.decryptMxdFileToFile(blobFile, plainFile, masterKey)

                val durMs = clip.durationMs.coerceIn(1200L, 5000L)
                val durUs = durMs * 1000L

                if (item.isVideo) {
                    val clipEndMs = (clip.trimStartMs + durMs).coerceAtLeast(clip.trimStartMs + 1000L)
                    val mediaItem = MediaItem.Builder()
                        .setUri(Uri.fromFile(plainFile))
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(clip.trimStartMs)
                                .setEndPositionMs(clipEndMs)
                                .build()
                        )
                        .build()
                    val edited = EditedMediaItem.Builder(mediaItem)
                        .setRemoveAudio(true)
                        .build()
                    videoEditedItems.add(edited)
                    totalDurationUs += durUs
                } else {
                    val motionEffect = buildMotionEffect(clip.motion, durUs)
                    val mediaItem = MediaItem.Builder()
                        .setUri(Uri.fromFile(plainFile))
                        .setImageDurationMs(durMs)
                        .build()
                    val edited = EditedMediaItem.Builder(mediaItem)
                        .setFrameRate(30)
                        .setDurationUs(durUs)
                        .setEffects(Effects(emptyList(), listOf<Effect>(motionEffect)))
                        .build()
                    videoEditedItems.add(edited)
                    totalDurationUs += durUs
                }
            }

            require(videoEditedItems.isNotEmpty()) { "Could not prepare any reel segments" }

            val videoSeq = EditedMediaItemSequence.Builder(videoEditedItems).build()
            val track = MusicTrackCatalog.getOrDefault(edl.trackId)
            val totalVideoMs = (totalDurationUs / 1000L).coerceAtLeast(1500L)
            val audioUri = Uri.parse("android.resource://${context.packageName}/${track.rawResId}")

            // Build repeating audio chunks trimmed exactly to total reel length
            val audioEditedItems = mutableListOf<EditedMediaItem>()
            var remainingMs = totalVideoMs
            val chunkBaseDur = track.durationMs.coerceAtLeast(5000L)
            while (remainingMs > 0L) {
                val segDur = minOf(remainingMs, chunkBaseDur)
                val aMedia = MediaItem.Builder()
                    .setUri(audioUri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(0L)
                            .setEndPositionMs(segDur)
                            .build()
                    )
                    .build()
                audioEditedItems.add(
                    EditedMediaItem.Builder(aMedia)
                        .setRemoveVideo(true)
                        .build()
                )
                remainingMs -= segDur
            }
            val audioSeq = EditedMediaItemSequence.Builder(audioEditedItems).build()

            val composition = Composition.Builder(listOf(videoSeq, audioSeq)).build()
            val cleanTitle = edl.title.replace(Regex("[^a-zA-Z0-9_\\- ]"), "").trim().replace(" ", "_")
                .ifBlank { "Memory_Reel" }
            val outMp4 = File(workDir, "${cleanTitle}_${System.currentTimeMillis()}.mp4")

            runTransformerOnMain(composition, outMp4, onProgress)

            val importRes = mediaImporter.importLocalTempCapture(
                tempPlainFile = outMp4,
                filename = "${cleanTitle}.mp4",
                mimeType = "video/mp4"
            )
            when (importRes) {
                is ImportResult.Imported -> Result.success(importRes.item)
                is ImportResult.DuplicateSkipped -> Result.failure(IllegalStateException("Reel already in vault"))
                is ImportResult.Failed -> Result.failure(IllegalStateException(importRes.reason))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            VaultCrypto.secureZero(masterKey)
            workDir.listFiles()?.forEach { VaultCrypto.secureWipeFile(it) }
            workDir.deleteRecursively()
        }
    }

    @OptIn(UnstableApi::class)
    private fun buildMotionEffect(motion: ReelMotion, durationUs: Long): MatrixTransformation {
        val safeDur = durationUs.coerceAtLeast(1_000_000L).toFloat()
        return MatrixTransformation { ptsUs ->
            val p = (ptsUs.toFloat() / safeDur).coerceIn(0f, 1f)
            val m = Matrix()
            when (motion) {
                ReelMotion.ZOOM_IN -> {
                    val s = 1.0f + 0.14f * p
                    m.setScale(s, s)
                }
                ReelMotion.ZOOM_OUT -> {
                    val s = 1.15f - 0.14f * p
                    m.setScale(s, s)
                }
                ReelMotion.PAN_LEFT -> {
                    val s = 1.14f
                    m.setScale(s, s)
                    m.postTranslate(0.06f - 0.12f * p, 0f)
                }
                ReelMotion.PAN_RIGHT -> {
                    val s = 1.14f
                    m.setScale(s, s)
                    m.postTranslate(-0.06f + 0.12f * p, 0f)
                }
                ReelMotion.PARALLAX_3D -> {
                    val s = 1.05f + 0.15f * p
                    val dx = 0.03f * kotlin.math.sin(p * Math.PI).toFloat()
                    m.setScale(s, s)
                    m.postTranslate(dx, -0.02f * p)
                }
                ReelMotion.BURST_LOOP, ReelMotion.VIDEO -> {
                    m.setScale(1.04f, 1.04f)
                }
            }
            m
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun runTransformerOnMain(
        composition: Composition,
        outputFile: File,
        onProgress: (Float) -> Unit
    ) {
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Unit> { cont ->
                val handler = Handler(Looper.getMainLooper())
                var transformer: Transformer? = null
                val progressHolder = ProgressHolder()

                val poller = object : Runnable {
                    override fun run() {
                        val t = transformer ?: return
                        if (t.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress((progressHolder.progress / 100f).coerceIn(0f, 0.99f))
                        }
                        if (cont.isActive) {
                            handler.postDelayed(this, 180L)
                        }
                    }
                }

                transformer = Transformer.Builder(context)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            handler.removeCallbacks(poller)
                            onProgress(1f)
                            if (cont.isActive) cont.resume(Unit)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            handler.removeCallbacks(poller)
                            if (cont.isActive) cont.resumeWithException(exportException)
                        }
                    })
                    .build()

                transformer.start(composition, outputFile.absolutePath)
                handler.post(poller)

                cont.invokeOnCancellation {
                    handler.removeCallbacks(poller)
                    transformer.cancel()
                }
            }
        }
    }
}
