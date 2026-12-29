package app.vidlark
import android.os.Bundle
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import org.schabi.newpipe.extractor.stream.Description
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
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
        val clear = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(clear))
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
private data class ChannelPage(val url: String) : Page
private data class PlaylistPage(val url: String, val name: String) : Page
private data class WatchPage(val video: Video) : Page

@Composable
private fun App(store: Store) {
    val pages = remember { mutableStateListOf<Page>() }
    var tab by remember { mutableIntStateOf(0) }
    var chip by remember { mutableStateOf("Nightfall") }
    var typed by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var origin by remember { mutableIntStateOf(0) }
    val open: (Video) -> Unit = {
        if (pages.none { p -> p is WatchPage }) origin = pages.size
        pages.add(WatchPage(it))
    }
    fun back() { pages.removeAt(pages.lastIndex) }
    var lastBack by remember { mutableLongStateOf(0L) }
    fun toList() { while (pages.size > origin) back() }
    LaunchedEffect(lastBack) { if (lastBack > 0) { delay(500); lastBack = 0L } }
    BackHandler(pages.isNotEmpty() || lastBack > 0) {
        val now = System.currentTimeMillis()
        if (now - lastBack < 500) toList() else if (pages.isNotEmpty()) {
            val watching = pages.any { it is WatchPage }
            back()
            lastBack = if (watching) now else 0L
        }
    }

    when (val page = pages.lastOrNull { it !is WatchPage }) {
        is ChannelPage -> Channel(store, page.url, open,
            { url, name -> pages.add(PlaylistPage(url, name)) }) { back() }
        is PlaylistPage -> Playlist(store, page.url, page.name, open) { back() }
        is WatchPage -> {}
        SearchPage -> Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
            Search(store, typed, query, { typed = it }, {
                typed = it
                query = it
                store.addSearch(it)
            }, { back() }, open, { pages.add(ChannelPage(it)) },
                { url, name -> pages.add(PlaylistPage(url, name)) })
        }
        SettingsPage -> Settings(store) { back() }
        null -> Scaffold(
            topBar = {
                Box {
                    TopBar("Vidlark") {
                        IconButton({ typed = ""; query = ""; pages.add(SearchPage) }) {
                            Icon(painterResource(R.drawable.ic_search_colour), "Search",
                                Modifier.size(24.dp), tint = Color.Unspecified)
                        }
                        IconButton({ pages.add(SettingsPage) }) {
                            Icon(painterResource(R.drawable.ic_gear), "Settings", Modifier.size(24.dp))
                        }
                    }
                }
            },
            bottomBar = {
                Capsule(tab) { tab = it }
            }
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                if (tab == 1) Library(store, open) { pages.add(ChannelPage(it)) }
                else {
                    Row(Modifier.padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Nightfall", "Subs").forEach {
                            FilterChip(chip == it, { chip = it }, { Text(it) })
                        }
                    }
                    if (chip == "Subs") Subs(store, open) else Nightfall(store, open)
                }
            }
        }
    }
    val top = pages.lastOrNull()
    if (top is WatchPage) key(top.video.url) {
        Watch(store, top.video, open, { pages.add(ChannelPage(it)) }, { toList() })
    }
}

class Load<T>(val data: T? = null, val error: String? = null)

private var attempt by mutableIntStateOf(0)
private val cache = mutableMapOf<Any, Any>()

fun refresh(key: Any) {
    cache.keys.removeAll { it == key || (it is String && it.startsWith("$key#")) }
    attempt++
}

