package app.vidlark

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream

private fun height(v: VideoStream) = v.getResolution().substringBefore('p').toIntOrNull() ?: 0

// The files one download needs. Only formats that Android can join without extra libraries.
fun pickStreams(info: StreamInfo, quality: Int): List<Stream> {
    val audio = info.audioStreams.filter { it.isUrl && it.format == MediaFormat.M4A }
        .sortedWith(compareByDescending<AudioStream> {
            it.audioTrackType?.name.let { type -> type == null || type == "ORIGINAL" }
        }.thenByDescending { it.averageBitrate }).firstOrNull()
    if (quality == 0) return listOfNotNull(audio)
    val picture = info.videoOnlyStreams
        .filter { it.isUrl && it.format == MediaFormat.MPEG_4 && it.codec?.startsWith("avc") == true }
        .filter { height(it) <= quality }
        .maxByOrNull { height(it) }
    if (picture != null && audio != null) return listOf(picture, audio)
    return listOfNotNull(info.videoStreams.filter { it.isUrl && it.format == MediaFormat.MPEG_4 }
        .maxByOrNull { height(it) })
}

// An estimate in bytes, or 0 if YouTube gives too little to tell.
fun estimate(info: StreamInfo, quality: Int): Long = pickStreams(info, quality).sumOf { s ->
    val exact = s.itagItem?.contentLength ?: -1L
    val rate = when (s) {
        is VideoStream -> s.bitrate.toLong()
        is AudioStream -> s.averageBitrate * 1000L
        else -> 0L
    }
    if (exact > 0) exact else rate.coerceAtLeast(0) * info.duration / 8
}
