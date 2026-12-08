package com.pawapava.kotonoha.ui.study

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pawapava.kotonoha.study.WatchSession
import com.pawapava.kotonoha.study.lang.StudyLanguage
import com.pawapava.kotonoha.study.lang.StudyLanguages

data class WordQuery(
    val text: String,
    val reading: String? = null,
    val context: String? = null,
    val contextTranslation: String? = null,
    val videoID: String? = null,
    val time: Double? = null,
    /** Study language of the word; taken from its script when not given. */
    val lang: String? = null,
) {
    val language: StudyLanguage get() = lang?.let(StudyLanguages::language) ?: StudyLanguages.detect(text) ?: StudyLanguages.selected
}

sealed interface StudyRoute {
    data class Word(val query: WordQuery) : StudyRoute
    data class Breakdown(val text: String) : StudyRoute
    data object Transcript : StudyRoute
    data object Words : StudyRoute
    data object Settings : StudyRoute

    /** Sheets that open half way, so the video stays in view above them. */
    val half: Boolean get() = this is Word || this is Breakdown || this is Transcript
}

/** Which sheet is up over the watch page, and whether the video plays again when it closes. */
class StudyRouter {
    var sheet: StudyRoute? by mutableStateOf(null)
    var resumeOnDismiss = false
}

/** Pages inside one sheet: a word opens from a breakdown, a breakdown from the transcript, and back returns. */
class SheetNav(first: StudyRoute, val inSheet: Boolean = true, val close: () -> Unit) {
    val stack = mutableStateListOf(first)
    fun push(route: StudyRoute) = stack.add(route)
    fun back() = if (stack.size > 1) stack.removeAt(stack.size - 1).let { } else close()
}

val LocalSheetNav = staticCompositionLocalOf<SheetNav?> { null }
val LocalWatchSession = staticCompositionLocalOf<WatchSession?> { null }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudySheet(route: StudyRoute, session: WatchSession?, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = !route.half)
    val nav = remember(route) { SheetNav(route, close = onDismiss) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        BackHandler(enabled = nav.stack.size > 1) { nav.back() }
        CompositionLocalProvider(LocalSheetNav provides nav, LocalWatchSession provides session) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.94f)) {
                StudyPage(nav.stack.last())
            }
        }
    }
}

@Composable
fun StudyPage(route: StudyRoute) {
    when (route) {
        is StudyRoute.Word -> WordDetailPage(route.query)
        is StudyRoute.Breakdown -> BreakdownPage(route.text)
        StudyRoute.Transcript -> TranscriptPage()
        StudyRoute.Words -> WordsPage()
        StudyRoute.Settings -> StudySettingsPage()
    }
}

/** Title row of a page: back or close on the left, actions on the right. Works in a sheet and as a screen. */
@Composable
fun PageScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val nav = LocalSheetNav.current
    val back = onBack ?: nav?.let { { it.back() } }
    val isRoot = nav == null || (nav.inSheet && nav.stack.size <= 1)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (back != null) {
                IconButton(onClick = back) {
                    Icon(if (isRoot && onBack == null) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack, "Назад")
                }
            }
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            actions()
        }
        content()
    }
}
