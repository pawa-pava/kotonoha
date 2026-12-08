package com.pawapava.kotonoha.study

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.pawapava.kotonoha.core.Http
import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.study.lang.StudyLanguages
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

object Scripts {
    /** Letters of a study language script (kana, kanji, Hangul) left in a text. */
    fun isForeignScript(u: Int): Boolean = when (u) {
        in 0x3040..0x30FF, in 0x3400..0x4DBF, in 0x4E00..0x9FFF, in 0xAC00..0xD7A3, in 0x1100..0x11FF, in 0x3130..0x318F -> true
        else -> false
    }

    /** True when the text reads as Russian: more Cyrillic than Latin and nothing of the original script left. */
    fun isRussian(s: String): Boolean {
        var cyr = 0
        var lat = 0
        var jp = 0
        var i = 0
        while (i < s.length) {
            val u = s.codePointAt(i)
            i += Character.charCount(u)
            if (isForeignScript(u)) {
                jp += 1
                continue
            }
            when (u) {
                in 0x0400..0x04FF -> cyr += 1
                in 0x41..0x5A, in 0x61..0x7A -> lat += 1
            }
        }
        if (jp > 0) return false
        if (cyr == 0) return lat == 0
        return lat <= cyr / 2
    }

    fun hasForeign(s: String) = s.codePoints().anyMatch { isForeignScript(it) }
}

enum class TranslationEngine(val id: String, val title: String) {
    GOOGLE("google", "Google, онлайн"),
    DEVICE("device", "ML Kit, на устройстве");

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id } ?: GOOGLE
    }
}

/**
 * Translation of the study language into Russian through free sources only: the public Google Translate web
 * endpoint and Google's on-device ML Kit models (the Android counterpart of Apple Translation), with an
 * in-memory cache. The source language is taken from the script of the text unless the caller names it.
 */
object Translator {
    private val cache = ConcurrentHashMap<String, String>()
    private val inflight = ConcurrentHashMap<String, CompletableDeferred<String?>>()

    val engine: TranslationEngine get() = TranslationEngine.of(Prefs.string(StudyPrefs.engineKey))

    fun cached(text: String): String? = cache[key(text)]

    suspend fun translate(text: String, from: String? = null): String? {
        val k = key(text)
        if (k.isEmpty()) return null
        cache[k]?.let { return it }
        val mine = CompletableDeferred<String?>()
        val running = inflight.putIfAbsent(k, mine)
        if (running != null) return running.await()
        return try {
            val result = translateBatch(listOf(k), from).firstOrNull()
            mine.complete(result)
            result
        } catch (e: Throwable) {
            mine.complete(null)
            throw e
        } finally {
            inflight.remove(k)
        }
    }

    /** English to Russian, used to repair answers that came back in English and for dictionary glosses. */
    suspend fun translateFromEnglish(texts: List<String>): List<String?> {
        val keys = texts.map(::key)
        val missing = keys.filter { it.isNotEmpty() && cache["en|$it"] == null }.distinct()
        if (missing.isNotEmpty()) {
            for ((k, v) in google(missing, "en")) if (Scripts.isRussian(v)) cache["en|$k"] = v
        }
        return keys.map { cache["en|$it"] }
    }

    suspend fun translateBatch(texts: List<String>, from: String? = null): List<String?> {
        val keys = texts.map(::key)
        val result = keys.map { cache[it] }.toMutableList()
        val missing = keys.filterIndexed { i, k -> result[i] == null && k.isNotEmpty() }.distinct()
        if (missing.isEmpty()) return result
        val source = from ?: missing.firstNotNullOfOrNull { StudyLanguages.detect(it)?.id } ?: StudyLanguages.selected.id
        val translated = HashMap<String, String>()
        val rejected = HashMap<String, String>()
        for (k in missing) Interjections.russian(k, source)?.let { translated[k] = it }
        val order = if (engine == TranslationEngine.GOOGLE) listOf(TranslationEngine.GOOGLE, TranslationEngine.DEVICE)
        else listOf(TranslationEngine.DEVICE, TranslationEngine.GOOGLE)
        var left = missing.filter { translated[it] == null }
        for (e in order) {
            if (left.isEmpty()) break
            val got = when (e) {
                TranslationEngine.GOOGLE -> google(left, source)
                TranslationEngine.DEVICE -> device(left, source)
            }
            for ((k, v) in got) {
                if (Scripts.isRussian(v)) translated[k] = v else if (rejected[k] == null) rejected[k] = v
            }
            left = left.filter { translated[it] == null }
        }
        // Answers that came back in English get one more pass English to Russian; leftovers with
        // the original script in them try Google with automatic source detection.
        if (left.isNotEmpty()) {
            val english = left.filter { k -> rejected[k]?.let { !Scripts.hasForeign(it) } ?: false }
            if (english.isNotEmpty()) {
                val fixed = translateFromEnglish(english.mapNotNull { rejected[it] })
                for ((k, v) in english.zip(fixed)) if (v != null) translated[k] = v
            }
            left = left.filter { translated[it] == null }
            if (left.isNotEmpty()) {
                for ((k, v) in google(left, "auto")) if (Scripts.isRussian(v)) translated[k] = v
            }
        }
        if (cache.size > 20000) cache.clear()
        cache.putAll(translated)
        for ((i, k) in keys.withIndex()) if (result[i] == null) result[i] = translated[k]
        return result
    }