@Suppress("UNCHECKED_CAST")
@Composable
fun <T> load(key: Any, keep: Boolean = false, block: () -> T): Load<T> {
    var state by remember(key, attempt) { mutableStateOf(Load(cache[key] as T?)) }
    LaunchedEffect(key, attempt) {
        if (state.data == null) state = withContext(Dispatchers.IO) {
            try {
                Load(block().also { if (keep) cache[key] = it as Any })
            } catch (e: Exception) { Load(error = e.toString()) }
        }
    }
    return state
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Pull(key: Any, content: @Composable () -> Unit) {
    PullToRefreshBox(false, { refresh(key) }, Modifier.fillMaxSize()) { content() }
}

@Composable
fun Status(error: String?) {
    if (error == null) Skeleton()
    else Column(Modifier.padding(16.dp)) {
        Text("Something failed. Check your internet, or update Vidlark.")
        Text(error, style = MaterialTheme.typography.bodySmall)
        Button({ attempt++ }) { Text("Retry") }
    }
}

// Home: subscriptions, with channels you watch most ranked first.
@Composable
fun Subs(store: Store, open: (Video) -> Unit) {
    val subs = remember { store.list("subs") }
    val hidden = store.list("hidden").map { it.url }.toSet()
    if (subs.isEmpty()) {
        Text("Search for a video and tap Subs to fill this list.", Modifier.padding(16.dp))
        return
    }
    val key = "subs" + subs.joinToString { it.url }
    val feed = load(key, true) {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        val results = try {
            pool.invokeAll(subs.map { c ->
                java.util.concurrent.Callable { runCatching { Youtube.latest(c.url) } }
            }).map { it.get() }
        } finally { pool.shutdown() }
        if (results.all { it.isFailure }) throw Exception(results.first().exceptionOrNull())
        results.flatMap { it.getOrDefault(emptyList()) }.sortedByDescending { it.time }
    }
    Pull(key) {
        feed.data?.let { all -> Videos(store, all.filter { it.url !in hidden }, open) }
            ?: Status(feed.error)
    }
}

// Nightfall: simple on-device scoring from history and searches.
@Composable
fun Nightfall(store: Store, open: (Video) -> Unit) {
    val hidden = store.list("hidden").map { it.url }.toSet()
    val history = remember { store.list("history") }
    val searches = remember { store.searches() }
    if (history.isEmpty() && searches.isEmpty()) {
        Text("Search and watch something to start Nightfall.", Modifier.padding(16.dp))
        return
    }
    val feed = load("nightfall", true) {
        val liked = history.take(30).groupingBy { it.channel }.eachCount()
        val words = (searches.take(8) + history.take(8).map { it.title })
            .flatMap { it.lowercase().split(" ") }.filter { it.length > 3 }.toSet()
        val queries = (searches.take(3) + liked.entries.sortedByDescending { it.value }
            .take(3).map { it.key }).distinct()
        val results = queries.map { runCatching { Youtube.search(it) } } +
            store.list("subs").take(4).map { runCatching { Youtube.latest(it.url) } }
        if (results.isNotEmpty() && results.all { it.isFailure })
            throw Exception(results.first().exceptionOrNull())
        val watched = history.map { it.url }.toSet()
        results.flatMap { it.getOrDefault(emptyList()) }
            .distinctBy { it.url }.filter { it.url !in watched }
            .sortedByDescending { v ->
                (liked[v.channel] ?: 0).coerceAtMost(5) * 2 +
                    words.count { it in v.title.lowercase() }
            }
            .groupBy { it.channel }.values.flatMap { it.take(3).withIndex() }
            .sortedBy { it.index }.map { it.value }
    }
    Pull("nightfall") {
        feed.data?.let { all -> Videos(store, all.filter { it.url !in hidden }, open) }
            ?: Status(feed.error)
    }
}

@Composable
fun Library(store: Store, open: (Video) -> Unit, channel: (String) -> Unit) {
    var key by remember { mutableStateOf("history") }
    Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(key == "history", { key = "history" }, { Text("History") })
        FilterChip(key == "later", { key = "later" }, { Text("Watch later") })
        FilterChip(key == "subs", { key = "subs" }, { Text("Channels") })
    }
    val items = remember(key, store.revision) { store.list(key) }
    if (key == "subs") LazyColumn {
        items(items) { c ->
            if (c.thumb.isEmpty()) LaunchedEffect(c.url) {
                val icon = withContext(Dispatchers.IO) { runCatching { Youtube.avatar(c.url) }.getOrNull() }
                if (icon != null) { store.setThumb(c.url, icon) }
            }
            ListItem({ Text(c.title) }, Modifier.clickable { channel(c.url) },
                leadingContent = {
                    AsyncImage(c.thumb, null, Modifier.size(44.dp).clip(CircleShape))
                }, trailingContent = {
                TextButton({ store.remove("subs", c.url) }) { Text("Unsubs") }
            })
        }
    } else Videos(store, items, open, key)
}

@Composable
fun Settings(store: Store, back: () -> Unit) {
    var message by remember { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            message = "Importing…"
            message = withContext(Dispatchers.IO) {
                runCatching {
                    val found = readSubscriptions(context, uri)
                    if (found.isEmpty()) "No YouTube subscriptions found in this file"
                    else store.addSubs(found).let { "Imported $it, skipped ${found.size - it}" }
                }.getOrElse { "Couldn't read this file" }
            }
        }
    }
    @Composable
    fun action(title: String, run: () -> Unit) =
        ListItem({ Text(title) }, Modifier.clickable { run(); message = "Done: $title" })
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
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
        ListItem({ Text("Import subscriptions (ZIP or CSV)") },
            Modifier.clickable { picker.launch(arrayOf("*/*")) })
        action("Clear watch history") { store.clear("history") }
        action("Clear search history") { store.saveSearches(emptyList()) }
        Text("About", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.primary)
        ListItem({ Text("Vidlark " + BuildConfig.VERSION_NAME) },
            supportingContent = { Text("GPL-3.0 · github.com/mrrpsyche/Vidlark") })
        Text(message, Modifier.padding(16.dp))
    }
}

