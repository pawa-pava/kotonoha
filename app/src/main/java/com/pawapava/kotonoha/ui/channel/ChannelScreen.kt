package com.pawapava.kotonoha.ui.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.pawapava.kotonoha.core.youtube.ListItem
import com.pawapava.kotonoha.core.youtube.YouTube
import com.pawapava.kotonoha.ui.common.Format
import com.pawapava.kotonoha.ui.common.VideoRow
import com.pawapava.kotonoha.ui.theme.LocalStudyColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page

@Composable
fun ChannelScreen(url: String, onBack: () -> Unit, onOpenVideo: (String) -> Unit) {
    var channel by remember(url) { mutableStateOf<YouTube.Channel?>(null) }
    val videos = remember(url) { mutableStateListOf<ListItem.Video>() }
    var next by remember(url) { mutableStateOf<Page?>(null) }
    var loading by remember(url) { mutableStateOf(true) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    LaunchedEffect(url, attempt) {
        loading = true
        error = null
        try {
            val (c, page) = YouTube.channel(url)
            channel = c
            videos.clear()
            videos.addAll(page.items.filterIsInstance<ListItem.Video>())
            next = page.next
        } catch (e: Exception) {
            error = e.message ?: "Не удалось открыть канал"
        }
        loading = false
    }
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.distinctUntilChanged().collect { last ->
            val c = channel
            val p = next
            if (c != null && p != null && !loading && last >= videos.size - 3) {
                loading = true
                scope.launch {
                    runCatching { YouTube.channelMore(c, p) }.onSuccess {
                        videos.addAll(it.items.filterIsInstance<ListItem.Video>())
                        next = it.next
                    }.onFailure { next = null }
                    loading = false
                }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            Text(channel?.info?.name.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        LazyColumn(Modifier.fillMaxSize(), state = list) {
            channel?.info?.let { info ->
                item {
                    Column {
                        YouTube.bestImage(info.banners, 1280)?.let {
                            AsyncImage(it, null, Modifier.fillMaxWidth().aspectRatio(6.2f).background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
                        }
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(YouTube.bestImage(info.avatars, 200), null, Modifier.size(72.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                            Spacer(Modifier.width(16.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(info.name, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                                if (info.subscriberCount >= 0) {
                                    Text(Format.subscribers(info.subscriberCount), style = MaterialTheme.typography.bodySmall, color = LocalStudyColors.current.secondaryText)
                                }
                            }
                        }
                        info.description?.takeIf { it.isNotBlank() }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = LocalStudyColors.current.secondaryText, maxLines = 3,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp))
                        }
                    }
                }
            }
            items(videos, key = { it.video.id }) { VideoRow(it.video) { onOpenVideo(it.video.id) } }
            if (loading) item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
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
}
