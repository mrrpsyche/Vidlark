package app.vidlark

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.content.ContextCompat
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

// quality is the largest height wanted; 0 means audio only.
data class Download(val url: String, val title: String, val quality: Int,
                    val state: String = "queued", val note: String = "", val file: String = "")

// The saved list of downloads. The service does the work.
object Downloads {
    val revision = mutableIntStateOf(0)
    val cancelled: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    val paused: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    // Finished pieces stay, so Resume carries on from them.
    fun pause(c: Context, url: String) {
        paused.add(url)
        update(c, url) { it.copy(state = "paused", note = "") }
    }

    private fun prefs(c: Context) = c.getSharedPreferences("downloads", Context.MODE_PRIVATE)

    @Synchronized
    fun list(c: Context): List<Download> {
        val a = JSONArray(prefs(c).getString("list", "[]"))
        return List(a.length()) {
            val o = a.getJSONObject(it)
            Download(o.getString("url"), o.getString("title"), o.getInt("quality"),
                o.getString("state"), o.optString("note"), o.optString("file"))
        }
    }

    @Synchronized
    private fun save(c: Context, items: List<Download>) {
        val a = JSONArray()
        items.forEach {
            a.put(JSONObject().put("url", it.url).put("title", it.title).put("quality", it.quality)
                .put("state", it.state).put("note", it.note).put("file", it.file))
        }
        prefs(c).edit().putString("list", a.toString()).apply()
        revision.intValue++
    }

    @Synchronized
    fun update(c: Context, url: String, change: (Download) -> Download) =
        save(c, list(c).map { if (it.url == url) change(it) else it })

    fun add(c: Context, url: String, title: String, quality: Int) {
        synchronized(this) {
            cancelled.remove(url)
            paused.remove(url)
            save(c, listOf(Download(url, title, quality)) + list(c).filter { it.url != url })
        }
        start(c)
    }

    fun resume(c: Context, url: String) {
        paused.remove(url)
        update(c, url) { it.copy(state = "queued", note = "") }
        start(c)
    }

    // Also deletes the saved file and any unfinished pieces.
    fun remove(c: Context, item: Download) {
        cancelled.add(item.url)
        if (item.file.isNotEmpty()) runCatching { c.contentResolver.delete(Uri.parse(item.file), null, null) }
        synchronized(this) { save(c, list(c).filter { it.url != item.url }) }
        if (item.state != "active") folder(c, item.url).deleteRecursively()
    }

    fun folder(c: Context, url: String) = File(c.filesDir, "downloads/" + Integer.toHexString(url.hashCode()))

    private fun start(c: Context) =
        ContextCompat.startForegroundService(c, Intent(c, DownloadService::class.java))
}
