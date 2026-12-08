package com.pawapava.kotonoha.ui.study

import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SubdirectoryArrowRight
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pawapava.kotonoha.study.SavedWord
import com.pawapava.kotonoha.study.Translator
import com.pawapava.kotonoha.study.WordStore
import com.pawapava.kotonoha.study.lang.KanjiInfo
import com.pawapava.kotonoha.study.lang.LookupResult
import com.pawapava.kotonoha.study.lang.Sense
import com.pawapava.kotonoha.study.lang.StudyLanguage
import com.pawapava.kotonoha.study.lang.ja.JDict
import com.pawapava.kotonoha.study.tts.Speech
import com.pawapava.kotonoha.ui.common.rememberAnalyzed
import com.pawapava.kotonoha.ui.theme.LocalStudyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Dictionary card for a word: dictionary form, readings, Russian and English meanings, kanji, context. */
@Composable
fun WordDetailPage(query: WordQuery) {
    val language = remember(query) { query.language }
    var results by remember(query) { mutableStateOf<List<LookupResult>>(emptyList()) }
    var kanji by remember(query) { mutableStateOf<List<KanjiInfo>>(emptyList()) }
    var quick by remember(query) { mutableStateOf<String?>(null) }
    var loaded by remember(query) { mutableStateOf(false) }
    var extras by remember(query) { mutableStateOf<Pair<String?, String>?>(null) }
    LaunchedEffect(query) {
        val found = withContext(Dispatchers.Default) { language.lookup(query.text, 8) }
        results = found
        val best = found.firstOrNull()
        val head = best?.entry?.headword ?: query.text
        withContext(Dispatchers.Default) {
            kanji = language.characters(head, best?.entry)
            extras = language.readingAbove(head, best?.entry, query.reading) to language.roman(head, best?.entry, query.reading)
        }
        loaded = true
        val needsQuick = best?.let { it.entry.ru.isEmpty() && it.form.codePointCount(0, it.form.length) >= 2 } ?: true
        if (needsQuick) quick = Translator.translate(best?.form ?: query.text, language.id)
    }
    val best = results.firstOrNull()
    val headword = best?.entry?.headword ?: query.text
    val readingAbove = extras?.first
    val saved = WordStore.words.any { it.word == headword }
    val context = LocalContext.current
    PageScaffold(
        title = headword,
        actions = {
            IconButton(onClick = {
                WordStore.toggle(
                    SavedWord(
                        word = headword, reading = readingAbove ?: "", meaning = best?.entry?.shortMeaning ?: quick ?: "",
                        context = query.context, contextTranslation = query.contextTranslation, videoID = query.videoID,
                        time = query.time, lang = language.id,
                    ),
                )
            }) {
                Icon(if (saved) Icons.Default.Star else Icons.Default.StarBorder, "В мои слова", tint = if (saved) Color(0xFFFFC107) else LocalStudyColors.current.secondaryText)
            }
        },
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (readingAbove != null) {
                        Text(readingAbove, fontSize = 17.sp, color = LocalStudyColors.current.secondaryText, style = TextStyle(localeList = localeFor(language.id)))
                    }
                    Text(headword, fontSize = 44.sp, fontWeight = FontWeight.Bold, maxLines = 2, style = TextStyle(localeList = localeFor(language.id), lineHeight = 52.sp))
                    Text(extras?.second.orEmpty(), fontSize = 17.sp, color = LocalStudyColors.current.secondaryText.copy(alpha = 0.7f))
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalIconButton(onClick = { Speech.speakOriginal(headword, language = language) }) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, "Произнести")
                    }
                    FilledTonalIconButton(onClick = { Speech.speakOriginal(headword, slow = true, language = language) }) {
                        Icon(Icons.Default.Pets, "Медленно")
                    }
                }
            }
            if (best != null && (best.matched != best.form || best.reasons.isNotEmpty())) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Default.SubdirectoryArrowRight, null, tint = LocalStudyColors.current.secondaryText, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        buildAnnotatedString {
                            append("${query.text} это форма слова ${best.form}")
                            if (best.reasons.isNotEmpty()) {
                                withStyle(SpanStyle(color = LocalStudyColors.current.secondaryText)) { append(", " + best.reasons.joinToString(", ")) }
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            quick?.let { q ->
                InfoBlock("Перевод Google") { Text(q, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium)) }
            }
            if (results.isNotEmpty()) {
                for (r in results) EntryCard(r, language)
            } else if (loaded) {
                Text("В словаре не нашлось, смотри перевод выше", color = LocalStudyColors.current.secondaryText)
            }
            if (kanji.isNotEmpty()) {
                InfoBlock(language.charactersTitle) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { for (k in kanji) KanjiRow(k, language.id) }
                }
            }
            query.context?.let { ctx ->
                InfoBlock("Где встретилось") {
                    val line by rememberAnalyzed(ctx, language)
                    line?.let { FuriganaLine(it, size = 18f, furigana = true, romaji = false) } ?: Text(ctx)
                    query.contextTranslation?.let {
                        Spacer(Modifier.padding(top = 6.dp))
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = LocalStudyColors.current.secondaryText)
                    }
                }
            }
            OutlinedButton(
                onClick = {
                    val intent = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
                        .putExtra(Intent.EXTRA_PROCESS_TEXT, headword).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
                    runCatching { context.startActivity(Intent.createChooser(intent, "Открыть в словаре")) }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.AutoMirrored.Filled.MenuBook, null)
                Spacer(Modifier.width(8.dp))
                Text("Другие словари на телефоне")
            }
            Spacer(Modifier.padding(bottom = 24.dp))
        }
    }
}

