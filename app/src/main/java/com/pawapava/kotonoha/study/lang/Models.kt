package com.pawapava.kotonoha.study.lang

import kotlinx.serialization.Serializable

@Serializable
data class RubyPart(val text: String, val ruby: String? = null)

data class WordGroup(
    val id: Int,
    val surface: String,
    val reading: String,
    val romaji: String,
    val parts: List<RubyPart>,
    /** Contains letters of the language, so it can be looked up in the dictionary. */
    val isWord: Boolean,
) {
    val isSpace: Boolean get() = surface.all { it.isWhitespace() }
}

data class AnalyzedLine(
    val text: String,
    val groups: List<WordGroup>,
    /** Study language the line was analyzed as; decides the dictionary and glosses for its words. */
    val lang: String = "ja",
) {
    val romaji: String get() = groups.map { it.romaji }.filter { it.isNotEmpty() }.joinToString(" ")
    val reading: String get() = groups.joinToString("") { it.reading }
}

data class Sense(
    val tags: List<String>,
    val glosses: String,
    /** A longer explanation, where the dictionary has one (the Korean one does). */
    val note: String = "",
)

data class DictEntry(
    val id: Int,
    val common: Boolean,
    val kanji: List<String>,
    val kana: List<String>,
    val pos: Set<String>,
    val ru: List<Sense>,
    val en: List<Sense>,
    /** Korean dictionary extras: source characters, pronunciation in Hangul, level and Japanese equivalents. */
    val origin: String = "",
    val pronunciation: String = "",
    val level: Int = 0,
    val ja: List<String> = emptyList(),
    val homonym: Int = 0,
) {
    val headword: String get() = kanji.firstOrNull() ?: kana.firstOrNull() ?: ""
    val reading: String get() = kana.firstOrNull() ?: ""
    val firstPos: String get() = pos.firstOrNull() ?: ""

    val shortMeaning: String
        get() {
            ru.firstOrNull { it.glosses.isNotEmpty() }?.let { return it.glosses }
            en.firstOrNull { it.glosses.isNotEmpty() }?.let { return it.glosses }
            return ru.firstOrNull()?.note ?: ""
        }
}

data class LookupResult(
    val entry: DictEntry,
    val matched: String,
    val form: String,
    val reasons: List<String>,
) {
    val id: Int get() = entry.id
}

data class KanjiInfo(
    val ch: String,
    val onyomi: String,
    val kunyomi: String,
    val meaning: String,
    val grade: Int?,
    val jlpt: Int?,
    val strokes: Int?,
)

/** Small LRU-free cache guarded by its own lock: cleared when it grows past [limit], like the iOS caches. */
class BoundedCache<K, V>(private val limit: Int) {
    private val map = HashMap<K, V>()

    @Synchronized
    fun get(key: K): V? = map[key]

    @Synchronized
    fun containsKey(key: K) = map.containsKey(key)

    @Synchronized
    fun put(key: K, value: V) {
        if (map.size > limit) map.clear()
        map[key] = value
    }
}
