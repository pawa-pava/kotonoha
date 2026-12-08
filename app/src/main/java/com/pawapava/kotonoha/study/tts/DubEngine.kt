package com.pawapava.kotonoha.study.tts

import android.content.Context
import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.study.StudyPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A piece of the video the voice reads as one: a few caption lines glued into a sentence sized chunk. */
data class DubSegment(
    val id: Int,
    val start: Double,
    val end: Double,
    val text: String,
    /** Caption lines inside the chunk; the voice reads exactly their translations from the plate. */
    val cues: List<Int>,
)

/**
 * Voice over that keeps up with the video. Every chunk is fitted into the time before the next one, never
 * faster than the speed cap. A chunk still talking when the next is due finishes its sentence a little faster
 * while the next waits. Only when the voice is two sentences behind does it catch up: the waiting chunk
 * that never started is skipped, and a long remainder of the current one fades out.
 * Runs on the main thread, like the players it drives.
 */
object DubEngine {
    private lateinit var app: Context
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var onSpeakingChanged: ((Boolean) -> Unit)? = null
    var speaking = false
        private set

    /** Two identical players, so a dropped chunk fades out while the next one already talks. */
    private class Voice(val clip: ClipPlayer) {
        var token = 0
    }

    private class Waiting(val clip: AudioClip, val window: Double, val queued: Long, val boost: Int)

    private val voices by lazy { listOf(Voice(ClipPlayer(app)), Voice(ClipPlayer(app))) }
    private var active = 0
    private var generation = 0
    private var currentSeconds = 0.0
    private var currentRate = 1f
    private val queue = ArrayList<Waiting>()
    private var paused = false
    private var rampToken = 0
    /** Wall clock moment the talking chunk should be done by: the start of the next sentence in the video. */
    private var deadline = Long.MAX_VALUE
    private var pausedAt: Long? = null
    /** Highest live rate for the talking chunk: what is left of the speed limit after the synthesis boost. */
    private var liveCap = 1f
    private var loggedFast = false

    /** Two behind and the current chunk still has more than this to say: it fades out instead of finishing. */
    private const val LONG_REMAINDER = 1.6

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Total speed the voice may reach, synthesis and playback together. */
    val maxSpeed: Double get() = Prefs.double(StudyPrefs.voiceMaxSpeed).coerceIn(1.0, 1.6)

    /** Largest speed up asked from the neural voice, in its percent units. */
    val maxSynthesisBoost: Int get() = ((maxSpeed - 1) / 2 * 100).roundToInt()

    fun liveCap(boost: Int): Float = max(1.0, maxSpeed / (1 + boost / 100.0)).toFloat()

    private val now get() = System.currentTimeMillis()

    /** Seconds of speech still to come at the current speed. */
    private val remaining: Double
        get() {
            if (!speaking) return 0.0
            val left = max(0.0, currentSeconds - voices[active].clip.position)
            return left / max(currentRate, 0.1f)
        }

    /** Queues the chunk behind the one talking, or starts it at once when the voice is free. */
    fun play(clip: AudioClip, window: Double, boost: Int = 0) {
        if (speaking && !voices[active].clip.isActive && !paused) markSpeaking(false)
        if (!speaking) {
            start(clip, window, boost)
            return
        }
        queue.add(Waiting(clip, window, now, boost))
        val left = remaining
        if (queue.size >= 2) {
            // Two sentences behind. Chunks that never started are skipped, only the newest stays.
            val skipped = queue.size - 1
            val newest = queue.last()
            queue.clear()
            queue.add(newest)
            VoiceLog.write("dub skip=$skipped left=${"%.2f".format(left)}")
            if (left > LONG_REMAINDER) {
                queue.clear()
                start(newest.clip, newest.window, newest.boost)
                return
            }
        }
        // The next sentence is already waiting: finish this one as fast as allowed, smoothly.
        ramp(liveCap)
    }

