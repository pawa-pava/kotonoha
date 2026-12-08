package com.pawapava.kotonoha.ui.study

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pawapava.kotonoha.core.rememberPref
import com.pawapava.kotonoha.study.CaptionStatus
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.WatchSession
import com.pawapava.kotonoha.ui.common.rememberAnalyzed
import com.pawapava.kotonoha.ui.theme.LocalStudyColors

/** The study panel under the video: the current line with furigana, romaji and translation, plus line controls. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LearnPanel(session: WatchSession, router: StudyRouter, modifier: Modifier = Modifier) {
    var furigana by rememberPref(StudyPrefs.showFurigana, true)
    var romaji by rememberPref(StudyPrefs.showRomaji, true)
    var translation by rememberPref(StudyPrefs.showTranslation, true)
    val size by rememberPref(StudyPrefs.subtitleSize, 24.0)
    var autoPause by rememberPref(StudyPrefs.autoPause, false)
    val dub by rememberPref(StudyPrefs.dub, false)
    var collapsed by rememberPref(StudyPrefs.panelCollapsed, false)
    val wordGloss by rememberPref(StudyPrefs.wordGloss, false)
    val lineAnimation by rememberPref(StudyPrefs.lineAnimation, true)
    val furiganaScale by rememberPref(StudyPrefs.furiganaScale, 0.46)
    val romajiScale by rememberPref(StudyPrefs.romajiScale, 0.5)
    val translationScale by rememberPref(StudyPrefs.translationScale, 0.68)
    var voicePanel by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val s = size.toFloat()
    val trSize = maxOf(14f, s * translationScale.toFloat())
    val translationBlock: Dp = if (translation) with(density) { (trSize * 1.3f * 2 + 6).sp.toDp() } else 0.dp
    val lineBlock: Dp = with(density) {
        val row = s * 1.22f + (if (furigana) s * furiganaScale.toFloat() * 1.2f else 0f) +
            (if (romaji) s * romajiScale.toFloat() * 1.25f else 0f) + (if (wordGloss) s * 0.36f else 0f)
        (row * 2 + s * 0.25f).sp.toDp()
    } + translationBlock + 4.dp

    fun openWord(g: com.pawapava.kotonoha.study.lang.WordGroup, i: Int) {
        router.resumeOnDismiss = !session.paused
        session.pause()
        router.sheet = StudyRoute.Word(
            WordQuery(g.surface, g.reading, session.cues[i].text, session.translation(i), session.videoID, session.cues[i].start, session.language.id),
        )
    }

    Column(
        modifier
            .padding(horizontal = 6.dp)
            .padding(bottom = 4.dp)
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(26.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Header
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f)) { StatusLabel(session, collapsed) }
            if (!collapsed) {
                Chip(session.language.rubyChip, furigana) { furigana = !furigana }
                Chip("ro", romaji) { romaji = !romaji }
                Chip("Я", translation) { translation = !translation }
                IconButton({ router.sheet = StudyRoute.Settings }, Modifier.size(32.dp)) {
                    Icon(Icons.Default.Tune, "Настройки", tint = LocalStudyColors.current.secondaryText, modifier = Modifier.size(18.dp))
                }
            }
            IconButton({ collapsed = !collapsed }, Modifier.size(32.dp)) {
                Icon(if (collapsed) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, "Свернуть",
                    tint = LocalStudyColors.current.secondaryText)
            }
        }
        if (!collapsed) {
            // Content
            Box(Modifier.fillMaxWidth().height(lineBlock)) {
                when (val status = session.status) {
                    CaptionStatus.Ready -> {
                        AnimatedContent(
                            targetState = session.activeIndex,
                            transitionSpec = {
                                if (lineAnimation) fadeIn(tween(260)) togetherWith fadeOut(tween(200))
                                else fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                            },
                            label = "line",
                        ) { i ->
                            val cue = i?.let { session.cues.getOrNull(it) }
                            if (cue == null) {
                                Text(
                                    if ((session.cues.firstOrNull()?.start ?: 0.0) > session.time) "Первая фраза скоро" else "Пауза между фразами",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LocalStudyColors.current.secondaryText,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                Column(
                                    Modifier.fillMaxWidth().combinedClickable(
                                        interactionSource = null, indication = null, onClick = {},
                                        onLongClick = { router.sheet = StudyRoute.Breakdown(cue.text) },
                                    ),
                                ) {
                                    BoxWithConstraints(Modifier.fillMaxWidth().height(lineBlock - translationBlock).clipToBounds().verticalScroll(rememberScrollState())) {
                                        val fitted = fittedSize(cue.text, s, with(density) { maxWidth.toPx() / this.density / fontScale })
                                        val line by rememberAnalyzed(cue.text, session.language)
                                        line?.let {
                                            FuriganaLine(it, size = fitted, furigana = furigana, romaji = romaji, modifier = Modifier.fillMaxWidth(), onTap = { g -> openWord(g, cue.id) })
                                        }
                                    }
                                    if (translation) {
                                        val tr = session.translations[cue.id]
                                        Text(
                                            tr ?: " ",
                                            fontSize = trSize.sp,
                                            lineHeight = (trSize * 1.3f).sp,
                                            color = LocalStudyColors.current.translation,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = translationBlock)
                                                .then(if (tr == null) Modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(6.dp)) else Modifier),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    CaptionStatus.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), strokeWidth = 2.5.dp)
                    is CaptionStatus.None -> Column(
                        Modifier.fillMaxWidth().align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(status.reason, style = MaterialTheme.typography.bodyMedium, color = LocalStudyColors.current.secondaryText)
                        Text(
                            "Название и описание ниже всё равно разбираются, удерживай любой текст",
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalStudyColors.current.secondaryText.copy(alpha = 0.7f),
                        )
                        FilledTonalButton({ session.retry() }) { Text("Попробовать ещё раз") }
                    }
                    CaptionStatus.Idle -> {}
                }
            }
            // Controls
            session.playbackTick
            Row(verticalAlignment = Alignment.CenterVertically) {
                PanelIcon(Icons.Default.SkipPrevious, "Назад") { session.previousLine() }
                PanelIcon(Icons.Default.Replay, "Повторить") { session.replayLine() }
                FilledIconButton({ session.togglePlay() }, Modifier.width(48.dp).height(38.dp)) {
                    Icon(if (session.paused) Icons.Default.PlayArrow else Icons.Default.Pause, "Пуск")
                }
                PanelIcon(Icons.Default.SkipNext, "Дальше") { session.nextLine() }
                Spacer(Modifier.weight(1f))
                LabeledToggle(if (autoPause) Icons.Default.PauseCircle else Icons.Outlined.PauseCircle, "Стоп", autoPause) {
                    autoPause = !autoPause
                    session.settingsChanged()
                }
                LabeledToggle(if (dub) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Outlined.VolumeUp, "Голос", dub) { voicePanel = true }
                PanelIcon(Icons.AutoMirrored.Filled.ViewList, "Все фразы") { router.sheet = StudyRoute.Transcript }
            }
        }
    }
    if (voicePanel) VoiceQuickPanel(session) { voicePanel = false }
}

/** Long lines shrink so two rows still fit, the translation below never moves out of view. */
private fun fittedSize(text: String, size: Float, widthSp: Float): Float {
    val width = maxOf(200f, widthSp)
    var s = size
    fun rows(v: Float) = kotlin.math.ceil(text.length * v * 1.18f / width)
    while (rows(s) > 2 && s > size * 0.62f) s *= 0.93f
    return s
}

