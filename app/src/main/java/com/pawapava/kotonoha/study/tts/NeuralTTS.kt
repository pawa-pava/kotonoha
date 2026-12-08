package com.pawapava.kotonoha.study.tts

import com.pawapava.kotonoha.core.Http
import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.study.lang.StudyLanguages
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * Neural voices of Microsoft Edge "Read aloud": free, natural prosody, returns MP3. Speaks the same websocket
 * protocol as the browser, with a few kept connections, voice health tracking and a backup request for
 * urgent dub phrases, as in the iOS app.
 */
object NeuralTTS {
    const val AUTO = "auto"

    val russianVoices = listOf(
        VoiceInfo("ru-RU-SvetlanaNeural", "Светлана", "ru-RU"),
        VoiceInfo("ru-RU-DmitryNeural", "Дмитрий", "ru-RU"),
        VoiceInfo("en-US-EmmaMultilingualNeural", "Эмма, мультиязычная", "ru-RU"),
        VoiceInfo("en-US-AvaMultilingualNeural", "Ава, мультиязычная", "ru-RU"),
        VoiceInfo("en-US-AndrewMultilingualNeural", "Эндрю, мультиязычный", "ru-RU"),
        VoiceInfo("en-US-BrianMultilingualNeural", "Брайан, мультиязычный", "ru-RU"),
    )

    /** Neural voices that read many languages, Russian included; a phrase goes to the next healthy one. */
    private val multilingual = listOf(
        "en-US-EmmaMultilingualNeural", "en-US-AvaMultilingualNeural", "en-US-AndrewMultilingualNeural", "en-US-BrianMultilingualNeural",
    )

    private val female = setOf(
        "ru-RU-SvetlanaNeural", "en-US-EmmaMultilingualNeural", "en-US-AvaMultilingualNeural", "ja-JP-NanamiNeural",
        "ko-KR-SunHiNeural", "en-US-AriaNeural", "en-GB-SoniaNeural",
    )

    /** Language of the text a voice reads: a multilingual voice picked for the dub reads Russian. */
    fun textLanguage(voice: String) = if (voice == AUTO || voice in multilingual) "ru-RU" else voice.take(5)

    /** Voices to try for a phrase, the chosen one first, a voice of the same gender before the others. */
    fun chain(voice: String, lang: String): List<String> {
        val known = russianVoices.map { it.id }.filter { it !in multilingual }.toMutableList()
        for (l in StudyLanguages.all) known += l.voices.map { it.id }
        val unique = (known.filter { it.startsWith(lang) } + multilingual).filter { it != voice }.distinct()
        val wantsFemale = voice in female
        val sorted = unique.withIndex().sortedWith(
            compareBy<IndexedValue<String>> { if ((it.value in female) == wantsFemale) 0 else 1 }.thenBy { it.index },
        ).map { it.value }
        return listOf(voice) + sorted
    }

    /** «Авто»: the dub takes whichever voice is answering best right now, female ones first. */
    private val autoOrder = listOf(
        "ru-RU-SvetlanaNeural", "en-US-EmmaMultilingualNeural", "en-US-AvaMultilingualNeural",
        "ru-RU-DmitryNeural", "en-US-AndrewMultilingualNeural", "en-US-BrianMultilingualNeural",
    )

    fun title(voice: String): String {
        if (voice == AUTO) return "Авто"
        val all = russianVoices + StudyLanguages.all.flatMap { it.voices }
        return all.firstOrNull { it.id == voice }?.title?.substringBefore(",") ?: voice
    }

    // Voice health

    @Serializable
    private data class Health(var strikes: Int = 0, var restUntil: Double = 0.0, var pace: Double? = null, var lastProbe: Double = 0.0)

    private const val HEALTH_KEY = "voiceHealth"
    private val json = Json { ignoreUnknownKeys = true }
    private val health: MutableMap<String, Health> by lazy { loadHealth() }
    private val lock = Any()

    private fun now() = System.currentTimeMillis() / 1000.0

    private fun loadHealth(): MutableMap<String, Health> {
        val raw = Prefs.string(HEALTH_KEY) ?: return HashMap()
        val stored = runCatching { json.decodeFromString<Map<String, Health>>(raw).toMutableMap() }.getOrNull() ?: return HashMap()
        // Failures older than half an hour are forgiven: the service changes its mind often.
        val t = now()
        for ((_, h) in stored) if (h.strikes > 0 && h.restUntil < t - 1800) h.strikes = 0
        return stored
    }