@Composable
fun Watch(store: Store, video: Video, open: (Video) -> Unit,
          openChannel: (String) -> Unit, close: () -> Unit) {
    var full by remember { mutableStateOf(false) }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current as Activity
    DisposableEffect(full) {
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (full) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            bars.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    BackHandler(full) { full = false }
    LaunchedEffect(Unit) { store.add("history", video) }
    val result = load<StreamInfo>(video.url) { Youtube.details(video.url) }
    val info = result.data
    Surface(Modifier.fillMaxSize().graphicsLayer {
        translationY = offset.value
        val part = (offset.value / size.height).coerceIn(0f, 1f)
        scaleX = 1f - part * 0.2f
        scaleY = 1f - part * 0.2f
        alpha = 1f - part * 0.5f
    }) {
    Column(if (full) Modifier.fillMaxSize() else Modifier.fillMaxSize().safeDrawingPadding()) {
        if (info == null) {
            if (result.error == null) {
                AsyncImage(video.thumb, null, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            }
            Status(result.error)
        }
        else {
            VideoPlayer(info, store.resolution,
                if (full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                full, { full = !full },
                remember(info) { store.resume(video.url) },
                { at, total -> store.savePosition(video.url, at, total) },
                { refresh(video.url) },
                { y -> scope.launch { offset.snapTo(y.coerceAtLeast(0f)) } },
                { speed ->
                    scope.launch {
                        if (offset.value > 500f || speed > 1500f) {
                            offset.animateTo(activity.window.decorView.height.toFloat())
                            close()
                        } else offset.animateTo(0f)
                    }
                })
            val channel = info.uploaderUrl ?: ""
            var subscribed by remember { mutableStateOf(store.list("subs").any { it.url == channel }) }
                        var about by remember { mutableStateOf(false) }
            BackHandler(about && !full) { about = false }
            val avatar = info.uploaderAvatars.lastOrNull()?.url ?: ""
            val hidden = remember { store.list("hidden").map { it.url }.toSet() }
            val next = remember(info) {
                info.relatedItems.filterIsInstance<StreamInfoItem>().map { it.toVideo() }
                    .distinctBy { it.url }.filter { it.url != video.url && it.url !in hidden }
            }
            if (!full && about) DescriptionPanel(video.title, info) { about = false }
            else if (!full) LazyColumn {
                item {
                    Column(Modifier.padding(12.dp)) {
                        Text(video.title, Modifier.fillMaxWidth().clickable { about = true },
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium)
                        Text(facts(info), Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodyMedium)
                        Card(Modifier.fillMaxWidth().padding(top = 10.dp),
                            shape = MaterialTheme.shapes.extraLarge) {
                            Row(Modifier.clickable(enabled = channel.isNotEmpty()) { openChannel(channel) }
                                .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(avatar, null, Modifier.size(44.dp).clip(CircleShape),
                                    contentScale = ContentScale.Crop)
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    Text(video.channel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (info.uploaderSubscriberCount >= 0) Text(
                                        "${short(info.uploaderSubscriberCount)} subscribers",
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                val toggle = {
                                    if (subscribed) store.remove("subs", channel)
                                    else store.add("subs", Video(channel, video.channel, video.channel, avatar))
                                    subscribed = !subscribed
                                }
                                if (subscribed) OutlinedButton(toggle) { Text("Unsubs") }
                                else Button(toggle, enabled = channel.isNotEmpty()) { Text("Subs") }
                            }
                        }
                        Text("Up next", Modifier.padding(top = 12.dp))
                    }
                }
                items(next) { v -> VideoRow(store, v, open) }
            }
        }
    }
    }
}

private fun facts(info: StreamInfo): String {
    val views = if (info.viewCount >= 0) "${short(info.viewCount)} views" else ""
    val age = info.uploadDate?.instant?.epochSecond?.let { ago(it) } ?: info.textualUploadDate ?: ""
    return listOf(views, age).filter { it.isNotEmpty() }.joinToString(" · ")
}

private fun ago(then: Long): String {
    val seconds = (System.currentTimeMillis() / 1000 - then).coerceAtLeast(0)
    val (size, name) = listOf(31536000L to "year", 2592000L to "month", 604800L to "week",
        86400L to "day", 3600L to "hour", 60L to "minute")
        .firstOrNull { seconds >= it.first } ?: return "just now"
    val n = seconds / size
    return "$n $name${if (n > 1) "s" else ""} ago"
}

@Composable
private fun DescriptionPanel(title: String, info: StreamInfo, close: () -> Unit) {
    val text = remember(info) {
        val d = info.description
        val raw = d?.content ?: ""
        if (d?.type == Description.HTML) android.text.Html.fromHtml(raw).toString() else raw
    }
    var pulled by remember { mutableFloatStateOf(0f) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().pointerInput(Unit) {
            detectVerticalDragGestures(onDragStart = { pulled = 0f },
                onDragEnd = { if (pulled > 80f) close() }) { _, dy -> pulled += dy }
        }.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Description", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(close) { Icon(Icons.Default.Close, "Close") }
        }
        HorizontalDivider()
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            val date = info.textualUploadDate ?: ""
            Text(listOf(facts(info), date).filter { it.isNotEmpty() }.joinToString("\n"),
                Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
            Text(text.ifBlank { "No description." })
        }
    }
}
