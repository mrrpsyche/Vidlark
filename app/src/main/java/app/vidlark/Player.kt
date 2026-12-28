package app.vidlark

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.ui.PlayerView
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.StreamInfo

private fun height(resolution: String) = resolution.substringBefore("p").toIntOrNull() ?: 0

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun source(info: StreamInfo, max: Int): MediaSource? {
    val factory = DefaultMediaSourceFactory(DefaultHttpDataSource.Factory().setUserAgent(AGENT))
    fun make(url: String) = factory.createMediaSource(MediaItem.fromUri(url))

    val choices = info.videoOnlyStreams
        .filter { it.isUrl && it.format == MediaFormat.MPEG_4 }
        .sortedBy { height(it.getResolution()) }
    val video = choices.lastOrNull { height(it.getResolution()) <= max } ?: choices.firstOrNull()
    val audio = info.audioStreams
        .filter { it.isUrl && it.format == MediaFormat.M4A }
        .maxByOrNull { it.averageBitrate }
    if (video != null && audio != null) {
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
fun VideoPlayer(info: StreamInfo, max: Int) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val player = remember(info) {
        ExoPlayer.Builder(context).build().apply {
            source(info, max)?.let { setMediaSource(it); prepare(); playWhenReady = true }
        }
    }
    DisposableEffect(player) {
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) player.pause()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); player.release() }
    }
    AndroidView(
        factory = { PlayerView(it) },
        update = { it.player = player; it.keepScreenOn = true },
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f))
}
