package com.pawapava.kotonoha.core.youtube

import com.pawapava.kotonoha.core.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

/** One caption line. */
data class Cue(val id: Int, val start: Double, val end: Double, val text: String)

data class CaptionTrackInfo(val lang: String, val kind: String, val name: String, val url: String)

/**
 * Caption tracks through the YouTube iOS app client, whose caption URLs work without browser tokens
 * (the JPInnerTube part of the iOS app).
 */
object Captions {
    private const val IOS_UA = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"

    private fun playerRequest(videoId: String, hl: String, gl: String, checks: Boolean): Request {
        val client = JSONObject()
            .put("clientName", "IOS").put("clientVersion", "20.10.4").put("deviceMake", "Apple").put("deviceModel", "iPhone16,2")
            .put("osName", "iPhone").put("osVersion", "18.3.2.22D82").put("hl", hl).put("gl", gl)
        val body = JSONObject().put("videoId", videoId).put("context", JSONObject().put("client", client))
        if (checks) body.put("contentCheckOk", true).put("racyCheckOk", true)
        return Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", IOS_UA)
            .header("X-Youtube-Client-Name", "5")
            .header("X-Youtube-Client-Version", "20.10.4")
            .build()
    }

    private fun text(v: Any?): String? {
        val d = v as? JSONObject ?: return v as? String
        d.optString("simpleText").takeIf { it.isNotEmpty() }?.let { return it }
        val runs = d.optJSONArray("runs") ?: return null
        return (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() }
    }

    suspend fun tracks(videoId: String, hl: String, gl: String): List<CaptionTrackInfo> = withContext(Dispatchers.IO) {
        Http.client.newCall(playerRequest(videoId, hl, gl, true)).execute().use { response ->
            val json = JSONObject(response.body.string())
            val tracks = json.optJSONObject("captions")?.optJSONObject("playerCaptionsTracklistRenderer")?.optJSONArray("captionTracks")
                ?: return@withContext emptyList()
            (0 until tracks.length()).mapNotNull { i ->
                val t = tracks.optJSONObject(i) ?: return@mapNotNull null
                val url = t.optString("baseUrl").ifEmpty { return@mapNotNull null }
                val lang = t.optString("languageCode").ifEmpty { return@mapNotNull null }
                CaptionTrackInfo(lang, t.optString("kind"), text(t.opt("name")).orEmpty(), url)
            }
        }
    }

    data class Details(val title: String, val views: String?)

    private val detailsCache = HashMap<String, Details>()

    /** Title and view count of a video through the same iOS client call, for screens whose own parser missed them. */
    suspend fun details(videoId: String, hl: String, gl: String): Details? = withContext(Dispatchers.IO) {
        synchronized(detailsCache) { detailsCache[videoId] }?.let { return@withContext it }
        runCatching {
            Http.client.newCall(playerRequest(videoId, hl, gl, false)).execute().use { response ->
                val details = JSONObject(response.body.string()).optJSONObject("videoDetails") ?: return@use null
                val title = details.optString("title").ifEmpty { return@use null }
                val views = details.optString("viewCount").toLongOrNull()?.let {
                    NumberFormat.getIntegerInstance(Locale.forLanguageTag("ru-RU")).format(it) + " просмотров"
                }
                Details(title, views).also { d -> synchronized(detailsCache) { detailsCache[videoId] = d } }
            }
        }.getOrNull()
    }

    suspend fun cues(track: CaptionTrackInfo, translateTo: String? = null): List<Cue> = withContext(Dispatchers.IO) {
        val parsed = track.url.toHttpUrlOrNull() ?: return@withContext emptyList()
        val url = parsed.newBuilder().removeAllQueryParameters("fmt").removeAllQueryParameters("tlang")
            .addQueryParameter("fmt", "json3")
            .apply { if (translateTo != null) addQueryParameter("tlang", translateTo) }
            .build()
        Http.client.newCall(Request.Builder().url(url).header("User-Agent", IOS_UA).build()).execute().use { response ->
            val raw = response.body.string()
            val json = runCatching { JSONObject(raw) }.getOrNull() ?: return@withContext emptyList()
            val events = json.optJSONArray("events") ?: return@withContext emptyList()
            val cues = ArrayList<Cue>()
            for (i in 0 until events.length()) {
                val ev = events.optJSONObject(i) ?: continue
                val segs = ev.optJSONArray("segs") ?: continue
                val text = (0 until segs.length()).joinToString("") { segs.optJSONObject(it)?.optString("utf8").orEmpty() }
                    .replace("\n", " ").trim()
                if (text.isEmpty()) continue
                val start = ev.optDouble("tStartMs", 0.0)
                val dur = ev.optDouble("dDurationMs", 0.0)
                cues.add(Cue(cues.size, start / 1000, maxOf(start + dur, start + 300) / 1000, text))
            }
            cues
        }
    }
}
