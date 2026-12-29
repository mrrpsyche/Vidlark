package app.vidlark

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

data class Video(val url: String, val title: String, val channel: String, val thumb: String,
                 val info: String = "", val time: Long = 0, val length: String = "")

class Store(context: Context) {
    private val prefs = context.getSharedPreferences("vidlark", Context.MODE_PRIVATE)

    var revision by mutableIntStateOf(0)
        private set

    private fun position(url: String): Pair<Long, Long> {
        val p = prefs.getString("pos:$url", null)?.split("/") ?: return 0L to 0L
        return p[0].toLong() to p[1].toLong()
    }

    // Start over if barely started or almost finished.
    fun resume(url: String): Long {
        val (at, total) = position(url)
        return if (at < 5000 || at >= total * 95 / 100) 0L else at
    }

    fun progress(url: String): Float {
        val (at, total) = position(url)
        return if (total > 0) (at.toFloat() / total).coerceIn(0f, 1f) else 0f
    }

    fun savePosition(url: String, at: Long, total: Long) {
        prefs.edit().putString("pos:$url", "$at/$total").apply()
        revision++
    }

    fun removeAll(key: String, urls: Set<String>) = save(key, list(key).filter { it.url !in urls })

    var resolution: Int
        get() = prefs.getInt("resolution", 720)
        set(value) = prefs.edit().putInt("resolution", value).apply()

    fun searches(): List<String> {
        val a = JSONArray(prefs.getString("searches", "[]"))
        return List(a.length()) { a.getString(it) }
    }

    fun addSearch(q: String) = saveSearches((listOf(q) + searches().filter { it != q }).take(15))

    fun saveSearches(items: List<String>) =
        prefs.edit().putString("searches", JSONArray(items).toString()).apply()

    fun list(key: String): List<Video> {
        if (key == "hidden") return emptyList()
        val array = JSONArray(prefs.getString(key, "[]"))
        return List(array.length()) {
            val o = array.getJSONObject(it)
            Video(o.getString("u"), o.getString("t"), o.getString("c"), o.getString("i"), o.optString("n"), length = o.optString("l"))
        }
    }

    private fun save(key: String, items: List<Video>) {
        val array = JSONArray()
        items.forEach {
            array.put(JSONObject().put("u", it.url).put("t", it.title)
                .put("c", it.channel).put("i", it.thumb).put("n", it.info).put("l", it.length))
        }
        val edit = prefs.edit().putString(key, array.toString())
        if (key == "history") {
            val keep = items.map { "pos:" + it.url }.toSet()
            prefs.all.keys.filter { it.startsWith("pos:") && it !in keep }.forEach { edit.remove(it) }
        }
        edit.apply()
        revision++
    }

    fun add(key: String, v: Video) =
        save(key, (listOf(v) + list(key).filter { it.url != v.url }).take(if (key == "subs") 5000 else 100))

    fun remove(key: String, url: String) = save(key, list(key).filter { it.url != url })

    fun addSubs(found: List<Video>): Int {
        val old = list("subs")
        val known = old.map { it.url.substringAfterLast('/') }.toSet()
        val fresh = found.distinctBy { it.url.substringAfterLast('/') }
            .filter { it.url.substringAfterLast('/') !in known }
        save("subs", old + fresh)
        return fresh.size
    }

    fun setThumb(url: String, thumb: String) =
        save("subs", list("subs").map { if (it.url == url) it.copy(thumb = thumb) else it })

    fun clear(key: String) = save(key, emptyList())
}
