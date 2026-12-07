package com.example.data.ai

import androidx.annotation.RawRes
import com.example.R
import com.example.data.db.MediaItemEntity
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class MusicTrackMeta(
    val id: String,
    val title: String,
    val artist: String,
    val vibe: String,
    val bpm: Int,
    val durationMs: Long,
    @RawRes val rawResId: Int
) {
    fun beatsMs(): List<Long> {
        val step = (60_000.0 / bpm).roundToLong().coerceAtLeast(300L)
        val out = mutableListOf<Long>()
        var t = 0L
        val limit = durationMs.coerceAtMost(60_000L)
        while (t <= limit) {
            out.add(t)
            t += step
        }
        return out
    }
}

object MusicTrackCatalog {

    val tracks: List<MusicTrackMeta> = listOf(
        MusicTrackMeta("song_sunflower", "Sunflower", "Sakura Girl", "Sunny Upbeat Travel", 112, 156_000L, R.raw.song_sunflower),
        MusicTrackMeta("song_walk_around", "Walk Around", "Roa Music", "Tropical Roadtrip Vlog", 118, 206_800L, R.raw.song_walk_around),
        MusicTrackMeta("song_colorful_flowers", "Colorful Flowers", "Tokyo Music Walker", "Aesthetic Sunset Chill", 96, 243_600L, R.raw.song_colorful_flowers),
        MusicTrackMeta("song_warm_memories", "Warm Memories", "Keys of Moon", "Emotional Piano Throwback", 84, 126_600L, R.raw.song_warm_memories),
        MusicTrackMeta("song_morning_lofi", "Morning Routine", "Ghostrifter / Lo-Fi", "Chill Lo-Fi Everyday", 86, 120_100L, R.raw.song_morning_lofi),
        MusicTrackMeta("song_sweet_dreams", "Sweet Dreams", "BatchBug", "Dreamy Soft Warmth", 90, 127_000L, R.raw.song_sweet_dreams),
        MusicTrackMeta("song_moonlight", "Moonlight", "Scott Buckley", "Cinematic Night & Depth", 82, 254_300L, R.raw.song_moonlight),
        MusicTrackMeta("song_sleeping_alone", "Sleeping Alone", "Chosic Select", "Late Night Mood", 98, 119_200L, R.raw.song_sleeping_alone),
        MusicTrackMeta("song_heroic", "Heroic", "Chosic Select", "Fast Action & Rides", 128, 120_000L, R.raw.song_heroic),
        MusicTrackMeta("song_heroism", "Heroism", "MaxKoMusic", "Epic Mountains & Panorama", 120, 137_000L, R.raw.song_heroism),
        MusicTrackMeta("song_christmas_stars", "Little Stars", "Chosic Select", "Cozy Festive Winter", 94, 127_500L, R.raw.song_christmas_stars),
        MusicTrackMeta("song_halloween_night", "Kids Night", "Chosic Select", "Playful Party", 116, 126_100L, R.raw.song_halloween_night),
        MusicTrackMeta("song_investigations", "Investigations", "Kevin MacLeod", "Quirky Street & Behind-the-Scenes", 108, 93_800L, R.raw.song_investigations),
        MusicTrackMeta("song_silly_intro", "Silly Intro", "Alexander Nakarada", "Fun Snappy Bursts", 126, 24_900L, R.raw.song_silly_intro)
    )

    private val byId = tracks.associateBy { it.id }

    fun getOrDefault(trackId: String?): MusicTrackMeta =
        trackId?.let { byId[it] } ?: tracks.first()

    fun snapDurationToBeats(rawMs: Long, bpm: Int): Long {
        val beatMs = 60_000.0 / bpm.coerceAtLeast(60)
        val bars = ((rawMs / (beatMs * 2.0)).roundToInt() * 2).coerceAtLeast(2)
        return (bars * beatMs).roundToLong().coerceIn(1400L, 5000L)
    }

    fun pickTrackForItems(items: List<MediaItemEntity>, hint: String = ""): String {
        val text = buildString {
            append(hint.lowercase())
            items.forEach { i ->
                append(' ')
                append(i.aiTagsJson.lowercase())
                append(' ')
                append(i.aiCategory.lowercase())
                append(' ')
                append(i.aiCaption.lowercase())
                append(' ')
                append(i.placeName.lowercase())
            }
        }
        return when {
            Regex("bike|motorcycle|car|drift|hype|fast|action|sport|ride").containsMatchIn(text) -> "song_heroic"
            Regex("mountain|alpine|epic|snow|leh|manali|hero").containsMatchIn(text) -> "song_heroism"
            Regex("night|neon|moon|dark|evening|dusk").containsMatchIn(text) -> "song_moonlight"
            Regex("christmas|winter|festive|tree|lights|holiday").containsMatchIn(text) -> "song_christmas_stars"
            Regex("halloween|spooky|party|costume").containsMatchIn(text) -> "song_halloween_night"
            Regex("beach|coast|trip|ocean|goa|travel|summer|sunny").containsMatchIn(text) -> "song_walk_around"
            Regex("flower|garden|nature|sunset|aesthetic").containsMatchIn(text) -> "song_colorful_flowers"
            Regex("portrait|family|memory|wedding|throwback").containsMatchIn(text) -> "song_warm_memories"
            Regex("pet|dog|cat|funny|silly|burst").containsMatchIn(text) -> "song_silly_intro"
            else -> "song_sunflower"
        }
    }
}
