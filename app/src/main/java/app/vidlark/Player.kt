package app.vidlark

import android.view.GestureDetector
import android.view.MotionEvent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.ui.PlayerView
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioTrackType
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.extractor.stream.StreamInfo

private fun height(resolution: String) = resolution.substringBefore("p").toIntOrNull() ?: 0

private fun videos(info: StreamInfo) = info.videoOnlyStreams
    .filter { it.isUrl && it.format == MediaFormat.MPEG_4 && !it.codec.orEmpty().startsWith("av01") }
    .sortedBy { height(it.getResolution()) }

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun tracks(info: StreamInfo) = info.audioStreams
    .filter { it.isUrl && it.format == MediaFormat.M4A }

private fun source(info: StreamInfo, max: Int, language: String?, compat: Boolean): MediaSource? {
    val factory = DefaultMediaSourceFactory(DefaultHttpDataSource.Factory().setUserAgent(AGENT))
    fun make(url: String) = factory.createMediaSource(MediaItem.fromUri(url))
    val choices = videos(info)
    val video = choices.lastOrNull { height(it.getResolution()) <= max } ?: choices.firstOrNull()
    val all = tracks(info)
    val wanted = all.filter { language != null && it.audioTrackName == language }
        .ifEmpty { all.filter { it.audioTrackType == AudioTrackType.ORIGINAL } }
        .ifEmpty { all.filter { it.audioTrackType != AudioTrackType.DUBBED } }
        .ifEmpty { all }
    val audio = wanted.maxByOrNull { it.averageBitrate }
    val simple = info.videoStreams.any { it.isUrl } || info.hlsUrl.isNotEmpty()
    if (video != null && audio != null && !(compat && simple)) {
        return MergingMediaSource(make(video.content), make(audio.content))
    }
    info.videoStreams.firstOrNull { it.isUrl }?.let { return make(it.content) }
    if (info.hlsUrl.isNotEmpty()) {
        return factory.createMediaSource(
            MediaItem.Builder().setUri(info.hlsUrl).setMimeType(MimeTypes.APPLICATION_M3U8).build())
    }
    return null
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideoPlayer(info: StreamInfo, max: Int, modifier: Modifier, full: Boolean,
                toggleFull: () -> Unit, start: Long, save: (Long, Long) -> Unit,
                compat: Boolean, fail: (String) -> Unit, keep: (Int) -> Unit, seek: Long?, sought: () -> Unit, drag: (Float) -> Unit, release: (Float) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var speed by remember { mutableFloatStateOf(1f) }
    var quality by remember { mutableIntStateOf(max) }
    var controls by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf("") }
    var language by remember { mutableStateOf<String?>(null) }
    val isFull by rememberUpdatedState(full)
    val onFull by rememberUpdatedState(toggleFull)
    val onFail by rememberUpdatedState(fail)
    // One player for the whole video, also across fresh links.
    val player = remember {
        ExoPlayer.Builder(context)
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build()
    }
    var notice by remember { mutableStateOf("") }
    var jumped by remember { mutableStateOf<Pair<String, Long>?>(null) }
    val store = remember { Store(context) }
    LaunchedEffect(player) {
        if (!store.skipSponsors) return@LaunchedEffect
        val parts = withContext(Dispatchers.IO) { SponsorBlock.segments(info.id) }
        while (parts.isNotEmpty()) {
            val at = player.currentPosition
            val part = parts.firstOrNull { at >= it.first && at < it.last - 500 }
            if (part != null && player.isPlaying) {
                player.seekTo(part.last)
                notice = "Sponsor skipped"
                delay(1500)
                notice = ""
            }
            delay(250)
        }
    }
    // The time makes each double tap show the label afresh.
    LaunchedEffect(jumped) { if (jumped != null) { delay(600); jumped = null } }
    fun record() {
        if (player.duration > 0 && !player.isCurrentMediaItemLive &&
            player.playbackState != Player.STATE_IDLE) save(player.currentPosition, player.duration)
    }
    LaunchedEffect(player) { while (true) { delay(5000); record() } }
    LaunchedEffect(player, info, quality, language) {
        val at = if (player.mediaItemCount == 0) start else player.currentPosition
        val play = player.mediaItemCount == 0 || player.playWhenReady
        val found = source(info, quality, language, compat)
        if (found == null) fail("No playable stream")
        found?.let {
            player.setMediaSource(it, at)
            player.prepare()
            player.playWhenReady = play
        }
    }
    LaunchedEffect(seek) { seek?.let { player.seekTo(it); sought() } }
    DisposableEffect(player) {
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) { record(); player.pause() }
        }
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (player.duration > 0) save(player.currentPosition, player.duration)
                onFail(error.errorCodeName)
            }
        }
        player.addListener(listener)
        owner.lifecycle.addObserver(observer)
        onDispose { record(); owner.lifecycle.removeObserver(observer); player.release() }
    }
    Box(modifier) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
            PlayerView(c).apply {
                setKeepContentOnPlayerReset(true)
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                setShowNextButton(false)
                setShowPreviousButton(false)
                findViewById<DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress)?.let {
                    it.setPlayedColor(0xFF90CAF9.toInt())
                    it.setScrubberColor(0xFF90CAF9.toInt())
                }
                // No dark strip behind the time.
                findViewById<android.view.View>(androidx.media3.ui.R.id.exo_bottom_bar)
                    ?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                findViewById<android.view.View>(androidx.media3.ui.R.id.exo_settings)?.let {
                    it.layoutParams = it.layoutParams.apply { width = 0; height = 0 }
                    it.setPadding(0, 0, 0, 0)
                }
                setControllerVisibilityListener(PlayerView.ControllerVisibilityListener {
                    controls = it == android.view.View.VISIBLE
                })
                var startY = 0f
                var startTime = 0L
                var dragging = false
                val taps = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
                    override fun onDown(e: MotionEvent) = true
                    override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                        if (isControllerFullyVisible) hideController() else showController()
                        return true
                    }
                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        val left = e.x < width / 2
                        if (left) this@apply.player?.seekBack() else this@apply.player?.seekForward()
                        jumped = (if (left) "−10s" else "+10s") to e.eventTime
                        return true
                    }
                })
                setOnTouchListener { _, e ->
                    taps.onTouchEvent(e)
                    val dy = e.rawY - startY
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            startY = e.rawY
                            startTime = e.eventTime
                            dragging = false
                        }
                        MotionEvent.ACTION_MOVE -> if (!isFull && (dragging || dy > 30)) {
                            dragging = true
                            drag(dy)
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            val far = 60 * resources.displayMetrics.density
                            if (dragging) release(dy * 1000 / (e.eventTime - startTime).coerceAtLeast(1))
                            else if (e.actionMasked == MotionEvent.ACTION_UP &&
                                (if (isFull) dy > far else dy < -far)) onFull()
                        }
                    }
                    true
                }
            }
        }, update = { it.player = player; it.keepScreenOn = true })
        val label = Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape)
            .padding(horizontal = 14.dp, vertical = 8.dp)
        jumped?.let { (text, _) ->
            Text(text, Modifier.align(if (text.startsWith("+")) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(24.dp).then(label), color = Color.White)
        }
        if (notice.isNotEmpty()) Text(notice, Modifier.align(Alignment.TopCenter).padding(12.dp).then(label),
            color = Color.White)
        if (controls || menu.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd)) {
            IconButton({ menu = "main" }) {
                Icon(painterResource(R.drawable.ic_player_settings), "Settings", Modifier.size(24.dp),
                    tint = Color.White)
            }
            val audioIcon = ImageVector.vectorResource(R.drawable.ic_menu_audio)
            val qualityIcon = ImageVector.vectorResource(R.drawable.ic_menu_quality)
            val speedIcon = ImageVector.vectorResource(R.drawable.ic_menu_speed)
            val none = Icons.Default.PlayArrow
            val tick = Icons.Default.Check
            MorphMenu(menu.isNotEmpty(), { menu = "" }, when (menu) {
                "speed" -> listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).map {
                    Action("${it}x", "", if (speed == it) tick else none) {
                        speed = it; player.setPlaybackSpeed(it); menu = "" }
                }
                "video" -> videos(info).map { height(it.getResolution()) }.distinct().map {
                    Action("${it}p", "", if (quality == it) tick else none) {
                        quality = it; keep(it); menu = "" }
                }
                "audio" -> listOf(Action("Original", "", if (language == null) tick else none) {
                    language = null; menu = "" }) +
                    tracks(info).mapNotNull { it.audioTrackName }.distinct().map {
                        Action(it, "", if (language == it) tick else none) { language = it; menu = "" }
                    }
                else -> listOf(
                    Action("Audio language", "Choose the voice track", audioIcon) { menu = "audio" },
                    Action("Resolution", "Now ${quality}p", qualityIcon) { menu = "video" },
                    Action("Speed", "Now ${speed}x", speedIcon) { menu = "speed" },
                    Action("Share", "Send the video link", Icons.Default.Share) {
                        menu = ""; share(context, info.url) })
            })
        }
    }
}

