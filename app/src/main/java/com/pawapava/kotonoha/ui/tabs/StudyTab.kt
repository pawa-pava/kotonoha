package com.pawapava.kotonoha.ui.tabs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pawapava.kotonoha.core.rememberPref
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.WordStore
import com.pawapava.kotonoha.study.lang.StudyLanguages
import com.pawapava.kotonoha.ui.common.rememberAnalyzed
import com.pawapava.kotonoha.ui.study.FuriganaLine
import com.pawapava.kotonoha.ui.study.LocalSheetNav
import com.pawapava.kotonoha.ui.study.SheetNav
import com.pawapava.kotonoha.ui.study.StudyPage
import com.pawapava.kotonoha.ui.study.StudyRoute
import com.pawapava.kotonoha.ui.study.setStudyLanguage
import com.pawapava.kotonoha.ui.theme.LocalStudyColors

/** The study tab: the language, saved words with their repetition, a free text breakdown and the settings. */
@Composable
fun StudyTab() {
    var home by remember { mutableStateOf(true) }
    val nav = remember { SheetNav(StudyRoute.Words, inSheet = false) { home = true } }
    BackHandler(enabled = !home) { nav.back() }
    CompositionLocalProvider(LocalSheetNav provides nav) {
        if (home) {
            StudyHome { route ->
                nav.stack.clear()
                nav.stack.add(route)
                home = false
            }
        } else {
            StudyPage(nav.stack.last())
        }
    }
}

@Composable
private fun StudyHome(open: (StudyRoute) -> Unit) {
    val lang by rememberPref(StudyPrefs.studyLanguage, "ja")
    val language = StudyLanguages.language(lang)
    var text by rememberSaveable { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Учёба", style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            StudyLanguages.all.forEachIndexed { i, l ->
                SegmentedButton(lang == l.id, { setStudyLanguage(l.id) }, SegmentedButtonDefaults.itemShape(i, StudyLanguages.all.size), icon = {}) {
                    Text("${l.flag} ${l.title}", maxLines = 1)
                }
            }
        }
        val sample by rememberAnalyzed(language.sample, language)
        Column(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(20.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            sample?.let { FuriganaLine(it, size = 24f) }
            Text(language.sampleTranslation, color = LocalStudyColors.current.translation)
        }
        val due = WordStore.dueCount
        val total = WordStore.words.size
        Card(Icons.Default.Star, "Мои слова", if (total == 0) "Пока пусто" else "$total, к повтору $due") { open(StudyRoute.Words) }
        if (due > 0) {
            Button({ open(StudyRoute.Words) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Style, null)
                Spacer(Modifier.width(8.dp))
                Text("Повторить карточки: $due")
            }
        }
        Card(Icons.Default.Tune, "Настройки изучения", "Подсказки, размеры, голос, перевод") { open(StudyRoute.Settings) }
        Column(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(20.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text("Разобрать любой текст", style = MaterialTheme.typography.titleMedium)
            }
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 96.dp), placeholder = { Text(language.sample) })
            Button({ if (text.isNotBlank()) open(StudyRoute.Breakdown(text.trim())) }, enabled = text.isNotBlank()) { Text("Разобрать") }
        }
    }
}

@Composable
private fun Card(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = LocalStudyColors.current.secondaryText)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = LocalStudyColors.current.secondaryText)
    }
}
