package app.vidlark

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.delay
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.stream.StreamInfo

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = Store(this)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface { App(store) } } }
    }
}

private class Load<T>(val data: T? = null, val error: String? = null)

@Composable
private fun <T> load(key: Any, block: () -> T): Load<T> {
    var state by remember(key) { mutableStateOf(Load<T>()) }
    LaunchedEffect(key) {
        state = withContext(Dispatchers.IO) {
            try { Load(block()) } catch (e: Exception) { Load(error = e.toString()) }
        }
    }
    return state
}

@Composable
private fun Status(error: String?) {
    Column(Modifier.padding(16.dp)) {
        if (error == null) CircularProgressIndicator()
        else {
            Text("Something failed. Check your internet, or update Vidlark.")
            Text(error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Videos(items: List<Video>, open: (Video) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        items(items) { v ->
            Column(Modifier.clickable { open(v) }.padding(12.dp)) {
                AsyncImage(v.thumb, null, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                Text(v.title, maxLines = 2)
                Text(v.channel, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun App(store: Store) {
    var tab by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf<Video?>(null) }
    var typed by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var chip by remember { mutableStateOf("All") }
    var settings by remember { mutableStateOf(false) }

    val current = playing
    if (current != null) {
        BackHandler { playing = null }
        Watch(store, current)
        return
    }
    if (settings) AlertDialog(
        onDismissRequest = { settings = false },
        title = { Text("Vidlark " + BuildConfig.VERSION_NAME) },
        text = {
            Column {
                TextButton({ store.clear("history") }) { Text("Clear watch history") }
                TextButton({ store.saveSearches(emptyList()) }) { Text("Clear search history") }
            }
        },
        confirmButton = { TextButton({ settings = false }) { Text("Close") } })
    Scaffold(topBar = {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Vidlark", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton({ settings = true }) { Icon(Icons.Default.Settings, "Settings") }
        }
    }, bottomBar = {
        NavigationBar {
            listOf("Home" to Icons.Default.Home, "Search" to Icons.Default.Search,
                "Library" to Icons.Default.Favorite).forEachIndexed { i, (name, icon) ->
                NavigationBarItem(tab == i, { tab = i }, { Icon(icon, null) }, label = { Text(name) })
            }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> {
                    Row(Modifier.padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("All", "Tech", "Music").forEach {
                            FilterChip(chip == it, { chip = it }, { Text(it) })
                        }
                    }
                    if (chip == "All") Home(store) { playing = it }
                    else {
                        val result = load(chip) { Youtube.search(chip) }
                        result.data?.let { list -> Videos(list) { playing = it } }
                            ?: Status(result.error)
                    }
                }
                1 -> Search(store, typed, query, { typed = it }, {
                    typed = it
                    query = it
                    store.addSearch(it)
                }) { playing = it }
                else -> Library(store) { playing = it }
            }
        }
    }
}

@Composable
private fun Search(store: Store, typed: String, query: String, type: (String) -> Unit,
                   submit: (String) -> Unit, open: (Video) -> Unit) {
    val focus = LocalFocusManager.current
    fun go(text: String) {
        if (text.isBlank()) return
        focus.clearFocus()
        submit(text.trim())
    }
    OutlinedTextField(typed, type, Modifier.fillMaxWidth().padding(12.dp), singleLine = true,
        label = { Text("Search videos") },
        trailingIcon = {
            if (typed.isNotEmpty()) IconButton({ type("") }) { Icon(Icons.Default.Close, "Clear") }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { go(typed) }))

    if (query.isNotEmpty() && typed.trim() == query) {
        val result = load(query) { Youtube.search(query) }
        result.data?.let { Videos(it, open) } ?: Status(result.error)
        return
    }
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(typed) {
        suggestions = emptyList()
        if (typed.isNotBlank()) {
            delay(300)
            suggestions = withContext(Dispatchers.IO) {
                runCatching { Youtube.suggest(typed) }.getOrDefault(emptyList())
            }
        }
    }
    val recent = store.searches().filter { it.contains(typed.trim(), ignoreCase = true) }
    LazyColumn(Modifier.fillMaxSize()) {
        items((recent + suggestions).distinct()) { text ->
            ListItem({ Text(text) }, Modifier.clickable { go(text) },
                supportingContent = if (text in recent) ({ Text("Recent") }) else null)
        }
    }
}

// Home: subscriptions, with channels you watch most ranked first.
@Composable
private fun Home(store: Store, open: (Video) -> Unit) {
    val subs = remember { store.list("subs") }
    if (subs.isEmpty()) {
        Text("Search for a video and tap Subscribe to fill your Home.", Modifier.padding(16.dp))
        return
    }
    val feed = load("all") {
        val history = store.list("history")
        val watched = history.map { it.url }.toSet()
        val score = history.groupingBy { it.channel }.eachCount()
        val results = subs.map { runCatching { Youtube.latest(it.url) } }
        if (results.all { it.isFailure }) throw Exception(results.first().exceptionOrNull())
        results.flatMap { it.getOrDefault(emptyList()) }
            .sortedWith(compareBy<Video> { it.url in watched }
                .thenByDescending { score[it.channel] ?: 0 })
    }
    feed.data?.let { Videos(it, open) } ?: Status(feed.error)
}

@Composable
private fun Library(store: Store, open: (Video) -> Unit) {
    var key by remember { mutableStateOf("history") }
    var version by remember { mutableIntStateOf(0) }
    Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(key == "history", { key = "history" }, { Text("History") })
        FilterChip(key == "later", { key = "later" }, { Text("Watch later") })
        TextButton({ store.clear(key); version++ }) { Text("Clear") }
    }
    val items = remember(key, version) { store.list(key) }
    Videos(items, open)
}

@Composable
private fun Watch(store: Store, video: Video) {
    LaunchedEffect(video) { store.add("history", video) }
    val result = load<StreamInfo>(video.url) { Youtube.details(video.url) }
    val info = result.data
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (info == null) Status(result.error)
        else {
            VideoPlayer(info)
            val channelUrl = info.uploaderUrl ?: ""
            var subscribed by remember {
                mutableStateOf(store.list("subs").any { it.url == channelUrl })
            }
            var saved by remember { mutableStateOf(false) }
            Column(Modifier.padding(12.dp)) {
                Text(video.title)
                Text(video.channel, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({
                        if (subscribed) store.remove("subs", channelUrl)
                        else store.add("subs", Video(channelUrl, video.channel, video.channel, ""))
                        subscribed = !subscribed
                    }, enabled = channelUrl.isNotEmpty()) {
                        Text(if (subscribed) "Unsubscribe" else "Subscribe")
                    }
                    OutlinedButton({ store.add("later", video); saved = true }) {
                        Text(if (saved) "Saved" else "Watch later")
                    }
                }
            }
        }
    }
}
