package app.vidlark
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import android.os.Bundle
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import org.schabi.newpipe.extractor.stream.Description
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
import androidx.compose.foundation.rememberScrollState
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.stream.StreamInfo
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
    UpdatePopup(store)
    val pages = remember { mutableStateListOf<Page>() }
    var tab by remember { mutableIntStateOf(0) }
    var chip by remember { mutableStateOf("Nightfall") }
    val saved = rememberSaveableStateHolder()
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
                    androidx.compose.foundation.Image(painterResource(R.drawable.ic_title), "Vidlark",
                        Modifier.align(Alignment.CenterStart).statusBarsPadding()
                            .padding(start = 16.dp).height(24.dp).zIndex(1f))
                    TopBar("") {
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
                if (tab == 1) saved.SaveableStateProvider("library") {
                    Library(store, open) { pages.add(ChannelPage(it)) }
                }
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
    else ErrorBox(error, "Couldn't load", Modifier.fillMaxWidth().padding(top = 48.dp)) { attempt++ }
}

// Home feeds are saved on the phone and reload only when pulled.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Feed(store: Store, key: String, open: (Video) -> Unit, fetch: () -> List<Video>) {
    var feed by remember(key) { mutableStateOf(store.feed(key)) }
    var pulls by remember(key) { mutableIntStateOf(0) }
    var busy by remember(key) { mutableStateOf(false) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    LaunchedEffect(key, pulls) {
        if (pulls == 0 && feed != null) return@LaunchedEffect
        busy = true
        error = null
        withContext(Dispatchers.IO) {
            runCatching { fetch().also { store.saveFeed(key, it) } }
        }.onSuccess { feed = store.feed(key) }.onFailure {
            error = it.toString()
            if (feed != null) android.widget.Toast.makeText(context,
                "Couldn't refresh. " + problem(it.toString()).text, android.widget.Toast.LENGTH_SHORT).show()
        }
        busy = false
    }
    PullToRefreshBox(busy && feed != null, { if (!busy) pulls++ }, Modifier.fillMaxSize()) {
        val saved = feed
        if (saved != null) Column {
            val (at, videos) = saved
            Text("Updated ${ago(at)}", Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall)
            Videos(store, videos, open)
        }
        else error?.let { ErrorBox(it, "Couldn't load", Modifier.fillMaxWidth().padding(top = 48.dp)) { pulls++ } }
            ?: Skeleton()
    }
}

// Home: newest videos from subscribed channels.
@Composable
fun Subs(store: Store, open: (Video) -> Unit) {
    val subs = remember(store.revision) { store.list("subs") }
    if (subs.isEmpty()) {
        Text("Search for a video and tap Subs to fill this list.", Modifier.padding(16.dp))
        return
    }
    Feed(store, "subs", open) {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        val results = try {
            pool.invokeAll(subs.map { c ->
                java.util.concurrent.Callable { runCatching { Youtube.latest(c.url) } }
            }).map { it.get() }
        } finally { pool.shutdown() }
        if (results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
        results.flatMap { it.getOrDefault(emptyList()) }.sortedByDescending { it.time }
    }
}

// Nightfall: simple on-device scoring from history and searches.
@Composable
fun Nightfall(store: Store, open: (Video) -> Unit) {
    val history = remember { store.list("history") }
    val searches = remember { store.searches() }
    if (history.isEmpty() && searches.isEmpty()) {
        Text("Search and watch something to start Nightfall.", Modifier.padding(16.dp))
        return
    }
    Feed(store, "nightfall", open) {
        // Videos left early say little about what you like.
        val enjoyed = history.filter { store.enjoyed(it.url) }
        val liked = enjoyed.take(30).groupingBy { it.channel }.eachCount()
        val interests = (searches.take(8) + enjoyed.take(8).map { it.title })
            .flatMap { words(it) }.toSet()
        // New channels that often appear next to what you watched.
        val blocked = store.blocked()
        val known = liked.keys + store.list("subs").map { it.title }
        val near = enjoyed.take(10).flatMap { store.related(it.url).orEmpty() }
            .map { it.channel }.filter { it.isNotEmpty() && it !in known && it !in blocked }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3).map { it.key }
        val queries = (searches.take(3) + near).distinct()
        // Run all requests together. Saved related lists need no request.
        val relatedJobs = enjoyed.take(3).map { v ->
            java.util.concurrent.Callable {
                runCatching {
                    store.related(v.url) ?: Youtube.related(v.url).also { store.saveRelated(v.url, it) }
                }
            }
        }
        val searchJobs = queries.map { q ->
            java.util.concurrent.Callable { runCatching { Youtube.search(q) } }
        }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        val all = try {
            pool.invokeAll(relatedJobs + searchJobs).map { it.get() }
        } finally { pool.shutdown() }
        val related = all.take(relatedJobs.size)
        val suggested = related.flatMap { it.getOrDefault(emptyList()).map { v -> v.url } }
            .groupingBy { it }.eachCount()
        val results = all
        if (results.isNotEmpty() && results.all { it.isFailure })
            throw results.first().exceptionOrNull()!!
        val watched = history.map { it.url }.toSet()
        results.flatMap { it.getOrDefault(emptyList()) }
            .distinctBy { it.url }.filter { it.url !in watched && !isShort(it) && it.channel !in blocked }
            .sortedByDescending { v ->
                (liked[v.channel] ?: 0).coerceAtMost(5) * 2 +
                    words(v.title).count { it in interests } + (suggested[v.url] ?: 0) * 3
            }
            .groupBy { it.channel }.values.flatMap { it.take(3).withIndex() }
            .sortedBy { it.index }.map { it.value }
            .let { store.lowerIgnored(it) }
    }
}

