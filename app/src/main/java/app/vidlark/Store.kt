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

    // At least 30% watched. Old history without a saved position counts too.
    fun enjoyed(url: String) = !prefs.contains("pos:$url") || progress(url) >= 0.3f

    fun savePosition(url: String, at: Long, total: Long) {
        prefs.edit().putString("pos:$url", "$at/$total").apply()
        revision++
    }

    fun removeAll(key: String, urls: Set<String>) = save(key, list(key).filter { it.url !in urls })

    fun backup(): String {
        val data = JSONObject()
        prefs.all.forEach { (key, value) -> data.put(key, value) }
        return JSONObject().put("vidlark", 1).put("data", data).toString()
    }

    // Merges, so restoring never deletes what is already here.
    fun restore(json: JSONObject) {
        val data = json.getJSONObject("data")
        val edit = prefs.edit()
        listOf("subs", "later", "history", "blocked").forEach { key ->
            val merged = JSONArray()
            val seen = mutableSetOf<String>()
            listOf(prefs.getString(key, "[]"), data.optString(key, "[]")).forEach { text ->
                val a = JSONArray(text)
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    if (seen.add(o.getString("u")) && (key == "subs" || key == "blocked" || merged.length() < 100)) merged.put(o)
                }
            }
            edit.putString(key, merged.toString())
        }
        data.keys().forEach {
            if (it.startsWith("pos:") && !prefs.contains(it)) edit.putString(it, data.getString(it))
        }
        val found = JSONArray(data.optString("searches", "[]"))
        val all = (searches() + List(found.length()) { found.getString(it) }).distinct().take(15)
        edit.putString("searches", JSONArray(all).toString())
        if (data.has("resolution")) edit.putInt("resolution", data.getInt("resolution"))
        edit.apply()
        revision++
    }

    fun clearPositions() {
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith("pos:") }.forEach { edit.remove(it) }
        edit.apply()
        revision++
    }

    var skipSponsors: Boolean
        get() = prefs.getBoolean("sponsors", true)
        set(value) = prefs.edit().putBoolean("sponsors", value).apply()

    // "auto", "manual" or "off" for each kind of part.
    fun partMode(key: String): String =
        prefs.getString("part:$key", null) ?: if (key == "sponsor") "auto" else "off"

    fun setPartMode(key: String, mode: String) = prefs.edit().putString("part:$key", mode).apply()

    var speed: Float
        get() = prefs.getFloat("speed", 1f)
        set(value) = prefs.edit().putFloat("speed", value).apply()

    // Blocked channels are known by name, since video lists carry no channel link.
    fun blocked(): Set<String> = list("blocked").map { it.title }.toSet()

    fun block(name: String, thumb: String = "") {
        add("blocked", Video(name, name, name, thumb))
        save("subs", list("subs").filter { it.title != name })
    }

    fun unblock(name: String) = remove("blocked", name)

    var connections: Int
        get() = prefs.getInt("connections", 3).coerceIn(1, 8)
        set(value) = prefs.edit().putInt("connections", value).apply()

    var checkUpdates: Boolean
        get() = prefs.getBoolean("updates", true)
        set(value) = prefs.edit().putBoolean("updates", value).apply()

    var resolution: Int
        get() = prefs.getInt("resolution", 720)
        set(value) = prefs.edit().putInt("resolution", value).apply()

    // Kept apart from user data, so backups stay small.
    private val feeds = context.getSharedPreferences("feeds", Context.MODE_PRIVATE)

    fun feed(key: String): Pair<Long, List<Video>>? = feeds.getString(key, null)?.let {
        val o = JSONObject(it)
        o.getLong("at") to read(o.getJSONArray("videos"))
    }

    fun saveFeed(key: String, items: List<Video>) = feeds.edit().putString(key,
        JSONObject().put("at", System.currentTimeMillis() / 1000).put("videos", write(items)).toString()).apply()

    // Related videos seen while watching, so Nightfall need not load them again.
    fun related(url: String): List<Video>? =
        feeds.getString("rel:$url", null)?.let { read(JSONArray(it)) }

    fun saveRelated(url: String, items: List<Video>) {
        if (items.isEmpty()) return
        feeds.edit().putString("rel:$url", write(items.take(20)).toString()).apply()
        keepRelated(list("history"))
    }

    // Only the latest watches are kept, and clearing history removes them.
    private fun keepRelated(history: List<Video>) {
        val keep = history.take(10).map { "rel:" + it.url }.toSet()
        val edit = feeds.edit()
        feeds.all.keys.filter { it.startsWith("rel:") && it !in keep }.forEach { edit.remove(it) }
        edit.apply()
    }

    // Videos offered in two Nightfall feeds and not opened are left out.
    fun dropIgnored(videos: List<Video>): List<Video> {
        val counts = JSONObject(feeds.getString("shown", "{}"))
        val (ignored, rest) = videos.partition { counts.optInt(it.url) >= 2 }
        // Only what was near the top counts as offered.
        rest.take(20).forEach { counts.put(it.url, counts.optInt(it.url) + 1) }
        if (counts.length() > 1000) counts.keys().asSequence().toList().take(500).forEach { counts.remove(it) }
        feeds.edit().putString("shown", counts.toString()).apply()
        // A nearly empty feed is worse than a repeated video.
        return if (rest.size >= 10) rest else rest + ignored
    }

    private fun read(array: JSONArray) = List(array.length()) {
        val o = array.getJSONObject(it)
        Video(o.getString("u"), o.getString("t"), o.getString("c"), o.getString("i"),
            o.optString("n"), o.optLong("w"), o.optString("l"))
    }

    private fun write(items: List<Video>) = JSONArray().also { array ->
        items.forEach {
            array.put(JSONObject().put("u", it.url).put("t", it.title).put("c", it.channel)
                .put("i", it.thumb).put("n", it.info).put("w", it.time).put("l", it.length))
        }
    }

    fun searches(): List<String> {
        val a = JSONArray(prefs.getString("searches", "[]"))
        return List(a.length()) { a.getString(it) }
    }

    fun addSearch(q: String) = saveSearches((listOf(q) + searches().filter { it != q }).take(15))

    fun saveSearches(items: List<String>) =
        prefs.edit().putString("searches", JSONArray(items).toString()).apply()

    fun list(key: String): List<Video> = read(JSONArray(prefs.getString(key, "[]")))

    private fun save(key: String, items: List<Video>) {
        val array = write(items)
        val edit = prefs.edit().putString(key, array.toString())
        if (key == "history") {
            val keep = items.map { "pos:" + it.url }.toSet()
            prefs.all.keys.filter { it.startsWith("pos:") && it !in keep }.forEach { edit.remove(it) }
            keepRelated(items)
        }
        edit.apply()
        revision++
    }

    fun add(key: String, v: Video) =
        save(key, (listOf(v) + list(key).filter { it.url != v.url }).take(if (key == "subs" || key == "blocked") 5000 else 100))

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
