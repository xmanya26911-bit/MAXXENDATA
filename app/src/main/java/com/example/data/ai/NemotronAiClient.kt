package com.example.data.ai

import android.util.Base64
import com.example.data.db.MediaItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AiVisionIndexResult(
    val category: String,
    val caption: String,
    val tags: List<String>,
    val aestheticScore: Float,
    val is3DCapable: Boolean,
    val subjectBox: List<Float>?,
    val highlightStartMs: Long,
    val highlightEndMs: Long
)

data class AiEndpointSettings(
    val enabled: Boolean,
    val baseUrl: String,
    val apiKey: String,
    val model: String
)

class NemotronAiClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    companion object {
        fun extractJsonBlock(raw: String): String {
            val trimmed = raw.trim()
            val fenceRegex = Regex("""```(?:json)?\s*([\s\S]*?)\s*```""", RegexOption.IGNORE_CASE)
            fenceRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it.trim() }
            val start = trimmed.indexOf('{')
            val end = trimmed.lastIndexOf('}')
            return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
        }
    }

    private fun callChatCompletions(
        cfg: AiEndpointSettings,
        messages: JSONArray,
        maxTokens: Int = 1800
    ): Pair<String, String> {
        require(cfg.enabled && cfg.apiKey.isNotBlank()) {
            "Configure AI API Key in Settings > AI Memories Studio first."
        }
        val cleanBase = cfg.baseUrl.trim().trimEnd('/')
        val bodyJson = JSONObject().apply {
            put("model", cfg.model.trim())
            put("max_tokens", maxTokens)
            put("temperature", 0.2)
            put("messages", messages)
        }
        val req = Request.Builder()
            .url("$cleanBase/chat/completions")
            .header("Authorization", "Bearer ${cfg.apiKey.trim()}")
            .header("Content-Type", "application/json")
            .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error("Nemotron API HTTP ${resp.code}: ${raw.take(220)}")
            }
            val parsed = JSONObject(raw)
            val modelUsed = parsed.optString("model", cfg.model)
            val choices = parsed.optJSONArray("choices")
            val msg = choices?.optJSONObject(0)?.optJSONObject("message")
            val content = msg?.optString("content", "").orEmpty()
            if (content.isBlank()) {
                error("Nemotron returned empty content (reasoning limit reached)")
            }
            return content to modelUsed
        }
    }

    suspend fun testConnection(cfg: AiEndpointSettings): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val t0 = System.currentTimeMillis()
            val messages = JSONArray().put(
                JSONObject().apply {
                    put("role", "user")
                    put("content", """Reply ONLY as JSON: {"status":"ready"}""")
                }
            )
            val (content, modelUsed) = callChatCompletions(cfg, messages, 500)
            val elapsed = System.currentTimeMillis() - t0
            val json = JSONObject(extractJsonBlock(content))
            val status = json.optString("status", "ok")
            "Connected to $modelUsed ($status, ${elapsed}ms)"
        }
    }

    suspend fun analyzeFrames(
        cfg: AiEndpointSettings,
        frames: List<Pair<Long, ByteArray>>,
        item: MediaItemEntity
    ): Result<AiVisionIndexResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(frames.isNotEmpty()) { "No visual frames to analyze" }
            val promptText = buildString {
                appendLine("You are the private vision indexer for MAXXENDATA encrypted gallery.")
                appendLine(
                    "Asset: \"${item.originalFilename}\" | Type: ${
                        if (item.isVideo) "VIDEO (${(item.durationMs / 1000L)}s)" else "PHOTO"
                    }${if (item.placeName.isNotBlank()) " | Place: ${item.placeName}" else ""}"
                )
                if (item.isVideo && frames.size > 1) {
                    val tsLabels = frames.joinToString(", ") { "${it.first / 1000L}s" }
                    appendLine("Sampled keyframes at: $tsLabels. Pick the best 2500-3500ms highlight window.")
                } else {
                    appendLine("Analyze this image cleanly for search, Memories highlight reels, and 3D parallax framing.")
                }
                appendLine(
                    """Return ONLY JSON: {"category":"1-2 words","caption":"concise 1-sentence description","tags":["5 to 8 lowercase tags"],"aestheticScore":0.82,"is3DCapable":true,"subjectBox":[0.25,0.2,0.5,0.6],"highlightStartMs":0,"highlightEndMs":3000}"""
                )
            }

            val contentArr = JSONArray().apply {
                put(JSONObject().apply {
                    put("type", "text")
                    put("text", promptText)
                })
                frames.take(4).forEach { (_, bytes) ->
                    val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    put(JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                    })
                }
            }

            val messages = JSONArray().put(
                JSONObject().apply {
                    put("role", "user")
                    put("content", contentArr)
                }
            )
            val (content, _) = callChatCompletions(cfg, messages, 1800)
            val obj = JSONObject(extractJsonBlock(content))

            val tags = mutableListOf<String>()
            val tagsArr = obj.optJSONArray("tags")
            if (tagsArr != null) {
                for (i in 0 until tagsArr.length()) {
                    val t = tagsArr.optString(i).lowercase().trim()
                    if (t.isNotBlank() && t !in tags) tags.add(t)
                }
            }

            val boxArr = obj.optJSONArray("subjectBox")
            val subjectBox = if (boxArr != null && boxArr.length() == 4) {
                listOf(
                    boxArr.optDouble(0, 0.25).toFloat().coerceIn(0f, 1f),
                    boxArr.optDouble(1, 0.2).toFloat().coerceIn(0f, 1f),
                    boxArr.optDouble(2, 0.5).toFloat().coerceIn(0.1f, 1f),
                    boxArr.optDouble(3, 0.6).toFloat().coerceIn(0.1f, 1f)
                )
            } else null

            val hlStart = obj.optLong("highlightStartMs", 0L).coerceAtLeast(0L)
            val hlEndRaw = obj.optLong("highlightEndMs", hlStart + 3000L)
            val hlEnd = if (hlEndRaw > hlStart) hlEndRaw else hlStart + 3000L

            AiVisionIndexResult(
                category = obj.optString("category", "Archive").trim().take(32),
                caption = obj.optString("caption", item.originalFilename).trim(),
                tags = tags.take(10),
                aestheticScore = obj.optDouble("aestheticScore", 0.65).toFloat().coerceIn(0f, 1f),
                is3DCapable = obj.optBoolean("is3DCapable", false),
                subjectBox = subjectBox,
                highlightStartMs = if (item.isVideo) hlStart else 0L,
                highlightEndMs = if (item.isVideo) hlEnd else 0L
            )
        }
    }

    suspend fun expandNaturalSearch(
        cfg: AiEndpointSettings,
        query: String,
        knownTags: List<String>
    ): List<String> = withContext(Dispatchers.IO) {
        val fallback = query.lowercase().split(Regex("\\s+")).filter { it.length >= 2 }
        if (!cfg.enabled || cfg.apiKey.isBlank() || query.isBlank()) return@withContext fallback
        runCatching {
            val prompt = buildString {
                appendLine("Expand this personal photo/video search query into matching lowercase tags & synonyms.")
                appendLine("Query: \"$query\"")
                appendLine("Known gallery vocabulary: ${knownTags.take(80).joinToString(", ")}")
                appendLine("""Return ONLY JSON: {"expandedTerms":["word1","word2"]}""")
            }
            val messages = JSONArray().put(
                JSONObject().apply {
                    put("role", "user")
                    put("content", prompt)
                }
            )
            val (content, _) = callChatCompletions(cfg, messages, 900)
            val arr = JSONObject(extractJsonBlock(content)).optJSONArray("expandedTerms")
            val out = mutableListOf<String>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val term = arr.optString(i).lowercase().trim()
                    if (term.isNotBlank() && term !in out) out.add(term)
                }
            }
            if (out.isNotEmpty()) out else fallback
        }.getOrElse { fallback }
    }

    suspend fun directHighlightReel(
        cfg: AiEndpointSettings,
        items: List<MediaItemEntity>,
        titleHint: String = "",
        prompt: String = "",
        preferredTrackId: String? = null
    ): AiDirectorEdl = withContext(Dispatchers.IO) {
        val fallback = MemoriesClusteringEngine.buildDeterministicEdl(
            items = items,
            title = titleHint.ifBlank { "MAXXENDATA Memory" },
            trackId = preferredTrackId,
            prompt = prompt
        )
        if (!cfg.enabled || cfg.apiKey.isBlank() || items.isEmpty()) return@withContext fallback

        runCatching {
            val itemArr = JSONArray()
            items.take(20).forEach { i ->
                itemArr.put(JSONObject().apply {
                    put("dedupId", i.dedupId)
                    put("type", if (i.isVideo) "video" else "photo")
                    put("place", i.placeName)
                    put("tags", JSONArray(i.aiTagsList().take(6)))
                    put("caption", i.aiCaption.ifBlank { i.originalFilename })
                    put("score", i.aestheticScore.toDouble())
                    put("is3D", i.is3DCapable)
                    put("isBurst", i.burstGroupId.isNotBlank())
                    put("durationMs", i.durationMs)
                    put("hlStart", i.highlightStartMs)
                    put("hlEnd", i.highlightEndMs)
                })
            }
            val songDesc = MusicTrackCatalog.tracks.joinToString(", ") {
                "${it.id} (${it.bpm} BPM ${it.vibe})"
            }
            val userPrompt = buildString {
                appendLine("You are an AI Highlight Film Director like Google Photos Creations.")
                appendLine("Prompt: \"${prompt.ifBlank { "Emotional highlight story reel" }}\"")
                appendLine("Available songs: $songDesc")
                appendLine("Pick 6 to 15 best non-duplicate clips from this JSON list, order them cleanly, choose motion (zoom_in, zoom_out, pan_left, pan_right, parallax_3d, burst_loop, video) and transition (crossfade, beat_flash, zoom_cut, slide).")
                appendLine("Items: $itemArr")
                appendLine("""Return ONLY JSON: {"title":"2-4 word title","subtitle":"Short subtitle","trackId":"song_sunflower","clips":[{"dedupId":"...","durationMs":2200,"trimStartMs":0,"trimEndMs":2200,"motion":"zoom_in","transition":"beat_flash","caption":""}]}""")
            }
            val messages = JSONArray().put(
                JSONObject().apply {
                    put("role", "user")
                    put("content", userPrompt)
                }
            )
            val (content, _) = callChatCompletions(cfg, messages, 2000)
            val parsed = JSONObject(extractJsonBlock(content))
            val byDedup = items.associateBy { it.dedupId.lowercase() }
            val trackId = parsed.optString("trackId", fallback.trackId)
                .takeIf { id -> MusicTrackCatalog.tracks.any { it.id == id } } ?: fallback.trackId
            val track = MusicTrackCatalog.getOrDefault(trackId)

            val rawClips = parsed.optJSONArray("clips") ?: return@withContext fallback
            val outClips = mutableListOf<AiDirectorClip>()
            for (idx in 0 until rawClips.length()) {
                val cObj = rawClips.optJSONObject(idx) ?: continue
                val dId = cObj.optString("dedupId", "").trim().lowercase()
                val item = byDedup[dId] ?: continue
                val snappedDur = MusicTrackCatalog.snapDurationToBeats(
                    cObj.optLong("durationMs", 2400L).coerceAtLeast(1200L),
                    track.bpm
                )
                val trimStart = if (item.isVideo) {
                    cObj.optLong("trimStartMs", item.highlightStartMs).coerceAtLeast(0L)
                } else 0L
                outClips.add(
                    AiDirectorClip(
                        uuid = item.uuid,
                        dedupId = item.dedupId,
                        durationMs = snappedDur,
                        trimStartMs = trimStart,
                        trimEndMs = if (item.isVideo) trimStart + snappedDur else 0L,
                        motion = ReelMotion.fromWire(
                            cObj.optString("motion"),
                            item.isVideo,
                            item.is3DCapable,
                            item.burstGroupId.isNotBlank()
                        ),
                        transition = cObj.optString("transition", "crossfade"),
                        caption = cObj.optString("caption", item.aiCaption)
                    )
                )
            }
            if (outClips.isEmpty()) fallback else AiDirectorEdl(
                title = parsed.optString("title", fallback.title).trim().take(48),
                subtitle = parsed.optString("subtitle", fallback.subtitle).trim().take(72),
                trackId = trackId,
                clips = outClips
            )
        }.getOrElse { fallback }
    }
}
