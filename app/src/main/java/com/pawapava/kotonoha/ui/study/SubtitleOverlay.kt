package com.pawapava.kotonoha.ui.study

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.core.rememberPref
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.Translator
import com.pawapava.kotonoha.study.WatchSession
import com.pawapava.kotonoha.study.lang.StudyLanguage
import com.pawapava.kotonoha.study.lang.WordGroup
import com.pawapava.kotonoha.core.youtube.Cue
import com.pawapava.kotonoha.ui.common.rememberAnalyzed
import com.pawapava.kotonoha.ui.theme.LocalStudyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The study line over the video in fullscreen. Drag it anywhere, pull the corner stroke to resize, tap the
 * stroke for background opacity, centering and the full breakdown. A tapped word shows a small card above
 * itself first; tapping the card opens the full word page.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SubtitleOverlay(session: WatchSession, router: StudyRouter, tapOutside: Int, modifier: Modifier = Modifier) {
    val i = session.activeIndex
    val cue = i?.let { session.cues.getOrNull(it) }
    var pop by remember { mutableStateOf<Triple<WordGroup, Float, Cue>?>(null) }
    var popWasPlaying by remember { mutableStateOf(false) }
    fun closePop(resume: Boolean) {
        if (pop == null) return
        pop = null
        if (resume && popWasPlaying) session.play()
    }
    LaunchedEffect(i) { closePop(false) }
    LaunchedEffect(tapOutside) { if (tapOutside > 0) closePop(true) }
    if (cue == null) return

    var furigana by rememberPref(StudyPrefs.showFurigana, true)
    val romaji by rememberPref(StudyPrefs.showRomaji, true)
    val translation by rememberPref(StudyPrefs.showTranslation, true)
    var size by rememberPref(StudyPrefs.overlaySize, 26.0)
    var opacity by rememberPref(StudyPrefs.overlayOpacity, 0.55)
    val lineAnimation by rememberPref(StudyPrefs.lineAnimation, true)
    var editing by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        // Saved as fractions of the player size, so the place survives rotation and other videos.
        var x by remember(w, h) { mutableFloatStateOf(Prefs.double(StudyPrefs.overlayX).toFloat() * w) }
        var y by remember(w, h) { mutableFloatStateOf(Prefs.double(StudyPrefs.overlayY).toFloat() * h) }
        var snapped by remember { mutableStateOf(false) }
        var dragging by remember { mutableStateOf(false) }
        var plateBounds by remember { mutableStateOf(Rect.Zero) }
        var plateSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
        val keep = with(density) { 56.dp.toPx() }
        val snapZone = with(density) { 26.dp.toPx() }

        if (snapped && dragging) {
            Box(Modifier.align(Alignment.Center).width(1.5.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.75f)))
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .padding(10.dp)
                .widthIn(max = 820.dp)
                .onGloballyPositioned {
                    plateBounds = it.boundsInWindow()
                    plateSize = it.size
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedVisibility(pop != null, enter = fadeIn() + scaleIn(initialScale = 0.9f), exit = fadeOut() + scaleOut(targetScale = 0.9f)) {
                val p = pop
                Box(Modifier.fillMaxWidth().height(72.dp)) {
                    if (p != null) {
                        val bubbleWidth = with(density) { 240.dp.toPx() }
                        val local = (p.second - plateBounds.left).coerceIn(bubbleWidth / 2, maxOf(bubbleWidth / 2, plateSize.width - bubbleWidth / 2))
                        WordBubble(p.first, session.language, Modifier.offset { IntOffset((local - bubbleWidth / 2).roundToInt(), 0) }) {
                            val cueNow = p.third
                            val g = p.first
                            pop = null
                            router.resumeOnDismiss = popWasPlaying
                            router.sheet = StudyRoute.Word(
                                WordQuery(g.surface, g.reading, cueNow.text, session.translation(cueNow.id), session.videoID, cueNow.start, session.language.id),
                            )
                        }
                    }
                }
            }
            Box(
                Modifier
                    .background(Color.Black.copy(alpha = opacity.toFloat()), RoundedCornerShape(18.dp))
                    .pointerInput(w, h) {
                        detectDragGestures(
                            onDragStart = { dragging = true },
                            onDragEnd = {
                                dragging = false
                                snapped = false
                                Prefs.set(StudyPrefs.overlayX, (x / maxOf(w, 1f)).toDouble())
                                Prefs.set(StudyPrefs.overlayY, (y / maxOf(h, 1f)).toDouble())
                            },
                            onDragCancel = { dragging = false; snapped = false },
                        ) { change, drag ->
                            change.consume()
                            // Free movement, a strip of the plate always stays on screen so it can be grabbed back.
                            val maxX = w / 2 + plateSize.width / 2 - keep
                            var nx = (x + drag.x).coerceIn(-maxX, maxX)
                            val ny = (y + drag.y).coerceIn(-(h - keep), plateSize.height - keep)
                            // A slow pass near the middle snaps to it, a fast swipe flies through.
                            if (abs(nx) < snapZone && abs(drag.x) < 12) {
                                if (!snapped) {
                                    snapped = true
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                nx = 0f
                            } else snapped = false
                            x = nx
                            y = ny
                        }
                    }
                    .combinedClickable(
                        interactionSource = null, indication = null,
                        onClick = { closePop(true) },
                        onLongClick = { router.sheet = StudyRoute.Breakdown(cue.text) },
                    ),
            ) {
                Row(Modifier.height(IntrinsicSize.Min).padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    SideButton(Icons.Default.ChevronLeft, size.toFloat()) { session.previousLine() }
                    Column(Modifier.weight(1f, fill = false), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (editing) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Contrast, null, tint = Color.White.copy(alpha = 0.8f))
                                Slider(
                                    opacity.toFloat(), { opacity = it.toDouble() }, Modifier.width(150.dp), valueRange = 0f..0.95f,
                                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White),
                                )
                                IconButton({
                                    x = 0f
                                    Prefs.set(StudyPrefs.overlayX, 0.0)
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }) { Icon(Icons.Default.FormatAlignCenter, "По центру", tint = Color.White) }
                                IconButton({ router.sheet = StudyRoute.Breakdown(cue.text) }) { Icon(Icons.AutoMirrored.Filled.MenuBook, "Разбор", tint = Color.White) }
                                IconButton({ editing = false }) { Icon(Icons.Default.CheckCircle, "Готово", tint = Color.White) }
                            }
                        }
                        val fitted = if (cue.text.length > 28) maxOf(16f, size.toFloat() * 28 / cue.text.length) else size.toFloat()
                        AnimatedContent(
                            targetState = cue,
                            transitionSpec = {
                                if (lineAnimation) fadeIn(tween(260)) togetherWith fadeOut(tween(200)) else fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                            },
                            label = "overlayLine",
                        ) { c ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val line by rememberAnalyzed(c.text, session.language)
                                line?.let {
                                    FuriganaLine(
                                        it, size = fitted, furigana = furigana, romaji = romaji, center = true, color = Color.White,
                                        onTapBounds = { g, bounds ->
                                            if (pop == null) popWasPlaying = !session.paused
                                            session.pause()
                                            pop = Triple(g, bounds.center.x, c)
                                        },
                                    )
                                }
                                val tr = session.translations[c.id]
                                if (translation && tr != null) {
                                    Text(
                                        tr,
                                        style = TextStyle(
                                            fontSize = maxOf(13f, size.toFloat() * StudyPrefs.translationRatio).sp,
                                            fontWeight = FontWeight.Medium,
                                            color = LocalStudyColors.current.overlayTranslation,
                                            textAlign = TextAlign.Center,
                                            shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), 4f),
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) {
                        SideButton(Icons.Default.ChevronRight, size.toFloat(), Modifier.weight(1f)) { session.nextLine() }
                        session.playbackTick
                        Box(
                            Modifier.size(40.dp, 42.dp).combinedClickable(interactionSource = null, indication = null) {
                                if (session.paused) {
                                    pop = null
                                    session.play()
                                } else session.pause()
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(34.dp).background(Color.White.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                                Icon(if (session.paused) Icons.Default.PlayArrow else Icons.Default.Pause, "Пуск", tint = Color.White.copy(alpha = 0.9f))
                            }
                        }
                    }
                }
                // A thin curved stroke inside the top left corner. Drag it to resize, tap it for the background opacity.
                var resizeStart by remember { mutableStateOf<Double?>(null) }
                var pulled by remember { mutableFloatStateOf(0f) }
                Box(
                    Modifier
                        .size(40.dp)
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { editing = !editing })
                        }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { resizeStart = size; pulled = 0f },
                                onDragEnd = { resizeStart = null },
                            ) { change, drag ->
                                change.consume()
                                pulled += -(drag.x + drag.y) / 2 / density.density
                                size = ((resizeStart ?: size) + pulled * 0.12).coerceIn(14.0, 48.0)
                            }
                        }
                        .padding(6.dp),
                ) {
                    val strokeColor = Color.White.copy(alpha = if (editing) 0.9f else 0.55f)
                    Canvas(Modifier.size(16.dp)) {
                        val path = Path().apply {
                            moveTo(0f, this@Canvas.size.height)
                            quadraticTo(0f, 0f, this@Canvas.size.width, 0f)
                        }
                        drawPath(path, strokeColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                    }
                }
            }
        }
    }
}

