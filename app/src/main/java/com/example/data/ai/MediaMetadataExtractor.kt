package com.example.data.ai

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class ExtractedMediaDetails(
    val captureTimestamp: Long? = null,
    val subSecTimeMs: Int = 0,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val placeName: String = "",
    val cameraModel: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L
)

object MediaMetadataExtractor {

    private const val MIN_VALID_TS = 788918400000L // 1995-01-01 UTC
    private val FULL_NAME_REGEX = Regex(
        """(19\d{2}|20\d{2})[-_]?([01]\d)[-_]?([0-3]\d)[T_\-.\s]([0-2]\d)[:_\-.]?([0-5]\d)[:_\-.]?([0-5]\d)"""
    )
    private val DATE_ONLY_REGEX = Regex(
        """(?:IMG|VID|PXL|MVIMG|DSC|Snapshot)[_-]?(19\d{2}|20\d{2})([01]\d)([0-3]\d)""",
        RegexOption.IGNORE_CASE
    )
    private val ISO_6709_REGEX = Regex("""^([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""")

    private fun isSaneTimestamp(ts: Long?): Boolean {
        if (ts == null) return false
        return ts >= MIN_VALID_TS && ts <= System.currentTimeMillis() + 2L * 24 * 60 * 60 * 1000
    }

    fun parseTimestampFromFilename(filename: String): Long? {
        val base = filename.substringAfterLast('/').substringAfterLast('\\')
        FULL_NAME_REGEX.find(base)?.let { m ->
            val cal = Calendar.getInstance().apply {
                set(
                    m.groupValues[1].toInt(),
                    m.groupValues[2].toInt() - 1,
                    m.groupValues[3].toInt(),
                    m.groupValues[4].toInt(),
                    m.groupValues[5].toInt(),
                    m.groupValues[6].toInt()
                )
                set(Calendar.MILLISECOND, 0)
            }
            if (isSaneTimestamp(cal.timeInMillis)) return cal.timeInMillis
        }
        DATE_ONLY_REGEX.find(base)?.let { m ->
            val cal = Calendar.getInstance().apply {
                set(
                    m.groupValues[1].toInt(),
                    m.groupValues[2].toInt() - 1,
                    m.groupValues[3].toInt(),
                    12, 0, 0
                )
                set(Calendar.MILLISECOND, 0)
            }
            if (isSaneTimestamp(cal.timeInMillis)) return cal.timeInMillis
        }
        return null
    }

    fun parseExifDate(dateStr: String?, offsetStr: String?): Long? {
        if (dateStr.isNullOrBlank()) return null
        val clean = dateStr.trim().replace("\u0000", "")
        val fmt = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
        if (!offsetStr.isNullOrBlank() && Regex("""[+-]\d{2}:\d{2}""").matches(offsetStr.trim())) {
            fmt.timeZone = TimeZone.getTimeZone("GMT${offsetStr.trim()}")
        }
        val parsed = runCatching { fmt.parse(clean)?.time }.getOrNull()
        return if (isSaneTimestamp(parsed)) parsed else null
    }

    fun parseVideoDate(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val clean = raw.trim()
        val formats = listOf(
            "yyyyMMdd'T'HHmmss.SSS'Z'",
            "yyyyMMdd'T'HHmmss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (pattern in formats) {
            val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                if (pattern.endsWith("'Z'")) timeZone = TimeZone.getTimeZone("UTC")
            }
            val ts = runCatching { fmt.parse(clean)?.time }.getOrNull()
            if (isSaneTimestamp(ts)) return ts
        }
        return null
    }

    fun parseIso6709(raw: String?): Pair<Double, Double>? {
        if (raw.isNullOrBlank()) return null
        val m = ISO_6709_REGEX.find(raw.trim()) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lon = m.groupValues[2].toDoubleOrNull() ?: return null
        if (!lat.isFinite() || !lon.isFinite() || kotlin.math.abs(lat) > 90.0 || kotlin.math.abs(lon) > 180.0) {
            return null
        }
        if (lat == 0.0 && lon == 0.0) return null
        return lat to lon
    }

    fun extractFromPhotoStream(stream: InputStream, filename: String): ExtractedMediaDetails {
        return runCatching {
            val exif = ExifInterface(stream)
            val dateOrig = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            val dateDig = exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
            val dateMod = exif.getAttribute(ExifInterface.TAG_DATETIME)
            val offOrig = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
            val baseTs = parseExifDate(dateOrig, offOrig)
                ?: parseExifDate(dateDig, offOrig)
                ?: parseExifDate(dateMod, null)
                ?: parseTimestampFromFilename(filename)

            val subSecRaw = exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL)
                ?.filter { it.isDigit() }
            val subMs = if (!subSecRaw.isNullOrEmpty()) {
                ("0.$subSecRaw".toDoubleOrNull()?.times(1000.0))?.toInt() ?: 0
            } else 0

            val latLong = exif.latLong
            val lat = latLong?.getOrNull(0)
            val lon = latLong?.getOrNull(1)
            val place = OfflinePlaceResolver.resolveOfflinePlaceName(lat, lon)

            val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
            val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
            val camera = when {
                model.isNotEmpty() && make.isNotEmpty() && !model.lowercase().startsWith(make.lowercase()) -> "$make $model"
                model.isNotEmpty() -> model
                else -> make
            }

            val width = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
            val height = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)

            ExtractedMediaDetails(
                captureTimestamp = baseTs?.plus(subMs),
                subSecTimeMs = subMs,
                latitude = lat,
                longitude = lon,
                placeName = place,
                cameraModel = camera,
                width = width,
                height = height
            )
        }.getOrElse {
            ExtractedMediaDetails(captureTimestamp = parseTimestampFromFilename(filename))
        }
    }

    fun extractFromUri(context: Context, uri: Uri, filename: String, isVideo: Boolean): ExtractedMediaDetails {
        if (!isVideo) {
            return context.contentResolver.openInputStream(uri)?.use { stream ->
                extractFromPhotoStream(stream, filename)
            } ?: ExtractedMediaDetails(captureTimestamp = parseTimestampFromFilename(filename))
        }

        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            extractFromRetriever(retriever, filename)
        } catch (_: Throwable) {
            ExtractedMediaDetails(captureTimestamp = parseTimestampFromFilename(filename))
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun extractFromPlainFile(file: File, filename: String, isVideo: Boolean): ExtractedMediaDetails {
        if (!isVideo) {
            return FileInputStream(file).use { fis ->
                extractFromPhotoStream(fis, filename)
            }
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            extractFromRetriever(retriever, filename)
        } catch (_: Throwable) {
            ExtractedMediaDetails(captureTimestamp = parseTimestampFromFilename(filename))
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractFromRetriever(retriever: MediaMetadataRetriever, filename: String): ExtractedMediaDetails {
        val ts = parseVideoDate(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE))
            ?: parseTimestampFromFilename(filename)
        val coords = parseIso6709(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION))
        val place = OfflinePlaceResolver.resolveOfflinePlaceName(coords?.first, coords?.second)
        val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        return ExtractedMediaDetails(
            captureTimestamp = ts,
            latitude = coords?.first,
            longitude = coords?.second,
            placeName = place,
            width = w,
            height = h,
            durationMs = dur
        )
    }
}
