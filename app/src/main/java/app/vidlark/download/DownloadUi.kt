package app.vidlark

import org.schabi.newpipe.extractor.stream.StreamInfo
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.graphics.vector.ImageVector
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

// Asks for what is needed, then adds the download.
@Composable
fun rememberDownloader(): (String, String, Int) -> Unit {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<Triple<String, String, Int>?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        waiting?.let { (url, title, quality) ->
            // Old phones need storage access. New ones download even without notifications.
            if (granted || Build.VERSION.SDK_INT >= 29) Downloads.add(context, url, title, quality)
            else Toast.makeText(context, "Storage access is needed", Toast.LENGTH_SHORT).show()
        }
        waiting = null
    }
    return { url, title, quality ->
        val permission = when {
            Build.VERSION.SDK_INT >= 33 -> Manifest.permission.POST_NOTIFICATIONS
            Build.VERSION.SDK_INT < 29 -> Manifest.permission.WRITE_EXTERNAL_STORAGE
            else -> null
        }
        Toast.makeText(context, "Added to Downloads", Toast.LENGTH_SHORT).show()
        if (permission == null ||
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED)
            Downloads.add(context, url, title, quality)
        else {
            waiting = Triple(url, title, quality)
            ask.launch(permission)
        }
    }
}

// "known" is the video's info if already loaded. Otherwise it is fetched for the sizes.
@Composable
fun downloadActions(url: String, known: StreamInfo?, pick: (Int) -> Unit): List<Action> {
    val fetched by produceState<StreamInfo?>(null, url, known) {
        if (known == null) value = withContext(Dispatchers.IO) { runCatching { Youtube.details(url) }.getOrNull() }
    }
    val info = known ?: fetched
    val picture = ImageVector.vectorResource(R.drawable.ic_menu_video)
    val music = ImageVector.vectorResource(R.drawable.ic_menu_music)
    return listOf(1080 to "Best picture", 720 to "Good picture", 360 to "Small file", 0 to "Smallest file")
        .map { (quality, about) ->
            val bytes = info?.let { estimate(it, quality) } ?: 0L
            val size = if (bytes > 0) " · about ${(bytes / 1_000_000).coerceAtLeast(1)} MB" else ""
            Action(if (quality == 0) "Audio only" else "${quality}p", about + size,
                if (quality == 0) music else picture) { pick(quality) }
        }
}

@Composable
fun DownloadList() {
    val context = LocalContext.current
    val items = remember(Downloads.revision.intValue) { Downloads.list(context) }
    if (items.isEmpty()) Text("No downloads yet.", Modifier.padding(16.dp))
    LazyColumn {
        items(items) { item ->
            val stuck = item.state == "paused" || (item.state != "done" && !DownloadService.alive)
            ListItem(
                { Text(item.title, maxLines = 2) },
                Modifier.clickable(enabled = item.state == "done") {
                    val open = Intent(Intent.ACTION_VIEW)
                        .setDataAndType(Uri.parse(item.file), if (item.quality == 0) "audio/mp4" else "video/mp4")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { context.startActivity(open) }.onFailure {
                        Toast.makeText(context, "Couldn't open this file", Toast.LENGTH_SHORT).show()
                    }
                },
                supportingContent = {
                    val kind = if (item.quality == 0) "Audio" else "${item.quality}p"
                    val status = when {
                        item.state == "done" -> "Tap to play"
                        stuck -> "Paused. ${item.note}"
                        item.state == "queued" -> "Waiting"
                        else -> item.note
                    }
                    Text("$kind · $status")
                },
                trailingContent = {
                    Row {
                        if (!stuck && item.state != "done")
                            TextButton({ Downloads.pause(context, item.url) }) { Text("Pause") }
                        if (stuck) TextButton({ Downloads.resume(context, item.url) }) { Text("Resume") }
                        TextButton({ Downloads.remove(context, item) }) {
                            Text(if (item.state == "done") "Delete" else "Cancel")
                        }
                    }
                })
        }
    }
}
