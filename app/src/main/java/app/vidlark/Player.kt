package app.vidlark

import android.view.GestureDetector
import android.view.MotionEvent
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.ui.PlayerView
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioTrackType
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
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
                compat: Boolean, fail: () -> Unit, seek: Long?, sought: () -> Unit, drag: (Float) -> Unit, release: (Float) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var speed by remember { mutableFloatStateOf(1f) }
    var quality by remember { mutableIntStateOf(max) }
    var controls by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf("") }
    var language by remember { mutableStateOf<String?>(null) }
    val isFull by rememberUpdatedState(full)
    val onFull by rememberUpdatedState(toggleFull)
    val player = remember(info) {
        ExoPlayer.Builder(context)
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build()
    }
    fun record() {
        if (player.duration > 0 && !player.isCurrentMediaItemLive &&
            player.playbackState != Player.STATE_IDLE) save(player.currentPosition, player.duration)
    }
    LaunchedEffect(player) { while (true) { delay(5000); record() } }
    LaunchedEffect(player, quality, language) {
        val at = if (player.mediaItemCount == 0) start else player.currentPosition
        val play = player.mediaItemCount == 0 || player.playWhenReady
        val found = source(info, quality, language, compat)
        if (found == null) fail()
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
                fail()
            }
        }
        player.addListener(listener)
        owner.lifecycle.addObserver(observer)
        onDispose { record(); owner.lifecycle.removeObserver(observer); player.release() }
    }
    Box(modifier) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
            PlayerView(c).apply {
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                setShowNextButton(false)
                setShowPreviousButton(false)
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
                        if (e.x < width / 2) this@apply.player?.seekBack()
                        else this@apply.player?.seekForward()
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
        if (controls || menu.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd)) {
            IconButton({ menu = "main" }) { Icon(Icons.Default.MoreVert, "More", tint = Color.White) }
            DropdownMenu(menu.isNotEmpty(), { menu = "" }) {
                @Composable
                fun item(text: String, click: () -> Unit) = DropdownMenuItem({ Text(text) }, click)
                when (menu) {
                    "main" -> {
                        item("Audio language") { menu = "audio" }
                        item("Resolution (${quality}p)") { menu = "video" }
                        item("Speed (${speed}x)") { menu = "speed" }
                        item("Share") { menu = ""; share(context, info.url) }
                    }
                    "speed" -> listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach {
                        item("${it}x") { speed = it; player.setPlaybackSpeed(it); menu = "" }
                    }
                    "video" -> videos(info).map { height(it.getResolution()) }.distinct().forEach {
                        item("${it}p") { quality = it; menu = "" }
                    }
                    "audio" -> {
                        item("Original") { language = null; menu = "" }
                        tracks(info).mapNotNull { it.audioTrackName }.distinct().forEach {
                            item(it) { language = it; menu = "" }
                        }
                    }
                }
            }
        }
    }
}

// YouTube's own embedded player, used when the streams are refused.
@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
fun OfficialPlayer(url: String, start: Long, modifier: Modifier) {
    val id = Regex("""(?:v=|/shorts/|youtu\.be/)([\w-]{11})""").find(url)?.groupValues?.get(1) ?: return
    var web by remember { mutableStateOf<WebView?>(null) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) web?.onPause()
            if (e == Lifecycle.Event.ON_START) web?.onResume()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    AndroidView(modifier = modifier, factory = { c ->
        WebView(c).apply {
            web = this
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                    request.isForMainFrame
            }
            val src = "https://www.youtube.com/embed/$id?autoplay=1&playsinline=1&rel=0&fs=0&start=${start / 1000}"
            val page = """<body style="margin:0;background:#000"><iframe src="$src" width="100%" height="100%"
                frameborder="0" allow="autoplay; encrypted-media"
                referrerpolicy="strict-origin-when-cross-origin"></iframe></body>"""
            loadDataWithBaseURL("https://app.vidlark/", page, "text/html", "utf-8", null)
        }
    }, onRelease = { it.destroy() })
}