@Composable
private fun SideButton(icon: androidx.compose.ui.graphics.vector.ImageVector, size: Float, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.width(30.dp).fillMaxHeight().combinedClickable(interactionSource = null, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(maxOf(16f, size * 0.7f).dp))
    }
}

/** The small card above a tapped word: dictionary form, reading and a short meaning. */
@Composable
fun WordBubble(group: WordGroup, language: StudyLanguage, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    var head by remember(group.surface) { mutableStateOf("") }
    var reading by remember(group.surface) { mutableStateOf("") }
    var meaning by remember(group.surface) { mutableStateOf<String?>(null) }
    LaunchedEffect(group.surface) {
        val found = withContext(Dispatchers.Default) { language.lookup(group.surface, 1).firstOrNull() }
        if (found != null) {
            head = found.entry.headword
            reading = withContext(Dispatchers.Default) {
                language.readingAbove(found.entry.headword, found.entry, null) ?: language.roman(found.entry.headword, found.entry, null)
            }
            val ru = found.entry.ru.firstOrNull { it.glosses.isNotEmpty() }?.glosses
            if (ru != null) {
                meaning = ru
                return@LaunchedEffect
            }
        }
        meaning = Translator.translate(found?.form ?: group.surface, language.id) ?: found?.entry?.shortMeaning ?: "нет в словаре"
    }
    Column(
        modifier
            .width(240.dp)
            .background(Color(0xF51A1A1A), RoundedCornerShape(12.dp))
            .border(0.5.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            .combinedClickable(interactionSource = null, indication = null, onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val loc = localeFor(language.id)
            Text(head.ifEmpty { group.surface }, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, style = TextStyle(localeList = loc))
            Text(reading.ifEmpty { group.reading }, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), style = TextStyle(localeList = loc))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
        }
        Text(meaning ?: "…", color = Color(0xFFB3DEFF), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
