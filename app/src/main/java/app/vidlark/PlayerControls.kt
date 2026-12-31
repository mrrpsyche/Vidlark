package app.vidlark

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import org.schabi.newpipe.extractor.stream.StreamInfo
import kotlinx.coroutines.delay

private fun clock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
    else "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun PlayerButton(icon: Int, label: String, size: Int = 24, click: () -> Unit) {
    IconButton(click, Modifier.size((size + 24).dp)) {
        Icon(painterResource(icon), label, Modifier.size(size.dp), tint = Color.White)
    }
}

// The layer over the video. "hide" runs after three quiet seconds.
@Composable
fun BoxScope.PlayerControls(player: Player, info: StreamInfo, parts: List<Part>, full: Boolean, keepOpen: Boolean, toggleFull: () -> Unit,
                            lock: () -> Unit, hide: () -> Unit) {
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var length by remember { mutableLongStateOf(player.duration) }
    var playing by remember { mutableStateOf(player.playWhenReady) }
    var live by remember { mutableStateOf(player.isCurrentMediaItemLive) }
    var dragged by remember { mutableStateOf<Float?>(null) }
    // Changes on every touch of a control, to restart the hiding time.
    var touched by remember { mutableIntStateOf(0) }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            length = player.duration
            playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            live = player.isCurrentMediaItemLive
            delay(250)
        }
    }
    LaunchedEffect(playing, keepOpen, dragged, touched) {
        if (playing && !keepOpen && dragged == null) { delay(3000); hide() }
    }
    // Takes no touches, so taps and swipes still reach the video.
    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.35f)))
    Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(28.dp), Alignment.CenterVertically) {
        PlayerButton(R.drawable.ic_play_back, "Back 10 seconds", 34) { touched++; player.seekBack() }
        PlayerButton(if (playing) R.drawable.ic_play_pause else R.drawable.ic_play_start,
            if (playing) "Pause" else "Play", 44) {
            touched++
            if (playing) player.pause()
            else {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                player.play()
            }
            playing = !playing
        }
        PlayerButton(R.drawable.ic_play_forward, "Forward 10 seconds", 34) { touched++; player.seekForward() }
    }
    if (full) Box(Modifier.align(Alignment.TopStart).padding(8.dp)) {
        PlayerButton(R.drawable.ic_play_lock, "Lock screen", 22, lock)
    }
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
        .padding(horizontal = if (full) 32.dp else 12.dp).padding(bottom = if (full) 16.dp else 0.dp)) {
        val known = !live && length > 0
        val part = dragged ?: if (known) (position.toFloat() / length).coerceIn(0f, 1f) else 0f
        dragged?.let { if (known) Box(Modifier.align(Alignment.CenterHorizontally)) {
            SeekPreview(info, (it * length).toLong())
        } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (live) Text("LIVE", color = Color.White, style = MaterialTheme.typography.labelLarge)
            else if (known) {
                Text(clock((part * length).toLong()), color = Color.White,
                    style = MaterialTheme.typography.labelLarge)
                Text(" / " + clock(length), color = Color.LightGray,
                    style = MaterialTheme.typography.labelLarge)
            }
            val chapter = info.streamSegments.lastOrNull { it.startTimeSeconds * 1000L <= part * length }
            Text(if (known && chapter != null) " · " + chapter.title else "", Modifier.weight(1f),
                color = Color.White, maxLines = 1, style = MaterialTheme.typography.labelLarge)
            PlayerButton(if (full) R.drawable.ic_play_small else R.drawable.ic_play_full,
                if (full) "Leave full screen" else "Full screen", 20, toggleFull)
        }
        if (known) {
            val accent = MaterialTheme.colorScheme.primary
            Canvas(Modifier.fillMaxWidth().height(24.dp)
                .pointerInput(length) {
                    detectTapGestures { touched++; player.seekTo((it.x / size.width * length).toLong()) }
                }
                .pointerInput(length) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragged = (it.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = {
                            dragged?.let { at -> position = (at * length).toLong(); player.seekTo(position) }
                            dragged = null
                        },
                        onDragCancel = { dragged = null }
                    ) { change, _ -> dragged = (change.position.x / size.width).coerceIn(0f, 1f) }
                }) {
                val thick = 3.dp.toPx()
                val top = size.height / 2 - thick / 2
                fun line(share: Float, color: Color) = drawRoundRect(color, Offset(0f, top),
                    Size(size.width * share, thick), CornerRadius(thick))
                line(1f, Color.White.copy(alpha = 0.3f))
                line((player.bufferedPosition.toFloat() / length).coerceIn(0f, 1f), Color.White.copy(alpha = 0.5f))
                line(part, accent)
                // Marked parts stay visible over the played line.
                parts.forEach {
                    val from = (it.start.toFloat() / length).coerceIn(0f, 1f)
                    val to = (it.end.toFloat() / length).coerceIn(0f, 1f)
                    drawRect(Color(it.kind.color), Offset(size.width * from, top),
                        Size(size.width * (to - from), thick))
                }
                // A small gap marks where each chapter starts.
                info.streamSegments.filter { it.startTimeSeconds > 0 }.forEach {
                    val x = size.width * (it.startTimeSeconds * 1000f / length).coerceIn(0f, 1f)
                    drawRect(Color.Black, Offset(x, top), Size(2.dp.toPx(), thick))
                }
                drawCircle(accent, (if (dragged == null) 6.dp else 9.dp).toPx(),
                    Offset(size.width * part, size.height / 2))
            }
        }
    }
}
