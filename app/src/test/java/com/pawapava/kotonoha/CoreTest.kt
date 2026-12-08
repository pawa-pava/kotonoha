package com.pawapava.kotonoha

import com.pawapava.kotonoha.core.Http
import com.pawapava.kotonoha.core.youtube.Captions
import com.pawapava.kotonoha.core.youtube.NewPipeDownloader
import com.pawapava.kotonoha.study.tts.EdgeToken
import com.pawapava.kotonoha.study.lang.ja.Kana
import com.pawapava.kotonoha.study.lang.ko.Hangul
import com.atilika.kuromoji.ipadic.Tokenizer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.ByteArrayOutputStream
import java.util.UUID

class CoreTest {
    @Test
    fun hangulRomanization() {
        assertEquals("meongneunda", Hangul.romanize("먹는다"))
        assertEquals("joayo", Hangul.romanize("좋아요"))
        assertEquals("gachi", Hangul.romanize("같이"))
        assertEquals("hangugeo", Hangul.romanize("한국어"))
    }

    @Test
    fun kanaRomaji() {
        assertEquals("toukyou", Kana.romaji("とうきょう"))
        assertEquals("raamen", Kana.romaji("ラーメン"))
        assertEquals("gakkou", Kana.romaji("がっこう"))
        assertEquals("matcha", Kana.romaji("まっちゃ"))
        assertEquals("kon'ya", Kana.romaji("こんや"))
    }

    @Test
    fun kuromojiReadings() {
        val tokens = Tokenizer().tokenize("日本語を勉強しています")
        val text = tokens.joinToString(" | ") { "${it.surface}/${it.reading}/${it.partOfSpeechLevel1}/${it.partOfSpeechLevel2}" }
        println(text)
        assertTrue(tokens.first().surface == "日本語")
    }

    @Test
    fun edgeTtsSpeaks() = runBlocking {
        val token = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
        val gec = EdgeToken.make(System.currentTimeMillis() / 1000, token)
        println("GEC $gec")
        val url = "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1?TrustedClientToken=$token&Sec-MS-GEC=$gec&Sec-MS-GEC-Version=2-143.0.3650.75&ConnectionId=${UUID.randomUUID().toString().replace("-", "")}"
        val audio = ByteArrayOutputStream()
        val done = CompletableDeferred<String>()
        val request = Request.Builder().url(url)
            .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0")
            .header("Pragma", "no-cache").header("Cache-Control", "no-cache").header("Accept-Language", "en-US,en;q=0.9")
            .header("Cookie", "muid=0123456789ABCDEF0123456789ABCDEF;")
            .build()
        Http.client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("X-Timestamp:Mon Dec 07 2026 10:00:00 GMT+0000 (Coordinated Universal Time)\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}\r\n")
                val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='ru-RU'><voice name='ru-RU-SvetlanaNeural'><prosody pitch='+0Hz' rate='+0%' volume='+0%'>Привет, как дела?</prosody></voice></speak>"
                webSocket.send("X-RequestId:${UUID.randomUUID().toString().replace("-", "")}\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:Mon Dec 07 2026 10:00:00 GMT+0000 (Coordinated Universal Time)Z\r\nPath:ssml\r\n\r\n$ssml")
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.contains("Path:turn.end")) done.complete("ok")
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val h = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
                if (bytes.substring(2, 2 + h).utf8().contains("Path:audio")) audio.write(bytes.substring(2 + h).toByteArray())
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                done.complete("fail ${response?.code} ${t.message}")
            }
        })
        val result = withTimeout(20_000) { done.await() }
        println("TTS $result bytes=${audio.size()}")
        assertEquals("ok", result)
        assertTrue(audio.size() > 2000)
    }

    @Test
    fun newPipeStreams() {
        NewPipe.init(NewPipeDownloader(), Localization("ja"), ContentCountry("JP"))
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=jNQXAC9IVRw")
        println("title=${info.name} videoOnly=${info.videoOnlyStreams.size} audio=${info.audioStreams.size} hls=${info.hlsUrl.isNotEmpty()} related=${info.relatedItems.size}")
        for (v in info.videoOnlyStreams.take(30)) println("  v ${v.height} ${v.codec} ${v.deliveryMethod} itag=${v.itagItem != null} ${v.content.take(60)}")
        assertTrue(info.videoOnlyStreams.isNotEmpty() || info.videoStreams.isNotEmpty())
        val a = info.audioStreams.first { it.itagItem != null }
        val manifest = YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(a.content, a.itagItem!!, info.duration)
        assertTrue(manifest.contains("<MPD"))
        // The stream itself answers a ranged POST like the player sends.
        val v = info.videoOnlyStreams.first { it.itagItem != null }
        val ua = if (org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.isVisionOsStreamingUrl(v.content))
            org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.getVisionOsUserAgent(null) else Http.BROWSER_UA
        val req = Request.Builder().url(v.content + "&rn=1&range=0-50000").header("User-Agent", ua)
            .post(okhttp3.RequestBody.create(null, byteArrayOf(0x78, 0))).build()
        Http.client.newCall(req).execute().use { r ->
            val n = r.body.bytes().size
            println("stream code=${r.code} bytes=$n")
            assertEquals(200, r.code)
            assertTrue(n > 1000)
        }
    }

    @Test
    fun iosCaptions() = runBlocking {
        val tracks = Captions.tracks("jNQXAC9IVRw", "ja", "JP")
        println("tracks=${tracks.map { it.lang + "/" + it.kind }}")
        val ja = Captions.tracks("UTZh_YNqRbY", "ja", "JP")
        println("ja tracks=${ja.map { it.lang + "/" + it.kind + "/" + it.name }}")
        val first = (ja + tracks).firstOrNull() ?: return@runBlocking
        val cues = Captions.cues(first)
        println("cues=${cues.size} first=${cues.take(3)}")
        assertTrue(cues.isNotEmpty())
    }
}
