package app.vidlark

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private fun bringIn(context: Context, store: Store, uri: Uri): String {
    val text = context.contentResolver.openInputStream(uri)!!.use {
        val input = it.buffered()
        input.mark(1)
        val first = input.read()
        input.reset()
        if (first == '{'.code) input.readBytes().decodeToString() else null
    }
    val found = if (text == null) readSubscriptions(context, uri) else {
        val json = JSONObject(text)
        if (json.has("vidlark")) {
            store.restore(json)
            return "Backup restored"
        }
        val a = json.getJSONArray("subscriptions")
        List(a.length()) { a.getJSONObject(it) }.filter { it.optInt("service_id") == 0 }
            .map { Video(it.getString("url"), it.optString("name"), it.optString("name"), "") }
    }
    if (found.isEmpty()) return "No YouTube subscriptions found in this file"
    val added = store.addSubs(found)
    return "Imported $added, skipped ${found.size - added}"
}

@Composable
fun Settings(store: Store, back: () -> Unit) {
    var section by remember { mutableStateOf("") }
    var release by remember { mutableStateOf<Release?>(null) }
    var message by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    fun work(job: () -> String) {
        message = "Working…"
        scope.launch {
            message = withContext(Dispatchers.IO) { runCatching(job).getOrElse { "Couldn't finish: check the file" } }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work { bringIn(context, store, uri) }
    }
    val exporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) work {
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(store.backup().toByteArray()) }
            "Backup saved"
        }
    }
    fun leave() { if (section.isEmpty()) back() else { section = ""; message = "" } }
    BackHandler(section.isNotEmpty()) { leave() }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().padding(12.dp)) {
            FilledTonalIconButton({ leave() }) { Icon(Icons.Default.KeyboardArrowLeft, "Back") }
            Text(section.ifEmpty { "Settings" }, Modifier.align(Alignment.Center),
                style = MaterialTheme.typography.headlineSmall)
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            when (section) {
                "" -> {
                    Card(Modifier.fillMaxWidth().padding(12.dp), shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer)) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Image(painterResource(R.drawable.ic_app), null, Modifier.size(52.dp))
                            Column(Modifier.padding(start = 14.dp)) {
                                Text("Vidlark", style = MaterialTheme.typography.titleLarge)
                                Text("Version " + BuildConfig.VERSION_NAME)
                            }
                        }
                    }
                    listOf(
                        Triple("Data", "History | Subs | Watch later", Icons.Default.Delete),
                        Triple("Backup", "Export | Import", Icons.Default.Refresh),
                        Triple("Backend", "Extractor | Version", Icons.Default.Build),
                        Triple("Update", "Check for new releases", Icons.Default.Notifications),
                        Triple("About", "Project | License | Profile", Icons.Default.Info)
                    ).forEach { (title, detail, icon) ->
                        Entry(title, detail, icon) { section = title }
                        HorizontalDivider(Modifier.padding(start = 72.dp))
                    }
                }
                "Data" -> listOf<Pair<String, () -> Unit>>(
                    "Clear watch history" to { store.clear("history") },
                    "Clear search history" to { store.saveSearches(emptyList()) },
                    "Clear subscriptions" to { store.clear("subs") },
                    "Clear Watch later" to { store.clear("later") },
                    "Clear resume positions" to { store.clearPositions() }
                ).forEach { item -> Entry(item.first, "", Icons.Default.Delete) { confirm = item } }
                "Backup" -> {
                    Entry("Export", "Save everything to one file", Icons.Default.Share) {
                        exporter.launch("vidlark-backup.json")
                    }
                    Entry("Import", "Vidlark backup, or subscriptions from CSV, JSON, ZIP",
                        Icons.Default.Refresh) { importer.launch(arrayOf("*/*")) }
                }
                "Backend" -> Entry("NewPipeExtractor", BuildConfig.EXTRACTOR + " · in use", Icons.Default.Check) {}
                "Update" -> {
                    var auto by remember { mutableStateOf(store.checkUpdates) }
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Check when the app opens", Modifier.weight(1f))
                        Switch(auto, { auto = it; store.checkUpdates = it })
                    }
                    Entry("Check now", "Version " + BuildConfig.VERSION_NAME, Icons.Default.Refresh) {
                        message = "Checking…"
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { runCatching { newerRelease() } }
                            release = result.getOrNull()
                            message = if (result.isFailure) "Couldn't check. Try again later."
                                else if (release == null) "You're up to date" else ""
                        }
                    }
                    release?.let { found -> ReleaseDialog(found) { release = null } }
                }
                "About" -> {
                    val project = "https://github.com/mrrpsyche/Vidlark"
                    Entry("Project", project, Icons.Default.Info) { links.openUri(project) }
                    Entry("License", "GPL-3.0", Icons.Default.Info) {
                        links.openUri("https://www.gnu.org/licenses/gpl-3.0.html")
                    }
                    Entry("Developer", "mrrpsyche", Icons.Default.Person) {
                        links.openUri("https://github.com/mrrpsyche")
                    }
                }
            }
            Text(message, Modifier.padding(16.dp))
        }
    }
    confirm?.let { (title, run) ->
        AlertDialog({ confirm = null }, title = { Text("$title?") }, text = { Text("This can't be undone.") },
            confirmButton = { TextButton({ run(); confirm = null; message = "Done" }) { Text("Clear") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } })
    }
}

@Composable
private fun Entry(title: String, detail: String, icon: ImageVector, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimary)
        }
        Column(Modifier.padding(start = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}
