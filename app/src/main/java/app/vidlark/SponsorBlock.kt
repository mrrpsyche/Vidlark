package app.vidlark

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import org.json.JSONArray

class Kind(val key: String, val name: String, val color: Long)

// A marked part, in milliseconds.
class Part(val kind: Kind, val start: Long, val end: Long)

// Times of sponsored and other parts, marked by viewers at sponsor.ajay.app.
object SponsorBlock {
    val kinds = listOf(
        Kind("sponsor", "Sponsor", 0xFF00D400),
        Kind("selfpromo", "Self-promotion", 0xFFFFEB3B),
        Kind("interaction", "Subscribe reminder", 0xFFCC00FF),
        Kind("intro", "Intro", 0xFF00E5FF),
        Kind("outro", "Outro", 0xFF3F51FF),
        Kind("preview", "Preview or recap", 0xFF008FD6),
        Kind("filler", "Filler", 0xFF7300FF),
        Kind("music_offtopic", "Non-music part", 0xFFFF9900))

    // Sends only the start of the hashed video ID, so the server can't tell which video it is.
    // Any failure means nothing to skip.
    fun segments(id: String, wanted: List<String>): List<Part> = runCatching {
        val hash = MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(4)
        val categories = URLEncoder.encode(JSONArray(wanted).toString(), "UTF-8")
        val link = URL("https://sponsor.ajay.app/api/skipSegments/$hash?categories=$categories")
        val connection = link.openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 8000
        val text = try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally { connection.disconnect() }
        val videos = JSONArray(text)
        val found = mutableListOf<Part>()
        for (i in 0 until videos.length()) {
            val video = videos.getJSONObject(i)
            if (video.getString("videoID") != id) continue
            val parts = video.getJSONArray("segments")
            for (j in 0 until parts.length()) {
                val part = parts.getJSONObject(j)
                if (part.optString("actionType", "skip") != "skip") continue
                val kind = kinds.firstOrNull { it.key == part.optString("category") } ?: continue
                val times = part.getJSONArray("segment")
                found.add(Part(kind, (times.getDouble(0) * 1000).toLong(), (times.getDouble(1) * 1000).toLong()))
            }
        }
        found
    }.getOrDefault(emptyList())
}
