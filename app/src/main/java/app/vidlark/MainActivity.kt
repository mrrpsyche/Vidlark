package app.vidlark
import android.os.Bundle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import org.schabi.newpipe.extractor.stream.StreamInfoItem

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = Store(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF90CAF9))) {
                Surface(Modifier.fillMaxSize()) { App(store) }
            }
        }
    }
}

private sealed interface Page
private data object SearchPage : Page
private data object SettingsPage : Page
private data class WatchPage(val video: Video) : Page

@Composable
private fun App(store: Store) {
    val pages = remember { mutableStateListOf<Page>() }
    var tab by remember { mutableIntStateOf(0) }
    var chip by remember { mutableStateOf("All") }
    var typed by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val open: (Video) -> Unit = { pages.add(WatchPage(it)) }
    fun back() { pages.removeAt(pages.lastIndex) }
    BackHandler(pages.isNotEmpty()) { back() }

    when (val page = pages.lastOrNull()) {
        is WatchPage -> key(page.video.url) { Watch(store, page.video, open) }
        SearchPage -> Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            TopBar("Search", { back() })
            Search(store, typed, query, { typed = it }, {
                typed = it
                query = it
                store.addSearch(it)
            }, open)
        }
        SettingsPage -> Settings(store) { back() }
        null -> Scaffold(
            topBar = {
                Box(Modifier.statusBarsPadding()) {
                    TopBar("Vidlark") {
                        IconButton({ typed = ""; query = ""; pages.add(SearchPage) }) {
                            Icon(Icons.Default.Search, "Search")
                        }
                        IconButton({ pages.add(SettingsPage) }) {
                            Icon(Icons.Default.Settings, "Settings")
                        }
                    }
                }
            },
            bottomBar = {
                Surface(tonalElevation = 3.dp) {
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().height(52.dp)) {
                        Tab("Home", tab == 0, { tab = 0 }) { Icon(Icons.Default.Home, null) }
                        Tab("Library", tab == 1, { tab = 1 }) {
                            Icon(painterResource(R.drawable.ic_folder), null)
                        }
                    }
                }
            }
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                if (tab == 1) Library(store, open)
                else {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("All", "Subs", "Music", "Gaming", "Tech", "News", "Movies",
                            "Sports", "Learning").forEach {
                            FilterChip(chip == it, { chip = it }, { Text(it) })
                        }
                    }
                    when (chip) {
                        "Subs" -> Home(store, open)
                        "All" -> Mixed(store, open)
                        else -> key(chip) {
                            val result = load(chip) { Youtube.search(chip) }
                            result.data?.let { Videos(store, it, open) } ?: Status(result.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Tab(name: String, selected: Boolean, click: () -> Unit,
                         icon: @Composable () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.weight(1f).fillMaxHeight().clickable(onClick = click),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        CompositionLocalProvider(LocalContentColor provides color) {
            icon()
            Text(name, style = MaterialTheme.typography.labelSmall)
        }
    }
}

// All: subscriptions and recent searches, mixed.
@Composable
fun Mixed(store: Store, open: (Video) -> Unit) {
    val hidden = store.list("hidden").map { it.url }.toSet()
    val feed = load("mixed") {
        val topics = store.searches().take(3).ifEmpty { listOf("popular videos") }
        val results = topics.map { runCatching { Youtube.search(it).take(10) } } +
            store.list("subs").take(5).map { runCatching { Youtube.latest(it.url).take(5) } }
        if (results.all { it.isFailure }) throw Exception(results.first().exceptionOrNull())
        val lists = results.map { it.getOrDefault(emptyList()) }
        (0 until 10).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }.distinctBy { it.url }
    }
    feed.data?.let { all -> Videos(store, all.filter { it.url !in hidden }, open) }
        ?: Status(feed.error)
}

class Load<T>(val data: T? = null, val error: String? = null)

@Composable
fun <T> load(key: Any, block: () -> T): Load<T> {
    var state by remember(key) { mutableStateOf(Load<T>()) }
    LaunchedEffect(key) {
        state = withContext(Dispatchers.IO) {
            try { Load(block()) } catch (e: Exception) { Load(error = e.toString()) }
        }
    }
    return state
}

@Composable
fun Status(error: String?) {
    Column(Modifier.padding(16.dp)) {
        if (error == null) CircularProgressIndicator()
        else {
            Text("Something failed. Check your internet, or update Vidlark.")
            Text(error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun Search(store: Store, typed: String, query: String, type: (String) -> Unit,
                   submit: (String) -> Unit, open: (Video) -> Unit) {
    val focus = LocalFocusManager.current
    val keyboard = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (query.isEmpty()) keyboard.requestFocus() }
    fun go(text: String) {
        if (text.isBlank()) return
        focus.clearFocus()
        submit(text.trim())
    }
    OutlinedTextField(typed, type, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).focusRequester(keyboard), singleLine = true,
        label = { Text("Search videos") },
        trailingIcon = {
            if (typed.isNotEmpty()) IconButton({ type("") }) { Icon(Icons.Default.Close, "Clear") }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { go(typed) }))

    if (query.isNotEmpty() && typed.trim() == query) {
        val result = load(query) { Youtube.search(query) }
        result.data?.let { Videos(store, it, open) } ?: Status(result.error)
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
            Text(text, Modifier.fillMaxWidth().clickable { go(text) }
                .padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
}

// Home: subscriptions, with channels you watch most ranked first.
@Composable
fun Home(store: Store, open: (Video) -> Unit) {
    val subs = remember { store.list("subs") }
    val hidden = store.list("hidden").map { it.url }.toSet()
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
    feed.data?.let { all -> Videos(store, all.filter { it.url !in hidden }, open) } ?: Status(feed.error)
}

@Composable
fun Library(store: Store, open: (Video) -> Unit) {
    var key by remember { mutableStateOf("history") }
    var version by remember { mutableIntStateOf(0) }
    Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(key == "history", { key = "history" }, { Text("History") })
        FilterChip(key == "later", { key = "later" }, { Text("Watch later") })
        FilterChip(key == "subs", { key = "subs" }, { Text("Channels") })
    }
    val items = remember(key, version) { store.list(key) }
    if (key == "subs") LazyColumn {
        items(items) { c ->
            ListItem({ Text(c.title) }, trailingContent = {
                TextButton({ store.remove("subs", c.url); version++ }) { Text("Unsubscribe") }
            })
        }
    } else Videos(store, items, open)
}

@Composable
fun Settings(store: Store, back: () -> Unit) {
    var message by remember { mutableStateOf("") }
    @Composable
    fun action(title: String, run: () -> Unit) =
        ListItem({ Text(title) }, Modifier.clickable { run(); message = "Done: $title" })
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("Settings", back)
        var resolution by remember { mutableIntStateOf(store.resolution) }
        Text("Video", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.primary)
        Text("Maximum resolution", Modifier.padding(horizontal = 16.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(144, 240, 360, 480, 720, 1080).forEach {
                FilterChip(resolution == it, { resolution = it; store.resolution = it },
                    { Text("${it}p") })
            }
        }
        Text("Data", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.primary)
        action("Clear watch history") { store.clear("history") }
        action("Clear search history") { store.saveSearches(emptyList()) }
        action("Show hidden videos again") { store.clear("hidden") }
        Text("About", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.primary)
        ListItem({ Text("Vidlark " + BuildConfig.VERSION_NAME) },
            supportingContent = { Text("GPL-3.0 · github.com/mrrpsyche/Vidlark") })
        Text(message, Modifier.padding(16.dp))
    }
}

@Composable
fun Watch(store: Store, video: Video, open: (Video) -> Unit) {
    LaunchedEffect(Unit) { store.add("history", video) }
    val result = load<StreamInfo>(video.url) { Youtube.details(video.url) }
    val info = result.data
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (info == null) Status(result.error)
        else {
            VideoPlayer(info, store.resolution)
            val channel = info.uploaderUrl ?: ""
            var subscribed by remember { mutableStateOf(store.list("subs").any { it.url == channel }) }
            var saved by remember { mutableStateOf(false) }
            val next = remember(info) {
                info.relatedItems.filterIsInstance<StreamInfoItem>().map { it.toVideo() }
            }
            var removed by remember { mutableStateOf(emptySet<String>()) }
            LazyColumn {
                item {
                    Column(Modifier.padding(12.dp)) {
                        Text(video.title, style = MaterialTheme.typography.titleMedium)
                        Text(video.channel, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button({
                                if (subscribed) store.remove("subs", channel)
                                else store.add("subs", Video(channel, video.channel, video.channel, ""))
                                subscribed = !subscribed
                            }, enabled = channel.isNotEmpty()) {
                                Text(if (subscribed) "Unsubscribe" else "Subscribe")
                            }
                            OutlinedButton({ store.add("later", video); saved = true }) {
                                Text(if (saved) "Saved" else "Watch later")
                            }
                        }
                        Text("Up next", Modifier.padding(top = 12.dp))
                    }
                }
                items(next.filter { it.url !in removed }) { v ->
                    VideoRow(store, v, open) { removed = removed + v.url }
                }
            }
        }
    }
}
