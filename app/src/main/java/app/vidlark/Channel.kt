package app.vidlark

import androidx.compose.foundation.clickable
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
            Text(info.description?.ifBlank { null } ?: "No description.", Modifier.padding(16.dp))
        } else if (data == null) item { Status(result.error) }
        else {
            items(data.items + extra) { entry ->
                when (entry) {
                    is StreamInfoItem -> VideoRow(store, entry.toVideo().copy(channel = info.name), open)
                    is PlaylistInfoItem -> ListItem({ Text(entry.name) },
                        Modifier.clickable { playlist(entry.url, entry.name) },
                        supportingContent = {
                            if (entry.streamCount >= 0) Text("${entry.streamCount} videos")
                        },
                        leadingContent = {
                            AsyncImage(entry.thumbnails.lastOrNull()?.url, null, Modifier.size(100.dp, 56.dp))
                        })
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
        PlaylistInfo.getInfo(ServiceList.YouTube, url).relatedItems
            .filterIsInstance<StreamInfoItem>().map { it.toVideo() }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(name, back)
        result.data?.let { Videos(store, it, open) } ?: Status(result.error)
    }
}