@Composable
fun InfoBlock(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = LocalStudyColors.current.secondaryText)
        content()
    }
}

@Composable
fun EntryCard(result: LookupResult, language: StudyLanguage) {
    val e = result.entry
    var englishOpen by remember(e.id) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(18.dp)).padding(14.dp).animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(e.headword, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, localeList = localeFor(language.id)))
            language.entrySubtitle(e)?.let {
                Text(it, color = LocalStudyColors.current.secondaryText, maxLines = 2, modifier = Modifier.weight(1f, fill = false),
                    style = TextStyle(localeList = localeFor(language.id)))
            }
            if (e.common) {
                Text(
                    "частое", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF34C759),
                    modifier = Modifier.background(Color(0xFF34C759).copy(alpha = 0.18f), CircleShape).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        if (e.ru.isNotEmpty()) SenseList(e.ru, large = true)
        if (e.ja.isNotEmpty()) {
            Text("По-японски  " + e.ja.take(2).joinToString("  "), style = MaterialTheme.typography.bodyMedium.copy(localeList = localeFor("ja")),
                color = LocalStudyColors.current.secondaryText)
        }
        if (e.en.isNotEmpty()) {
            Row(Modifier.clickable { englishOpen = !englishOpen }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (e.ru.isEmpty()) "English" else "English, подробнее", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = LocalStudyColors.current.secondaryText)
                Icon(if (englishOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = LocalStudyColors.current.secondaryText)
            }
            if (englishOpen || e.ru.isEmpty()) SenseList(e.en, large = false)
        }
    }
}

@Composable
fun SenseList(senses: List<Sense>, large: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((i, s) in senses.take(if (large) 8 else 12).withIndex()) {
            Row {
                Text("${i + 1}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = LocalStudyColors.current.secondaryText,
                    modifier = Modifier.width(20.dp).padding(top = 2.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val labels = s.tags.mapNotNull(JDict::label)
                    if (labels.isNotEmpty()) Text(labels.joinToString(", "), style = MaterialTheme.typography.labelMedium, color = Color(0xFFFF9500))
                    if (s.glosses.isNotEmpty()) Text(s.glosses, style = if (large) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium)
                    if (s.note.isNotEmpty()) Text(s.note, style = MaterialTheme.typography.bodySmall, color = LocalStudyColors.current.secondaryText)
                }
            }
        }
    }
}

@Composable
fun KanjiRow(info: KanjiInfo, lang: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(56.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(info.ch, fontSize = 36.sp, style = TextStyle(localeList = localeFor(lang)))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(info.meaning, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
            val jaStyle = MaterialTheme.typography.bodySmall.copy(localeList = localeFor("ja"))
            if (info.onyomi.isNotEmpty()) Text("Он  " + info.onyomi, style = jaStyle)
            if (info.kunyomi.isNotEmpty()) Text("Кун  " + info.kunyomi, style = jaStyle)
            Text(
                listOfNotNull(
                    info.strokes?.let { "$it черт" },
                    info.jlpt?.let { "JLPT N$it" },
                    info.grade?.let { if (it <= 6) "$it класс" else "дзёё" },
                ).joinToString("   "),
                style = MaterialTheme.typography.labelSmall,
                color = LocalStudyColors.current.secondaryText,
            )
        }
    }
}
