package app.vidlark

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

class Expired : IOException("The link expired")
class Stopped : IOException("Stopped")

private const val PIECE = 4L * 1024 * 1024

private fun connect(link: String, from: Long, to: Long): HttpURLConnection {
    val c = URL(link).openConnection() as HttpURLConnection
    c.setRequestProperty("Range", "bytes=$from-$to")
    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0")
    c.connectTimeout = 15000
    c.readTimeout = 20000
    val code = c.responseCode
    if (code == 403 || code == 410) { c.disconnect(); throw Expired() }
    if (code != 206) { c.disconnect(); throw IOException("Server answered $code") }
    return c
}

fun size(link: String): Long {
    val c = connect(link, 0, 0)
    return try {
        c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()
            ?: throw IOException("Unknown size")
    } finally { c.disconnect() }
}

// Fetches a file in pieces, three at a time. Finished pieces are remembered, so it can continue later.
fun fetch(link: String, total: Long, target: File, stopped: () -> Boolean, connections: Int,
          progress: (Long) -> Unit) {
    val record = File(target.path + ".done")
    if (!target.exists() || target.length() != total) {
        record.delete()
        if (target.parentFile!!.usableSpace < total * 2) throw IOException("Not enough storage space")
        RandomAccessFile(target, "rw").use { it.setLength(total) }
    }
    val done = if (record.exists()) record.readLines().mapNotNull { it.toLongOrNull() }.toSet() else emptySet()
    val count = (total + PIECE - 1) / PIECE
    val bytes = AtomicLong(done.sumOf { minOf(PIECE, total - it * PIECE) })
    val lock = Any()
    val jobs = (0 until count).filter { it !in done }.map { index ->
        Callable {
            val from = index * PIECE
            val to = minOf(from + PIECE, total) - 1
            var failures = 0
            while (true) {
                if (stopped()) throw Stopped()
                var got = 0L
                try {
                    val c = connect(link, from, to)
                    try {
                        RandomAccessFile(target, "rw").use { out ->
                            out.seek(from)
                            val buffer = ByteArray(64 * 1024)
                            c.inputStream.use { input ->
                                while (true) {
                                    if (stopped()) throw Stopped()
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    out.write(buffer, 0, n)
                                    got += n
                                    progress(bytes.addAndGet(n.toLong()))
                                }
                            }
                        }
                    } finally { c.disconnect() }
                    if (got != to - from + 1) throw IOException("Piece cut short")
                    synchronized(lock) { record.appendText("$index\n") }
                    break
                } catch (e: IOException) {
                    bytes.addAndGet(-got)
                    // Waits longer each time, about ten minutes in all, for the network to return.
                    if (e is Expired || e is Stopped || ++failures > 25) throw e
                    Thread.sleep(minOf(failures * 2000L, 30000L))
                }
            }
        }
    }
    val pool = Executors.newFixedThreadPool(connections)
    try {
        val running = jobs.map { pool.submit(it) }
        running.forEach { it.get() }
    } catch (e: ExecutionException) {
        throw e.cause ?: e
    } finally {
        pool.shutdownNow()
        pool.awaitTermination(1, java.util.concurrent.TimeUnit.MINUTES)
    }
}
