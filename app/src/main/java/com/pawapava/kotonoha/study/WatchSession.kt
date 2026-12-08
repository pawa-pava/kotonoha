package com.pawapava.kotonoha.study

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.core.youtube.CaptionTrackInfo
import com.pawapava.kotonoha.core.youtube.Captions
import com.pawapava.kotonoha.core.youtube.Cue
import com.pawapava.kotonoha.study.lang.StudyLanguage
import com.pawapava.kotonoha.study.lang.StudyLanguages
import com.pawapava.kotonoha.study.tts.AudioClip
import com.pawapava.kotonoha.study.tts.DubEngine
import com.pawapava.kotonoha.study.tts.DubSegment
import com.pawapava.kotonoha.study.tts.NeuralTTS
import com.pawapava.kotonoha.study.tts.Speech
import com.pawapava.kotonoha.study.tts.VoiceHealth
import com.pawapava.kotonoha.study.tts.VoiceLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class CaptionTrack(val info: CaptionTrackInfo) {
    val id: String get() = info.lang + info.kind + info.name
    val kind: String get() = info.kind
    val language: StudyLanguage get() = StudyLanguages.language(info.lang.take(2))
    val title: String
        get() {
            val name = info.name.ifEmpty { language.title }
            return if (info.kind == "asr") "$name, авто" else name
        }
}

sealed interface CaptionStatus {
    data object Idle : CaptionStatus
    data object Loading : CaptionStatus
    data object Ready : CaptionStatus
    data class None(val reason: String) : CaptionStatus
}

/** What the study layer needs from the video player. */
interface StudyPlayback {
    val time: Double
    val paused: Boolean
    val rate: Double
    var pauseAt: Double?
    fun play()
    fun pause()
    fun seek(t: Double)
    fun setRate(r: Double)
}

