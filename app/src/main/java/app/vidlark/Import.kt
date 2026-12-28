package app.vidlark

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import java.io.File
import java.util.zip.ZipInputStream

// Reads a NewPipe backup ZIP, a Google Takeout ZIP or a subscriptions CSV.
fun readSubscriptions(context: Context, uri: Uri): List<Video> {
    val input = context.contentResolver.openInputStream(uri) ?: return emptyList()
    return input.buffered().use { stream ->
        stream.mark(4)
        val zip = stream.read() == 'P'.code && stream.read() == 'K'.code
        stream.reset()
        if (!zip) return@use fromCsv(stream.readBytes().decodeToString())
        val found = mutableListOf<Video>()
        ZipInputStream(stream).use { z ->
            while (true) {
                val entry = z.nextEntry ?: break
                if (entry.name.endsWith("newpipe.db")) found += fromDatabase(context, z.readBytes())
                else if (entry.name.endsWith(".csv", true)) found += fromCsv(z.readBytes().decodeToString())
            }
        }
        found
    }
}

private fun channel(url: String, name: String, thumb: String = "") =
    Video(url.replace("http://", "https://"), name, name, thumb)

private fun fromCsv(text: String): List<Video> = text.lineSequence().mapNotNull { line ->
    val cells = line.trim().split(",", limit = 3)
    if (cells.size == 3 && "youtube.com/channel/" in cells[1]) {
        channel(cells[1], cells[2].removeSurrounding("\"").replace("\"\"", "\""))
    } else null
}.toList()

private fun fromDatabase(context: Context, bytes: ByteArray): List<Video> {
    val file = File.createTempFile("import", ".db", context.cacheDir)
    try {
        file.writeBytes(bytes)
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery("SELECT url, name, avatar_url FROM subscriptions WHERE service_id = 0", null)
                .use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            add(channel(c.getString(0), c.getString(1) ?: "", c.getString(2) ?: ""))
                        }
                    }
                }
        }
    } finally { file.delete() }
}
