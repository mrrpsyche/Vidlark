package app.vidlark

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem

private var filter by mutableStateOf("videos")

@Composable
fun Search(store: Store, typed: String, query: String, type: (String) -> Unit,
           submit: (String) -> Unit, back: () -> Unit, open: (Video) -> Unit,
           channel: (String) -> Unit, playlist: (String, String) -> Unit) {
    val focus = LocalFocusManager.current
    val keyboard = remember { FocusRequester() }
    var menu by remember { mutableStateOf(false) }
    var cleared by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { if (query.isEmpty()) keyboard.requestFocus() }
    fun go(text: String) {
        if (text.isBlank()) return
        focus.clearFocus()
        submit(text.trim())
    }

    Surface(Modifier.statusBarsPadding().padding(start = 10.dp, end = 10.dp, top = 16.dp, bottom = 6.dp),
        shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.Default.KeyboardArrowLeft, "Back", Modifier.size(32.dp)) }
            Box(Modifier.weight(1f)) {
                if (typed.isEmpty()) Text("Search")
                BasicTextField(typed, type, Modifier.fillMaxWidth().focusRequester(keyboard),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { go(typed) }))
            }
            if (typed.isNotEmpty()) IconButton({ type("") }) { Icon(Icons.Default.Close, "Clear") }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Filter") }
                MorphMenu(menu, { menu = false }, listOf(
                    Triple("videos", "Videos", Icons.Default.PlayArrow),
                    Triple("channels", "Channels", Icons.Default.Person),
                    Triple("playlists", "Playlists", Icons.Default.List)
                ).map { (key, name, icon) ->
                    Action(name, if (filter == key) "Selected" else "Search for " + name.lowercase(), icon) {
                        filter = key; menu = false }
                } + Action("Clear history", "Forget your searches", Icons.Default.Delete) {
                    store.saveSearches(emptyList()); cleared++; menu = false })
            }
        }
    }

    if (query.isNotEmpty() && typed.trim() == query) {
        val result = load(filter + ":" + query, true) { Youtube.find(query, filter) }
        val found = result.data
        if (found == null) Status(result.error)
        else if (filter == "videos") {
            Videos(store, found.filterIsInstance<StreamInfoItem>().map { it.toVideo() }, open)
        } else LazyColumn(Modifier.fillMaxSize()) {
            val blocked = store.blocked()
            items(found.filter { it is PlaylistInfoItem || it.name !in blocked }) { entry ->
                if (entry is PlaylistInfoItem) PlaylistRow(entry) { playlist(entry.url, entry.name) }
                else ListItem({ Text(entry.name) }, Modifier.clickable { channel(entry.url) },
                    leadingContent = {
                        AsyncImage(entry.thumbnails.lastOrNull()?.url, null, Modifier.size(48.dp).clip(CircleShape))
                    })
            }
        }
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
    val recent = remember(typed, cleared) {
        store.searches().filter { it.contains(typed.trim(), ignoreCase = true) }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items((recent + suggestions).distinct()) { text ->
            Row(Modifier.fillMaxWidth().clickable { go(text) }
                .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (text in recent) Icon(painterResource(R.drawable.ic_recent), null, Modifier.size(18.dp))
                else Icon(Icons.Default.Search, null, Modifier.size(18.dp))
                Text(text, Modifier.padding(start = 14.dp))
            }
        }
    }
}
