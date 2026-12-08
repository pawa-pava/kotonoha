package com.pawapava.kotonoha.study.tts

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import java.io.File
import java.io.RandomAccessFile

/** A piece of speech ready to play: neural MP3 bytes or a WAV the on-device voice wrote. */
sealed interface AudioClip {
    /** Length at normal speed. */
    val seconds: Double

    /** Edge sends 24 kHz 48 kbit/s mono MP3, so the length follows from the size. */
    class Mp3(val bytes: ByteArray) : AudioClip {
        override val seconds: Double get() = bytes.size / 6000.0
    }

    class Wav(val file: File) : AudioClip {
        override val seconds: Double by lazy { wavSeconds(file) }
    }

    companion object {
        fun wavSeconds(file: File): Double = runCatching {
            RandomAccessFile(file, "r").use { f ->
                val header = ByteArray(44)
                f.readFully(header)
                fun le(i: Int, n: Int): Long {
                    var v = 0L
                    for (k in n - 1 downTo 0) v = (v shl 8) or (header[i + k].toLong() and 0xFF)
                    return v
                }
                val byteRate = le(28, 4)
                if (byteRate <= 0) 0.0 else (f.length() - 44).toDouble() / byteRate
            }
        }.getOrDefault(0.0)
    }
}

/**
 * One ExoPlayer for short speech clips. It never takes audio focus, so the voice mixes with the video
 * instead of pausing it, and its speed changes keep the pitch (the counterpart of AVAudioUnitTimePitch).
 */
@OptIn(UnstableApi::class)
class ClipPlayer(context: Context) {
    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext).build().apply {
        setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
            false,
        )
    }
    private var onEnded: (() -> Unit)? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    val cb = onEnded
                    onEnded = null
                    cb?.invoke()
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val cb = onEnded
                onEnded = null
                cb?.invoke()
            }
        })
    }

    fun play(clip: AudioClip, speed: Float = 1f, volume: Float = 1f, startPaused: Boolean = false, ended: () -> Unit) {
        onEnded = null
        player.stop()
        val factory: DataSource.Factory
        val uri: Uri
        when (clip) {
            is AudioClip.Mp3 -> {
                factory = DataSource.Factory { ByteArrayDataSource(clip.bytes) }
                uri = Uri.parse("clip://speech.mp3")
            }
            is AudioClip.Wav -> {
                factory = FileDataSource.Factory()
                uri = Uri.fromFile(clip.file)
            }
        }
        player.setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(uri)))
        player.playbackParameters = PlaybackParameters(speed)
        player.volume = volume
        player.playWhenReady = !startPaused
        onEnded = ended
        player.prepare()
    }

    /** Seconds of this clip already played, at normal speed. */
    val position: Double get() = player.currentPosition / 1000.0

    var speed: Float
        get() = player.playbackParameters.speed
        set(v) {
            player.playbackParameters = PlaybackParameters(v)
        }

    var volume: Float
        get() = player.volume
        set(v) {
            player.volume = v
        }

    val isActive: Boolean
        get() = player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING

    fun pause() {
        player.playWhenReady = false
    }

    fun resume() {
        player.playWhenReady = true
    }

    fun stop() {
        onEnded = null
        player.stop()
    }

    fun release() {
        onEnded = null
        player.release()
    }
}
