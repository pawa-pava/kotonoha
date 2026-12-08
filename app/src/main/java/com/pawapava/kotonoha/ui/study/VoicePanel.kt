package com.pawapava.kotonoha.ui.study

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pawapava.kotonoha.core.rememberPref
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.WatchSession
import com.pawapava.kotonoha.study.tts.NeuralTTS
import com.pawapava.kotonoha.study.tts.VoiceHealth
import com.pawapava.kotonoha.ui.theme.LocalStudyColors
import kotlin.math.roundToInt

/** Quick voice settings right under the video: on and off, mode, both volumes, the voice. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceQuickPanel(session: WatchSession, onDismiss: () -> Unit) {
    val dub = rememberPref(StudyPrefs.dub, false)
    val dubMode = rememberPref(StudyPrefs.dubMode, "over")
    val videoVolume = rememberPref(StudyPrefs.videoVolume, 1.0)
    val voiceVolume = rememberPref(StudyPrefs.voiceVolume, 1.0)
    val duckLevel = rememberPref(StudyPrefs.duckLevel, 0.25)
    val voiceName = rememberPref(StudyPrefs.voiceName, NeuralTTS.AUTO)
    val ruRate = rememberPref(StudyPrefs.ruRateKey, 0.52)
    val maxSpeed = rememberPref(StudyPrefs.voiceMaxSpeed, 1.3)
    LaunchedEffect(dub.value, dubMode.value) { session.settingsChanged() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Section {
                ToggleRow("Русская озвучка", dub)
                if (dub.value && dubMode.value == "over") VoiceStatus()
                Segmented(listOf("over" to "Без пауз", "pause" to "С паузой"), dubMode)
            }
            Section {
                SliderRow("Громкость видео", videoVolume, 0.0..1.0, 0.05, ::percent)
                SliderRow("Громкость голоса", voiceVolume, 0.0..1.0, 0.05, ::percent)
                if (dubMode.value == "over") SliderRow("Видео пока говорит голос", duckLevel, 0.0..1.0, 0.05, ::percent)
            }
            Section {
                PickerRow("Голос", voiceName, listOf(NeuralTTS.AUTO to "Авто, самый стабильный") + NeuralTTS.russianVoices.map { it.id to it.title })
                SliderRow("Темп", ruRate, 0.35..0.65, 0.01, ::tempo)
                if (dubMode.value == "over") {
                    SliderRow("Ускорение когда не успевает", maxSpeed, 1.0..1.6, 0.05) {
                        if (it <= 1.001) "нет" else "до +${((it - 1) * 100).roundToInt()}%"
                    }
                }
            }
        }
    }
    LaunchedEffect(videoVolume.value) { session.player?.let { (it as? com.pawapava.kotonoha.ui.watch.WatchViewModel)?.applyVolume(false) } }
}

@Composable
private fun VoiceStatus() {
    val (color, text) = when (val s = VoiceHealth.source) {
        VoiceHealth.Source.Idle -> LocalStudyColors.current.secondaryText to "Голос включится на первой фразе"
        VoiceHealth.Source.Live -> Color(0xFF34C759) to (VoiceHealth.voice?.let { "Говорит живой голос, $it" } ?: "Говорит живой голос")
        VoiceHealth.Source.Fallback -> Color(0xFFFF9500) to "Живой голос не успел, говорит запасной"
        is VoiceHealth.Source.Offline -> Color(0xFFFF3B30) to "Живой голос не отвечает, ${s.reason}"
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Text(text, style = MaterialTheme.typography.bodySmall, color = LocalStudyColors.current.secondaryText, modifier = Modifier.weight(1f))
        VoiceHealth.lastLatency?.let {
            Text("%.1f с".format(it), style = MaterialTheme.typography.bodySmall, color = LocalStudyColors.current.secondaryText.copy(alpha = 0.7f))
        }
    }
}