    private fun start(clip: AudioClip, window: Double, boost: Int) {
        generation += 1
        rampToken += 1
        val gen = generation
        queue.clear()
        val old = voices[active]
        if (speaking) fadeOut(old) else old.clip.stop()
        active = 1 - active
        val v = voices[active]
        v.token += 1
        currentSeconds = clip.seconds
        liveCap = liveCap(boost)
        deadline = now + (window * 1000).toLong()
        pausedAt = if (paused) now else null
        loggedFast = false
        currentRate = min(liveCap.toDouble(), max(1.0, clip.seconds / max(0.6, window - 0.12))).toFloat()
        v.clip.play(clip, currentRate, Prefs.double(StudyPrefs.voiceVolume).toFloat(), startPaused = paused) { finished(gen) }
        markSpeaking(true)
        steerLoop(gen)
    }

    /**
     * Ten times a second: how much is left to say against how long until the next sentence starts. The voice
     * speeds up just enough to land on time and settles back to normal once it is ahead, never past the limit.
     */
    private fun steerLoop(gen: Int) {
        main.launch {
            while (gen == generation && speaking) {
                delay(100)
                if (gen != generation || !speaking) return@launch
                if (!paused) steer()
            }
        }
    }

    private fun steer() {
        val v = voices[active]
        val audioLeft = max(0.0, currentSeconds - v.clip.position)
        if (audioLeft <= 0.15) return
        // A short breath before the next sentence.
        val timeLeft = (deadline - now) / 1000.0 - 0.12
        var wanted = (audioLeft / max(timeLeft, 0.3)).toFloat()
        if (queue.isNotEmpty()) wanted = max(wanted, liveCap)
        wanted = min(liveCap, max(1f, wanted))
        // Up quickly, down gently: speeding up late sounds worse than staying a little fast.
        val step = if (wanted > currentRate) 0.05f else 0.02f
        val next = if (abs(wanted - currentRate) <= step) wanted else currentRate + if (wanted > currentRate) step else -step
        if (abs(next - currentRate) <= 0.001f) return
        rampToken += 1
        v.clip.speed = next
        currentRate = next
        if (next > 1.12f && !loggedFast) {
            loggedFast = true
            VoiceLog.write("dub speed up ${"%.2f".format(next)} left=${"%.1f".format(audioLeft)} time=${"%.1f".format(timeLeft)}")
        }
    }

    /** Eases the playback rate of the talking chunk towards `target` over a quarter of a second. */
    private fun ramp(target: Float) {
        if (target <= currentRate + 0.01f) return
        rampToken += 1
        val token = rampToken
        val v = voices[active]
        val from = currentRate
        main.launch {
            for (step in 1..5) {
                delay(50)
                if (rampToken != token) return@launch
                val r = from + (target - from) * step / 5
                v.clip.speed = r
                currentRate = r
            }
        }
    }

    /** Quick fade instead of a click when a chunk is dropped mid word. */
    private fun fadeOut(v: Voice) {
        v.token += 1
        val token = v.token
        val from = v.clip.volume
        main.launch {
            for (step in 1..6) {
                delay(25)
                if (v.token != token) return@launch
                v.clip.volume = from * (6 - step) / 6
            }
            if (v.token == token) v.clip.stop()
        }
    }

    private fun finished(gen: Int) {
        if (gen != generation) return
        if (queue.isNotEmpty()) {
            val next = queue.removeAt(0)
            val waited = (now - next.queued) / 1000.0
            start(next.clip, max(0.6, next.window - waited), next.boost)
        } else {
            markSpeaking(false)
        }
    }

    fun pause() {
        if (!paused) pausedAt = now
        paused = true
        if (speaking) voices[active].clip.pause()
        voices[1 - active].clip.stop()
    }

    fun resume() {
        // The video stood still too, so the time to the next sentence is what it was.
        pausedAt?.let { deadline += now - it }
        pausedAt = null
        paused = false
        if (speaking) voices[active].clip.resume()
    }

    fun stop() {
        generation += 1
        rampToken += 1
        queue.clear()
        if (::app.isInitialized) {
            for (v in voices) {
                v.token += 1
                v.clip.stop()
            }
        }
        markSpeaking(false)
    }

    private fun markSpeaking(on: Boolean) {
        if (speaking == on) return
        speaking = on
        onSpeakingChanged?.invoke(on)
    }
}