    private fun key(text: String) = text.trim()

    // Google

    private suspend fun google(texts: List<String>, source: String): Map<String, String> {
        val out = HashMap<String, String>()
        val chunk = ArrayList<String>()
        var size = 0
        suspend fun flush() {
            if (chunk.isEmpty()) return
            for ((k, v) in googleChunk(chunk.toList(), source)) out.putIfAbsent(k, v)
            chunk.clear()
            size = 0
        }
        for (t in texts) {
            if (size + t.length > 3500 || chunk.size >= 40) flush()
            chunk.add(t)
            size += t.length
        }
        flush()
        return out
    }

    private suspend fun googleChunk(texts: List<String>, source: String): Map<String, String> = withContext(Dispatchers.IO) {
        try {
            val body = FormBody.Builder(Charsets.UTF_8)
            for (t in texts) body.add("q", t)
            val request = Request.Builder()
                .url("https://translate.googleapis.com/translate_a/t?client=gtx&sl=${URLEncoder.encode(source, "UTF-8")}&tl=ru&format=text")
                .post(body.build())
                .build()
            Http.client.newCall(request).execute().use { response ->
                if (response.code != 200) return@withContext emptyMap()
                val raw = response.body.string().trim()
                val values = ArrayList<String>()
                if (raw.startsWith("[")) {
                    val arr = JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        when (val item = arr.get(i)) {
                            is String -> values.add(item)
                            is JSONArray -> (item.opt(0) as? String)?.let(values::add)
                        }
                    }
                } else if (raw.startsWith("\"")) {
                    values.add(JSONArray("[$raw]").getString(0))
                }
                if (values.size != texts.size) return@withContext emptyMap()
                texts.zip(values).filter { it.second.isNotEmpty() }.toMap()
            }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    // On device

    private fun mlLanguage(id: String): String? = when (id) {
        "ja" -> TranslateLanguage.JAPANESE
        "ko" -> TranslateLanguage.KOREAN
        "en" -> TranslateLanguage.ENGLISH
        else -> null
    }

    private val deviceClients = ConcurrentHashMap<String, com.google.mlkit.nl.translate.Translator>()

    private fun deviceClient(source: String): com.google.mlkit.nl.translate.Translator? {
        val lang = mlLanguage(source) ?: return null
        return deviceClients.getOrPut(source) {
            Translation.getClient(
                TranslatorOptions.Builder().setSourceLanguage(lang).setTargetLanguage(TranslateLanguage.RUSSIAN).build(),
            )
        }
    }

    /** Whether both on-device models for the language pair are downloaded. */
    suspend fun deviceModelsInstalled(source: String): Boolean {
        val lang = mlLanguage(source) ?: return false
        val manager = RemoteModelManager.getInstance()
        val models = listOf(TranslateRemoteModel.Builder(lang).build(), TranslateRemoteModel.Builder(TranslateLanguage.RUSSIAN).build())
        for (m in models) {
            val ok = suspendCancellableCoroutine { c ->
                manager.isModelDownloaded(m).addOnSuccessListener { c.resume(it) }.addOnFailureListener { c.resume(false) }
            }
            if (!ok) return false
        }
        return true
    }

    /** Downloads the on-device models for the pair, about 30 MB each. */
    suspend fun downloadDeviceModels(source: String): Boolean {
        val client = deviceClient(source) ?: return false
        return suspendCancellableCoroutine { c ->
            client.downloadModelIfNeeded(DownloadConditions.Builder().build())
                .addOnSuccessListener { c.resume(true) }
                .addOnFailureListener { c.resume(false) }
        }
    }

    private suspend fun device(texts: List<String>, source: String): Map<String, String> {
        if (source == "auto" || !deviceModelsInstalled(source)) return emptyMap()
        val client = deviceClient(source) ?: return emptyMap()
        val out = HashMap<String, String>()
        for (t in texts) {
            val r = suspendCancellableCoroutine<String?> { c ->
                client.translate(t).addOnSuccessListener { c.resume(it) }.addOnFailureListener { c.resume(null) }
            }
            if (!r.isNullOrEmpty()) out[t] = r
        }
        return out
    }
}

/**
 * Lines that are only a sound of surprise, agreement or hesitation. A translator sees え alone as 絵 «картина»
 * and はい without context as anything, so these are answered locally with the Russian a person would say.
 */
object Interjections {
    private val japanese = mapOf(
        "え" to "Э?", "えっ" to "Что", "えー" to "Эээ", "ええ" to "Да", "えへ" to "Хе", "えと" to "Эм", "えっと" to "Эм", "ええと" to "Эм",
        "あ" to "А", "あっ" to "Ой", "ああ" to "Ах", "あー" to "Ааа", "あれ" to "А", "あら" to "Ой", "あのう" to "Эм", "あの" to "Эм",
        "お" to "О", "おお" to "Ого", "おー" to "Ооо", "おや" to "Ой", "おっ" to "О",
        "う" to "У", "うん" to "Ага", "ううん" to "Не", "うーん" to "Хмм", "うわ" to "Ух", "うわっ" to "Ух ты", "うわー" to "Ух ты",
        "は" to "А", "はい" to "Да", "はあ" to "Ха", "はっ" to "Ха", "はは" to "Ха-ха", "ははは" to "Ха-ха-ха",
        "へ" to "Хе", "へえ" to "Ого", "へー" to "Ого", "ほう" to "Хм", "ほら" to "Вот", "ほー" to "Ого",
        "ん" to "М", "んー" to "Ммм", "んっ" to "М", "ね" to "Да", "ねえ" to "Слушай", "な" to "Ну", "なに" to "Что", "何" to "Что",
        "まあ" to "Ну", "よし" to "Отлично", "よっしゃ" to "Есть", "やった" to "Ура", "わあ" to "Вау", "わー" to "Вау", "わ" to "Ой",
        "ふーん" to "Хм", "ふふ" to "Хе-хе", "ふふふ" to "Хе-хе-хе", "ひっ" to "Ай", "きゃー" to "Аааа", "いや" to "Нет", "いいえ" to "Нет",
        "そう" to "Да", "そうか" to "Вот как", "そっか" to "Вот как", "なるほど" to "Понятно", "マジ" to "Серьёзно", "まじ" to "Серьёзно",
        "すごい" to "Круто", "やばい" to "Жесть", "ちょっと" to "Погоди", "おい" to "Эй", "こら" to "Эй", "さあ" to "Ну",
    )
    private val korean = mapOf(
        "네" to "Да", "예" to "Да", "응" to "Ага", "어" to "А", "아" to "А", "아니" to "Нет", "아니요" to "Нет", "와" to "Вау", "우와" to "Ух ты",
        "헐" to "Ничего себе", "대박" to "Круто", "음" to "Хм", "흠" to "Хм", "에" to "Э", "엥" to "А", "오" to "О", "오오" to "Ого",
        "야" to "Эй", "자" to "Так", "글쎄" to "Ну", "그래" to "Ладно", "진짜" to "Правда", "정말" to "Правда", "하하" to "Ха-ха",
        "ㅋㅋ" to "Ха-ха", "ㅋㅋㅋ" to "Ха-ха-ха", "아이고" to "Ой-ой", "어머" to "Ой", "앗" to "Ой", "엇" to "Ой",
    )
    private val english = mapOf(
        "oh" to "О", "ooh" to "Ооо", "ah" to "А", "aah" to "Ааа", "eh" to "Э", "huh" to "А", "hm" to "Хм", "hmm" to "Хмм", "um" to "Эм",
        "uh" to "Э", "umm" to "Эмм", "uhh" to "Эээ", "wow" to "Вау", "whoa" to "Ого", "yeah" to "Ага", "yep" to "Ага", "yup" to "Ага",
        "nope" to "Не", "okay" to "Ладно", "ok" to "Ладно", "hey" to "Эй", "oops" to "Упс", "ouch" to "Ай", "ugh" to "Фу", "yay" to "Ура",
        "haha" to "Ха-ха", "hahaha" to "Ха-ха-ха", "aha" to "Ага", "mhm" to "Угу", "uh-huh" to "Угу", "right" to "Точно",
    )
    private const val MARKS = "?？!！.。…、,~〜"

    /** Russian for a line that is just an interjection, with the line's own ? or ! kept. */
    fun russian(text: String, lang: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 12) return null
        var core = trimmed.trim { it in MARKS || it.isWhitespace() }
        if (lang == "en") core = core.lowercase()
        if (core.isEmpty()) return null
        val table = when (lang) {
            "ko" -> korean
            "en" -> english
            else -> japanese
        }
        // A long vowel mark or doubled letters still mean the same sound: えーー is えー.
        val squeezed = StringBuilder().also { sb -> for (ch in core) if (sb.lastOrNull() != ch) sb.append(ch) }.toString()
        val base = table[core] ?: table[squeezed] ?: return null
        val question = '?' in trimmed || '？' in trimmed
        val exclaim = '!' in trimmed || '！' in trimmed
        if (base.endsWith("?")) return if (exclaim) base.dropLast(1) + "!" else base
        return base + if (question) "?" else if (exclaim) "!" else ""
    }
}
