package com.pawapava.kotonoha.ui.study

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pawapava.kotonoha.study.SavedWord
import com.pawapava.kotonoha.study.WordStore
import com.pawapava.kotonoha.study.lang.StudyLanguages
import com.pawapava.kotonoha.study.tts.Speech
import com.pawapava.kotonoha.ui.theme.LocalStudyColors

/** «Мои слова»: the saved list and spaced repetition cards. */
@Composable
fun WordsPage(onBack: (() -> Unit)? = null) {
    var mode by remember { mutableIntStateOf(0) }
    val nav = LocalSheetNav.current
    PageScaffold(title = "Мои слова", onBack = onBack) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            SegmentedButton(mode == 0, { mode = 0 }, SegmentedButtonDefaults.itemShape(0, 2), icon = {}) { Text("Список") }
            val due = WordStore.dueCount
            SegmentedButton(mode == 1, { mode = 1 }, SegmentedButtonDefaults.itemShape(1, 2), icon = {}) { Text(if (due > 0) "Повтор $due" else "Повтор") }
        }
        if (mode == 0) WordList { w ->
            nav?.push(
                if (w.isPhrase) StudyRoute.Breakdown(w.word)
                else StudyRoute.Word(WordQuery(w.word, w.reading, w.context, w.contextTranslation, w.videoID, w.time, w.lang ?: "ja")),
            )
        } else Flashcards()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WordList(onOpen: (SavedWord) -> Unit) {
    var deleting by remember { mutableStateOf<SavedWord?>(null) }
    if (WordStore.words.isEmpty()) {
        Empty(Icons.Default.StarBorder, "Пока пусто", "Нажми на слово в субтитрах и отметь звёздочку, оно появится тут")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(WordStore.words, key = { it.id }) { w ->
            Column(
                Modifier.fillMaxWidth()
                    .combinedClickable(onClick = { onOpen(w) }, onLongClick = { deleting = w })
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val style = if (w.isPhrase) MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                    else MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                    Text(w.word, style = style.copy(localeList = localeFor(w.lang ?: "ja")), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    if (!w.isPhrase && w.reading.isNotEmpty()) {
                        Text(w.reading, color = LocalStudyColors.current.secondaryText, style = TextStyle(localeList = localeFor(w.lang ?: "ja")))
                    }
                }
                Text(w.meaning, style = MaterialTheme.typography.bodyMedium, color = LocalStudyColors.current.secondaryText, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
            HorizontalDivider(Modifier.padding(start = 16.dp))
        }
    }
    deleting?.let { w ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Удалить «${w.word.take(30)}»?") },
            confirmButton = { TextButton({ WordStore.remove(setOf(w.id)); deleting = null }) { Text("Удалить") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Отмена") } },
        )
    }
}

@Composable
fun Empty(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String) {
    Column(
        Modifier.fillMaxWidth().padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, Modifier.size(48.dp), tint = LocalStudyColors.current.secondaryText)
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalStudyColors.current.secondaryText, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Flashcards() {
    var revealed by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf<SavedWord?>(null) }
    fun next() {
        revealed = false
        val now = System.currentTimeMillis()
        current = WordStore.words.filter { it.due <= now }.minByOrNull { it.due }
    }
    LaunchedEffect(Unit) { next() }
    val w = current
    if (w == null) {
        Empty(Icons.Default.Verified, "Всё повторено", "Новые карточки появятся, когда подойдёт срок")
        return
    }
    val lang = StudyLanguages.language(w.lang ?: "ja")
    Column(Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        Column(
            Modifier.fillMaxWidth().heightIn(min = 280.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(28.dp))
                .clickable {
                    revealed = true
                    if (!w.isPhrase) Speech.speakOriginal(w.word, language = lang)
                }
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        ) {
            val loc = localeFor(lang.id)
            if (revealed && !w.isPhrase && w.reading.isNotEmpty() && w.reading != w.word) {
                Text(w.reading, style = MaterialTheme.typography.titleLarge.copy(localeList = loc), color = LocalStudyColors.current.secondaryText)
            }
            Text(w.word, fontSize = if (w.isPhrase) 26.sp else 52.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                style = TextStyle(localeList = loc, lineHeight = if (w.isPhrase) 32.sp else 60.sp))
            AnimatedVisibility(revealed) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(lang.roman(w.word, null, w.reading.ifEmpty { null }), style = MaterialTheme.typography.titleMedium,
                        color = LocalStudyColors.current.secondaryText.copy(alpha = 0.7f))
                    Text(w.meaning, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    w.context?.let { c ->
                        Spacer(Modifier.height(6.dp))
                        Text(c, style = MaterialTheme.typography.bodyMedium.copy(localeList = loc), textAlign = TextAlign.Center)
                        w.contextTranslation?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = LocalStudyColors.current.secondaryText, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.height(56.dp), contentAlignment = Alignment.Center) {
            if (revealed) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    OutlinedButton(onClick = { WordStore.review(w.id, false); next() }, Modifier.weight(1f)) { Text("Не помню") }
                    Button(onClick = { WordStore.review(w.id, true); next() }, Modifier.weight(1f)) { Text("Помню") }
                }
            } else {
                Text("Нажми на карточку, чтобы открыть", style = MaterialTheme.typography.bodySmall, color = LocalStudyColors.current.secondaryText)
            }
        }
    }
}