    private fun saveHealth() {
        val snapshot = synchronized(lock) { health.mapValues { it.value.copy() } }
        Prefs.set(HEALTH_KEY, json.encodeToString(snapshot))
    }

    private fun isHealthy(voice: String) = synchronized(lock) { (health[voice]?.strikes ?: 0) == 0 }

    private fun strike(voice: String) {
        val seconds: Double
        synchronized(lock) {
            val h = health.getOrPut(voice) { Health() }
            // Both connections often see the same outage at once; that is one failure, not two.
            val t = now()
            if (h.strikes > 0 && h.restUntil - t > min(600.0, 60 * 2.0.pow(h.strikes - 1)) - 10) return
            h.strikes += 1
            seconds = min(600.0, 60 * 2.0.pow(h.strikes - 1))
            h.restUntil = t + seconds
        }
        saveHealth()
        VoiceLog.write("voice rest $voice ${seconds.toInt()}s")
    }

    /** A good answer: the voice is healthy again and its reading pace is remembered. */
    private fun record(voice: String, seconds: Double, chars: Int) {
        val wasSick: Boolean
        synchronized(lock) {
            val h = health.getOrPut(voice) { Health() }
            val pace = seconds / max(chars, 10) * 10
            h.pace = h.pace?.let { it * 0.7 + pace * 0.3 } ?: pace
            wasSick = h.strikes > 0
            h.strikes = 0
            h.restUntil = 0.0
        }
        if (wasSick) VoiceLog.write("voice back $voice")
        saveHealth()
    }

    /** Order to try voices: healthy ones first (in «Авто» the quickest leads), then rested, then resting ones. */
    private fun plan(voice: String, lang: String): List<String> {
        val chain = if (voice == AUTO) autoOrder else chain(voice, lang)
        val t = now()
        synchronized(lock) {
            var good = chain.filter { (health[it]?.strikes ?: 0) == 0 }
            if (voice == AUTO) {
                val rank = chain.withIndex().associate { it.value to it.index }
                fun score(v: String) = (health[v]?.pace ?: 2.5) + (rank[v] ?: 0) * 0.08
                good = good.sortedBy { score(it) }
            }
            val sick = chain.filter { (health[it]?.strikes ?: 0) > 0 }
            val rested = sick.filter { (health[it]?.restUntil ?: 0.0) <= t }
            val resting = sick.filter { (health[it]?.restUntil ?: 0.0) > t }
            return good + rested + resting
        }
    }

    private fun probeText(lang: String) = when (lang.take(2)) {
        "ja" -> "はい。"
        "ko" -> "네."
        "en" -> "Okay."
        else -> "Хорошо."
    }

    /** When a better voice of the plan is out of its rest, it gets a quiet check on an idle connection. */
    private suspend fun probeIfIdle(plan: List<String>, used: String, lang: String) {
        val lane: Int
        val candidate: String
        synchronized(lock) {
            if (busy != 0 || waiters.isNotEmpty()) return
            val t = now()
            candidate = plan.takeWhile { it != used }.firstOrNull { v ->
                val h = health[v] ?: return@firstOrNull false
                h.strikes > 0 && h.restUntil <= t && t - h.lastProbe > 45
            } ?: return
            health[candidate]?.lastProbe = t
            if (busy >= allowed() || freeLanes.isEmpty()) return
            lane = freeLanes.removeAt(freeLanes.size - 1)
            busy += 1
        }
        try {
            VoiceLog.write("voice probe $candidate")
            if (attempt(probeText(lang), candidate, lang, 0, 0, lane, Double.POSITIVE_INFINITY, null) is Attempt.Failure) strike(candidate)
        } finally {
            releaseLane(lane)
        }
    }

    // Connections

