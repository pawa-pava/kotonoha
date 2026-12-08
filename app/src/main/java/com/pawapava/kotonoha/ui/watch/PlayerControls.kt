package com.pawapava.kotonoha.ui.watch

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SubtitlesOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.pawapava.kotonoha.ui.common.Format
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun VideoSurface(vm: WatchViewModel, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                player = vm.player
            }
        },
        onRelease = { it.player = null },
        modifier = modifier,
    )
}

/**
 * Player controls drawn over the video: tap to show or hide, double tap a side to skip ten seconds,
 * scrubber, speed, quality and fullscreen.
 */
@Composable
fun BoxScope.PlayerControls(
    vm: WatchViewModel,
    fullscreen: Boolean,
    studyLine: Boolean,
    onToggleStudyLine: () -> Unit,
    onFullscreen: () -> Unit,
    onCollapse: () -> Unit,
    onTapOutsideLine: () -> Unit,
) {
    // The paused flag lives in the player; reading these states redraws the buttons when it changes.
    vm.session.playbackTick
    vm.isPlaying
    var visible by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var seekFlash by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(visible, interaction, vm.isPlaying) {
        if (visible && vm.isPlaying) {
            delay(3500)
            visible = false
        }
    }
    LaunchedEffect(seekFlash) {
        if (seekFlash != null) {
            delay(600)
            seekFlash = null
        }
    }
    Box(
        Modifier.matchParentSize().pointerInput(Unit) {
            detectTapGestures(
                onTap = {
                    onTapOutsideLine()
                    visible = !visible
                    interaction++
                },
                onDoubleTap = { p ->
                    val forward = p.x > size.width / 2
                    val t = (vm.player.currentPosition + if (forward) 10_000 else -10_000).coerceAtLeast(0)
                    vm.seek(t / 1000.0)
                    seekFlash = if (forward) "+10 с" else "−10 с"
                },
            )
        },
    )
    seekFlash?.let {
        Text(it, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(horizontal = 16.dp, vertical = 8.dp))
    }
    if (vm.buffering || vm.loading) {
        CircularProgressIndicator(Modifier.align(Alignment.Center).size(44.dp), color = Color.White, strokeWidth = 3.dp)
    }
    vm.error?.let { err ->
        Column(Modifier.align(Alignment.Center).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(err, color = Color.White, fontSize = 14.sp)
            TextButton({ vm.retry() }) { Text("Повторить") }
        }
    }
    AnimatedVisibility(visible, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))) {
            // Top row
            Row(Modifier.fillMaxWidth().align(Alignment.TopStart).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onCollapse) { Icon(Icons.Default.KeyboardArrowDown, "Свернуть", tint = Color.White) }
                if (fullscreen) {
                    Text(vm.details?.title.orEmpty(), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                } else Spacer(Modifier.weight(1f))
                SpeedButton(vm) { interaction++ }
                IconButton(onToggleStudyLine) {
                    Icon(if (studyLine) Icons.Default.Subtitles else Icons.Default.SubtitlesOff, "Субтитры", tint = Color.White)
                }
                QualityButton(vm) { interaction++ }
            }
            // Center play button
            Box(
                Modifier.align(Alignment.Center).size(64.dp).background(Color.Black.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                IconButton({
                    if (vm.ended) vm.seek(0.0)
                    if (vm.paused) vm.session.play() else vm.session.pause()
                    interaction++
                }, Modifier.size(64.dp)) {
                    Icon(
                        when {
                            vm.ended -> Icons.Default.Replay
                            vm.paused -> Icons.Default.PlayArrow
                            else -> Icons.Default.Pause
                        },
                        "Пуск", tint = Color.White, modifier = Modifier.size(40.dp),
                    )
                }
            }
            // Bottom row
            Column(Modifier.fillMaxWidth().align(Alignment.BottomStart).padding(horizontal = 12.dp)) {
                var scrubbing by remember { mutableStateOf<Float?>(null) }
                val dur = vm.duration.toFloat().coerceAtLeast(0.01f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Format.clock((scrubbing ?: vm.position.toFloat()).toDouble()), color = Color.White, fontSize = 12.sp)
                    Text(" / " + Format.clock(vm.duration), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                    Spacer(Modifier.weight(1f))
                    IconButton(onFullscreen, Modifier.size(36.dp)) {
                        Icon(if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, "Во весь экран", tint = Color.White)
                    }
                }
                Slider(
                    value = (scrubbing ?: vm.position.toFloat()).coerceIn(0f, dur),
                    onValueChange = { scrubbing = it; interaction++ },
                    onValueChangeFinished = {
                        scrubbing?.let { vm.seek(it.toDouble()) }
                        scrubbing = null
                    },
                    valueRange = 0f..dur,
                    colors = SliderDefaults.colors(thumbColor = Color(0xFFFF0033), activeTrackColor = Color(0xFFFF0033), inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth().height(28.dp),
                )
            }
        }
    }
}

@Composable
private fun SpeedButton(vm: WatchViewModel, onUse: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true; onUse() }) {
            Text(Format.speed(vm.speed), color = Color.White, fontWeight = FontWeight.SemiBold)
        }
        DropdownMenu(open, { open = false }) {
            for (r in listOf(0.5, 0.6, 0.75, 0.85, 1.0, 1.25, 1.5, 2.0)) {
                DropdownMenuItem({ Text((if (r == vm.speed) "✓ " else "") + Format.speed(r)) }, { vm.session.setRate(r); open = false })
            }
        }
    }
}

@Composable
private fun QualityButton(vm: WatchViewModel, onUse: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true; onUse() }) { Icon(Icons.Default.Settings, "Качество", tint = Color.White) }
        DropdownMenu(open, { open = false }) {
            if (vm.heights.isEmpty()) DropdownMenuItem({ Text("Авто") }, { open = false })
            for (h in vm.heights) {
                DropdownMenuItem({ Text((if (h == vm.height) "✓ " else "") + "${h}p") }, { vm.selectQuality(h); open = false })
            }
        }
    }
}

