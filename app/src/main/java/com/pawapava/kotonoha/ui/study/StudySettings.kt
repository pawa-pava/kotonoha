package com.pawapava.kotonoha.ui.study

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.core.rememberPref
import com.pawapava.kotonoha.core.youtube.YouTube
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.TranslationEngine
import com.pawapava.kotonoha.study.Translator
import com.pawapava.kotonoha.study.lang.StudyLanguages
import com.pawapava.kotonoha.study.tts.NeuralTTS
import com.pawapava.kotonoha.study.tts.Speech
import com.pawapava.kotonoha.ui.common.rememberAnalyzed
import com.pawapava.kotonoha.ui.theme.LocalStudyColors
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Switches the study language everywhere: captions, dictionary, voices and the YouTube region. */
fun setStudyLanguage(id: String) {
    if (Prefs.string(StudyPrefs.studyLanguage) == id) return
    Prefs.set(StudyPrefs.studyLanguage, id)
    YouTube.updateLocalization()
}

/** Everything about the study layer in one screen: the language to learn, a live preview, sizes, voice. */
@Composable
fun StudySettingsPage(onBack: (() -> Unit)? = null) {
    val session = LocalWatchSession.current
    val nav = LocalSheetNav.current
    var studyLanguage by rememberPref(StudyPrefs.studyLanguage, "ja")
    val language = StudyLanguages.language(studyLanguage)
    val enabled = rememberPref(StudyPrefs.studyEnabled, true)
    val original = rememberPref(StudyPrefs.originalContent, true)
    val furigana = rememberPref(StudyPrefs.showFurigana, true)
    val romaji = rememberPref(StudyPrefs.showRomaji, true)
    val translation = rememberPref(StudyPrefs.showTranslation, true)
    val wordGloss = rememberPref(StudyPrefs.wordGloss, false)
    val size = rememberPref(StudyPrefs.subtitleSize, 24.0)
    val overlaySize = rememberPref(StudyPrefs.overlaySize, 26.0)
    val overlayOpacity = rememberPref(StudyPrefs.overlayOpacity, 0.55)
    val furiganaScale = rememberPref(StudyPrefs.furiganaScale, 0.46)
    val romajiScale = rememberPref(StudyPrefs.romajiScale, 0.5)
    val translationScale = rememberPref(StudyPrefs.translationScale, 0.68)
    val lineAnimation = rememberPref(StudyPrefs.lineAnimation, true)
    val lineHaptic = rememberPref(StudyPrefs.lineHaptic, false)
    val autoPause = rememberPref(StudyPrefs.autoPause, false)
    val dub = rememberPref(StudyPrefs.dub, false)
    val dubMode = rememberPref(StudyPrefs.dubMode, "over")
    val voiceEngine = rememberPref(StudyPrefs.voiceEngine, "neural")
    val voiceName = rememberPref(StudyPrefs.voiceName, NeuralTTS.AUTO)
    val studyVoice = rememberPref(language.voiceKey, language.defaultVoice)
    val ruRate = rememberPref(StudyPrefs.ruRateKey, 0.52)
    val jaRate = rememberPref(StudyPrefs.jaRateKey, 0.45)
    val maxSpeed = rememberPref(StudyPrefs.voiceMaxSpeed, 1.3)
    val pitch = rememberPref(StudyPrefs.voicePitch, 0.0)
    val videoVolume = rememberPref(StudyPrefs.videoVolume, 1.0)
    val voiceVolume = rememberPref(StudyPrefs.voiceVolume, 1.0)
    val duckLevel = rememberPref(StudyPrefs.duckLevel, 0.25)
    val captionSource = rememberPref(StudyPrefs.captionSource, "youtube")
    val engine = rememberPref(StudyPrefs.engineKey, "google")
    val titleTranslate = rememberPref(StudyPrefs.titleTranslate, true)
    var deviceInstalled by remember(studyLanguage) { mutableStateOf<Boolean?>(null) }
    var downloading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(studyLanguage) { deviceInstalled = Translator.deviceModelsInstalled(language.id) }
    LaunchedEffect(autoPause.value, dub.value, dubMode.value) { session?.settingsChanged() }

    PageScaffold("Изучение языка", onBack = onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Section(footer = "Субтитры, словарь, подсказки над словами и голос переключаются вместе. Если у видео есть субтитры только на другом изучаемом языке, слой сам возьмёт их.") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    StudyLanguages.all.forEachIndexed { i, l ->
                        SegmentedButton(studyLanguage == l.id, {
                            setStudyLanguage(l.id)
                            studyLanguage = l.id
                            session?.languageChanged()
                        }, SegmentedButtonDefaults.itemShape(i, StudyLanguages.all.size), icon = {}) { Text("${l.flag} ${l.title}", maxLines = 1) }
                    }
                }
            }
            Section(footer = "Так выглядит строка в панели под видео.") {
                val line by rememberAnalyzed(language.sample, language)
                Column(Modifier.padding(vertical = 6.dp)) {
                    line?.let {
                        androidx.compose.runtime.key(furiganaScale.value, romajiScale.value) {
                            FuriganaLine(it, size = size.value.toFloat(), furigana = furigana.value, romaji = romaji.value)
                        }
                    }
                    if (translation.value) {
                        Text(language.sampleTranslation, fontSize = maxOf(14.0, size.value * translationScale.value).sp,
                            color = LocalStudyColors.current.translation)
                    }
                }
                ToggleRow("Слой изучения", enabled)
            }
            Section(footer = "Названия, даты и просмотры приходят в оригинале, без автоперевода YouTube, а перевод названий даёт наш слой.") {
                ToggleRow("YouTube на изучаемом языке", original) { YouTube.updateLocalization() }
                ToggleRow("Перевод названий видео", titleTranslate)
            }
            Section("Что показывать", "Мелкий перевод у каждого слова. Без фуриганы он встаёт сверху, с фуриганой уходит вниз.") {
                ToggleRow(language.rubyTitle, furigana)
                ToggleRow(language.romanTitle, romaji)
                ToggleRow("Русский перевод", translation)
                ToggleRow("Значение каждого слова", wordGloss)
            }
            Section("Размеры") {
                SliderRow("Текст в панели", size, 16.0..40.0, 1.0) { "${it.toInt()}" }
                SliderRow("Текст поверх видео", overlaySize, 16.0..44.0, 1.0) { "${it.toInt()}" }
                SliderRow(if (language.id == "ja") "Фуригана" else if (language.id == "ko") "Ханча" else "Транскрипция", furiganaScale, 0.3..0.7, 0.02, ::percent)
                SliderRow(if (language.id == "ja") "Ромадзи" else if (language.id == "ko") "Романизация" else "Чтение", romajiScale, 0.3..0.8, 0.02, ::percent)
                SliderRow("Перевод", translationScale, 0.45..1.0, 0.02, ::percent)
                SliderRow("Фон под субтитрами", overlayOpacity, 0.0..0.9, 0.05, ::percent)
            }
            Section("Смена фраз", "Новая фраза плавно проявляется за четверть секунды. Вибрация по умолчанию выключена.") {
                ToggleRow("Плавная смена фраз", lineAnimation)
                ToggleRow("Вибрация на новой фразе", lineHaptic)
            }
            Section("Обучение", "Видео встаёт в конце фразы, жми ▶ или ⏭ когда понял. Нажми на любое слово, чтобы открыть словарь, удерживай строку для полного разбора.") {
                ToggleRow("Пауза после каждой фразы", autoPause)
            }
            Section(
                "Голос",
                "С паузой видео встаёт в конце фразы и голос читает перевод. Без пауз работает как дубляж: видео идёт дальше, а звук ролика приглушается, пока говорит голос.",
            ) {
                ToggleRow("Озвучка перевода", dub)
                Segmented(listOf("over" to "Без пауз", "pause" to "С паузой"), dubMode)
                Segmented(listOf("neural" to "Живые, онлайн", "system" to "Системный, без сети"), voiceEngine)
                if (voiceEngine.value == "neural") {
                    PickerRow("Русский голос", voiceName, listOf(NeuralTTS.AUTO to "Авто, самый стабильный") + NeuralTTS.russianVoices.map { it.id to it.title })
                    PickerRow("${language.title} голос", studyVoice, language.voices.map { it.id to it.title })
                }
                SliderRow("Темп русского", ruRate, 0.35..0.65, 0.01, ::tempo)
                SliderRow("Темп ${language.genitive}", jaRate, 0.25..0.6, 0.01, ::tempo)
                SliderRow("Голос может ускоряться", maxSpeed, 1.0..1.6, 0.05) {
                    val p = ((it - 1) * 100).roundToInt()
                    if (p == 0) "нет" else "до +$p%"
                }
                if (voiceEngine.value == "neural") {
                    SliderRow("Тон голоса", pitch, -30.0..30.0, 1.0) { if (it == 0.0) "обычный" else if (it > 0) "выше ${it.toInt()}" else "ниже ${-it.toInt()}" }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ scope.launch { Speech.speakRussian("Привет! Сегодня я проснулась в шесть утра, открыла шторы и выпила кофе.") } }) {
                        Text("Послушать русский")
                    }
                    TextButton({ Speech.speakOriginal(language.sample, language = language) }) { Text(language.title) }
                }
            }
            Section("Громкость") {
                SliderRow("Видео", videoVolume, 0.0..1.0, 0.05, ::percent)
                SliderRow("Голос перевода", voiceVolume, 0.0..1.0, 0.05, ::percent)
                SliderRow("Видео во время голоса", duckLevel, 0.0..1.0, 0.05, ::percent)
            }
            Section("Перевод", "Google точнее, ML Kit работает без сети после скачивания языков. Если один не ответил, спрашивается второй.") {
                PickerRow("Перевод фраз", captionSource, listOf("youtube" to "От YouTube", "engine" to "Переводчиком"))
                PickerRow("Переводчик", engine, TranslationEngine.entries.map { it.id to it.title })
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Языки ML Kit", Modifier.weight(1f))
                    when {
                        downloading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        deviceInstalled == true -> Text("скачаны", color = Color(0xFF34C759))
                        deviceInstalled == false -> TextButton({
                            downloading = true
                            scope.launch {
                                Translator.downloadDeviceModels(language.id)
                                deviceInstalled = Translator.deviceModelsInstalled(language.id)
                                downloading = false
                            }
                        }) { Text("Скачать") }
                        else -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                }
            }
            if (nav != null) {
                Section {
                    Row(Modifier.fillMaxWidth().clickable { nav.push(StudyRoute.Words) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Мои слова", Modifier.weight(1f))
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    }
                }
            }
            Text(
                "Словарь JMdict и KANJIDIC2 от Electronic Dictionary Research and Development Group, CC BY-SA 4.0. Корейский словарь НИКЯ, CC BY-SA 2.0 KR. Английский из Викисловаря и WikDict. Голоса Microsoft Edge, перевод Google и ML Kit.",
                style = MaterialTheme.typography.bodySmall,
                color = LocalStudyColors.current.secondaryText,
                modifier = Modifier.padding(bottom = 32.dp),
            )
        }
    }
}