@Composable
private fun StatusLabel(session: WatchSession, collapsed: Boolean) {
    when (session.status) {
        CaptionStatus.Ready -> {
            val i = session.activeIndex
            if (collapsed && i != null) {
                Text(session.translation(i) ?: session.cues[i].text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                var open by remember { mutableStateOf(false) }
                Box {
                    Row(
                        Modifier.combinedClickable(interactionSource = null, indication = null) { open = true },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(Modifier.size(7.dp).background(if (session.isAutoCaptions) Color(0xFFFF9500) else Color(0xFF34C759), CircleShape))
                        Text(if (session.isAutoCaptions) "Авто" else "Автор", style = MaterialTheme.typography.labelMedium, color = LocalStudyColors.current.secondaryText)
                        if (i != null) {
                            Text("${i + 1}/${session.cues.size}", style = MaterialTheme.typography.labelMedium,
                                color = LocalStudyColors.current.secondaryText.copy(alpha = 0.6f))
                        }
                    }
                    DropdownMenu(open, { open = false }) {
                        for (t in session.tracks) {
                            DropdownMenuItem(
                                text = { Text((if (t.id == session.trackID) "✓ " else "") + t.title) },
                                onClick = { open = false; session.selectTrack(t) },
                            )
                        }
                    }
                }
            }
        }
        CaptionStatus.Loading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
            Text("Ищу субтитры", style = MaterialTheme.typography.labelMedium, color = LocalStudyColors.current.secondaryText)
        }
        is CaptionStatus.None -> Text("Без субтитров", style = MaterialTheme.typography.labelMedium, color = LocalStudyColors.current.secondaryText)
        CaptionStatus.Idle -> {}
    }
}

@Composable
fun Chip(title: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .widthIn(min = 30.dp)
            .height(26.dp)
            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f), CircleShape)
            .combinedClickable(interactionSource = null, indication = null, onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            color = if (on) MaterialTheme.colorScheme.onPrimary else LocalStudyColors.current.secondaryText,
            style = MaterialTheme.typography.labelLarge.copy(localeList = localeFor("ja")))
    }
}

@Composable
private fun PanelIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(40.dp)) { Icon(icon, label) }
}

@Composable
private fun LabeledToggle(icon: ImageVector, title: String, on: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(44.dp).combinedClickable(interactionSource = null, indication = null, onClick = onClick).padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val tint = if (on) MaterialTheme.colorScheme.primary else LocalStudyColors.current.secondaryText
        Icon(icon, title, tint = tint, modifier = Modifier.size(20.dp))
        Text(title, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = tint)
    }
}
