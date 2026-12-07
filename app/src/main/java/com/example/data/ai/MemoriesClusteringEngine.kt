package com.example.data.ai

import com.example.data.db.MediaItemEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

enum class MemoryKind {
    TRIP,
    ON_THIS_DAY,
    BURST,
    CINEMATIC_3D,
    THEME,
    CUSTOM
}

data class MemoryCluster(
    val id: String,
    val kind: MemoryKind,
    val title: String,
    val subtitle: String,
    val dateLabel: String,
    val coverUuid: String,
    val coverDedupId: String,
    val items: List<MediaItemEntity>,
    val suggestedTrackId: String
)

enum class ReelMotion {
    ZOOM_IN,
    ZOOM_OUT,
    PAN_LEFT,
    PAN_RIGHT,
    PARALLAX_3D,
    BURST_LOOP,
    VIDEO;

    companion object {
        fun fromWire(raw: String?, isVideo: Boolean, is3D: Boolean, isBurst: Boolean): ReelMotion {
            if (isVideo) return VIDEO
            if (isBurst) return BURST_LOOP
            return when (raw?.lowercase()?.trim()) {
                "zoom_out" -> ZOOM_OUT
                "pan_left" -> PAN_LEFT
                "pan_right" -> PAN_RIGHT
                "parallax_3d" -> PARALLAX_3D
                "burst_loop" -> BURST_LOOP
                "zoom_in" -> ZOOM_IN
                else -> if (is3D) PARALLAX_3D else ZOOM_IN
            }
        }
    }
}

data class AiDirectorClip(
    val uuid: String,
    val dedupId: String,
    val durationMs: Long,
    val trimStartMs: Long,
    val trimEndMs: Long,
    val motion: ReelMotion,
    val transition: String,
    val caption: String
)

data class AiDirectorEdl(
    val title: String,
    val subtitle: String,
    val trackId: String,
    val clips: List<AiDirectorClip>
) {
    val totalDurationMs: Long get() = clips.sumOf { it.durationMs }
}

object MemoriesClusteringEngine {

    private const val MAX_TRIP_GAP_MS = 40L * 60 * 60 * 1000
    private const val MAX_SAME_PLACE_GAP_MS = 72L * 60 * 60 * 1000

    private fun rankItem(item: MediaItemEntity): Float {
        var score = item.aestheticScore
        if (item.isVideo) score += 0.08f
        if (item.aiCaption.isNotBlank()) score += 0.05f
        return score
    }

    private fun formatDateSpan(startMs: Long, endMs: Long): String {
        val shortFmt = SimpleDateFormat("MMM d", Locale.US)
        val fullFmt = SimpleDateFormat("MMM d, yyyy", Locale.US)
        val s1 = fullFmt.format(Date(startMs))
        val s2 = fullFmt.format(Date(endMs))
        return if (s1 == s2) s1 else "${shortFmt.format(Date(startMs))} – $s2"
    }