    private const val TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    private const val CHROMIUM = "143.0.3650.75"
    private val cache = object : LinkedHashMap<String, ByteArray>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > 120
    }
    private val inflight = HashMap<String, Deferred<ByteArray?>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Three persistent connections plus the backup slot. */
    private const val LANE_COUNT = 3
    private const val HEDGE_LANE = LANE_COUNT
    private var hedging = false
    private val sockets = arrayOfNulls<EdgeSocket>(LANE_COUNT + 1)
    private val lastUse = LongArray(LANE_COUNT + 1)
    private val freeLanes = ArrayList((0 until LANE_COUNT).toList())

    private class Waiter(val due: Double, val epoch: Int?, val deferred: CompletableDeferred<Int?>)
    private val waiters = ArrayList<Waiter>()
    private var epoch = 0
    private var playhead = Double.NEGATIVE_INFINITY
    private var busy = 0
    private var narrowUntil = 0L

    /** After a reset the dub works with two connections for a minute. */
    private fun allowed() = if (System.currentTimeMillis() < narrowUntil) 2 else LANE_COUNT

    /** Called by the dub on every new chunk: queued phrases of an older epoch or already behind are dropped. */
    fun dubPosition(epoch: Int, time: Double) {
        synchronized(lock) {
            this.epoch = max(this.epoch, epoch)
            playhead = time
            dropStale()
        }
    }

    private fun stale(due: Double, tag: Int?): Boolean {
        tag ?: return false
        return tag < epoch || due < playhead - 0.5
    }

    private fun dropStale() {
        val it = waiters.iterator()
        while (it.hasNext()) {
            val w = it.next()
            if (stale(w.due, w.epoch)) {
                w.deferred.complete(null)
                it.remove()
            }
        }
    }

    private suspend fun acquireLane(due: Double, tag: Int?): Int? {
        val waiter: Waiter
        synchronized(lock) {
            if (tag != null) epoch = max(epoch, tag)
            if (stale(due, tag)) return null
            if (busy < allowed() && freeLanes.isNotEmpty()) {
                busy += 1
                return freeLanes.removeAt(freeLanes.size - 1)
            }
            waiter = Waiter(due, tag, CompletableDeferred())
            waiters.add(waiter)
        }
        return waiter.deferred.await()
    }

    private fun releaseLane(lane: Int) {
        synchronized(lock) {
            busy -= 1
            freeLanes.add(lane)
            serveWaiters()
        }
    }

    /** Free connections go to the most urgent phrases still worth saying. */
    private fun serveWaiters() {
        dropStale()
        while (busy < allowed() && waiters.isNotEmpty() && freeLanes.isNotEmpty()) {
            val i = waiters.indices.minBy { waiters[it].due }
            val lane = freeLanes.removeAt(freeLanes.size - 1)
            busy += 1
            waiters.removeAt(i).deferred.complete(lane)
        }
    }

    /** Opens the free connections ahead of the first phrase, so it does not pay for the handshake. */
    suspend fun warmUp() {
        val lanes = synchronized(lock) { freeLanes.filter { sockets[it] == null } }
        lanes.map { lane -> scope.async { lane to connect() } }.awaitAll().forEach { (lane, socket) ->
            synchronized(lock) {
                if (sockets[lane] == null && socket != null) {
                    sockets[lane] = socket
                    lastUse[lane] = System.currentTimeMillis()
                } else {
                    socket?.close()
                }
            }
        }
    }

    /** The service closes a connection that sat idle for a while; past this a new one is cheaper. */
    private const val MAX_IDLE_MS = 8000L

    private suspend fun synthesizeLimited(text: String, voice: String, rate: Int, pitch: Int, due: Double, tag: Int?): ByteArray? {
        val lane = acquireLane(due, tag) ?: return null
        val lang = textLanguage(voice)
        val order = plan(voice, lang)
        var reason = "нет ответа"
        var result: ByteArray? = null
        var used: String? = null
        try {
            for (candidate in order) {
                if (synchronized(lock) { stale(due, tag) }) break
                val a = attempt(text, candidate, lang, rate, pitch, lane, due, tag)
                when (a) {
                    is Attempt.Success -> {
                        if (candidate != order.first()) VoiceLog.write("voice stand in $candidate for $voice")
                        result = a.data
                        used = candidate
                    }
                    is Attempt.Failure -> {
                        reason = a.reason
                        strike(candidate)
                    }
                    Attempt.Stale -> {}
                }
                if (result != null || a is Attempt.Stale) break
            }
        } finally {
            releaseLane(lane)
        }
        if (used != null) {
            VoiceHealth.usedVoice(title(used))
            probeIfIdle(order, used, lang)
        } else if (!synchronized(lock) { stale(due, tag) }) {
            VoiceHealth.failed(reason)
        }
        return result
    }

    /** An urgent dub phrase that has not arrived after a moment gets a second request on the spare slot. */
    private suspend fun hedged(text: String, voice: String, rate: Int, pitch: Int, due: Double, tag: Int?): ByteArray? {
        if (due < 0 || tag == null) return synthesizeLimited(text, voice, rate, pitch, due, tag)
        val result = CompletableDeferred<ByteArray?>()
        val remaining = AtomicInteger(2)
        fun offer(data: ByteArray?) {
            if (data != null) result.complete(data) else if (remaining.decrementAndGet() == 0) result.complete(null)
        }
        scope.launch { offer(synthesizeLimited(text, voice, rate, pitch, due, tag)) }
        scope.launch {
            delay(2500)
            if (result.isCompleted || !claimHedge(due, tag)) {
                offer(null)
                return@launch
            }
            val data = synthesizeHedge(text, voice, rate, pitch, due, tag)
            if (data != null) VoiceLog.write("tts backup won chars=${text.length}")
            offer(data)
        }
        return result.await()
    }

    /** Only a phrase due within a few seconds earns a backup, one at a time. */
    private fun claimHedge(due: Double, tag: Int?): Boolean = synchronized(lock) {
        if (hedging || stale(due, tag) || due - playhead >= 8) return false
        hedging = true
        true
    }

    private suspend fun synthesizeHedge(text: String, voice: String, rate: Int, pitch: Int, due: Double, tag: Int?): ByteArray? {
        try {
            val lang = textLanguage(voice)
            for (candidate in plan(voice, lang).take(2)) {
                if (synchronized(lock) { stale(due, tag) }) return null
                when (val a = attempt(text, candidate, lang, rate, pitch, HEDGE_LANE, due, tag)) {
                    is Attempt.Success -> return a.data
                    is Attempt.Failure -> strike(candidate)
                    Attempt.Stale -> return null
                }
            }
            return null
        } finally {
            synchronized(lock) { hedging = false }
        }
    }

    private sealed interface Attempt {
        class Success(val data: ByteArray) : Attempt
        class Failure(val reason: String) : Attempt
        data object Stale : Attempt
    }

    /** One voice on one lane: a kept connection that was reset gets one fresh retry. */
    private suspend fun attempt(text: String, voice: String, lang: String, rate: Int, pitch: Int, lane: Int, due: Double, tag: Int?): Attempt {
        val started = System.currentTimeMillis()
        var reason = "нет ответа"
        var fresh = 0
        while (fresh < 1) {
            if (synchronized(lock) { stale(due, tag) }) return Attempt.Stale
            val reused = sockets[lane] != null && System.currentTimeMillis() - lastUse[lane] <= MAX_IDLE_MS
            if (!reused) {
                sockets[lane]?.close()
                sockets[lane] = connect()
                fresh += 1
            }
            val socket = sockets[lane]
            if (socket == null) {
                reason = "не открылось соединение"
                continue
            }
            try {
                val data = request(text, voice, lang, rate, pitch, socket)
                lastUse[lane] = System.currentTimeMillis()
                val seconds = (System.currentTimeMillis() - started) / 1000.0
                VoiceLog.write("tts ok lane=$lane ${"%.1f".format(seconds)}s chars=${text.length} fresh=$fresh voice=$voice")
                record(voice, seconds, text.length)
                VoiceHealth.synthesized(seconds)
                return Attempt.Success(data)
            } catch (e: Exception) {
                reason = e.message ?: e.javaClass.simpleName
                if (e is java.net.SocketException || reason.contains("reset", ignoreCase = true)) {
                    narrowUntil = System.currentTimeMillis() + 60_000
                }
                socket.close()
                sockets[lane] = null
                VoiceLog.write("tts fail lane=$lane reused=$reused voice=$voice $reason")
            }
        }
        return Attempt.Failure(reason)
    }

    /**
     * Speech for the text. `due` orders the queue (sooner first) and `epoch` lets the dub drop phrases that
     * stopped mattering after a seek; word pronunciations pass neither and are served first.
     */
    suspend fun audio(text: String, voice: String, rate: Int, pitch: Int, due: Double = -1.0, epoch: Int? = null): ByteArray? {
        val key = "$voice|$rate|$pitch|$text"
        val task: Deferred<ByteArray?>
        synchronized(lock) {
            cache[key]?.let { return it }
            task = inflight[key] ?: scope.async { hedged(text, voice, rate, pitch, due, epoch) }.also { inflight[key] = it }
        }
        val data = try {
            task.await()
        } finally {
            synchronized(lock) { if (inflight[key] === task && task.isCompleted) inflight.remove(key) }
        }
        if (data != null) synchronized(lock) { cache[key] = data }
        return data
    }

    // Protocol

    private val timestampFormat = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    private fun timestamp() = synchronized(timestampFormat) { timestampFormat.format(Date()) }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("'", "&apos;").replace("\"", "&quot;")

    private sealed interface Frame {
        class Text(val text: String) : Frame
        class Binary(val bytes: ByteString) : Frame
    }

    /** One websocket to the service; incoming frames are queued for the phrase that is being read. */
    private class EdgeSocket(val opened: CompletableDeferred<Boolean>) {
        lateinit var ws: WebSocket
        val frames = Channel<Frame>(Channel.UNLIMITED)

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                opened.complete(true)
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                frames.trySend(Frame.Text(text))
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                frames.trySend(Frame.Binary(bytes))
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                opened.complete(false)
                frames.close(t)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                frames.close(java.io.IOException("closed $code $reason"))
            }
        }

        fun close() {
            runCatching { ws.cancel() }
            frames.close()
        }
    }

    /** Opens a connection and sends the audio format once; phrases then go over it one after another. */
    private suspend fun connect(): EdgeSocket? {
        val connection = UUID.randomUUID().toString().replace("-", "").lowercase()
        val gec = EdgeToken.make(System.currentTimeMillis() / 1000, TOKEN)
        val url = "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1" +
            "?TrustedClientToken=$TOKEN&Sec-MS-GEC=$gec&Sec-MS-GEC-Version=2-$CHROMIUM&ConnectionId=$connection"
        val major = CHROMIUM.substringBefore(".")
        val muid = (0 until 16).joinToString("") { "%02X".format(Random.nextInt(256)) }
        val request = Request.Builder()
            .url(url)
            .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Safari/537.36 Edg/$major.0.0.0")
            .header("Pragma", "no-cache")
            .header("Cookie", "muid=$muid;")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Cache-Control", "no-cache")
            .build()
        val socket = EdgeSocket(CompletableDeferred())
        socket.ws = Http.client.newWebSocket(request, socket.listener)
        val ok = withTimeoutOrNull(12_000) { socket.opened.await() } ?: false
        if (!ok) {
            socket.close()
            return null
        }
        val config = "X-Timestamp:${timestamp()}\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n" +
            "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}\r\n"
        if (!socket.ws.send(config)) {
            socket.close()
            return null
        }
        return socket
    }

    /** One phrase over an open connection, read until the service says the turn ended. */
    private suspend fun request(text: String, voice: String, lang: String, rate: Int, pitch: Int, socket: EdgeSocket): ByteArray {
        val id = UUID.randomUUID().toString().replace("-", "").lowercase()
        val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='$lang'><voice name='$voice'>" +
            "<prosody pitch='${if (pitch >= 0) "+" else ""}${pitch}Hz' rate='${if (rate >= 0) "+" else ""}$rate%' volume='+0%'>${escape(text)}</prosody></voice></speak>"
        val message = "X-RequestId:$id\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:${timestamp()}Z\r\nPath:ssml\r\n\r\n$ssml"
        // Frames left from an earlier phrase that timed out belong to nobody.
        while (socket.frames.tryReceive().isSuccess) Unit
        if (!socket.ws.send(message)) throw java.io.IOException("send failed")
        val audio = ByteArrayOutputStream()
        var first = true
        while (true) {
            // A stalled voice sends turn.start and then nothing: audio has to start within a few seconds.
            val wait = if (first) 5000L else if (audio.size() == 0) 4000L else 7000L
            val frame = withTimeout(wait) { socket.frames.receive() }
            first = false
            when (frame) {
                is Frame.Text -> if (frame.text.contains("Path:turn.end")) {
                    if (audio.size() == 0) throw java.io.IOException("пустой ответ")
                    return audio.toByteArray()
                }
                is Frame.Binary -> {
                    val d = frame.bytes
                    if (d.size <= 2) continue
                    val headerLength = ((d[0].toInt() and 0xFF) shl 8) or (d[1].toInt() and 0xFF)
                    if (d.size < 2 + headerLength) continue
                    val header = d.substring(2, 2 + headerLength).utf8()
                    if (header.contains("Path:audio")) audio.write(d.substring(2 + headerLength).toByteArray())
                }
            }
        }
    }
}
