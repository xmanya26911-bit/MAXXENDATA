package com.example

import com.example.data.ai.MediaMetadataExtractor
import com.example.data.ai.MemoriesClusteringEngine
import com.example.data.ai.MusicTrackCatalog
import com.example.data.ai.NemotronAiClient
import com.example.data.ai.OfflinePlaceResolver
import com.example.data.db.MediaItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AiMemoriesAndMetadataTest {

    private fun makeMedia(
        uuid: String,
        dedup: String,
        ts: Long,
        place: String = "",
        burst: String = "",
        is3D: Boolean = false
    ) = MediaItemEntity(
        uuid = uuid,
        originalFilename = "IMG_$uuid.jpg",
        mimeType = "image/jpeg",
        captureTimestamp = ts,
        importedAt = ts + 86_400_000L * 60, // simulates importing 60 days later!
        originalSizeBytes = 2048L,
        encryptedSizeBytes = 2080L,
        thumbSizeBytes = 512L,
        dedupId = dedup,
        blobSha256 = "sha_$uuid",
        placeName = place,
        burstGroupId = burst,
        is3DCapable = is3D,
        aestheticScore = if (is3D) 0.9f else 0.7f
    )

    @Test
    fun `OfflinePlaceResolver maps coordinates without network`() {
        assertEquals("Goa, India", OfflinePlaceResolver.resolveOfflinePlaceName(15.2993, 74.124))
        assertEquals("Manali, India", OfflinePlaceResolver.resolveOfflinePlaceName(32.2432, 77.1892))
        assertEquals("", OfflinePlaceResolver.resolveOfflinePlaceName(null, null))
        assertEquals("", OfflinePlaceResolver.resolveOfflinePlaceName(0.0, 0.0))
    }

    @Test
    fun `MediaMetadataExtractor parses filename timestamps, EXIF dates, video dates and ISO 6709`() {
        val tsPhoto = MediaMetadataExtractor.parseTimestampFromFilename("IMG_20251014_183045.jpg")
        assertNotNull(tsPhoto)
        val cal = Calendar.getInstance().apply { timeInMillis = tsPhoto!! }
        assertEquals(2025, cal.get(Calendar.YEAR))
        assertEquals(Calendar.OCTOBER, cal.get(Calendar.MONTH))
        assertEquals(14, cal.get(Calendar.DAY_OF_MONTH))

        assertNotNull(MediaMetadataExtractor.parseTimestampFromFilename("VID-20251102-WA0004.mp4"))
        assertNotNull(MediaMetadataExtractor.parseExifDate("2025:09:20 17:45:10", "+05:30"))
        assertNotNull(MediaMetadataExtractor.parseVideoDate("2025-09-20T12:15:10Z"))

        val coords = MediaMetadataExtractor.parseIso6709("+15.2993+074.1240/")
        assertNotNull(coords)
        assertEquals(15.2993, coords!!.first, 0.0001)
    }

    @Test
    fun `MusicTrackCatalog bundles all 14 tracks with valid BPM beat grids`() {
        assertEquals(14, MusicTrackCatalog.tracks.size)
        MusicTrackCatalog.tracks.forEach { t ->
            assertTrue(t.beatsMs().size >= 10)
            val snapped = MusicTrackCatalog.snapDurationToBeats(2300L, t.bpm)
            assertTrue(snapped in 1400L..5000L)
        }
    }

    @Test
    fun `NemotronAiClient extractJsonBlock strips fenced markdown cleanly`() {
        val wrapped = "Here is the analysis:\n```json\n{\"category\":\"Bike\",\"tags\":[\"bike\",\"night\"]}\n```"
        val clean = NemotronAiClient.extractJsonBlock(wrapped)
        assertEquals("{\"category\":\"Bike\",\"tags\":[\"bike\",\"night\"]}", clean)
    }

    @Test
    fun `MemoriesClusteringEngine groups late-imported trips bursts and 3D showcase`() {
        val tripBase = 1760000000000L
        val items = listOf(
            makeMedia("1", "d1", tripBase, place = "Goa, India", burst = "burst_1", is3D = true),
            makeMedia("2", "d2", tripBase + 900L, place = "Goa, India", burst = "burst_1", is3D = true),
            makeMedia("3", "d3", tripBase + 1800L, place = "Goa, India", burst = "burst_1")
        )
        val clusters = MemoriesClusteringEngine.buildMemories(items, tripBase + 86_400_000L * 90)
        assertTrue(clusters.any { it.title.contains("Goa") })
        assertTrue(clusters.any { it.id == "burst_1" })
        assertTrue(clusters.any { it.id == "cinematic_3d_reel" })

        val edl = MemoriesClusteringEngine.buildDeterministicEdl(items, title = "Goa Cut")
        assertEquals(3, edl.clips.size)
        assertTrue(edl.totalDurationMs > 3000L)
    }
}