    fun buildMemories(allItems: List<MediaItemEntity>, nowMs: Long = System.currentTimeMillis()): List<MemoryCluster> {
        if (allItems.isEmpty()) return emptyList()
        val sorted = allItems.sortedBy { it.captureTimestamp }
        val clusters = mutableListOf<MemoryCluster>()

        // 1. Trip / Date-Gap Clustering
        val tripGroups = mutableListOf<MutableList<MediaItemEntity>>()
        var current = mutableListOf<MediaItemEntity>()
        for (item in sorted) {
            if (current.isEmpty()) {
                current.add(item)
                continue
            }
            val prev = current.last()
            val gap = abs(item.captureTimestamp - prev.captureTimestamp)
            val samePlace = item.placeName.isNotBlank() && item.placeName == prev.placeName
            if (gap <= MAX_TRIP_GAP_MS || (samePlace && gap <= MAX_SAME_PLACE_GAP_MS)) {
                current.add(item)
            } else {
                tripGroups.add(current)
                current = mutableListOf(item)
            }
        }
        if (current.isNotEmpty()) tripGroups.add(current)

        tripGroups
            .filter { it.size >= 2 }
            .sortedByDescending { it.last().captureTimestamp }
            .take(6)
            .forEachIndexed { idx, group ->
                val topSlice = group
                    .sortedByDescending { rankItem(it) }
                    .take(16)
                    .sortedBy { it.captureTimestamp }
                val mainPlace = group.mapNotNull {
                    it.placeName.substringBefore(',').trim().takeIf { p -> p.isNotEmpty() }
                }.firstOrNull()
                val topCategory = group.firstOrNull { it.aiCategory.isNotBlank() }?.aiCategory
                val title = when {
                    !mainPlace.isNullOrBlank() -> "Moments in $mainPlace"
                    !topCategory.isNullOrBlank() -> "$topCategory Collection"
                    else -> "Timeline Story #${idx + 1}"
                }
                clusters.add(
                    MemoryCluster(
                        id = "trip_${group.first().captureTimestamp}_${topSlice.first().dedupId.take(8)}",
                        kind = MemoryKind.TRIP,
                        title = title,
                        subtitle = "${group.size} moments${if (!mainPlace.isNullOrBlank()) " • $mainPlace" else ""}",
                        dateLabel = formatDateSpan(group.first().captureTimestamp, group.last().captureTimestamp),
                        coverUuid = topSlice.first().uuid,
                        coverDedupId = topSlice.first().dedupId,
                        items = topSlice,
                        suggestedTrackId = MusicTrackCatalog.pickTrackForItems(topSlice, title)
                    )
                )
            }

        // 2. On This Day Throwback
        val calNow = Calendar.getInstance().apply { timeInMillis = nowMs }
        val nowMonth = calNow.get(Calendar.MONTH)
        val nowDay = calNow.get(Calendar.DAY_OF_MONTH)
        val calItem = Calendar.getInstance()
        val onThisDay = sorted.filter { item ->
            val daysOld = (nowMs - item.captureTimestamp) / (24L * 60 * 60 * 1000)
            calItem.timeInMillis = item.captureTimestamp
            daysOld >= 28 &&
                calItem.get(Calendar.MONTH) == nowMonth &&
                abs(calItem.get(Calendar.DAY_OF_MONTH) - nowDay) <= 2
        }
        if (onThisDay.isNotEmpty()) {
            val cover = onThisDay.maxByOrNull { rankItem(it) } ?: onThisDay.first()
            clusters.add(
                0,
                MemoryCluster(
                    id = "otd_${nowMonth + 1}_$nowDay",
                    kind = MemoryKind.ON_THIS_DAY,
                    title = "On This Day",
                    subtitle = "${onThisDay.size} throwback moment(s)",
                    dateLabel = SimpleDateFormat("MMM d", Locale.US).format(Date(nowMs)),
                    coverUuid = cover.uuid,
                    coverDedupId = cover.dedupId,
                    items = onThisDay.take(16),
                    suggestedTrackId = "song_warm_memories"
                )
            )
        }

        // 3. Burst Animations (>=3 rapid shots)
        sorted.filter { it.burstGroupId.isNotBlank() }
            .groupBy { it.burstGroupId }
            .entries
            .filter { it.value.size >= 3 }
            .take(3)
            .forEachIndexed { idx, (burstId, frames) ->
                val ordered = frames.sortedBy { it.captureTimestamp }
                clusters.add(
                    MemoryCluster(
                        id = burstId,
                        kind = MemoryKind.BURST,
                        title = "Burst Motion #${idx + 1}",
                        subtitle = "${ordered.size} rapid frames • Instant Loop",
                        dateLabel = formatDateSpan(ordered.first().captureTimestamp, ordered.last().captureTimestamp),
                        coverUuid = ordered.first().uuid,
                        coverDedupId = ordered.first().dedupId,
                        items = ordered,
                        suggestedTrackId = "song_silly_intro"
                    )
                )
            }

        // 4. Cinematic 3D Showcase
        val depthReady = sorted
            .filter { !it.isVideo && (it.is3DCapable || it.aestheticScore >= 0.72f) }
            .sortedByDescending { rankItem(it) }
        if (depthReady.size >= 2) {
            val slice = depthReady.take(12)
            clusters.add(
                MemoryCluster(
                    id = "cinematic_3d_reel",
                    kind = MemoryKind.CINEMATIC_3D,
                    title = "Cinematic 3D Depth",
                    subtitle = "${slice.size} parallax showcase photos",
                    dateLabel = "3D Depth Parallax",
                    coverUuid = slice.first().uuid,
                    coverDedupId = slice.first().dedupId,
                    items = slice,
                    suggestedTrackId = "song_moonlight"
                )
            )
        }

        // 5. Fallback Highlights
        if (clusters.isEmpty()) {
            val top = sorted.sortedByDescending { rankItem(it) }.take(15)
            clusters.add(
                MemoryCluster(
                    id = "vault_highlights",
                    kind = MemoryKind.THEME,
                    title = "Vault Highlights",
                    subtitle = "${top.size} curated moments",
                    dateLabel = formatDateSpan(top.minOf { it.captureTimestamp }, top.maxOf { it.captureTimestamp }),
                    coverUuid = top.first().uuid,
                    coverDedupId = top.first().dedupId,
                    items = top,
                    suggestedTrackId = MusicTrackCatalog.pickTrackForItems(top)
                )
            )
        }

        return clusters
    }

