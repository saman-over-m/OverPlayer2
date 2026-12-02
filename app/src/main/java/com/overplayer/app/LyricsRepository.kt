package com.overplayer.app

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Online-first lyrics lookup with a durable on-device cache. */
data class LyricWord(val text: String, val startMs: Long, val endMs: Long)
data class LyricLine(val text: String, val startMs: Long?, val endMs: Long?, val words: List<LyricWord> = emptyList())
data class LyricsResult(
    val trackName: String,
    val artistName: String,
    val plainLyrics: String?,
    val syncedLyrics: String?,
    val lines: List<LyricLine>,
    val hasWordSync: Boolean,
    val lyricsFile: String? = null,
    val source: String = "LRCLIB"
) {
    val hasTimedLyrics: Boolean get() = lines.any { it.startMs != null }
}

class LyricsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("overplayer_lyrics_cache", Context.MODE_PRIVATE)

    fun cached(key: String): LyricsResult? = prefs.getString(key, null)?.let { raw ->
        runCatching { parse(JSONObject(raw)) }.getOrNull()
    }

    suspend fun find(track: String, artist: String, album: String?, durationMs: Long, cacheKey: String, forceRefresh: Boolean = false): LyricsResult? = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            val cachedValue = cached(cacheKey)
            val savedAt = prefs.getLong("${cacheKey}_saved_at", 0L)
            if (cachedValue != null && System.currentTimeMillis() - savedAt < 24L * 60L * 60L * 1000L) return@withContext cachedValue
        }
        val durationSeconds = (durationMs / 1000L).takeIf { it in 1..3600 }
        val exact = buildString {
            append("https://lrclib.net/api/get?track_name=${Uri.encode(track)}&artist_name=${Uri.encode(artist)}")
            if (!album.isNullOrBlank()) append("&album_name=${Uri.encode(album)}")
            if (durationSeconds != null) append("&duration=$durationSeconds")
        }
        var response = request(exact)
        if (response == null) {
            val search = "https://lrclib.net/api/search?track_name=${Uri.encode(track)}&artist_name=${Uri.encode(artist)}"
            response = request(search)?.let { body ->
                runCatching {
                    val array = JSONArray(body)
                    if (array.length() == 0) null else {
                        val candidates = (0 until array.length()).map { array.getJSONObject(it) }
                        val targetDuration = durationSeconds
                        candidates.maxByOrNull { candidate ->
                            val titleMatch = candidate.optString("trackName").equals(track, ignoreCase = true)
                            val artistMatch = candidate.optString("artistName").equals(artist, ignoreCase = true)
                            val durationDiff = if (targetDuration != null) kotlin.math.abs(candidate.optDouble("duration", 0.0) - targetDuration) else 0.0
                            (if (titleMatch) 1000 else 0) + (if (artistMatch) 500 else 0) - durationDiff.toInt()
                        }?.toString()
                    }
                }.getOrNull()
            }
        }
        val result = response?.let { runCatching { parse(JSONObject(it)) }.getOrNull() }
        if (result != null && (result.plainLyrics != null || result.syncedLyrics != null)) {
            prefs.edit().putString(cacheKey, JSONObject().apply {
                put("trackName", result.trackName); put("artistName", result.artistName)
                put("plainLyrics", result.plainLyrics ?: JSONObject.NULL)
                put("syncedLyrics", result.syncedLyrics ?: JSONObject.NULL)
                put("lyricsfile", result.lyricsFile ?: JSONObject.NULL)
            }.toString()).putLong("${cacheKey}_saved_at", System.currentTimeMillis()).apply()
        }
        result
    }

    private fun request(url: String): String? = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 9000
        connection.readTimeout = 12000
        connection.requestMethod = "GET"
        connection.setRequestProperty("User-Agent", "OverPlayer/1.2 (https://github.com/saman-over-m/OverPlayer)")
        try {
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally { connection.disconnect() }
    }.getOrNull()

    private fun parse(json: JSONObject): LyricsResult {
        val synced = json.optString("syncedLyrics").takeUnless { it.isBlank() || it == "null" }
        val plain = json.optString("plainLyrics").takeUnless { it.isBlank() || it == "null" }
        val lrcLines = parseLrc(synced)
        val yaml = json.optString("lyricsfile").takeUnless { it.isBlank() || it == "null" }
        val wordLines = yaml?.let { parseWordSyncedYaml(it) }.orEmpty()
        val merged = if (wordLines.isNotEmpty()) mergeWordTimings(lrcLines, wordLines) else lrcLines
        return LyricsResult(
            json.optString("trackName", json.optString("name", "Unknown track")),
            json.optString("artistName", "Unknown artist"), plain, synced, merged,
            wordLines.any { it.words.isNotEmpty() }, yaml
        )
    }

    private fun parseLrc(raw: String?): List<LyricLine> {
        if (raw.isNullOrBlank()) return emptyList()
        val regex = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?]\\s*(.*)")
        val found = raw.lineSequence().flatMap { line ->
            regex.findAll(line).map { match ->
                val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                val fraction = match.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
                LyricLine(match.groupValues[4].trim(), (minutes * 60_000L) + (seconds * 1000L) + fraction, null)
            }
        }.toList().sortedBy { it.startMs }
        return found.mapIndexed { index, line -> line.copy(endMs = found.getOrNull(index + 1)?.startMs) }
    }

    // Parses the documented Lyricsfile 1.0 word timing subset without requiring a YAML runtime.
    private fun parseWordSyncedYaml(yaml: String): List<LyricLine> {
        val blockRegex = Regex("(?ms)^\\s{2}- text:\\s*(.*?)\\s*\\n\\s{4}start_ms:\\s*(\\d+)\\s*\\n\\s{4}end_ms:\\s*(\\d+)(.*?)(?=^\\s{2}- text:|\\z)")
        val wordRegex = Regex("(?m)^\\s{6}- text:\\s*(.*?)\\s*\\n\\s{8}start_ms:\\s*(\\d+)\\s*\\n\\s{8}end_ms:\\s*(\\d+)")
        return blockRegex.findAll(yaml).mapNotNull { block ->
            val words = wordRegex.findAll(block.groupValues[4]).map { w ->
                LyricWord(unquoteYaml(w.groupValues[1]), w.groupValues[2].toLong(), w.groupValues[3].toLong())
            }.toList()
            if (words.isEmpty()) null else LyricLine(
                unquoteYaml(block.groupValues[1]), block.groupValues[2].toLong(), block.groupValues[3].toLong(), words
            )
        }.toList()
    }

    private fun unquoteYaml(value: String): String {
        val v = value.trim()
        return when {
            v.length >= 2 && v.first() == '\'' && v.last() == '\'' -> v.substring(1, v.length - 1).replace("''", "'")
            v.length >= 2 && v.first() == '"' && v.last() == '"' -> v.substring(1, v.length - 1)
                .replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\")
            else -> v
        }
    }

    private fun mergeWordTimings(lrc: List<LyricLine>, wordLines: List<LyricLine>): List<LyricLine> {
        if (lrc.isEmpty()) return wordLines
        return lrc.map { line ->
            val match = wordLines.minByOrNull { candidate -> kotlin.math.abs((candidate.startMs ?: 0L) - (line.startMs ?: 0L)) }
            if (match != null && kotlin.math.abs((match.startMs ?: 0L) - (line.startMs ?: 0L)) < 1500L) line.copy(words = match.words) else line
        }
    }

}
