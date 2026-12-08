package com.pawapava.kotonoha.core.youtube

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.pawapava.kotonoha.core.Http
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeOtfDashManifestCreator
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicLong

/**
 * Turns NewPipe's stream list into something ExoPlayer plays. Separate video and audio streams become small
 * DASH manifests (as the NewPipe app does) and are merged, so any quality up to the limit plays; googlevideo
 * wants its range and request number as URL parameters and a POST, which [youtubeDataSource] adds.
 */
@OptIn(UnstableApi::class)
object PlaybackSources {
    private val POST_BODY = byteArrayOf(0x78, 0)
    private val requestNumber = AtomicLong(0)

    private val http: DefaultHttpDataSource.Factory
        get() = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
            .setAllowCrossProtocolRedirects(true)
            .setKeepPostFor302Redirects(true)

    private val plainHttp: DataSource.Factory
        get() = DefaultHttpDataSource.Factory().setUserAgent(Http.BROWSER_UA).setAllowCrossProtocolRedirects(true)

    val youtubeDataSource: DataSource.Factory
        get() = ResolvingDataSource.Factory(http) { spec -> resolve(spec) }

    private fun resolve(spec: DataSpec): DataSpec {
        val url = spec.uri.toString()
        val headers = HashMap(spec.httpRequestHeaders)
        headers["User-Agent"] = if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) {
            YoutubeParsingHelper.getVisionOsUserAgent(null)
        } else {
            Http.BROWSER_UA
        }
        if (YoutubeParsingHelper.isWebStreamingUrl(url)) {
            headers["Origin"] = "https://www.youtube.com"
            headers["Referer"] = "https://www.youtube.com"
            headers["Sec-Fetch-Dest"] = "empty"
            headers["Sec-Fetch-Mode"] = "cors"
            headers["Sec-Fetch-Site"] = "cross-site"
        }
        if (spec.uri.path?.startsWith("/videoplayback") != true) return spec.buildUpon().setHttpRequestHeaders(headers).build()
        val sb = StringBuilder(url)
        if (!url.contains("&rn=")) sb.append("&rn=").append(requestNumber.incrementAndGet())
        if (!(spec.position == 0L && spec.length == C.LENGTH_UNSET.toLong())) {
            sb.append("&range=").append(spec.position).append('-')
            if (spec.length != C.LENGTH_UNSET.toLong()) sb.append(spec.position + spec.length - 1)
        }
        return spec.buildUpon()
            .setUri(Uri.parse(sb.toString()))
            .setPosition(0)
            .setLength(C.LENGTH_UNSET.toLong())
            .setHttpMethod(DataSpec.HTTP_METHOD_POST)
            .setHttpBody(POST_BODY)
            .setHttpRequestHeaders(headers)
            .build()
    }

    class Built(val source: MediaSource, val heights: List<Int>, val height: Int?, val description: String)

    /** Best video stream not above [maxHeight]: higher first, then smoother, then H.264 which every phone decodes in hardware. */
    private fun pickVideo(streams: List<VideoStream>, maxHeight: Int): VideoStream? {
        val usable = streams.filter { it.itagItem != null && it.isUrl && !(it.codec ?: "").startsWith("av01") }
        val fitting = usable.filter { it.height in 1..maxHeight }.ifEmpty { usable.sortedBy { it.height }.take(1) }
        return fitting.sortedWith(
            compareByDescending<VideoStream> { it.height }
                .thenByDescending { it.fps }
                .thenBy { if ((it.codec ?: "").startsWith("avc1")) 0 else 1 },
        ).firstOrNull()
    }

    private fun pickAudio(streams: List<AudioStream>): AudioStream? {
        val usable = streams.filter { it.itagItem != null && it.isUrl }
        val original = usable.filter { it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL }.ifEmpty { usable }
        return original.sortedWith(
            compareBy<AudioStream> { if ((it.codec ?: "").startsWith("mp4a")) 0 else 1 }.thenByDescending { it.averageBitrate },
        ).firstOrNull()
    }

    private fun dash(stream: Stream, info: StreamInfo): MediaSource {
        val itag = stream.itagItem ?: error("no itag")
        val manifest = when (stream.deliveryMethod) {
            DeliveryMethod.DASH -> YoutubeOtfDashManifestCreator.fromOtfStreamingUrl(stream.content, itag, info.duration)
            else -> YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(stream.content, itag, info.duration)
        }
        val parsed = DashManifestParser().parse(Uri.parse(stream.content), ByteArrayInputStream(manifest.toByteArray()))
        return DashMediaSource.Factory(youtubeDataSource).createMediaSource(parsed, MediaItem.fromUri(stream.content))
    }

    fun build(info: StreamInfo, maxHeight: Int): Built {
        val live = info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM
        if (live) {
            if (info.hlsUrl.isNotEmpty()) {
                return Built(HlsMediaSource.Factory(plainHttp).createMediaSource(MediaItem.fromUri(info.hlsUrl)), emptyList(), null, "HLS live")
            }
            if (info.dashMpdUrl.isNotEmpty()) {
                return Built(DashMediaSource.Factory(plainHttp).createMediaSource(MediaItem.fromUri(info.dashMpdUrl)), emptyList(), null, "DASH live")
            }
        }
        val heights = info.videoOnlyStreams.filter { it.itagItem != null }.map { it.height }.filter { it > 0 }.distinct().sortedDescending()
        val video = pickVideo(info.videoOnlyStreams, maxHeight)
        val audio = pickAudio(info.audioStreams)
        if (video != null && audio != null) {
            try {
                val merged = MergingMediaSource(true, dash(video, info), dash(audio, info))
                return Built(merged, heights, video.height, "${video.height}p ${video.codec} + ${audio.codec}")
            } catch (e: Exception) {
                android.util.Log.w("PlaybackSources", "DASH manifest failed, falling back", e)
            }
        }
        val muxed = info.videoStreams.filter { it.isUrl }.maxByOrNull { it.height }
        if (muxed != null) {
            val source = ProgressiveMediaSource.Factory(youtubeDataSource).createMediaSource(MediaItem.fromUri(muxed.content))
            return Built(source, emptyList(), muxed.height, "${muxed.height}p muxed")
        }
        if (info.hlsUrl.isNotEmpty()) {
            return Built(HlsMediaSource.Factory(plainHttp).createMediaSource(MediaItem.fromUri(info.hlsUrl)), emptyList(), null, "HLS")
        }
        error("Нет потоков для воспроизведения")
    }
}
