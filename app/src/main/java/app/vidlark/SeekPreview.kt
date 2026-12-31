package app.vidlark

import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.imageLoader
import coil.request.ImageRequest
import org.schabi.newpipe.extractor.stream.Frameset
import org.schabi.newpipe.extractor.stream.StreamInfo

// The small picture shown while dragging the progress bar.
@Composable
fun SeekPreview(info: StreamInfo, at: Long) {
    val frames: Frameset = info.previewFrames.maxByOrNull { it.frameWidth } ?: return
    val box = frames.getFrameBoundsAt(at)
    val url = frames.urls.getOrNull(box[0]) ?: return
    val context = LocalContext.current
    // One sheet holds many pictures, so it is loaded once and cut here.
    val sheet by produceState<Pair<String, android.graphics.Bitmap>?>(null, url) {
        val request = ImageRequest.Builder(context).data(url).allowHardware(false)
            .size(coil.size.Size.ORIGINAL).build()
        (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.let { value = url to it.bitmap }
    }
    val bitmap = sheet?.takeIf { it.first == url }?.second ?: return
    val width = (box[3] - box[1]).coerceAtMost(bitmap.width - box[1])
    val height = (box[4] - box[2]).coerceAtMost(bitmap.height - box[2])
    if (width <= 0 || height <= 0) return
    Canvas(Modifier.width(128.dp).aspectRatio(width.toFloat() / height)) {
        drawImage(bitmap.asImageBitmap(), srcOffset = IntOffset(box[1], box[2]),
            srcSize = IntSize(width, height), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
    }
}