// Filler words that say nothing about a video's topic.
private val FILLER = ("the and for with this that from you your are was how what why when who " +
    "new latest official video videos full part episode best top all can will not out " +
    "hai hain kaise kya wala wali aur mein nahi yeh").split(" ").toSet()

private fun words(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+"))
    .filter { it.length > 2 && it !in FILLER }.toSet()

private fun isShort(v: Video): Boolean {
    val seconds = v.length.split(":").fold(0) { sum, part -> sum * 60 + (part.toIntOrNull() ?: 0) }
    return "/shorts/" in v.url || seconds in 1..60
}

@Composable
fun Library(store: Store, open: (Video) -> Unit, channel: (String) -> Unit) {
    var key by rememberSaveable { mutableStateOf("history") }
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
fun Watch(store: Store, video: Video, open: (Video) -> Unit,
          openChannel: (String) -> Unit, close: () -> Unit) {
    var full by remember { mutableStateOf(false) }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current as Activity
    BackHandler(full) { full = false }
    LaunchedEffect(Unit) { store.add("history", video) }
    val result = load<StreamInfo>(video.url) { Youtube.details(video.url) }
    // A fresh copy fetched after a failed link. The page stays as it is meanwhile.
    var fresh by remember(video.url) { mutableStateOf<StreamInfo?>(null) }
    var reconnecting by remember(video.url) { mutableStateOf(false) }
    val info = fresh ?: result.data
    val vertical = info?.videoOnlyStreams?.firstOrNull()?.let { it.height > it.width } == true
    var seek by remember { mutableStateOf<Long?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val reconnect: () -> Unit = {
        reconnecting = true
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { Youtube.details(video.url) } }
                .onSuccess { fresh = it }.onFailure { error = it.toString() }
            reconnecting = false
        }
    }
    DisposableEffect(full, vertical) {
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (full) {
            activity.requestedOrientation = if (vertical) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            bars.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    val drag: (Float) -> Unit = { y -> scope.launch { offset.snapTo(y.coerceAtLeast(0f)) } }
    val release: (Float) -> Unit = { speed ->
        scope.launch {
            if (offset.value > 500f || speed > 1500f) {
                offset.animateTo(activity.window.decorView.height.toFloat())
                close()
            } else offset.animateTo(0f)
        }
    }
    // Without a player there is nothing else to catch the swipe.
    LaunchedEffect(error) { if (error != null) full = false }
    val swipe = if (info != null && error == null) Modifier else Modifier.pointerInput(Unit) {
        var total = 0f
        var began = 0L
        detectVerticalDragGestures(
            onDragStart = { total = 0f; began = SystemClock.uptimeMillis() },
            onDragEnd = { release(total * 1000 / (SystemClock.uptimeMillis() - began).coerceAtLeast(1)) },
            onDragCancel = { release(0f) }
        ) { _, dy -> total += dy; drag(total) }
    }
    Surface(Modifier.fillMaxSize().then(swipe).graphicsLayer {
        translationY = offset.value
        val part = (offset.value / size.height).coerceIn(0f, 1f)
        scaleX = 1f - part * 0.2f
        scaleY = 1f - part * 0.2f
        alpha = 1f - part * 0.5f
    }) {
    Column(if (full) Modifier.fillMaxSize() else Modifier.fillMaxSize().safeDrawingPadding()) {
        if (info == null) {
            val failed = result.error
            if (failed == null) {
                AsyncImage(video.thumb, null, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                Skeleton()
            } else {
                ErrorBox(failed, "This video couldn't play", Modifier.fillMaxWidth().aspectRatio(16f / 9f)) { tries = 0; refresh(video.url) }
                Text(video.title, Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium)
            }
        }
        else {
            val failed = error
            Box(if (full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                VideoPlayer(info, store.resolution, Modifier.fillMaxSize(),
                    full, { full = !full },
                    remember(video.url) { store.resume(video.url) },
                    { at, total -> store.savePosition(video.url, at, total) },
                    tries >= 2,
                    { code ->
                        if (!reconnecting) {
                            if (tries < 2) { tries++; reconnect() } else error = code
                        }
                    },
                    { store.resolution = it },
                    seek, { seek = null },
                    drag, release)
                if (reconnecting) Column(Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text("Reconnecting…", Modifier.padding(top = 8.dp), color = Color.White)
                }
                // Covers the player without removing it, so speed and quality stay.
                else if (failed != null) ErrorBox(failed, "This video couldn't play",
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).pointerInput(Unit) {}) {
                    error = null; tries = 0; reconnect() }
            }
            val channel = info.uploaderUrl ?: ""
            var subscribed by remember { mutableStateOf(store.list("subs").any { it.url == channel }) }
                        var about by remember { mutableStateOf(false) }
            BackHandler(about && !full) { about = false }
            val avatar = info.uploaderAvatars.lastOrNull()?.url ?: ""
            val next = remember(video.url) {
                info.relatedItems.filterIsInstance<StreamInfoItem>().map { it.toVideo() }
                    .distinctBy { it.url }.filter { it.url != video.url }
            }
            LaunchedEffect(info) { store.saveRelated(video.url, next) }
            if (!full && about) DescriptionPanel(video.title, info, { seek = it }) { about = false }
            else if (!full) LazyColumn {
                item {
                    Column(Modifier.padding(12.dp)) {
                        Text(video.title, Modifier.fillMaxWidth().clickable { about = true },
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium)
                        Text(facts(info), Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodyMedium)
                        if (video.channel in store.blocked()) Text("You've blocked this channel",
                            color = MaterialTheme.colorScheme.error)
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp)
                            .clickable(enabled = channel.isNotEmpty()) { openChannel(channel) }
                            .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(avatar, null, Modifier.size(36.dp).clip(CircleShape),
                                contentScale = ContentScale.Crop)
                            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                Text(video.channel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (info.uploaderSubscriberCount >= 0) Text(
                                    "${short(info.uploaderSubscriberCount)} subscribers",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val toggle = {
                                if (subscribed) store.remove("subs", channel)
                                else store.add("subs", Video(channel, video.channel, video.channel, avatar))
                                subscribed = !subscribed
                            }
                            if (subscribed) OutlinedButton(toggle) { Text("Unsubs") }
                            else Button(toggle, enabled = channel.isNotEmpty()) { Text("Subs") }
                        }
                        HorizontalDivider(Modifier.padding(top = 6.dp))
                        Text("Up next", Modifier.padding(top = 12.dp))
                    }
                }
                val hidden = store.blocked()
                items(next.filter { it.channel !in hidden }) { v -> VideoRow(store, v, open) }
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

@Composable
private fun DescriptionPanel(title: String, info: StreamInfo, jump: (Long) -> Unit, close: () -> Unit) {
    val text = remember(info) {
        val d = info.description
        val raw = d?.content() ?: ""
        if (d?.type() == Description.Type.HTML) android.text.Html.fromHtml(raw).toString() else raw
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
            val color = MaterialTheme.colorScheme.primary
            Text(remember(text, color) { linked(text.ifBlank { "No description." }, color, jump) })
        }
    }
}

// Makes web links and timestamps tappable.
private fun linked(text: String, color: Color, jump: (Long) -> Unit) = buildAnnotatedString {
    append(text)
    val style = TextLinkStyles(SpanStyle(color = color))
    Regex("""https?://\S+""").findAll(text).forEach {
        addLink(LinkAnnotation.Url(it.value, style), it.range.first, it.range.last + 1)
    }
    Regex("""(?<![\d:/=])(?:\d{1,2}:)?\d{1,2}:\d{2}(?![\d:])""").findAll(text).forEach {
        val ms = it.value.split(":").fold(0L) { sum, part -> sum * 60 + part.toLong() } * 1000
        addLink(LinkAnnotation.Clickable("time", style) { _ -> jump(ms) },
            it.range.first, it.range.last + 1)
    }
}
