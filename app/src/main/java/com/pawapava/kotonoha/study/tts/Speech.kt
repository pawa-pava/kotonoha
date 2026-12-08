package com.pawapava.kotonoha.study.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.lang.StudyLanguage
import com.pawapava.kotonoha.study.lang.StudyLanguages
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Voices for the study layer: neural Microsoft voices when online, the Android system voice as the fallback.
 * Playback mixes with the video; the video can be ducked while the voice talks.
 */
object Speech {
    private lateinit var app: Context
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val clip by lazy { ClipPlayer(app) }
    private var token = 0
    private var finishing: CompletableDeferred<Unit>? = null

    var speaking by mutableStateOf(false)
        private set
    /** Called with true when a voice starts and false when it ends, so the video can duck. */
    var onSpeakingChanged: ((Boolean) -> Unit)? = null

    fun init(context: Context) {
        app = context.applicationContext
    }

    private val neural get() = (Prefs.string(StudyPrefs.voiceEngine) ?: "neural") == "neural"
    private val voiceVolume get() = Prefs.double(StudyPrefs.voiceVolume).toFloat()

    /** Speed sliders store 0.25 to 0.65 like Apple's rate; neural voices take a percent around zero. */
    fun neuralRate(appleRate: Double) = ((appleRate - 0.5) * 180).roundToInt()

    /** Apple's rate of 0.5 is a normal pace; Android's speech rate counts from 1.0. */
    private fun systemRate(appleRate: Double) = (appleRate / 0.5).toFloat()

    /** Says a word or a line in the language it is written in. */
    fun speakOriginal(text: String, slow: Boolean = false, language: StudyLanguage? = null) {
        val lang = language ?: StudyLanguages.detect(text) ?: StudyLanguages.selected
        val rate = Prefs.double(StudyPrefs.jaRateKey)
        main.launch {
            if (neural) {
                val percent = neuralRate(rate) - if (slow) 30 else 0
                val data = NeuralTTS.audio(text, lang.selectedVoice, percent, 0)
                if (data != null) {
                    play(AudioClip.Mp3(data))
                    return@launch
                }
            }
            speakSystem(text, lang.speechLocale, if (slow) rate * 0.7 else rate)
        }
    }

    /** Speaks the Russian line. With `fitting` set, the voice speeds up a little when the text would not fit. */
    suspend fun speakRussian(text: String, fitting: Double? = null) {
        val rate = Prefs.double(StudyPrefs.ruRateKey)
        var boost = 0
        if (fitting != null && fitting > 0.4) {
            val needed = text.length / 14.5
            if (needed > fitting * 0.92) boost = min(DubEngine.maxSynthesisBoost, (((needed / fitting) - 1) * 100).toInt() + 5)
        }
        if (neural) {
            val voice = Prefs.string(StudyPrefs.voiceName) ?: NeuralTTS.AUTO
            val pitch = Prefs.double(StudyPrefs.voicePitch).toInt()
            val data = NeuralTTS.audio(text, voice, neuralRate(rate) + boost, pitch)
            if (data != null) {
                play(AudioClip.Mp3(data))
                return
            }
        }
        speakSystem(text, "ru-RU", min(0.65, rate * (1 + boost / 200.0)))
    }

    /** Warms the cache so the next line starts without a network pause. */
    fun prefetchRussian(texts: List<String>) {
        if (!neural) return
        val rate = neuralRate(Prefs.double(StudyPrefs.ruRateKey))
        val voice = Prefs.string(StudyPrefs.voiceName) ?: NeuralTTS.AUTO
        val pitch = Prefs.double(StudyPrefs.voicePitch).toInt()
        for (t in texts) main.launch(Dispatchers.IO) { NeuralTTS.audio(t, voice, rate, pitch) }
    }

    fun stop() {
        token += 1
        clip.stop()
        tts?.stop()
        finish()
    }

    private suspend fun play(audio: AudioClip) {
        stop()
        val done = CompletableDeferred<Unit>()
        finishing = done
        markSpeaking(true)
        clip.play(audio, volume = voiceVolume) { finish() }
        done.await()
    }

    private fun markSpeaking(on: Boolean) {
        if (speaking == on) return
        speaking = on
        onSpeakingChanged?.invoke(on)
    }

    private fun finish() {
        markSpeaking(false)
        finishing?.complete(Unit)
        finishing = null
    }

    // System voice

    private var tts: TextToSpeech? = null
    private var ttsReady: CompletableDeferred<Boolean>? = null
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    private suspend fun systemTts(): TextToSpeech? {
        val ready = ttsReady ?: CompletableDeferred<Boolean>().also { d ->
            ttsReady = d
            tts = TextToSpeech(app) { status -> d.complete(status == TextToSpeech.SUCCESS) }.apply {
                setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        utteranceId?.let { waiting.remove(it)?.complete(true) }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        utteranceId?.let { waiting.remove(it)?.complete(false) }
                    }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        utteranceId?.let { waiting.remove(it)?.complete(false) }
                    }
                })
            }
        }
        return if (withTimeoutOrNull(5000) { ready.await() } == true) tts else null
    }

    private suspend fun speakSystem(text: String, locale: String, appleRate: Double) {
        stop()
        val engine = systemTts() ?: return
        engine.language = Locale.forLanguageTag(locale)
        engine.setSpeechRate(systemRate(appleRate))
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Boolean>()
        waiting[id] = done
        markSpeaking(true)
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, voiceVolume) }
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, id)
        withTimeoutOrNull(30_000) { done.await() }
        waiting.remove(id)
        finish()
    }

    /**
     * Renders Russian speech with the on-device voice into a WAV file, much faster than real time.
     * Used when the neural voice is not ready in time, so no chunk goes unspoken.
     */
    suspend fun renderRussian(text: String): AudioClip? {
        val engine = systemTts() ?: return null
        val file = File(app.cacheDir, "dub-${UUID.randomUUID()}.wav")
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Boolean>()
        waiting[id] = done
        engine.language = Locale.forLanguageTag("ru-RU")
        engine.setSpeechRate(systemRate(0.56))
        if (engine.synthesizeToFile(text, Bundle(), file, id) != TextToSpeech.SUCCESS) {
            waiting.remove(id)
            return null
        }
        val ok = withTimeoutOrNull(10_000) { done.await() } == true
        waiting.remove(id)
        if (!ok || !file.exists() || file.length() <= 44) return null
        file.deleteOnExit()
        return AudioClip.Wav(file)
    }
}
