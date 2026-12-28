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

private class Profile(val info: ChannelInfo, val tab: ListLinkHandler?,
                      val videos: List<Video>, val next: Page?)

private fun profile(url: String): Profile {
    Youtube.hashCode() // makes sure the extractor is started
    val info = ChannelInfo.getInfo(ServiceList.YouTube, url)
    val tab = info.tabs.firstOrNull { ChannelTabs.VIDEOS in it.contentFilters }
    val page = tab?.let { ChannelTabInfo.getInfo(ServiceList.YouTube, it) }
    return Profile(info, tab, page?.relatedItems.orEmpty().filterIsInstance<StreamInfoItem>()
        .map { it.toVideo().copy(channel = info.name) }, page?.nextPage)
}

@Composable
fun Channel(store: Store, url: String, open: (Video) -> Unit, back: () -> Unit) {
    val result = load(url) { profile(url) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("Channel", back)
        val data = result.data
        if (data == null) {
            Status(result.error)
            return@Column
        }
        val info = data.info
        val avatar = info.avatars.lastOrNull()?.url ?: ""
        var videos by remember(data) { mutableStateOf(data.videos) }
        var next by remember(data) { mutableStateOf(data.next) }
        var subscribed by remember { mutableStateOf(store.list("subs").any { it.url == url }) }
        var more by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        var busy by remember { mutableStateOf(false) }
        var removed by remember { mutableStateOf(store.list("hidden").map { it.url }.toSet()) }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                info.banners.lastOrNull()?.url?.let {
                    AsyncImage(it, null, Modifier.fillMaxWidth().height(90.dp),
                        contentScale = ContentScale.Crop)
                }
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(avatar, null, Modifier.size(56.dp).clip(CircleShape))
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(info.name, style = MaterialTheme.typography.titleMedium)
                        if (info.subscriberCount >= 0) {
                            Text("${short(info.subscriberCount)} subscribers")
                        }
                    }
                    Button({
                        if (subscribed) store.remove("subs", url)
                        else store.add("subs", Video(url, info.name, info.name, avatar))
                        subscribed = !subscribed
                    }) { Text(if (subscribed) "Unsubs" else "Subs") }
                }
                Text(info.description ?: "",
                    Modifier.clickable { more = !more }.padding(horizontal = 12.dp),
                    maxLines = if (more) Int.MAX_VALUE else 2,
                    style = MaterialTheme.typography.bodySmall)
            }
            items(videos.filter { it.url !in removed }) { v ->
                VideoRow(store, v, open) { removed = removed + v.url }
            }
            if (Page.isValid(next) && data.tab != null) item {
                TextButton({
                    busy = true
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                ChannelTabInfo.getMoreItems(ServiceList.YouTube, data.tab, next!!)
                            }
                        }.onSuccess { page ->
                            videos = (videos + page.items.filterIsInstance<StreamInfoItem>()
                                .map { it.toVideo().copy(channel = info.name) }).distinctBy { it.url }
                            next = page.nextPage
                        }
                        busy = false
                    }
                }, enabled = !busy) { Text(if (busy) "Loading…" else "Load more") }
            }
        }
    }
}