    fun buildDeterministicEdl(
        items: List<MediaItemEntity>,
        title: String = "MAXXENDATA Memory",
        subtitle: String = "",
        trackId: String? = null,
        prompt: String = ""
    ): AiDirectorEdl {
        val chosenTrackId = trackId?.takeIf { it.isNotBlank() }
            ?: MusicTrackCatalog.pickTrackForItems(items, prompt)
        val track = MusicTrackCatalog.getOrDefault(chosenTrackId)
        val ordered = items.sortedBy { it.captureTimestamp }.take(18)
        val motions = listOf(ReelMotion.ZOOM_IN, ReelMotion.PAN_LEFT, ReelMotion.ZOOM_OUT, ReelMotion.PAN_RIGHT)
        val transitions = listOf("crossfade", "beat_flash", "zoom_cut", "slide")

        val clips = ordered.mapIndexed { idx, item ->
            when {
                item.burstGroupId.isNotBlank() -> {
                    AiDirectorClip(
                        uuid = item.uuid,
                        dedupId = item.dedupId,
                        durationMs = MusicTrackCatalog.snapDurationToBeats(1600L, track.bpm),
                        trimStartMs = 0L,
                        trimEndMs = 0L,
                        motion = ReelMotion.BURST_LOOP,
                        transition = "beat_flash",
                        caption = item.aiCaption
                    )
                }
                item.isVideo -> {
                    val start = item.highlightStartMs.coerceAtLeast(0L)
                    val rawDur = when {
                        item.highlightEndMs > start -> item.highlightEndMs - start
                        item.durationMs > 0L -> item.durationMs.coerceAtMost(3500L)
                        else -> 2800L
                    }
                    val snapped = MusicTrackCatalog.snapDurationToBeats(rawDur, track.bpm)
                    AiDirectorClip(
                        uuid = item.uuid,
                        dedupId = item.dedupId,
                        durationMs = snapped,
                        trimStartMs = start,
                        trimEndMs = start + snapped,
                        motion = ReelMotion.VIDEO,
                        transition = transitions[idx % transitions.lengthIfAny()],
                        caption = item.aiCaption
                    )
                }
                else -> {
                    val use3d = item.is3DCapable || item.aestheticScore >= 0.72f
                    AiDirectorClip(
                        uuid = item.uuid,
                        dedupId = item.dedupId,
                        durationMs = MusicTrackCatalog.snapDurationToBeats(2400L, track.bpm),
                        trimStartMs = 0L,
                        trimEndMs = 0L,
                        motion = if (use3d) ReelMotion.PARALLAX_3D else motions[idx % motions.size],
                        transition = if (idx == 0) "crossfade" else transitions[idx % transitions.size],
                        caption = item.aiCaption
                    )
                }
            }
        }

        return AiDirectorEdl(
            title = title,
            subtitle = subtitle.ifBlank { "${clips.size} moments • ${track.title}" },
            trackId = track.id,
            clips = clips
        )
    }

    private fun List<String>.lengthIfAny(): Int = size.coerceAtLeast(1)
}
