package app.vidlark

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import org.json.JSONArray

// Times of sponsored parts, marked by viewers at sponsor.ajay.app.
object SponsorBlock {
    // Sends only the start of the hashed video ID, so the server can't tell which video it is.
    // Returns start and end pairs in milliseconds. Any failure means nothing to skip.
    fun segments(id: String): List<LongRange> = runCatching {
        val hash = MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(4)
        val categories = URLEncoder.encode("[\"sponsor\"]", "UTF-8")
        val link = URL("https://sponsor.ajay.app/api/skipSegments/$hash?categories=$categories")
        val connection = link.openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 8000
        val text = try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally { connection.disconnect() }
        val videos = JSONArray(text)
        val found = mutableListOf<LongRange>()
        for (i in 0 until videos.length()) {
            val video = videos.getJSONObject(i)
            if (video.getString("videoID") != id) continue
            val parts = video.getJSONArray("segments")
            for (j in 0 until parts.length()) {
                val part = parts.getJSONObject(j)
                if (part.optString("actionType", "skip") != "skip") continue
                val times = part.getJSONArray("segment")
                found.add((times.getDouble(0) * 1000).toLong()..(times.getDouble(1) * 1000).toLong())
            }
        }
        found
    }.getOrDefault(emptyList())
}
