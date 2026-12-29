package app.vidlark
import androidx.compose.foundation.background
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import org.schabi.newpipe.extractor.stream.StreamInfoItem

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

@Composable
fun VideoRow(store: Store, v: Video, open: (Video) -> Unit, hide: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    Row(Modifier.fillMaxWidth().clickable { open(v) }.padding(start = 12.dp, top = 3.dp, bottom = 3.dp)) {
        Box(Modifier.width(140.dp).aspectRatio(16f / 9f)) {
            AsyncImage(v.thumb, null, Modifier.fillMaxSize())
            if (v.length.isNotEmpty()) Text(v.length,
                Modifier.align(Alignment.BottomStart).padding(3.dp)
                    .background(androidx.compose.ui.graphics.Color(0xCC000000))
                    .padding(horizontal = 4.dp),
                color = androidx.compose.ui.graphics.Color.White,
                style = MaterialTheme.typography.labelSmall)
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(v.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(v.channel, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            Text(v.info, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Share") }, { menu = false; share(context, v.url) })
                DropdownMenuItem({ Text("Watch later") }, { store.add("later", v); menu = false })
            }
        }
    }
}

@Composable
fun Videos(store: Store, items: List<Video>, open: (Video) -> Unit) {
    var removed by remember(items) { mutableStateOf(emptySet<String>()) }
    LazyColumn(Modifier.fillMaxSize()) {
        items(items.filter { it.url !in removed }) { v ->
            VideoRow(store, v, open) { removed = removed + v.url }
        }
    }
}

