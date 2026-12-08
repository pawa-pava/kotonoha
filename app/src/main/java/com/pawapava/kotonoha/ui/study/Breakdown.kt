package com.pawapava.kotonoha.ui.study

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pawapava.kotonoha.core.rememberPref
import com.pawapava.kotonoha.study.SavedWord
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.Translator
import com.pawapava.kotonoha.study.WordStore
import com.pawapava.kotonoha.study.lang.AnalyzedLine
import com.pawapava.kotonoha.study.lang.StudyLanguages
import com.pawapava.kotonoha.study.lang.WordGroup
import com.pawapava.kotonoha.study.lang.ja.Kana
import com.pawapava.kotonoha.study.tts.Speech
import com.pawapava.kotonoha.ui.theme.LocalStudyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Full breakdown of any text in a study language: reading aids, translation and every word with its meaning. */
@Composable
fun BreakdownPage(text: String) {
    val language = remember(text) { StudyLanguages.detect(text) ?: StudyLanguages.selected }
    val session = LocalWatchSession.current
    val nav = LocalSheetNav.current
    val romaji by rememberPref(StudyPrefs.showRomaji, true)
    var paragraphs by remember(text) { mutableStateOf<List<AnalyzedLine>>(emptyList()) }
    var translation by remember(text) { mutableStateOf<String?>(null) }
    var meanings by remember(text) { mutableStateOf<Map<String, String>>(emptyMap()) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(text) {
        paragraphs = withContext(Dispatchers.Default) {
            text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { language.analyze(it) }
        }
        launch { translation = Translator.translate(text, language.id) }
        val groups = wordGroups(paragraphs).map { it.surface }
        meanings = withContext(Dispatchers.Default) {
            groups.mapNotNull { g -> language.lookup(g, 1).firstOrNull()?.let { g to it.entry.shortMeaning } }.toMap()
        }
    }
    val saved = WordStore.words.any { it.word == text }
    PageScaffold(
        title = "Разбор",
        actions = {
            IconButton(onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("text", text))
                Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
            }) { Icon(Icons.Default.ContentCopy, "Копировать") }
            IconButton(onClick = {
                WordStore.toggle(
                    SavedWord(
                        word = text, reading = paragraphs.joinToString(" ") { it.reading }, meaning = translation ?: "",
                        videoID = session?.videoID, isPhrase = true, lang = language.id,
                    ),
                )
            }) { Icon(if (saved) Icons.Default.Star else Icons.Default.StarBorder, "В мои слова", tint = if (saved) Color(0xFFFFC107) else LocalStudyColors.current.secondaryText) }
        },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (paragraphs.isEmpty()) Text(text, style = MaterialTheme.typography.titleLarge)
                for (line in paragraphs) FuriganaLine(line, size = 24f, furigana = true, romaji = romaji)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(onClick = { Speech.speakOriginal(text, language = language) }) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, language.title)
                }
                FilledTonalButton(onClick = { Speech.speakOriginal(text, slow = true, language = language) }) {
                    Icon(Icons.Default.Pets, "Медленно")
                }
                FilledTonalButton(onClick = { translation?.let { t -> scope.launch { Speech.speakRussian(t) } } }) {
                    Icon(Icons.Default.RecordVoiceOver, "Русский")
                }
            }
            InfoBlock("Перевод") {
                SelectionContainer {
                    Text(
                        translation ?: "Перевожу",
                        style = MaterialTheme.typography.titleLarge,
                        color = if (translation == null) LocalStudyColors.current.secondaryText else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            InfoBlock("Слова") {
                Column {
                    for (g in wordGroups(paragraphs)) {
                        WordRow(g, meanings[g.surface], language.id) {
                            nav?.push(
                                StudyRoute.Word(
                                    WordQuery(g.surface, g.reading, text, translation, session?.videoID, null, language.id),
                                ),
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
            Spacer(Modifier.padding(bottom = 24.dp))
        }
    }
}

private fun wordGroups(paragraphs: List<AnalyzedLine>): List<WordGroup> {
    val seen = HashSet<String>()
    return paragraphs.flatMap { it.groups }.filter { it.isWord && seen.add(it.surface) }
}

@Composable
fun WordRow(group: WordGroup, meaning: String?, lang: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.widthIn(min = 90.dp).padding(end = 12.dp)) {
            Text(group.surface, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, localeList = localeFor(lang)))
            Text(
                if (Kana.hasKanji(group.surface) && group.reading.isNotEmpty()) "${group.reading}  ${group.romaji}" else group.romaji,
                style = MaterialTheme.typography.bodySmall.copy(localeList = localeFor(lang)),
                color = LocalStudyColors.current.secondaryText,
            )
        }
        Text(meaning.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = LocalStudyColors.current.secondaryText,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = LocalStudyColors.current.secondaryText.copy(alpha = 0.6f))
    }
}
