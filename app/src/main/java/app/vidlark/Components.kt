package app.vidlark
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow

@Composable
fun TopBar(title: String, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp).heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (back != null) IconButton(back) { Icon(Icons.Default.KeyboardArrowLeft, "Back", Modifier.size(32.dp)) }
            Text(title, Modifier.weight(1f).padding(start = 12.dp), maxLines = 1,
                style = MaterialTheme.typography.titleLarge)
            actions()
        }
    }
}

fun share(context: android.content.Context, url: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
        .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, url)
    context.startActivity(android.content.Intent.createChooser(send, "Share"))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoRow(store: Store, v: Video, open: (Video) -> Unit, delete: (() -> Unit)? = null,
             selected: Boolean = false, longPress: (() -> Unit)? = null) {
    var menu by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val done = remember(v.url, store.revision) { store.progress(v.url) }
    Row(Modifier.fillMaxWidth()
        .background(if (selected) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
        .combinedClickable(onClick = { open(v) }, onLongClick = longPress).padding(start = 12.dp, top = 3.dp, bottom = 3.dp)) {
        Box(Modifier.width(140.dp).aspectRatio(16f / 9f)) {
            AsyncImage(v.thumb, null, Modifier.fillMaxSize())
            if (v.length.isNotEmpty()) Text(v.length,
                Modifier.align(Alignment.BottomStart).padding(3.dp)
                    .background(androidx.compose.ui.graphics.Color(0xCC000000))
                    .padding(horizontal = 4.dp),
                color = androidx.compose.ui.graphics.Color.White,
                style = MaterialTheme.typography.labelSmall)
            if (done > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(done).height(3.dp)
                .background(MaterialTheme.colorScheme.primary))
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(v.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(v.channel, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            Text(v.info, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        Box {
            var picking by remember { mutableStateOf(false) }
            val download = rememberDownloader()
            if (picking) MorphMenu(true, { picking = false }, downloadActions(v.url, null) { quality ->
                picking = false; download(v.url, v.title, quality) })
            val downloadIcon = ImageVector.vectorResource(R.drawable.ic_menu_download)
            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More") }
            MorphMenu(menu, { menu = false }, listOfNotNull(
                Action("Share", "Send the video link", Icons.Default.Share) {
                    menu = false; share(context, v.url) },
                Action("Download", "Save to your phone", downloadIcon) {
                    menu = false; picking = true },
                Action("Watch later", "Save it for another time", Icons.Default.DateRange) {
                    store.add("later", v); menu = false },
                if (v.channel.isEmpty()) null else Action("Block channel", "Hide its videos in Vidlark",
                    Icons.Default.Close) { menu = false; store.block(v.channel) },
                delete?.let { remove -> Action("Delete", "Remove from this list", Icons.Default.Delete) {
                    menu = false; remove() } }
            ))
        }
    }
}

@Composable
fun Videos(store: Store, items: List<Video>, open: (Video) -> Unit, from: String? = null) {
    var picked by remember(from) { mutableStateOf(emptySet<String>()) }
    val selecting = picked.isNotEmpty()
    // Your own lists stay complete. Everything else hides blocked channels.
    val shown = if (from != null) items else remember(items, store.revision) {
        val blocked = store.blocked()
        items.filter { it.channel !in blocked }
    }
    fun toggle(url: String) { picked = if (url in picked) picked - url else picked + url }
    BackHandler(selecting) { picked = emptySet() }
    Column(Modifier.fillMaxSize()) {
        if (selecting && from != null) Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ picked = emptySet() }) { Icon(Icons.Default.Close, "Cancel") }
            Text("${picked.size} selected", Modifier.weight(1f))
            TextButton({ picked = items.map { it.url }.toSet() }) { Text("Select all") }
            TextButton({ store.removeAll(from, picked); picked = emptySet() }) { Text("Delete") }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(shown) { v ->
                VideoRow(store, v, { if (selecting) toggle(v.url) else open(v) },
                    delete = from?.let { key -> { store.remove(key, v.url) } },
                    selected = v.url in picked,
                    longPress = if (from != null) ({ toggle(v.url) }) else null)
            }
        }
    }
}
