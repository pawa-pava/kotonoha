package com.pawapava.kotonoha.study

import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.study.tts.NeuralTTS

/** Setting keys of the study layer and their defaults, the same names as in the iOS app. */
object StudyPrefs {
    const val engineKey = "engine"
    const val showFurigana = "showFurigana"
    const val showRomaji = "showRomaji"
    const val showTranslation = "showTranslation"
    const val subtitleSize = "subtitleSize"
    const val autoPause = "autoPause"
    const val dub = "dub"
    const val captionSource = "captionSource"
    const val jaRateKey = "jaRate"
    const val ruRateKey = "ruRate"
    const val panelCollapsed = "panelCollapsed"
    const val maxQuality = "maxQuality"
    const val titleTranslate = "titleTranslate"
    const val studyEnabled = "studyEnabled"
    const val originalContent = "jpOriginalContent"
    const val overlaySize = "overlaySize"
    const val overlayOpacity = "overlayOpacity"
    const val overlayX = "overlayX"
    const val overlayY = "overlayY"
    const val furiganaScale = "furiganaScale"
    const val romajiScale = "romajiScale"
    const val translationScale = "translationScale"
    const val videoVolume = "videoVolume"
    const val voiceVolume = "voiceVolume"
    const val duckLevel = "duckLevel"
    const val dubMode = "dubMode"
    const val voiceName = "voiceName"
    const val voiceEngine = "voiceEngine"
    const val voicePitch = "voicePitch"
    const val jaVoiceName = "jaVoiceName"
    const val wordGloss = "wordGloss"
    const val voiceMaxSpeed = "voiceMaxSpeed"
    const val lineHaptic = "lineHaptic"
    const val studyLanguage = "studyLanguage"
    const val lineAnimation = "lineAnimation"
    const val playbackSpeed = "playbackSpeed"

    val defaults: Map<String, Any> = mapOf(
        engineKey to "google",
        showFurigana to true,
        showRomaji to true,
        showTranslation to true,
        subtitleSize to 24.0,
        autoPause to false,
        dub to false,
        captionSource to "youtube",
        jaRateKey to 0.45,
        ruRateKey to 0.52,
        panelCollapsed to false,
        maxQuality to 1080,
        titleTranslate to true,
        studyEnabled to true,
        originalContent to true,
        overlaySize to 26.0,
        overlayOpacity to 0.55,
        overlayX to 0.0,
        overlayY to -0.13,
        furiganaScale to 0.46,
        romajiScale to 0.5,
        translationScale to 0.68,
        videoVolume to 1.0,
        voiceVolume to 1.0,
        duckLevel to 0.25,
        dubMode to "over",
        voiceName to NeuralTTS.AUTO,
        voiceEngine to "neural",
        voicePitch to 0.0,
        jaVoiceName to "ja-JP-NanamiNeural",
        wordGloss to false,
        voiceMaxSpeed to 1.3,
        lineHaptic to false,
        studyLanguage to "ja",
        lineAnimation to true,
        playbackSpeed to 1.0,
    )

    val furiganaRatio get() = Prefs.double(furiganaScale).toFloat()
    val romajiRatio get() = Prefs.double(romajiScale).toFloat()
    val translationRatio get() = Prefs.double(translationScale).toFloat()
}
