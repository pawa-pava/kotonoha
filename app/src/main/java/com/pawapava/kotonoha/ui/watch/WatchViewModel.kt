package com.pawapava.kotonoha.ui.watch

import android.app.Application
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.text.HtmlCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import com.pawapava.kotonoha.core.HistoryEntry
import com.pawapava.kotonoha.core.HistoryStore
import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.core.youtube.ListItem
import com.pawapava.kotonoha.core.youtube.PlaybackSources
import com.pawapava.kotonoha.core.youtube.YouTube
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.StudyPlayback
import com.pawapava.kotonoha.study.WatchSession
import com.pawapava.kotonoha.study.tts.DubEngine
import com.pawapava.kotonoha.study.tts.Speech
import com.pawapava.kotonoha.ui.study.StudyRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import kotlin.math.abs

/** Basic facts of the video for the page under the player. */
data class VideoDetails(
    val title: String,
    val channel: String,
    val channelUrl: String?,
    val avatar: String?,
    val subscribers: Long,
    val views: Long,
    val likes: Long,
    val uploaded: String?,
    val description: String,
    val related: List<ListItem>,
    val isLive: Boolean,
)

/**
 * Everything behind the watch page: the ExoPlayer, the loaded stream, and the bridge that feeds player time
 * into the study session (the StudyController and OpalineStudyPlayback of the iOS app).
 */
@OptIn(UnstableApi::class)
class WatchViewModel(app: Application, val videoId: String) : AndroidViewModel(app), StudyPlayback {
    /** Decoders that failed on this phone; the next one in line takes over (emulators and some chips have broken ones). */
    private val blockedDecoders = HashSet<String>()
    private var lastVideoDecoder: String? = null

