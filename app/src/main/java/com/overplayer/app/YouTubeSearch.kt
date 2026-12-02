package com.overplayer.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class YouTubeVideo(val id: String, val title: String, val channel: String, val thumbnail: String)

object YouTubeSearch {
    suspend fun search(apiKey: String, query: String): List<YouTubeVideo> = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Enter your YouTube Data API key." }
        require(query.isNotBlank()) { "Enter a search phrase." }
        val encoded = URLEncoder.encode(query, "UTF-8")
        val endpoint = URL("https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&maxResults=20&q=$encoded&key=${URLEncoder.encode(apiKey, "UTF-8")}")
        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 15000
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream.bufferedReader().use { it.readText() }
            if (code !in 200..299) {
                val message = runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrDefault("YouTube API error ($code)")
                throw IllegalStateException(message)
            }
            val root = JSONObject(body).getJSONArray("items")
            buildList {
                for (i in 0 until root.length()) {
                    val item = root.getJSONObject(i)
                    val id = item.getJSONObject("id").optString("videoId")
                    val snippet = item.getJSONObject("snippet")
                    val thumbs = snippet.optJSONObject("thumbnails")
                    val thumb = thumbs?.optJSONObject("high")?.optString("url")
                        ?: thumbs?.optJSONObject("medium")?.optString("url") ?: ""
                    if (id.isNotBlank()) add(YouTubeVideo(id, snippet.optString("title"), snippet.optString("channelTitle"), thumb))
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