fun percent(v: Double) = "${(v * 100).roundToInt()}%"

fun tempo(v: Double): String {
    val p = ((v - 0.5) * 180).roundToInt()
    return if (p == 0) "обычный" else if (p > 0) "быстрее $p%" else "медленнее ${-p}%"
}

@Composable
fun Section(title: String? = null, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title != null) {
            Text(title.uppercase(), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = LocalStudyColors.current.secondaryText, modifier = Modifier.padding(start = 4.dp))
        }
        Column(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = content,
        )
        if (footer != null) {
            Text(footer, style = MaterialTheme.typography.bodySmall, color = LocalStudyColors.current.secondaryText, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
}

@Composable
fun ToggleRow(title: String, state: MutableState<Boolean>, onChange: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clickable { state.value = !state.value; onChange?.invoke() }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f))
        Switch(state.value, { state.value = it; onChange?.invoke() })
    }
}

@Composable
fun SliderRow(title: String, state: MutableState<Double>, range: ClosedFloatingPointRange<Double>, step: Double, format: (Double) -> String) {
    Column(Modifier.padding(vertical = 2.dp)) {
        Row {
            Text(title, Modifier.weight(1f))
            Text(format(state.value), color = LocalStudyColors.current.secondaryText)
        }
        Slider(
            value = state.value.toFloat(),
            onValueChange = { v -> state.value = (Math.round(v / step) * step).coerceIn(range.start, range.endInclusive) },
            valueRange = range.start.toFloat()..range.endInclusive.toFloat(),
        )
    }
}

@Composable
fun Segmented(options: List<Pair<String, String>>, state: MutableState<String>) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        options.forEachIndexed { i, (id, title) ->
            SegmentedButton(state.value == id, { state.value = id }, SegmentedButtonDefaults.itemShape(i, options.size), icon = {}) { Text(title, maxLines = 1) }
        }
    }
}

@Composable
fun PickerRow(title: String, state: MutableState<String>, options: List<Pair<String, String>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().clickable { open = true }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f))
            Text(options.firstOrNull { it.first == state.value }?.second ?: state.value, color = MaterialTheme.colorScheme.primary)
            Icon(Icons.Default.ArrowDropDown, null, tint = MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(open, { open = false }) {
            for ((id, label) in options) DropdownMenuItem({ Text(label) }, { state.value = id; open = false })
        }
    }
    Spacer(Modifier.size(0.dp))
}
