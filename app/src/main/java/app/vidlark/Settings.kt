package app.vidlark

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    fun leave() {
        if (section.isEmpty()) back() else {
            section = when (section) {
                "SponsorBlock", "Downloader" -> "Player"
                "Blocked channels" -> "Data & backup"
                else -> ""
            }
            message = ""
        }
    }
    BackHandler(section.isNotEmpty()) { leave() }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(section.ifEmpty { "Settings" }, { leave() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
            when (section) {
                "" -> listOf(
                    "Player" to R.drawable.ic_set_player,
                    "Data & backup" to R.drawable.ic_set_data,
                    "Updates" to R.drawable.ic_set_update,
                    "About" to R.drawable.ic_set_about
                ).forEach { (title, icon) -> Entry(title, "", icon) { section = title } }
                "Player" -> {
                    Entry("SponsorBlock", "Choose what to skip", R.drawable.ic_set_sponsor) {
                        section = "SponsorBlock"
                    }
                    Entry("Downloader", "Connections", R.drawable.ic_menu_download) { section = "Downloader" }
                }
                "Downloader" -> {
                    var count by remember { mutableIntStateOf(store.connections) }
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text("Connections: $count")
                        Text("More can be faster, but YouTube may block you for a while. Used from the next download.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Slider(count.toFloat(), { count = Math.round(it) }, valueRange = 1f..8f, steps = 6,
                            onValueChangeFinished = { store.connections = count })
                    }
                }
                "Blocked channels" -> {
                    val names = remember(store.revision) { store.blocked().sorted() }
                    if (names.isEmpty()) Text("No blocked channels.", Modifier.padding(20.dp))
                    names.forEach { name ->
                        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f))
                            TextButton({ store.unblock(name) }) { Text("Unblock") }
                        }
                    }
                }
                "SponsorBlock" -> {
                    var skip by remember { mutableStateOf(store.skipSponsors) }
                    Toggle("SponsorBlock", "Skip marked parts of videos", R.drawable.ic_set_sponsor, skip) {
                        skip = it; store.skipSponsors = it
                    }
                    if (skip) {
                        Heading("Auto jumps by itself. Manual shows a Skip button.")
                        SponsorBlock.kinds.forEach { kind ->
                            var mode by remember { mutableStateOf(store.partMode(kind.key)) }
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(12.dp).background(Color(kind.color), CircleShape))
                                    Text(kind.name, Modifier.padding(start = 12.dp))
                                }
                                Row(Modifier.padding(start = 24.dp), Arrangement.spacedBy(8.dp)) {
                                    listOf("auto" to "Auto", "manual" to "Manual", "off" to "Off")
                                        .forEach { (value, label) ->
                                            FilterChip(mode == value,
                                                { mode = value; store.setPartMode(kind.key, value) },
                                                { Text(label) })
                                        }
                                }
                            }
                        }
                    }
                }
                "Data & backup" -> {
                    Heading("Backup")
                    Entry("Export", "Save everything to one file", R.drawable.ic_set_export) {
                        exporter.launch("vidlark-backup.json")
                    }
                    Entry("Import", "Vidlark backup, or subscriptions from CSV, JSON, ZIP",
                        R.drawable.ic_set_import) { importer.launch(arrayOf("*/*")) }
                    Heading("Channels")
                    Entry("Blocked channels", "See and unblock", R.drawable.ic_set_subs) {
                        section = "Blocked channels"
                    }
                    Heading("Clear")
                    listOf<Triple<String, Int, () -> Unit>>(
                        Triple("Clear watch history", R.drawable.ic_set_history) { store.clear("history") },
                        Triple("Clear search history", R.drawable.ic_set_search) { store.saveSearches(emptyList()) },
                        Triple("Clear subscriptions", R.drawable.ic_set_subs) { store.clear("subs") },
                        Triple("Clear Watch later", R.drawable.ic_set_later) { store.clear("later") },
                        Triple("Clear resume positions", R.drawable.ic_set_resume) { store.clearPositions() }
                    ).forEach { (title, icon, run) -> Entry(title, "", icon) { confirm = title to run } }
                }
                "Updates" -> {
                    var auto by remember { mutableStateOf(store.checkUpdates) }
                    Toggle("Check when the app opens", "", R.drawable.ic_set_auto, auto) {
                        auto = it; store.checkUpdates = it
                    }
                    Entry("Check now", "Version " + BuildConfig.VERSION_NAME, R.drawable.ic_set_update) {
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
                    Entry("Version", BuildConfig.VERSION_NAME, R.drawable.ic_set_version) {}
                    Entry("NewPipeExtractor", BuildConfig.EXTRACTOR, R.drawable.ic_set_backend) {
                        links.openUri("https://github.com/TeamNewPipe/NewPipeExtractor/releases/tag/" +
                            BuildConfig.EXTRACTOR)
                    }
                    Entry("Project", project, R.drawable.ic_set_project) { links.openUri(project) }
                    Entry("License", "GPL-3.0", R.drawable.ic_set_license) {
                        links.openUri("https://www.gnu.org/licenses/gpl-3.0.html")
                    }
                    Entry("Developer", "mrrpsyche", R.drawable.ic_set_person) {
                        links.openUri("https://github.com/mrrpsyche")
                    }
                    Heading("Support with a star")
                    listOf(
                        "Vidlark" to project,
                        "NewPipeExtractor" to "https://github.com/TeamNewPipe/NewPipeExtractor",
                        "SponsorBlock" to "https://github.com/ajayyy/SponsorBlock"
                    ).forEach { (name, link) ->
                        Entry("Star $name", "Opens GitHub", R.drawable.ic_set_star) { links.openUri(link) }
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
private fun Heading(text: String) {
    Text(text, Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun Toggle(title: String, detail: String, icon: Int, on: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Entry(title, detail, icon) { change(!on) } }
        Switch(on, change, Modifier.padding(end = 20.dp))
    }
}

@Composable
private fun Entry(title: String, detail: String, icon: Int, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).heightIn(min = 64.dp)
        .padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.padding(start = 24.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
