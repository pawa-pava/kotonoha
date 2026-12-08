package com.pawapava.kotonoha.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pawapava.kotonoha.core.rememberPref
import com.pawapava.kotonoha.core.youtube.ListItem
import com.pawapava.kotonoha.core.youtube.Paged
import com.pawapava.kotonoha.core.youtube.YouTube
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.lang.StudyLanguages
import com.pawapava.kotonoha.ui.common.ChannelRow
import com.pawapava.kotonoha.ui.common.VideoCard
import com.pawapava.kotonoha.ui.study.setStudyLanguage
import com.pawapava.kotonoha.ui.theme.BrandRed
import com.pawapava.kotonoha.ui.theme.LocalStudyColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page

/** A home shelf: a chip and the search that fills it with videos in the study language. */
data class HomeTopic(val title: String, val query: String)

/**
 * Without an account there is no personal feed yet, so the home screen offers topics in the language being
 * studied, each a YouTube search in that language and region.
 */
fun homeTopics(lang: String): List<HomeTopic> = when (lang) {
    "ko" -> listOf(
        HomeTopic("Для начинающих", "한국어 쉬운 듣기"), HomeTopic("Влоги", "브이로그 일상"), HomeTopic("Дорамы", "드라마 명장면"),
        HomeTopic("Новости", "뉴스"), HomeTopic("Еда", "먹방 요리"), HomeTopic("Музыка", "K-POP MV"), HomeTopic("Шоу", "예능 레전드"),
        HomeTopic("Мультфильмы", "애니메이션 한국어"),
    )
    "en" -> listOf(
        HomeTopic("Для начинающих", "easy English listening"), HomeTopic("Влоги", "daily vlog"), HomeTopic("Новости", "news today"),
        HomeTopic("Еда", "cooking recipe"), HomeTopic("Наука", "science explained"), HomeTopic("Музыка", "official music video"),
        HomeTopic("Мультфильмы", "cartoon full episode"), HomeTopic("Подкасты", "podcast interview"),
    )
    else -> listOf(
        HomeTopic("Для начинающих", "やさしい日本語"), HomeTopic("Влоги", "日本 vlog 日常"), HomeTopic("Аниме", "アニメ 公式"),
        HomeTopic("Новости", "ニュース"), HomeTopic("Еда", "料理 レシピ"), HomeTopic("Музыка", "J-POP MV"),
        HomeTopic("Путешествия", "日本 旅行"), HomeTopic("Игры", "ゲーム実況"),
    )
}

@Composable
fun HomeScreen(onOpenVideo: (String) -> Unit, onOpenChannel: (String) -> Unit, onSearch: () -> Unit) {
    val lang by rememberPref(StudyPrefs.studyLanguage, "ja")
    val original by rememberPref(StudyPrefs.originalContent, true)
    val topics = remember(lang) { homeTopics(lang) }
    var topic by rememberSaveable(lang) { mutableStateOf(0) }
    val listState = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ム", color = BrandRed, fontSize = 26.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(6.dp))
            Text("Kotonoha", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
            Spacer(Modifier.weight(1f))
            LanguageMenu(lang)
            IconButton(onSearch) { Icon(Icons.Default.Search, "Поиск") }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(topics) { i, t -> FilterChip(i == topic, { topic = i }, { Text(t.title) }) }
        }
        key(lang, original, topic) {
            SearchFeed(topics[topic].query, listState, onOpenVideo, onOpenChannel, videosOnly = true)
        }
    }
}

@Composable
fun LanguageMenu(lang: String) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }) { Text(StudyLanguages.language(lang).flag, fontSize = 22.sp) }
        DropdownMenu(open, { open = false }) {
            for (l in StudyLanguages.all) {
                DropdownMenuItem({ Text("${l.flag}  ${l.title}") }, {
                    open = false
                    setStudyLanguage(l.id)
                })
            }
        }
    }
}

/** Results of a search with endless scrolling. */
@Composable
fun SearchFeed(
    query: String,
    listState: LazyListState,
    onOpenVideo: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    videosOnly: Boolean = false,
    header: (@Composable () -> Unit)? = null,
) {
    val items = remember(query) { mutableStateListOf<ListItem>() }
    var search by remember(query) { mutableStateOf<YouTube.Search?>(null) }
    var next by remember(query) { mutableStateOf<Page?>(null) }
    var loading by remember(query) { mutableStateOf(true) }
    var error by remember(query) { mutableStateOf<String?>(null) }
    var attempt by remember(query) { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(query, attempt) {
        loading = true
        error = null
        try {
            val (s, page) = YouTube.search(query, videosOnly)
            search = s
            items.clear()
            items.addAll(page.items.filterNot { it is ListItem.Video && it.video.isShort })
            next = page.next
        } catch (e: Exception) {
            error = e.message ?: "Ошибка сети"
        }
        loading = false
    }
    fun loadMore() {
        val s = search ?: return
        val page = next ?: return
        if (loading) return
        loading = true
        scope.launch {
            try {
                val more: Paged<ListItem> = YouTube.searchMore(s, page)
                items.addAll(more.items.filterNot { it is ListItem.Video && it.video.isShort })
                next = more.next
            } catch (_: Exception) {
                next = null
            }
            loading = false
        }
    }
    LaunchedEffect(listState, query) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { last -> if (last >= items.size - 4) loadMore() }
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        header?.let { h -> item { h() } }
        items(items, key = {
            when (it) {
                is ListItem.Video -> "v" + it.video.id
                is ListItem.Channel -> "c" + it.channel.url
            }
        }) { item ->
            when (item) {
                is ListItem.Video -> VideoCard(item.video, { onOpenVideo(item.video.id) }) { item.video.channelUrl?.let(onOpenChannel) }
                is ListItem.Channel -> ChannelRow(item.channel) { onOpenChannel(item.channel.url) }
            }
        }
        if (loading) {
            item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp)) } }
        }
        error?.let { e ->
            item {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(e, color = LocalStudyColors.current.secondaryText)
                    TextButton({ attempt++ }) { Text("Повторить") }
                }
            }
        }
    }
}