/** The study side of the video on screen: captions, the active line, line translations, auto pause and voice over. */
class WatchSession {
    var player: StudyPlayback? = null
    /** Light tick on every new line, when the setting asks for it. */
    var onLineHaptic: (() -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var videoID: String? by mutableStateOf(null)
        private set
    var title by mutableStateOf("")
        private set
    var status: CaptionStatus by mutableStateOf(CaptionStatus.Idle)
        private set
    var cues: List<Cue> by mutableStateOf(emptyList())
        private set
    var tracks: List<CaptionTrack> by mutableStateOf(emptyList())
        private set
    var trackKind by mutableStateOf("")
        private set
    var trackID by mutableStateOf("")
        private set
    /** Language of the captions on screen: the chosen one, or another study language when the video only has that. */
    var language: StudyLanguage by mutableStateOf(StudyLanguages.selected)
        private set
    var activeIndex: Int? by mutableStateOf(null)
        private set
    val translations = mutableStateMapOf<Int, String>()
    /** Bumped when the player starts or stops, so play buttons redraw. */
    var playbackTick by mutableStateOf(0)
        private set

    private fun setActive(i: Int?) {
        if (i == activeIndex) return
        activeIndex = i
        if (i != null && Prefs.bool(StudyPrefs.lineHaptic)) onLineHaptic?.invoke()
    }

    private var youtubeRu: List<Cue> = emptyList()
    private val translating = HashSet<Int>()
    private var loadJob: Job? = null

    val isWatching get() = videoID != null
    val activeCue: Cue? get() = activeIndex?.let { cues.getOrNull(it) }
    val isAutoCaptions get() = trackKind == "asr"
    val time get() = player?.time ?: 0.0
    val paused get() = player?.paused ?: true
    val rate get() = player?.rate ?: 1.0

    private val autoPause get() = Prefs.bool(StudyPrefs.autoPause)
    private val dub get() = Prefs.bool(StudyPrefs.dub)
    private val dubOver get() = dub && Prefs.string(StudyPrefs.dubMode) == "over"
    private val stopsAtLineEnd get() = autoPause || (dub && !dubOver)

    fun open(id: String, title: String) {
        DubEngine.stop()
        resetDub()
        loadJob?.cancel()
        Speech.stop()
        videoID = id
        this.title = title
        cues = emptyList()
        tracks = emptyList()
        trackKind = ""
        trackID = ""
        language = StudyLanguages.selected
        youtubeRu = emptyList()
        translations.clear()
        translating.clear()
        activeIndex = null
        status = CaptionStatus.Loading
        loadJob = scope.launch { loadCaptions(id, null) }
        if (dubOver && (Prefs.string(StudyPrefs.voiceEngine) ?: "neural") == "neural") {
            scope.launch(Dispatchers.IO) { NeuralTTS.warmUp() }
        }
    }

    fun updateTitle(title: String) {
        this.title = title
    }

    fun close() {
        DubEngine.stop()
        resetDub()
        loadJob?.cancel()
        Speech.stop()
        videoID = null
        status = CaptionStatus.Idle
        cues = emptyList()
        activeIndex = null
    }

    fun release() {
        close()
        scope.cancel()
    }

    private suspend fun loadCaptions(id: String, prefer: CaptionTrackInfo?) {
        try {
            val chosen = StudyLanguages.selected
            val all = Captions.tracks(id, chosen.id, chosen.region)
            if (id != videoID) return
            val supported = all.filter { t -> StudyLanguages.all.any { t.lang.startsWith(it.id) } }
            tracks = supported.map(::CaptionTrack)
            var pick = prefer
            if (pick == null) {
                // The chosen language first; a video with captions only in another study language switches to it.
                // A Latin script language takes over only when it is spoken in the video (YouTube made automatic
                // captions for it): English subtitles of a Japanese video are a translation, not the original.
                for (l in listOf(chosen) + StudyLanguages.all.filter { it.id != chosen.id }) {
                    val mine = supported.filter { it.lang.startsWith(l.id) }
                    if (l.id != chosen.id && !l.distinctScript && mine.none { it.kind == "asr" }) continue
                    val p = mine.firstOrNull { it.kind != "asr" } ?: mine.firstOrNull()
                    if (p != null) {
                        pick = p
                        break
                    }
                }
            }
            if (pick == null) {
                status = CaptionStatus.None(if (all.isEmpty()) "У этого видео нет субтитров" else "У этого видео нет субтитров на изучаемых языках")
                return
            }
            language = CaptionTrack(pick).language
            trackID = CaptionTrack(pick).id
            val parsed = Captions.cues(pick)
            if (id != videoID) return
            trackKind = pick.kind
            cues = parsed
            translations.clear()
            translating.clear()
            status = if (parsed.isEmpty()) CaptionStatus.None("Субтитры пустые") else CaptionStatus.Ready
            updateActive(force = true)
            buildSegments()
            warmUp()
            prepareAnalysis(0)
            if (Prefs.string(StudyPrefs.captionSource) != "engine") {
                val ru = runCatching { Captions.cues(pick, "ru") }.getOrNull()
                if (id == videoID && !ru.isNullOrEmpty()) {
                    youtubeRu = ru
                    mapYouTubeTranslation()
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (id != videoID) return
            status = CaptionStatus.None("Не удалось загрузить субтитры")
        }
    }

    /** Morphology of the lines ahead is worked out off the main thread, so a new line draws at once. */
    private var analyzedUpTo = -1

    private fun prepareAnalysis(from: Int) {
        val upTo = min(cues.size, from + 30)
        if (upTo <= analyzedUpTo) return
        val start = max(from, analyzedUpTo)
        analyzedUpTo = upTo
        val lang = language
        val texts = cues.subList(start.coerceAtMost(upTo), upTo).map { it.text }
        scope.launch(Dispatchers.Default) { for (t in texts) lang.analyze(t) }
    }

    // Player callbacks

    fun timeChanged() {
        updateActive(force = false)
        dubTick()
    }

    fun playbackChanged() {
        playbackTick += 1
    }

    fun lineFinished() {
        playbackTick += 1
        val i = activeIndex
        if (!dub || dubOver || i == null) return
        val wasAuto = autoPause
        scope.launch {
            var text = translations[i]
            if (text == null) {
                text = Translator.translate(cues[i].text, language.id)
                if (text != null) translations[i] = text
            }
            val said = text?.let(::speakable).orEmpty()
            if (said.isNotEmpty()) Speech.speakRussian(said)
            if (!wasAuto && activeIndex == i && paused) play()
        }
    }

    // Active line

    private fun index(t: Double): Int? {
        if (cues.isEmpty()) return null
        var lo = 0
        var hi = cues.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (cues[mid].start <= t + 0.08) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (found < 0) return null
        val cue = cues[found]
        val next = if (found + 1 < cues.size) cues[found + 1].start else Double.POSITIVE_INFINITY
        if (t > cue.end + 2.5 && t < next) return null
        return found
    }

    private fun updateActive(force: Boolean) {
        val i = index(time)
        if (!force && i == activeIndex) return
        setActive(i)
        if (i != null) {
            prefetchTranslations(i)
            prepareAnalysis(i)
            if (stopsAtLineEnd) player?.pauseAt = lineEnd(i)
            if (dub && !dubOver) prefetchVoice(i)
        }
    }

    private fun lineEnd(i: Int): Double {
        var end = cues[i].end
        if (i + 1 < cues.size) end = min(end, cues[i + 1].start)
        return max(cues[i].start + 0.2, end - 0.05)
    }

    /** Translations of the first lines and the voice for the next few, so playback starts without gaps. */
    fun warmUp() {
        val from = activeIndex ?: 0
        ensureTranslations((from until min(cues.size, from + 16)).toList())
        if (!dub) return
        scope.launch {
            delay(900)
            prefetchVoice(from)
        }
    }

    fun settingsChanged() {
        if (!dubOver) DubEngine.stop()
        lastDubbed = null
        warmUp()
        val i = activeIndex
        player?.pauseAt = if (i != null && stopsAtLineEnd) lineEnd(i) else null
        if (dubOver && dubSegments.isNotEmpty()) prepareSegments(segmentIndex(time + 0.12) ?: 0)
    }

    private fun prefetchVoice(i: Int) {
        if (cues.isEmpty() || i >= cues.size) return
        val next = (i..min(cues.size - 1, i + 3)).mapNotNull { translations[it] }
        if (next.isNotEmpty()) Speech.prefetchRussian(next)
    }

    // Translation

    private fun mapYouTubeTranslation() {
        if (cues.isEmpty() || youtubeRu.isEmpty()) return
        var j = 0
        val map = HashMap<Int, String>()
        for (cue in cues) {
            while (j < youtubeRu.size && youtubeRu[j].end <= cue.start) j += 1
            var best: Pair<Int, Double>? = null
            var k = j
            while (k < youtubeRu.size && youtubeRu[k].start < cue.end) {
                val overlap = min(cue.end, youtubeRu[k].end) - max(cue.start, youtubeRu[k].start)
                if (overlap > (best?.second ?: 0.0)) best = k to overlap
                k += 1
            }
            if (best != null && best.second >= min(0.25, (cue.end - cue.start) * 0.3) && Scripts.isRussian(youtubeRu[best.first].text)) {
                map[cue.id] = youtubeRu[best.first].text
            }
        }
        if (isAutoCaptions) {
            val seen = HashMap<String, Int>()
            for (i in map.keys.sorted()) {
                val t = map[i] ?: continue
                val first = seen[t]
                if (first != null && i - first <= 3) map.remove(i) else seen[t] = i
            }
        }
        for ((k, v) in map) translations[k] = Interjections.russian(cues[k].text, language.id) ?: v
    }

    private fun prefetchTranslations(i: Int) {
        ensureTranslations((max(0, i - 1) until min(cues.size, i + 12)).toList())
    }

    fun translation(i: Int): String? = translations[i]

    fun ensureTranslations(indices: List<Int>) {
        val missing = indices.filter { it in cues.indices && translations[it] == null && it !in translating }
        if (missing.isEmpty()) return
        translating.addAll(missing)
        val texts = missing.map { cues[it].text }
        val video = videoID
        val lang = language.id
        scope.launch {
            val result = Translator.translateBatch(texts, lang)
            if (video != videoID) return@launch
            for ((idx, t) in missing.zip(result)) {
                translating.remove(idx)
                if (t != null && translations[idx] == null) translations[idx] = t
            }
            // The voice can start as soon as its text exists, without waiting for the next player tick.
            if (dubOver && dubSegments.isNotEmpty()) prepareSegments(segmentIndex(time + 0.12) ?: 0)
        }
    }

    // Controls

    fun play() {
        Speech.stop()
        val i = activeIndex
        if (i != null && stopsAtLineEnd && time >= lineEnd(i) - 0.1 && i + 1 < cues.size) {
            player?.pauseAt = lineEnd(i + 1)
        }
        player?.play()
        playbackTick += 1
    }

    fun pause() {
        player?.pause()
        playbackTick += 1
    }

    fun togglePlay() = if (paused) play() else pause()

    fun seekTo(cueIndex: Int, andPlay: Boolean = true) {
        if (cueIndex !in cues.indices) return
        DubEngine.stop()
        lastDubbed = null
        restartDubQueue(cues[cueIndex].start)
        Speech.stop()
        player?.seek(max(0.0, cues[cueIndex].start - 0.05))
        setActive(cueIndex)
        prefetchTranslations(cueIndex)
        if (stopsAtLineEnd) player?.pauseAt = lineEnd(cueIndex)
        if (andPlay) player?.play()
        playbackTick += 1
    }

    fun previousLine() {
        val i = activeIndex
        if (i == null) {
            if (cues.isNotEmpty()) seekTo(0)
            return
        }
        seekTo(if (time - cues[i].start > 1.2) i else max(0, i - 1))
    }

    fun replayLine() {
        activeIndex?.let { seekTo(it) }
    }

    fun nextLine() {
        if (cues.isEmpty()) return
        val i = activeIndex
        if (i != null) seekTo(min(cues.size - 1, i + 1)) else seekTo(cues.indexOfFirst { it.start > time }.takeIf { it >= 0 } ?: 0)
    }

    fun setRate(r: Double) {
        player?.setRate(r)
        playbackTick += 1
    }

    fun selectTrack(track: CaptionTrack) {
        val id = videoID ?: return
        status = CaptionStatus.Loading
        cues = emptyList()
        youtubeRu = emptyList()
        translations.clear()
        analyzedUpTo = -1
        loadJob?.cancel()
        loadJob = scope.launch { loadCaptions(id, track.info) }
    }

    fun retry() {
        val id = videoID ?: return
        status = CaptionStatus.Loading
        loadJob?.cancel()
        loadJob = scope.launch { loadCaptions(id, null) }
    }

    /** The study language was switched in settings: load the captions again in the new one. */
    fun languageChanged() {
        val id = videoID ?: return
        analyzedUpTo = -1
        open(id, title)
    }

    // Dub over the video

    private var dubSegments: List<DubSegment> = emptyList()
    private val segmentText = HashMap<Int, String>()
    private val segmentAudio = HashMap<Int, AudioClip>()
    /** Speed-up baked in at synthesis per chunk; the live engine only adds what is left of the limit. */
    private val segmentBoost = HashMap<Int, Int>()
    /** A chunk whose voice failed is tried again after this moment, if it is still ahead. */
    private val segmentRetryAt = HashMap<Int, Long>()
    private val synthesizing = HashSet<Int>()
    /** Bumped on every jump in the video, so voice requests queued for the old place are dropped. */
    private var dubEpoch = 0
    private var lastDubbed: Int? = null
    /** Letters per second the chosen voice really speaks at its base speed, learned from every chunk. */
    private var lettersPerSecond = 14.5

    private fun resetDub() {
        VoiceHealth.reset()
        dubSegments = emptyList()
        segmentText.clear()
        segmentAudio.clear()
        segmentBoost.clear()
        segmentRetryAt.clear()
        synthesizing.clear()
        lastDubbed = null
        dubEpoch += 1
    }

    /** After a jump: voice for the new place goes to the front of the queue, the old place is forgotten. */
    private fun restartDubQueue(t: Double) {
        dubEpoch += 1
        synthesizing.clear()
        NeuralTTS.dubPosition(dubEpoch, t)
        if (dubOver) segmentIndex(t + 0.12)?.let(::prepareSegments)
    }

    /**
     * Glues caption lines into chunks of a sentence or a few seconds: auto captions come as short fragments,
     * and translating and voicing them one by one is both slower and worse.
     */
    private fun buildSegments() {
        resetDub()
        val out = ArrayList<DubSegment>()
        var curStart = 0.0
        var curEnd = 0.0
        var curText = StringBuilder()
        var curIds = ArrayList<Int>()
        var has = false
        for ((k, c) in cues.withIndex()) {
            val end = if (k + 1 < cues.size) max(c.start + 0.3, min(c.end, cues[k + 1].start)) else c.end
            if (has) {
                val gap = c.start - curEnd
                val length = curEnd - curStart
                val sentenceEnd = curText.lastOrNull()?.let { it in "。！？!?" } ?: false
                if (gap > 0.7 || length >= 3.5 || curText.length >= 36 || (sentenceEnd && length >= 1.2)) {
                    out.add(DubSegment(out.size, curStart, curEnd, curText.toString(), curIds))
                    curStart = c.start
                    curEnd = end
                    curText = StringBuilder(c.text)
                    curIds = arrayListOf(c.id)
                } else {
                    curEnd = end
                    curText.append(c.text)
                    curIds.add(c.id)
                }
            } else {
                has = true
                curStart = c.start
                curEnd = end
                curText = StringBuilder(c.text)
                curIds = arrayListOf(c.id)
            }
        }
        if (has) out.add(DubSegment(out.size, curStart, curEnd, curText.toString(), curIds))
        dubSegments = out
        if (dubOver) prepareSegments(segmentIndex(time) ?: 0)
    }

    private fun segmentIndex(t: Double): Int? {
        var lo = 0
        var hi = dubSegments.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (dubSegments[mid].start <= t) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return if (found >= 0) found else null
    }

    /** Called on every player tick: starts the chunk that is due and keeps the pipeline full ahead of it. */
    private fun dubTick() {
        if (!dubOver || dubSegments.isEmpty()) return
        val t = time
        prepareSegments(segmentIndex(t + 0.12) ?: 0)
        if (paused) return
        val k = segmentIndex(t + 0.12) ?: return
        if (lastDubbed == k) return
        val seg = dubSegments[k]
        // A jump of more than a couple of chunks is a seek from the scrubber.
        val last = lastDubbed
        if (last != null && abs(k - last) > 2) restartDubQueue(seg.start)
        NeuralTTS.dubPosition(dubEpoch, seg.start)
        lastDubbed = k
        if (t >= seg.end + 0.2) return
        // Only a sound caption like [музыка]: nothing to say.
        if (segmentText[k] == "") return
        val ready = segmentAudio[k]
        if (ready != null) {
            VoiceHealth.spoke(true)
            VoiceLog.write("dub live k=$k")
            DubEngine.play(ready, dubWindow(k) - t, segmentBoost[k] ?: 0)
            return
        }
        VoiceHealth.spoke(false)
        VoiceLog.write("dub fallback k=$k text=${segmentText[k] != null} synth=${k in synthesizing} retry=${segmentRetryAt[k] != null}")
        // The neural voice is late for this chunk: say it right now with the on-device voice instead,
        // translating on the spot if even the translation has not arrived.
        val video = videoID
        scope.launch {
            // The live voice is being made right now: a second of patience usually beats switching voices.
            if (k in synthesizing) {
                for (attempt in 0 until 12) {
                    delay(100)
                    if (segmentAudio[k] != null || video != videoID || lastDubbed != k) break
                }
                val live = segmentAudio[k]
                if (video == videoID && lastDubbed == k && time < seg.end - 0.3 && live != null) {
                    VoiceHealth.spoke(true)
                    VoiceLog.write("dub live late k=$k")
                    DubEngine.play(live, max(0.6, dubWindow(k) - time), segmentBoost[k] ?: 0)
                    return@launch
                }
            }
            var text = segmentText[k]
            if (text == null) {
                val missing = seg.cues.filter { translations[it] == null && it in cues.indices }
                if (missing.isNotEmpty()) {
                    val result = Translator.translateBatch(missing.map { cues[it].text }, language.id)
                    for ((id, tr) in missing.zip(result)) if (tr != null && translations[id] == null) translations[id] = tr
                }
                text = composeText(k, force = true)
                if (text != null) segmentText[k] = text
            }
            if (text.isNullOrEmpty() || video != videoID || !dubOver) return@launch
            val clip = Speech.renderRussian(text) ?: return@launch
            if (video != videoID) return@launch
            // The video moved on while this was being prepared: a stale chunk is dropped.
            if (lastDubbed != k || time >= seg.end - 0.3) return@launch
            val live = segmentAudio[k]
            DubEngine.play(live ?: clip, max(0.6, dubWindow(k) - time), if (live == null) 0 else segmentBoost[k] ?: 0)
        }
    }

    /** Video time by which chunk `k` should be done: the start of the next chunk, a second past its own end at most. */
    private fun dubWindow(k: Int): Double {
        val seg = dubSegments[k]
        val next = if (k + 1 < dubSegments.size) dubSegments[k + 1].start else seg.end + 1
        return min(max(next, seg.end), seg.end + 1)
    }

    /**
     * Text the voice reads for a chunk: the plate's translations of its lines, repeats dropped. Null until all
     * lines have one, unless `force` takes whatever is there. Sound captions are not read.
     */
    private fun composeText(j: Int, force: Boolean = false): String? {
        val seg = dubSegments[j]
        val parts = ArrayList<String>()
        var missing = false
        for (id in seg.cues) {
            val tr = translations[id]
            if (tr == null) {
                if (force) {
                    missing = true
                    continue
                }
                return null
            }
            val said = speakable(tr)
            if (said.isNotEmpty() && parts.lastOrNull() != said) parts.add(said)
        }
        val text = parts.joinToString(" ").trim()
        if (text.isEmpty()) return if (missing) null else ""
        return text
    }

    /** Translations for the next 40 seconds and voice for the next 30, each requested once. */
    private fun prepareSegments(k: Int) {
        if (k >= dubSegments.size) return
        val video = videoID
        val now = dubSegments[k].start
        val ahead = (k until dubSegments.size).takeWhile { dubSegments[it].start < now + 40 }
        ensureTranslations(ahead.flatMap { dubSegments[it].cues })
        for (j in ahead) if (segmentText[j] == null) composeText(j)?.let { segmentText[j] = it }
        val base = ((Prefs.double(StudyPrefs.ruRateKey) - 0.5) * 180).toInt()
        val voice = Prefs.string(StudyPrefs.voiceName) ?: NeuralTTS.AUTO
        val pitch = Prefs.double(StudyPrefs.voicePitch).toInt()
        val neural = (Prefs.string(StudyPrefs.voiceEngine) ?: "neural") == "neural"
        if (!neural) return
        val epoch = dubEpoch
        val wall = System.currentTimeMillis()
        val candidates = ahead.takeWhile { dubSegments[it].start < now + 30 }.take(12)
        for (j in candidates) {
            if (segmentAudio[j] != null || j in synthesizing || (segmentRetryAt[j] ?: 0) >= wall) continue
            val text = segmentText[j]
            if (text.isNullOrEmpty()) continue
            synthesizing.add(j)
            val seg = dubSegments[j]
            // Talk a bit faster already at synthesis when the text is long for its window.
            val needed = text.length / lettersPerSecond
            val window = max(0.8, dubWindow(j) - seg.start) * 0.95
            val boost = if (needed > window) min(DubEngine.maxSynthesisBoost, (((needed / window) - 1) * 100).toInt() + 4) else 0
            scope.launch {
                val data = withContext(Dispatchers.IO) { NeuralTTS.audio(text, voice, base + boost, pitch, seg.start, epoch) }
                if (video != videoID) return@launch
                synthesizing.remove(j)
                if (data != null) {
                    val clip = AudioClip.Mp3(data)
                    segmentAudio[j] = clip
                    segmentBoost[j] = boost
                    val seconds = clip.seconds
                    if (seconds > 0.8 && text.length > 8) {
                        val measured = text.length / (seconds * (1 + boost / 100.0))
                        lettersPerSecond = min(24.0, max(9.0, lettersPerSecond * 0.7 + measured * 0.3))
                    }
                } else {
                    segmentRetryAt[j] = System.currentTimeMillis() + 3000
                }
                if (segmentAudio.size > 40) {
                    val oldest = segmentAudio.keys.min()
                    if (oldest < (segmentIndex(time) ?: 0) - 2) segmentAudio.remove(oldest)
                }
                // Keep the pipeline full even while the video is paused and no ticks come.
                if (dubOver) prepareSegments(segmentIndex(time + 0.12) ?: 0)
            }
        }
    }

    companion object {
        private val soundCaptions = Regex("""\[[^\]]*]|\([^)]*\)|（[^）]*）|【[^】]*】|［[^］]*］|[♪♫♬♩～〜]+""")

        fun speakable(text: String): String {
            val stripped = soundCaptions.replace(text, " ")
            val words = stripped.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
            // Only punctuation left means only a caption was there.
            return if (words.any { it.isLetterOrDigit() }) words else ""
        }
    }
}
