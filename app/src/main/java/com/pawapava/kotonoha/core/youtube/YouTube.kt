package com.pawapava.kotonoha.core.youtube

import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.lang.StudyLanguages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler

/** A video in a list: search results, related videos, a channel's uploads. */
data class VideoItem(
    val id: String,
    val url: String,
    val title: String,
    val channel: String,
    val channelUrl: String?,
    val thumbnail: String?,
    val channelAvatar: String?,
    val duration: Long,
    val views: Long,
    val uploaded: String?,
    val isLive: Boolean,
    val isShort: Boolean,
)

data class ChannelItem(val url: String, val name: String, val avatar: String?, val subscribers: Long, val description: String?)

sealed interface ListItem {
    data class Video(val video: VideoItem) : ListItem
    data class Channel(val channel: ChannelItem) : ListItem
}

class Paged<T>(val items: List<T>, val next: Page?)

/** The YouTube side of the app on top of NewPipeExtractor; every call runs off the main thread. */
object YouTube {
    private val service get() = ServiceList.YouTube

    fun init() {
        NewPipe.init(NewPipeDownloader(), localization(), country())
    }

    /**
     * «YouTube на изучаемом языке»: titles, dates and views come in the study language without YouTube's auto
     * translation, and the region matches it. Otherwise the interface is Russian.
     */
    private fun localization(): Localization {
        val original = Prefs.bool(StudyPrefs.originalContent)
        return if (original) Localization(StudyLanguages.selected.id) else Localization("ru")
    }

    private fun country(): ContentCountry {
        val original = Prefs.bool(StudyPrefs.originalContent)
        return ContentCountry(if (original) StudyLanguages.selected.region else "RU")
    }

    /** Called when the study language or the content setting changes. */
    fun updateLocalization() {
        NewPipe.setupLocalization(localization(), country())
    }

    fun videoId(url: String): String? = runCatching { service.streamLHFactory.getId(url) }.getOrNull()

    fun watchUrl(id: String) = "https://www.youtube.com/watch?v=$id"

    fun bestImage(images: List<Image>, maxWidth: Int = 720): String? {
        if (images.isEmpty()) return null
        val known = images.filter { it.width > 0 }
        val pick = known.filter { it.width <= maxWidth }.maxByOrNull { it.width } ?: known.minByOrNull { it.width } ?: images.last()
        return pick.url
    }

    private fun ru(n: Long, one: String, few: String, many: String): String {
        val m10 = n % 10
        val m100 = n % 100
        val w = if (m10 == 1L && m100 != 11L) one else if (m10 in 2..4 && m100 !in 12..14) few else many
        return "$n $w назад"
    }

    /** «3 дня назад» in Russian, whatever language YouTube answered in. */
    fun relativeDate(date: org.schabi.newpipe.extractor.localization.DateWrapper?): String? {
        val then = runCatching { date?.offsetDateTime()?.toInstant()?.toEpochMilli() }.getOrNull() ?: return null
        val s = (System.currentTimeMillis() - then) / 1000
        if (s < 0) return null
        val m = s / 60; val h = m / 60; val d = h / 24
        return when {
            d >= 365 -> ru(d / 365, "год", "года", "лет")
            d >= 30 -> ru(d / 30, "месяц", "месяца", "месяцев")
            d >= 7 -> ru(d / 7, "неделю", "недели", "недель")
            d >= 1 -> ru(d, "день", "дня", "дней")
            h >= 1 -> ru(h, "час", "часа", "часов")
            m >= 1 -> ru(m, "минуту", "минуты", "минут")
            else -> "только что"
        }
    }

    fun toVideo(item: StreamInfoItem): VideoItem? {
        val id = videoId(item.url) ?: return null
        return VideoItem(
            id = id,
            url = item.url,
            title = item.name,
            channel = item.uploaderName.orEmpty(),
            channelUrl = item.uploaderUrl,
            thumbnail = bestImage(item.thumbnails),
            channelAvatar = bestImage(item.uploaderAvatars, 120),
            duration = item.duration,
            views = item.viewCount,
            uploaded = relativeDate(item.uploadDate) ?: item.textualUploadDate,
            isLive = item.streamType == StreamType.LIVE_STREAM,
            isShort = item.isShortFormContent || item.url.contains("/shorts/"),
        )
    }

    private fun toChannel(item: ChannelInfoItem) =
        ChannelItem(item.url, item.name, bestImage(item.thumbnails, 200), item.subscriberCount, item.description)

    fun toListItems(items: List<InfoItem>): List<ListItem> = items.mapNotNull {
        when (it) {
            is StreamInfoItem -> toVideo(it)?.let(ListItem::Video)
            is ChannelInfoItem -> ListItem.Channel(toChannel(it))
            else -> null
        }
    }

    class Search(val handler: SearchQueryHandler)

    private fun searchHandler(query: String, videosOnly: Boolean): SearchQueryHandler {
        val filters = if (videosOnly) listOf(YoutubeSearchQueryHandlerFactory.VIDEOS) else emptyList()
        return service.searchQHFactory.fromQuery(query, filters, "")
    }

    suspend fun search(query: String, videosOnly: Boolean = false): Pair<Search, Paged<ListItem>> = withContext(Dispatchers.IO) {
        val handler = searchHandler(query, videosOnly)
        val info = SearchInfo.getInfo(service, handler)
        Search(handler) to Paged(toListItems(info.relatedItems), info.nextPage)
    }

    suspend fun searchMore(search: Search, page: Page): Paged<ListItem> = withContext(Dispatchers.IO) {
        val more = SearchInfo.getMoreItems(service, search.handler, page)
        Paged(toListItems(more.items), if (more.hasNextPage()) more.nextPage else null)
    }

    suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        runCatching { service.suggestionExtractor.suggestionList(query) }.getOrDefault(emptyList())
    }

    suspend fun stream(id: String): StreamInfo = withContext(Dispatchers.IO) {
        StreamInfo.getInfo(service, watchUrl(id))
    }

    class Channel(val info: ChannelInfo, val videosTab: ListLinkHandler?)

    suspend fun channel(url: String): Pair<Channel, Paged<ListItem>> = withContext(Dispatchers.IO) {
        val info = ChannelInfo.getInfo(service, url)
        val tab = info.tabs.firstOrNull { ChannelTabs.VIDEOS in it.contentFilters }
        if (tab == null) {
            Channel(info, null) to Paged(emptyList(), null)
        } else {
            val tabInfo = ChannelTabInfo.getInfo(service, tab)
            Channel(info, tab) to Paged(toListItems(tabInfo.relatedItems), tabInfo.nextPage)
        }
    }

    suspend fun channelMore(channel: Channel, page: Page): Paged<ListItem> = withContext(Dispatchers.IO) {
        val tab = channel.videosTab ?: return@withContext Paged(emptyList(), null)
        val more = ChannelTabInfo.getMoreItems(service, tab, page)
        Paged(toListItems(more.items), if (more.hasNextPage()) more.nextPage else null)
    }
}

