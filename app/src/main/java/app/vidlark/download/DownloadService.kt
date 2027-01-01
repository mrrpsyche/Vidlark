package app.vidlark

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.StreamInfo

class DownloadService : Service() {
    companion object { @Volatile var alive = false }

    private val worker = Executors.newSingleThreadExecutor()
    private val manager by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        alive = true
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel("downloads", "Downloads", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, notice("Preparing download", -1))
        worker.execute {
            while (true) {
                val next = Downloads.list(this).lastOrNull { it.state == "queued" } ?: break
                run(next)
            }
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        alive = false
        worker.shutdownNow()
        Downloads.revision.intValue++
        super.onDestroy()
    }

    private fun notice(text: String, percent: Int) = NotificationCompat.Builder(this, "downloads")
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(text)
        .setProgress(100, percent.coerceAtLeast(0), percent < 0)
        .setOnlyAlertOnce(true)
        .setContentIntent(PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE))
        .build()

    private fun run(item: Download) {
        Downloads.update(this, item.url) { it.copy(state = "active", note = "Starting") }
        val folder = Downloads.folder(this, item.url)
        val stopped = { item.url in Downloads.cancelled }
        try {
            folder.mkdirs()
            var renewed = 0
            while (true) {
                try {
                    get(item, folder, stopped)
                    break
                } catch (e: Expired) {
                    // Asks for fresh links and carries on with the finished pieces.
                    if (++renewed > 4) throw e
                }
            }
            folder.deleteRecursively()
        } catch (e: Exception) {
            if (stopped()) folder.deleteRecursively()
            else Downloads.update(this, item.url) { it.copy(state = "paused", note = e.message ?: "Failed") }
        }
    }

    private fun get(item: Download, folder: File, stopped: () -> Boolean) {
        val info: StreamInfo = Youtube.details(item.url)
        // Only formats that Android can join without extra libraries.
        val audio = info.audioStreams.filter { it.isUrl && it.format == MediaFormat.M4A }
            .sortedWith(compareByDescending<org.schabi.newpipe.extractor.stream.AudioStream> {
                it.audioTrackType?.name.let { type -> type == null || type == "ORIGINAL" }
            }.thenByDescending { it.averageBitrate }).firstOrNull()
        fun height(r: String) = r.substringBefore('p').toIntOrNull() ?: 0
        val picture = if (item.quality == 0) null else info.videoOnlyStreams
            .filter { it.isUrl && it.format == MediaFormat.MPEG_4 && it.codec?.startsWith("avc") == true }
            .filter { height(it.getResolution()) <= item.quality }
            .maxByOrNull { height(it.getResolution()) }
        val whole = if (item.quality == 0 || picture != null) null else info.videoStreams
            .filter { it.isUrl && it.format == MediaFormat.MPEG_4 }
            .maxByOrNull { height(it.getResolution()) }
        val links = when {
            item.quality == 0 -> listOfNotNull(audio?.content)
            picture != null && audio != null -> listOf(picture.content, audio.content)
            else -> listOfNotNull(whole?.content)
        }
        if (links.isEmpty()) throw IOException("Nothing here can be downloaded")
        val sizes = links.map { size(it) }
        val total = sizes.sum()
        var before = 0L
        var shown = 0L
        val files = links.mapIndexed { i, link ->
            // The size is in the name, so a changed stream starts over.
            val file = File(folder, "$i-${sizes[i]}")
            fetch(link, sizes[i], file, stopped) { got ->
                val now = System.currentTimeMillis()
                if (now - shown > 700) synchronized(this) {
                    shown = now
                    val percent = ((before + got) * 100 / total).toInt()
                    manager.notify(1, notice(item.title, percent))
                    if (!stopped()) Downloads.update(this, item.url) { it.copy(note = "$percent%") }
                }
            }
            before += sizes[i]
            file
        }
        var result = files.first()
        if (files.size == 2) {
            Downloads.update(this, item.url) { it.copy(note = "Joining video and audio") }
            result = File(folder, "joined.mp4")
            join(files, result)
        }
        if (stopped()) throw Stopped()
        val saved = publish(result, item)
        Downloads.update(this, item.url) { it.copy(state = "done", note = "", file = saved.toString()) }
    }

    private fun join(parts: List<File>, out: File) {
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val readers = parts.map { MediaExtractor().apply { setDataSource(it.path); selectTrack(0) } }
        try {
            val tracks = readers.map { muxer.addTrack(it.getTrackFormat(0)) }
            muxer.start()
            val buffer = ByteBuffer.allocate(8 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                // Writes whichever comes first in time.
                val i = readers.indices.filter { readers[it].sampleTrackIndex >= 0 }
                    .minByOrNull { readers[it].sampleTime } ?: break
                val size = readers[i].readSampleData(buffer, 0)
                if (size < 0) break
                val key = readers[i].sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                info.set(0, size, readers[i].sampleTime,
                    if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(tracks[i], buffer, info)
                readers[i].advance()
            }
            muxer.stop()
        } finally {
            readers.forEach { it.release() }
            muxer.release()
        }
    }

    // Puts the finished file in Downloads/Vidlark.
    private fun publish(file: File, item: Download): Uri {
        val audio = item.quality == 0
        val clean = item.title.replace(Regex("[\\\\/:*?\"<>|\\n]"), " ").trim().take(60)
        val name = clean + if (audio) ".m4a" else " ${item.quality}p.mp4"
        val type = if (audio) "audio/mp4" else "video/mp4"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, type)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Vidlark")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Couldn't create the file")
            try {
                contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            } catch (e: Exception) {
                contentResolver.delete(uri, null, null)
                throw e
            }
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        }
        @Suppress("DEPRECATION")
        val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Vidlark")
        folder.mkdirs()
        val target = File(folder, name)
        file.copyTo(target, overwrite = true)
        val wait = CountDownLatch(1)
        var found: Uri? = null
        MediaScannerConnection.scanFile(this, arrayOf(target.path), arrayOf(type)) { _, uri ->
            found = uri
            wait.countDown()
        }
        wait.await(20, TimeUnit.SECONDS)
        return found ?: Uri.fromFile(target)
    }
}
