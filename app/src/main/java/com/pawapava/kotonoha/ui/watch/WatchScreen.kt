package com.pawapava.kotonoha.ui.watch

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import com.pawapava.kotonoha.core.rememberPref
import com.pawapava.kotonoha.core.youtube.ListItem
import com.pawapava.kotonoha.core.youtube.YouTube
import com.pawapava.kotonoha.study.CaptionStatus
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.ui.common.Format
import com.pawapava.kotonoha.ui.common.TranslatedTitle
import com.pawapava.kotonoha.ui.common.VideoRow
import com.pawapava.kotonoha.ui.study.LearnPanel
import com.pawapava.kotonoha.ui.study.StudyRoute
import com.pawapava.kotonoha.ui.study.StudySheet
import com.pawapava.kotonoha.ui.study.SubtitleOverlay
import com.pawapava.kotonoha.ui.theme.LocalStudyColors
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WatchScreen(vm: WatchViewModel, onBack: () -> Unit, onOpenVideo: (String) -> Unit, onOpenChannel: (String) -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val fullscreen = vm.fullscreen || landscape
    val studyEnabled by rememberPref(StudyPrefs.studyEnabled, true)
    var studyLine by remember { mutableStateOf(true) }
    var tapOutside by remember { mutableIntStateOf(0) }
    val haptic = LocalHapticFeedback.current
    val session = vm.session
    val router = vm.router

    LaunchedEffect(Unit) { session.onLineHaptic = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }

    // The page shows: its voices duck its video. It hides: the video stops, as on iOS without background play.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        vm.activate()
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) vm.session.pause() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            vm.session.pause()
        }
    }

    // Fullscreen hides the system bars; leaving it turns the phone back upright for a moment.
    LaunchedEffect(fullscreen) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }
    var unlockAfterExit by remember { mutableIntStateOf(0) }
    LaunchedEffect(unlockAfterExit) {
        if (unlockAfterExit > 0) {
            delay(2500)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    fun toggleFullscreen() {
        if (fullscreen) {
            vm.fullscreen = false
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            unlockAfterExit++
        } else {
            vm.fullscreen = true
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
    BackHandler(enabled = fullscreen) { toggleFullscreen() }

    val showStudy = studyEnabled && session.isWatching

    if (fullscreen) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            VideoSurface(vm, Modifier.fillMaxSize())
            PlayerControls(vm, true, studyLine, { studyLine = !studyLine }, ::toggleFullscreen, ::toggleFullscreen) { tapOutside++ }
            if (showStudy && studyLine && session.status == CaptionStatus.Ready) {
                SubtitleOverlay(session, router, tapOutside)
            }
        }
    } else {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                VideoSurface(vm, Modifier.fillMaxSize())
                PlayerControls(vm, false, studyLine, { studyLine = !studyLine }, ::toggleFullscreen, onBack) { tapOutside++ }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                var panelHeight by remember { mutableIntStateOf(0) }
                val density = LocalDensity.current
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = with(density) { panelHeight.toDp() } + 8.dp),
                ) {
                    item { Details(vm, onOpenChannel) { router.sheet = StudyRoute.Breakdown(it) } }
                    val related = vm.details?.related.orEmpty()
                    if (related.isNotEmpty()) {
                        item {
                            Text("Похожие", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                    items(related.filterIsInstance<ListItem.Video>(), key = { "r" + it.video.id }) { item ->
                        VideoRow(item.video) { onOpenVideo(item.video.id) }
                    }
                }
                if (showStudy) {
                    LearnPanel(
                        session, router,
                        Modifier.align(Alignment.BottomCenter).navigationBarsPadding().onSizeChanged { panelHeight = it.height },
                    )
                }
                LaunchedEffect(showStudy) { if (!showStudy) panelHeight = 0 }
            }
        }
    }

    router.sheet?.let { route ->
        StudySheet(route, session) {
            router.sheet = null
            if (router.resumeOnDismiss) {
                router.resumeOnDismiss = false
                session.play()
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Details(vm: WatchViewModel, onOpenChannel: (String) -> Unit, onBreakdown: (String) -> Unit) {
    val d = vm.details
    val context = LocalContext.current
    if (d == null) {
        Box(Modifier.fillMaxWidth().height(120.dp))
        return
    }
    var descriptionOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.combinedClickable(interactionSource = null, indication = null, onClick = { descriptionOpen = !descriptionOpen },
            onLongClick = { onBreakdown(d.title) })) {
            TranslatedTitle(d.title, MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 3)
        }
        Text(
            listOfNotNull(Format.views(d.views).takeIf { d.views >= 0 }, d.uploaded).joinToString(" • "),
            style = MaterialTheme.typography.bodySmall, color = LocalStudyColors.current.secondaryText,
        )
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = d.channelUrl != null) { d.channelUrl?.let(onOpenChannel) }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(d.avatar, null, Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(d.channel, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (d.subscribers >= 0) Text(Format.subscribers(d.subscribers), style = MaterialTheme.typography.bodySmall, color = LocalStudyColors.current.secondaryText)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (d.likes >= 0) {
                AssistChip({}, { Text(Format.compact(d.likes)) }, leadingIcon = { Icon(Icons.Default.ThumbUp, null, Modifier.size(AssistChipDefaults.IconSize)) })
            }
            AssistChip({
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, YouTube.watchUrl(vm.videoId))
                context.startActivity(Intent.createChooser(send, "Поделиться"))
            }, { Text("Поделиться") }, leadingIcon = { Icon(Icons.Default.Share, null, Modifier.size(AssistChipDefaults.IconSize)) })
            AssistChip({ onBreakdown(d.title) }, { Text("Разобрать название") },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.MenuBook, null, Modifier.size(AssistChipDefaults.IconSize)) })
        }
        if (d.description.isNotBlank()) {
            Column(
                Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp))
                    .combinedClickable(interactionSource = null, indication = null, onClick = { descriptionOpen = !descriptionOpen },
                        onLongClick = { onBreakdown(d.description.take(600)) })
                    .padding(12.dp)
                    .animateContentSize(),
            ) {
                Text(d.description, style = MaterialTheme.typography.bodyMedium, maxLines = if (descriptionOpen) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
                if (!descriptionOpen) {
                    Text("ещё", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(top = 2.dp))
                } else {
                    Row(Modifier.padding(top = 6.dp).clickable { onBreakdown(d.description.take(600)) }, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.OpenInNew, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(4.dp))
                        Text("Разобрать описание", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
