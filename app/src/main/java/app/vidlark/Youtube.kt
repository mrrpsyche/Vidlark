package app.vidlark

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

const val AGENT = "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0"

object Http : Downloader() {
    private val client = OkHttpClient()

    override fun execute(request: Request): Response {
        val method = request.httpMethod()
        val body = request.dataToSend()?.toRequestBody()
            ?: if (method == "POST") ByteArray(0).toRequestBody() else null
        val builder = okhttp3.Request.Builder().url(request.url()).method(method, body)
            .header("User-Agent", AGENT)
        request.headers().forEach { (name, values) ->
            builder.removeHeader(name)
            values.forEach { builder.addHeader(name, it) }
        }
        client.newCall(builder.build()).execute().use {
            // 429 means YouTube is blocking this network.
            if (it.code == 429) throw ReCaptchaException("Too many requests", request.url())
            return Response(it.code, it.message, it.headers.toMultimap(),
                it.body?.string(), it.request.url.toString())
        }
    }
}

// All extractor calls live here, so YouTube fixes stay in one file.
object Youtube {
    private val service get() = ServiceList.YouTube

    init { NewPipe.init(Http) }

    fun search(query: String): List<Video> {
        val handler = service.searchQHFactory.fromQuery(query, listOf("videos"), "")
        return SearchInfo.getInfo(service, handler).relatedItems
            .filterIsInstance<StreamInfoItem>().map { it.toVideo() }
    }

    fun find(query: String, filter: String): List<org.schabi.newpipe.extractor.InfoItem> {
        val handler = service.searchQHFactory.fromQuery(query, listOf(filter), "")
        return SearchInfo.getInfo(service, handler).relatedItems
    }

    fun suggest(query: String): List<String> =
        service.suggestionExtractor.suggestionList(query)

    fun avatar(channelUrl: String): String? =
        ChannelInfo.getInfo(service, channelUrl).avatars.lastOrNull()?.url

    fun latest(channelUrl: String): List<Video> {
        val channel = ChannelInfo.getInfo(service, channelUrl)
        val tab = channel.tabs.firstOrNull { ChannelTabs.VIDEOS in it.contentFilters }
            ?: return emptyList()
        return ChannelTabInfo.getInfo(service, tab).relatedItems
            .filterIsInstance<StreamInfoItem>().take(10).map { it.toVideo() }
    }

    fun details(url: String): StreamInfo = StreamInfo.getInfo(service, url)

    fun related(url: String): List<Video> =
        details(url).relatedItems.filterIsInstance<StreamInfoItem>().map { it.toVideo() }

}

fun StreamInfoItem.toVideo(): Video {
    val length = if (duration > 0) android.text.format.DateUtils.formatElapsedTime(duration) else ""
    val views = if (viewCount >= 0) "${short(viewCount)} views" else ""
    val details = listOf(views, textualUploadDate ?: "")
        .filter { it.isNotEmpty() }.joinToString(" · ")
    return Video(url, name, uploaderName ?: "", thumbnails.lastOrNull()?.url ?: "", details,
        uploadDate?.instant?.epochSecond ?: 0, length)
}

fun short(n: Long): String {
    fun cut(unit: Long, letter: String): String {
        val tenths = n * 10 / unit
        return if (tenths >= 100 || tenths % 10 == 0L) "${tenths / 10}$letter"
        else "${tenths / 10}.${tenths % 10}$letter"
    }
    return when {
        n >= 1_000_000_000 -> cut(1_000_000_000, "B")
        n >= 1_000_000 -> cut(1_000_000, "M")
        n >= 1_000 -> cut(1_000, "K")
        else -> "$n"
    }
}

fun ago(then: Long): String {
    val seconds = (System.currentTimeMillis() / 1000 - then).coerceAtLeast(0)
    val (size, name) = listOf(31536000L to "year", 2592000L to "month", 604800L to "week",
        86400L to "day", 3600L to "hour", 60L to "minute")
        .firstOrNull { seconds >= it.first } ?: return "just now"
    val n = seconds / size
    return "$n $name${if (n > 1) "s" else ""} ago"
}

