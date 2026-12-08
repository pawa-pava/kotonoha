package com.pawapava.kotonoha.ui.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pawapava.kotonoha.BuildConfig
import com.pawapava.kotonoha.core.HistoryStore
import com.pawapava.kotonoha.ui.common.VideoRow
import com.pawapava.kotonoha.ui.study.Empty
import com.pawapava.kotonoha.ui.theme.LocalStudyColors

/** The library tab: what was watched on this phone. */
@Composable
fun LibraryTab(onOpenVideo: (String) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("История", style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
            if (HistoryStore.entries.isNotEmpty()) TextButton({ confirm = true }) { Text("Очистить") }
        }
        if (HistoryStore.entries.isEmpty()) {
            Empty(Icons.Default.History, "Пока пусто", "Здесь появятся просмотренные видео")
        } else {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(HistoryStore.entries, key = { it.id }) { e -> VideoRow(e.toVideo()) { onOpenVideo(e.id) } }
                item {
                    Text(
                        "Kotonoha ${BuildConfig.VERSION_NAME} для Android. Основан на iOS-версии Kotonoha и Opaline, GPL 3. Видео через NewPipe Extractor.",
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalStudyColors.current.secondaryText,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Очистить историю?") },
            confirmButton = { TextButton({ HistoryStore.clear(); confirm = false }) { Text("Очистить") } },
            dismissButton = { TextButton({ confirm = false }) { Text("Отмена") } },
        )
    }
}
