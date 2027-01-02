package app.vidlark

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.stream.StreamInfoItem

private class Feed(val items: List<InfoItem>, val next: Page?, val tab: ListLinkHandler?)

private val labels = listOf(ChannelTabs.VIDEOS to "Videos", ChannelTabs.SHORTS to "Shorts",
    ChannelTabs.PLAYLISTS to "Playlists", ChannelTabs.LIVESTREAMS to "Live",
    ChannelTabs.ALBUMS to "Albums")

private fun feed(info: ChannelInfo, filter: String): Feed {
    val tab = info.tabs.firstOrNull { filter in it.contentFilters }
        ?: return Feed(emptyList(), null, null)
    val page = ChannelTabInfo.getInfo(ServiceList.YouTube, tab)
    return Feed(page.relatedItems, page.nextPage, tab)
}

@Composable
fun Channel(store: Store, url: String, open: (Video) -> Unit,
            playlist: (String, String) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val result = load(url, true) {
        Youtube.hashCode()
        ChannelInfo.getInfo(ServiceList.YouTube, url)
    }
    val picked = remember(url) { mutableStateOf("") }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar("Channel", back) {
            result.data?.let { found ->
                val isBlocked = remember(store.revision) { found.name in store.blocked() }
                TextButton({
                    if (isBlocked) store.unblock(found.name)
                    else store.block(found.name, found.avatars.lastOrNull()?.url ?: "")
                }) { Text(if (isBlocked) "Unblock" else "Block") }
            }
            IconButton({ share(context, url) }) { Icon(painterResource(R.drawable.ic_share), "Share") }
        }
        val info = result.data
        if (info == null) Status(result.error)
        else Pull(url) { Content(store, url, info, picked, open, playlist) }
    }
}

@Composable
private fun Content(store: Store, url: String, info: ChannelInfo, picked: MutableState<String>, open: (Video) -> Unit,
                    playlist: (String, String) -> Unit) {
    val chips = labels.filter { (filter, _) -> info.tabs.any { filter in it.contentFilters } }
    val chip = picked.value.ifEmpty { chips.firstOrNull()?.first ?: "about" }
    var subscribed by remember { mutableStateOf(store.list("subs").any { it.url == url }) }
    val result = load("$url#$chip", true) { feed(info, chip) }
    val data = result.data
    var extra by remember(data) { mutableStateOf(emptyList<InfoItem>()) }
    var next by remember(data) { mutableStateOf(data?.next) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val avatar = info.avatars.lastOrNull()?.url ?: ""
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            info.banners.lastOrNull()?.url?.let {
                AsyncImage(it, null, Modifier.fillMaxWidth().height(100.dp),
                    contentScale = ContentScale.Crop)
            }
            Box(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(avatar, null, Modifier.size(84.dp).clip(CircleShape))
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(info.name, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                        if (info.subscriberCount >= 0) Text("${short(info.subscriberCount)} subscribers",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    val toggle = {
                        if (subscribed) store.remove("subs", url)
                        else store.add("subs", Video(url, info.name, info.name, avatar))
                        subscribed = !subscribed
                    }
                    if (subscribed) OutlinedButton(toggle) { Text("Unsubs") }
                    else Button(toggle) { Text("Subs") }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (chips + ("about" to "About")).forEach { (key, name) ->
                    FilterChip(chip == key, { picked.value = key }, { Text(name) })
                }
            }
        }
        if (chip == "about") item {
            Text(linked(info.description?.ifBlank { null } ?: "No description.",
                    MaterialTheme.colorScheme.primary) {}, Modifier.padding(16.dp))
        } else if (data == null) item { Status(result.error) }
        else {
            items(data.items + extra) { entry ->
                when (entry) {
                    is StreamInfoItem -> {
                        val v = entry.toVideo().copy(channel = info.name)
                        if (chip == ChannelTabs.SHORTS) ShortRow(store, v, open) else VideoRow(store, v, open)
                    }
                    is PlaylistInfoItem -> PlaylistRow(entry) { playlist(entry.url, entry.name) }
                }
            }
            if (Page.isValid(next) && data.tab != null) item {
                TextButton({
                    busy = true
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                ChannelTabInfo.getMoreItems(ServiceList.YouTube, data.tab, next!!)
                            }
                        }.onSuccess { extra = extra + it.items; next = it.nextPage }
                        busy = false
                    }
                }, enabled = !busy) { Text(if (busy) "Loading…" else "Load more") }
            }
        }
    }
}

@Composable
fun Playlist(store: Store, url: String, name: String, open: (Video) -> Unit, back: () -> Unit) {
    val result = load(url, true) {
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, url)
        info to info.relatedItems.filterIsInstance<StreamInfoItem>().map { it.toVideo() }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar("Playlist", back)
        val data = result.data
        if (data == null) Status(result.error)
        else LazyColumn(Modifier.fillMaxSize()) {
            val (info, videos) = data
            item {
                Column(Modifier.padding(12.dp)) {
                    AsyncImage(info.thumbnails.lastOrNull()?.url, null,
                        Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentScale = ContentScale.Crop)
                    Text(name, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleLarge)
                    val count = if (info.streamCount >= 0) "${info.streamCount} videos" else ""
                    Text(listOf(info.uploaderName ?: "", count).filter { it.isNotEmpty() }.joinToString(" · "))
                }
            }
            itemsIndexed(videos) { i, v ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", Modifier.padding(start = 12.dp).width(28.dp))
                    Box(Modifier.weight(1f)) { VideoRow(store, v, open) }
                }
            }
        }
    }
}

@Composable
fun PlaylistRow(entry: PlaylistInfoItem, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(horizontal = 12.dp, vertical = 5.dp)) {
        Column(Modifier.width(140.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(124.dp).height(4.dp).background(MaterialTheme.colorScheme.outline))
            Box(Modifier.padding(top = 2.dp).fillMaxWidth().aspectRatio(16f / 9f)) {
                AsyncImage(entry.thumbnails.lastOrNull()?.url, null, Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop)
                if (entry.streamCount >= 0) Text("≡ ${entry.streamCount}",
                    Modifier.align(Alignment.BottomEnd).padding(3.dp).background(Color(0xCC000000))
                        .padding(horizontal = 4.dp),
                    color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(entry.name, maxLines = 2)
            Text(entry.uploaderName ?: "", style = MaterialTheme.typography.bodySmall, maxLines = 1)
            Text("Playlist", style = MaterialTheme.typography.bodySmall)
        }
    }
}

// The Shorts list lacks details, so fetch them only for rows on screen.
private val shorts = java.util.concurrent.ConcurrentHashMap<String, Video>()

@Composable
private fun ShortRow(store: Store, v: Video, open: (Video) -> Unit) {
    val full by produceState(shorts[v.url] ?: v, v.url) {
        if (shorts[v.url] != null) return@produceState
        val d = withContext(Dispatchers.IO) { runCatching { Youtube.details(v.url) }.getOrNull() }
            ?: return@produceState
        val views = if (d.viewCount >= 0) "${short(d.viewCount)} views" else ""
        val age = d.uploadDate?.instant?.epochSecond?.let { ago(it) } ?: d.textualUploadDate ?: ""
        value = v.copy(
            info = listOf(views, age).filter { it.isNotEmpty() }.joinToString(" · "),
            length = if (d.duration > 0) android.text.format.DateUtils.formatElapsedTime(d.duration) else "")
        shorts[v.url] = value
    }
    VideoRow(store, full, open)
}
