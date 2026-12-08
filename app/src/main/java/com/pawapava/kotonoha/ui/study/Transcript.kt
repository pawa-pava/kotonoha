package com.pawapava.kotonoha.ui.study

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.LocationSearching
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.pawapava.kotonoha.core.rememberPref
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.ui.common.rememberAnalyzed
import com.pawapava.kotonoha.ui.theme.LocalStudyColors

/** Every line of the video with furigana and translation; tap to jump, hold to break down. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TranscriptPage() {
    val session = LocalWatchSession.current ?: return
    val nav = LocalSheetNav.current
    val romaji by rememberPref(StudyPrefs.showRomaji, true)
    val furigana by rememberPref(StudyPrefs.showFurigana, true)
    var follow by remember { mutableStateOf(true) }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, (session.activeIndex ?: 0) - 2))
    val active = session.activeIndex
    LaunchedEffect(active, follow) {
        if (follow && active != null) list.animateScrollToItem(maxOf(0, active - 2))
    }
    session.playbackTick
    PageScaffold(
        title = session.title.ifEmpty { "Все фразы" },
        actions = {
            IconButton(onClick = { follow = !follow }) {
                Icon(if (follow) Icons.Default.MyLocation else Icons.Default.LocationSearching, "Следить")
            }
            IconButton(onClick = { session.togglePlay() }) {
                Icon(if (session.paused) Icons.Default.PlayArrow else Icons.Default.Pause, "Пуск")
            }
        },
    ) {
        LazyColumn(state = list, modifier = Modifier.fillMaxWidth()) {
            itemsIndexed(session.cues, key = { _, c -> c.id }) { _, cue ->
                val isActive = cue.id == active
                LaunchedEffect(cue.id) { session.ensureTranslations(listOf(cue.id)) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerLow)
                        .combinedClickable(
                            onClick = { session.seekTo(cue.id) },
                            onLongClick = { nav?.push(StudyRoute.Breakdown(cue.text)) },
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        timeString(cue.start),
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        color = if (isActive) MaterialTheme.colorScheme.primary else LocalStudyColors.current.secondaryText,
                        modifier = Modifier.width(52.dp).padding(top = 4.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        val line by rememberAnalyzed(cue.text, session.language)
                        line?.let { FuriganaLine(it, size = 19f, furigana = furigana, romaji = romaji) } ?: Text(cue.text)
                        Text(
                            session.translations[cue.id] ?: " ",
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalStudyColors.current.translation.copy(alpha = 0.9f),
                        )
                    }
                }
            }
        }
    }
}

private fun timeString(t: Double): String {
    val s = t.toInt()
    return if (s >= 3600) "%d.%02d.%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d.%02d".format(s / 60, s % 60)
}
