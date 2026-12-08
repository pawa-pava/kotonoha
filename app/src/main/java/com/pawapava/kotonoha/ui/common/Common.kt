package com.pawapava.kotonoha.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.core.youtube.ChannelItem
import com.pawapava.kotonoha.core.youtube.VideoItem
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.Translator
import com.pawapava.kotonoha.study.lang.AnalyzedLine
import com.pawapava.kotonoha.study.lang.StudyLanguage
import com.pawapava.kotonoha.study.lang.StudyLanguages
import com.pawapava.kotonoha.ui.theme.LocalStudyColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DecimalFormat

object Format {
    fun duration(seconds: Long): String {
        if (seconds <= 0) return ""
        val h = seconds / 3600
        val m = seconds / 60 % 60
        val s = seconds % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    fun speed(r: Double): String {
        val s = if (r == Math.rint(r)) r.toInt().toString() else r.toString().trimEnd('0').replace('.', ',')
        return "$s×"
    }

    fun clock(seconds: Double): String = duration(seconds.toLong().coerceAtLeast(0)).ifEmpty { "0:00" }

    private fun plural(n: Long, one: String, few: String, many: String): String {
        val m10 = n % 10
        val m100 = n % 100
        return when {
            m10 == 1L && m100 != 11L -> one
            m10 in 2..4 && m100 !in 12..14 -> few
            else -> many
        }
    }

    fun compact(n: Long): String {
        val f = DecimalFormat("0.#")
        return when {
            n >= 1_000_000_000 -> f.format(n / 1e9).replace('.', ',') + " млрд"
            n >= 1_000_000 -> f.format(n / 1e6).replace('.', ',') + " млн"
            n >= 1_000 -> f.format(n / 1e3).replace('.', ',') + " тыс."
            else -> n.toString()
        }
    }

    fun views(n: Long): String {
        if (n < 0) return ""
        return compact(n) + " " + if (n >= 1000) "просмотров" else plural(n, "просмотр", "просмотра", "просмотров")
    }

    fun subscribers(n: Long): String {
        if (n < 0) return ""
        return compact(n) + " " + if (n >= 1000) "подписчиков" else plural(n, "подписчик", "подписчика", "подписчиков")
    }
}

/** Collects titles from list rows for a moment and translates them in one batch. */
object TitleTranslations {
    private val values = mutableStateMapOf<String, String>()
    private val waiting = LinkedHashSet<String>()
    private var flushJob: Job? = null
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val enabled get() = Prefs.bool(StudyPrefs.titleTranslate)

    fun translation(title: String): String? = values[title]

    fun request(title: String) {
        if (!enabled || values.containsKey(title)) return
        if (StudyLanguages.detect(title) == null) return
        Translator.cached(title)?.let {
            values[title] = it
            return
        }
        waiting.add(title)
        if (flushJob != null) return
        flushJob = main.launch {
            delay(150)
            val batch = waiting.toList()
            waiting.clear()
            flushJob = null
            // One request per language, a feed can mix Japanese and Korean titles.
            for ((source, titles) in batch.groupBy { StudyLanguages.detect(it)?.id ?: "auto" }) {
                val result = Translator.translateBatch(titles, source)
                for ((t, tr) in titles.zip(result)) if (tr != null) values[t] = tr
            }
        }
    }
}

/** Morphology of a line, at once when it is cached, otherwise worked out off the main thread. */
@Composable
fun rememberAnalyzed(text: String, language: StudyLanguage): State<AnalyzedLine?> =
    produceState(language.cachedAnalysis(text), text, language.id) {
        if (value == null || value?.text != text) {
            value = language.cachedAnalysis(text)
            if (value == null) value = withContext(Dispatchers.Default) { language.analyze(text) }
        }
    }

@Composable
fun TranslatedTitle(title: String, style: androidx.compose.ui.text.TextStyle, maxLines: Int = 2) {
    LaunchedEffect(title) { TitleTranslations.request(title) }
    val tr = TitleTranslations.translation(title)
    Column {
        Text(title, style = style, maxLines = if (tr != null) 1 else maxLines, overflow = TextOverflow.Ellipsis)
        if (tr != null) {
            Text(tr, style = style.copy(fontSize = style.fontSize * 0.95f), color = LocalStudyColors.current.translation,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun DurationBadge(video: VideoItem, modifier: Modifier = Modifier) {
    val label = if (video.isLive) "LIVE" else Format.duration(video.duration)
    if (label.isEmpty()) return
    Text(
        label,
        color = Color.White,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = modifier
            .padding(6.dp)
            .background(if (video.isLive) Color(0xFFCC0000) else Color.Black.copy(alpha = 0.8f), RoundedCornerShape(4.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

/** Full width card: thumbnail, then avatar, title and channel line, like the YouTube home feed. */
@Composable
fun VideoCard(video: VideoItem, onClick: () -> Unit, onChannel: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(bottom = 16.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(MaterialTheme.colorScheme.surfaceVariant)) {
            AsyncImage(video.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            DurationBadge(video, Modifier.align(Alignment.BottomEnd))
        }
        Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp), verticalAlignment = Alignment.Top) {
            if (video.channelAvatar != null) {
                AsyncImage(
                    video.channelAvatar, null,
                    Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(enabled = onChannel != null) { onChannel?.invoke() },
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                TranslatedTitle(video.title, MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
                Spacer(Modifier.height(2.dp))
                Text(
                    listOf(video.channel, Format.views(video.views).takeIf { video.views >= 0 }, video.uploaded)
                        .filter { !it.isNullOrEmpty() }.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalStudyColors.current.secondaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Compact row: small thumbnail on the left, used for related videos and channel uploads. */
@Composable
fun VideoRow(video: VideoItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.width(160.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            AsyncImage(video.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            DurationBadge(video, Modifier.align(Alignment.BottomEnd))
        }
        Column(Modifier.weight(1f)) {
            TranslatedTitle(video.title, MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), maxLines = 3)
            Spacer(Modifier.height(2.dp))
            Text(video.channel, style = MaterialTheme.typography.bodySmall, color = LocalStudyColors.current.secondaryText, maxLines = 1)
            Text(
                listOf(Format.views(video.views).takeIf { video.views >= 0 }, video.uploaded).filter { !it.isNullOrEmpty() }.joinToString(" • "),
                style = MaterialTheme.typography.bodySmall,
                color = LocalStudyColors.current.secondaryText,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun ChannelRow(channel: ChannelItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            channel.avatar, null,
            Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentScale = ContentScale.Crop,
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(channel.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (channel.subscribers >= 0) {
                Text(Format.subscribers(channel.subscribers), style = MaterialTheme.typography.bodySmall, color = LocalStudyColors.current.secondaryText)
            }
        }
    }
}
