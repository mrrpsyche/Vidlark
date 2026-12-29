package app.vidlark

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalUriHandler
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class Release(val version: String, val page: String)

private fun number(version: String): Long = version.removePrefix("v").split(".")
    .fold(0L) { sum, part -> sum * 100000 + (part.toLongOrNull() ?: 0L) }

// GitHub's "latest" skips pre-releases. Returns null when there is nothing newer.
fun newerRelease(): Release? {
    val link = URL("https://api.github.com/repos/mrrpsyche/Vidlark/releases/latest")
    val connection = link.openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = 10_000
    try {
        if (connection.responseCode == 404) return null
        val json = JSONObject(connection.inputStream.bufferedReader().readText())
        val tag = json.getString("tag_name")
        return if (number(tag) > number(BuildConfig.VERSION_NAME))
            Release(tag, json.getString("html_url")) else null
    } finally {
        connection.disconnect()
    }
}

@Composable
fun ReleaseDialog(release: Release, close: () -> Unit) {
    val links = LocalUriHandler.current
    AlertDialog(close, title = { Text("Update available") },
        text = { Text("Vidlark ${release.version} is ready to download.") },
        confirmButton = { TextButton({ links.openUri(release.page); close() }) { Text("Download") } },
        dismissButton = { TextButton(close) { Text("Later") } })
}

@Composable
fun UpdatePopup(store: Store) {
    var release by remember { mutableStateOf<Release?>(null) }
    LaunchedEffect(Unit) {
        if (store.checkUpdates) release =
            withContext(Dispatchers.IO) { runCatching { newerRelease() }.getOrNull() }
    }
    release?.let { found -> ReleaseDialog(found) { release = null } }
}
