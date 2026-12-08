package com.pawapava.kotonoha.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.core.youtube.YouTube
import com.pawapava.kotonoha.ui.home.SearchFeed
import com.pawapava.kotonoha.ui.theme.LocalStudyColors
import kotlinx.coroutines.delay
import org.json.JSONArray

/** Recent searches, newest first, at most twenty. */
object RecentSearches {
    private const val KEY = "recentSearches"

    fun all(): List<String> = runCatching {
        val arr = JSONArray(Prefs.string(KEY) ?: "[]")
        (0 until arr.length()).map { arr.getString(it) }
    }.getOrDefault(emptyList())

    fun add(q: String) {
        val list = listOf(q) + all().filter { it != q }
        Prefs.set(KEY, JSONArray(list.take(20)).toString())
    }

    fun remove(q: String) {
        Prefs.set(KEY, JSONArray(all().filter { it != q }).toString())
    }
}

@Composable
fun SearchScreen(initial: String?, onBack: () -> Unit, onOpenVideo: (String) -> Unit, onOpenChannel: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial.orEmpty()) }
    var submitted by rememberSaveable { mutableStateOf(initial) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var recent by remember { mutableStateOf(RecentSearches.all()) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val editing = submitted == null || text != submitted
    LaunchedEffect(Unit) { if (submitted == null) focus.requestFocus() }
    LaunchedEffect(text) {
        if (text.isBlank()) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(200)
        suggestions = YouTube.suggestions(text)
    }
    fun submit(q: String) {
        val query = q.trim()
        if (query.isEmpty()) return
        text = query
        submitted = query
        RecentSearches.add(query)
        recent = RecentSearches.all()
        focusManager.clearFocus()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            TextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Поиск на YouTube") },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit(text) }),
                trailingIcon = { if (text.isNotEmpty()) IconButton({ text = "" ; focus.requestFocus() }) { Icon(Icons.Default.Close, "Очистить") } },
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
            IconButton({ submit(text) }) { Icon(Icons.Default.Search, "Искать") }
        }
        if (editing) {
            LazyColumn(Modifier.fillMaxSize()) {
                val showRecent = text.isBlank()
                val rows = if (showRecent) recent else suggestions
                items(rows) { s ->
                    Row(Modifier.fillMaxWidth().clickable { submit(s) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (showRecent) Icons.Default.History else Icons.Default.Search, null, tint = LocalStudyColors.current.secondaryText)
                        Spacer(Modifier.width(16.dp))
                        Text(s, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        if (showRecent) {
                            IconButton({ RecentSearches.remove(s); recent = RecentSearches.all() }) {
                                Icon(Icons.Default.Close, "Удалить", tint = LocalStudyColors.current.secondaryText)
                            }
                        } else {
                            IconButton({ text = s; focus.requestFocus() }) { Icon(Icons.Default.NorthWest, null, tint = LocalStudyColors.current.secondaryText) }
                        }
                    }
                }
            }
        } else {
            val list = rememberLazyListState()
            androidx.compose.runtime.key(submitted) {
                SearchFeed(submitted!!, list, onOpenVideo, onOpenChannel)
            }
        }
    }
}
