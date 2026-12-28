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
import androidx.compose.ui.Modifier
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

    val current = playing
    if (current != null) {
        BackHandler { playing = null }
        Watch(store, current)
        return
    }
    Scaffold(bottomBar = {
        NavigationBar {
            listOf("Home" to Icons.Default.Home, "Search" to Icons.Default.Search,
                "Library" to Icons.Default.Favorite).forEachIndexed { i, (name, icon) ->
                NavigationBarItem(tab == i, { tab = i }, { Icon(icon, null) }, label = { Text(name) })
            }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> Home(store) { playing = it }
                1 -> {
                    OutlinedTextField(typed, { typed = it },
                        Modifier.fillMaxWidth().padding(12.dp), singleLine = true,
                        label = { Text("Search videos") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { query = typed.trim() }))
                    if (query.isNotEmpty()) {
                        val result = load(query) { Youtube.search(query) }
                        result.data?.let { list -> Videos(list) { playing = it } }
                            ?: Status(result.error)
                    }
                }
                else -> Library(store) { playing = it }
            }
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
    val feed = load(Unit) {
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