    val player: ExoPlayer = ExoPlayer.Builder(
        app,
        DefaultRenderersFactory(app)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mime, secure, tunneling ->
                MediaCodecUtil.getDecoderInfos(mime, secure, tunneling).filter { it.name !in blockedDecoders }
            },
    )
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()
        .apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            setHandleAudioBecomingNoisy(true)
        }
    val session = WatchSession()
    val router = StudyRouter()
    private val duck: (Boolean) -> Unit = { on -> applyVolume(on) }

    var details: VideoDetails? by mutableStateOf(null)
        private set
    var error: String? by mutableStateOf(null)
        private set
    var loading by mutableStateOf(true)
        private set
    var buffering by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var ended by mutableStateOf(false)
        private set
    var position by mutableStateOf(0.0)
        private set
    var duration by mutableStateOf(0.0)
        private set
    var bufferedPosition by mutableStateOf(0.0)
        private set
    var heights: List<Int> by mutableStateOf(emptyList())
        private set
    var height: Int? by mutableStateOf(null)
        private set
    var speed by mutableStateOf(1.0)
        private set
    var fullscreen by mutableStateOf(false)

    private var info: StreamInfo? = null

    // StudyPlayback

    override var time: Double = 0.0
        private set
    override var pauseAt: Double? = null
    override val paused: Boolean get() = !player.playWhenReady
    override val rate: Double get() = player.playbackParameters.speed.toDouble()

    override fun play() {
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.play()
    }

    override fun pause() = player.pause()

    /** While a seek is in flight the player keeps reporting the old time; those ticks are ignored. */
    private var seekTarget: Double? = null
    private var seekDeadline = 0L

    override fun seek(t: Double) {
        pauseAt = null
        time = t
        seekTarget = t
        seekDeadline = System.currentTimeMillis() + 2000
        player.seekTo((t * 1000).toLong())
    }

    override fun setRate(r: Double) {
        speed = r
        player.setPlaybackSpeed(r.toFloat())
    }

    init {
        session.player = this
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                lastVideoDecoder = decoderName
            }
        })
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                ended = state == Player.STATE_ENDED
                if (state == Player.STATE_READY) duration = player.duration.coerceAtLeast(0) / 1000.0
            }
            override fun onPlayerError(e: PlaybackException) {
                val decoder = lastVideoDecoder
                val decoding = e.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    e.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                if (decoding && decoder != null && blockedDecoders.add(decoder)) {
                    android.util.Log.w("Watch", "Decoder $decoder failed, trying the next one")
                    val at = player.currentPosition
                    player.prepare()
                    player.seekTo(at)
                    return
                }
                error = "Не удалось воспроизвести: ${e.errorCodeName}"
            }
        })
        activate()
        load()
        viewModelScope.launch {
            var lastPaused = true
            var lastSave = 0L
            while (isActive) {
                delay(50)
                val t = player.currentPosition / 1000.0
                position = t
                bufferedPosition = player.bufferedPosition / 1000.0
                if (player.duration > 0) duration = player.duration / 1000.0
                tick(t)
                val p = paused
                if (p != lastPaused) {
                    lastPaused = p
                    session.playbackChanged()
                    if (p) DubEngine.pause() else DubEngine.resume()
                }
                val now = System.currentTimeMillis()
                if (now - lastSave > 5000 && details != null) {
                    lastSave = now
                    HistoryStore.updatePosition(videoId, t, duration)
                }
            }
        }
    }

    private fun tick(t: Double) {
        if (!session.isWatching) return
        seekTarget?.let { target ->
            if (abs(t - target) < 0.35 || System.currentTimeMillis() > seekDeadline) seekTarget = null else return
        }
        time = t
        val p = pauseAt
        if (p != null && !paused && t >= p) {
            pauseAt = null
            pause()
            session.lineFinished()
        }
        session.timeChanged()
    }

    /** Makes this page the one the voices duck; called when its screen shows. */
    fun activate() {
        Speech.onSpeakingChanged = duck
        DubEngine.onSpeakingChanged = duck
        applyVolume(false)
    }

    /** Video volume from the settings, lowered while the dub voice talks over the video. */
    fun applyVolume(ducked: Boolean) {
        val base = Prefs.double(StudyPrefs.videoVolume)
        val duck = Prefs.double(StudyPrefs.duckLevel)
        val over = Prefs.bool(StudyPrefs.dub) && Prefs.string(StudyPrefs.dubMode) == "over"
        player.volume = (if (ducked && over) base * duck else base).toFloat()
    }

    fun load() {
        loading = true
        error = null
        viewModelScope.launch {
            try {
                val info = YouTube.stream(videoId)
                this@WatchViewModel.info = info
                val description = withContext(Dispatchers.Default) {
                    val d = info.description
                    if (d.type == org.schabi.newpipe.extractor.stream.Description.Type.HTML) {
                        HtmlCompat.fromHtml(d.content, HtmlCompat.FROM_HTML_MODE_LEGACY).toString().trim()
                    } else d.content
                }
                details = VideoDetails(
                    title = info.name,
                    channel = info.uploaderName.orEmpty(),
                    channelUrl = info.uploaderUrl,
                    avatar = YouTube.bestImage(info.uploaderAvatars, 160),
                    subscribers = info.uploaderSubscriberCount,
                    views = info.viewCount,
                    likes = info.likeCount,
                    uploaded = YouTube.relativeDate(info.uploadDate) ?: info.textualUploadDate,
                    description = description,
                    related = YouTube.toListItems(info.relatedItems),
                    isLive = info.streamType == StreamType.LIVE_STREAM,
                )
                HistoryStore.add(
                    HistoryEntry(videoId, info.name, info.uploaderName.orEmpty(), info.uploaderUrl,
                        YouTube.bestImage(info.thumbnails), info.duration),
                )
                if (Prefs.bool(StudyPrefs.studyEnabled)) session.open(videoId, info.name) else session.updateTitle(info.name)
                val resume = HistoryStore.position(videoId)
                prepare(info, Prefs.int(StudyPrefs.maxQuality), if (resume > 5) resume else 0.0, true)
            } catch (e: Exception) {
                error = e.message ?: "Не удалось открыть видео"
            } finally {
                loading = false
            }
        }
    }

    private suspend fun prepare(info: StreamInfo, maxHeight: Int, at: Double, play: Boolean) {
        val built = withContext(Dispatchers.Default) { PlaybackSources.build(info, maxHeight) }
        heights = built.heights
        height = built.height
        player.setMediaSource(built.source)
        player.prepare()
        if (at > 0) player.seekTo((at * 1000).toLong())
        player.setPlaybackSpeed(speed.toFloat())
        player.playWhenReady = play
    }

    fun selectQuality(h: Int) {
        val info = info ?: return
        Prefs.set(StudyPrefs.maxQuality, h)
        val at = player.currentPosition / 1000.0
        val play = player.playWhenReady
        viewModelScope.launch { runCatching { prepare(info, h, at, play) } }
    }

    fun retry() {
        if (info == null) load() else {
            error = null
            player.prepare()
        }
    }

    override fun onCleared() {
        HistoryStore.updatePosition(videoId, player.currentPosition / 1000.0, duration)
        session.release()
        if (Speech.onSpeakingChanged === duck) Speech.onSpeakingChanged = null
        if (DubEngine.onSpeakingChanged === duck) {
            DubEngine.onSpeakingChanged = null
            DubEngine.stop()
        }
        player.release()
    }
}
