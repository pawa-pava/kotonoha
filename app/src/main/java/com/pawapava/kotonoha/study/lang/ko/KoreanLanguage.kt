package com.pawapava.kotonoha.study.lang.ko

import com.pawapava.kotonoha.study.lang.AnalyzedLine
import com.pawapava.kotonoha.study.lang.BoundedCache
import com.pawapava.kotonoha.study.lang.DictEntry
import com.pawapava.kotonoha.study.lang.KanjiInfo
import com.pawapava.kotonoha.study.lang.LookupResult
import com.pawapava.kotonoha.study.lang.RubyPart
import com.pawapava.kotonoha.study.lang.StudyLanguage
import com.pawapava.kotonoha.study.lang.WordGroup
import com.pawapava.kotonoha.study.lang.ja.JDict
import com.pawapava.kotonoha.study.tts.VoiceInfo

/** Splits Korean text into words by spaces, romanizes each by sound and puts hanja over Sino-Korean stems. */
object KoreanAnalyzer {
    private val cache = BoundedCache<String, AnalyzedLine>(4000)

    fun cached(text: String) = cache.get(text)

    fun analyze(text: String): AnalyzedLine {
        cache.get(text)?.let { return it }
        val groups = ArrayList<WordGroup>()
        for (token in text.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            val isWord = Hangul.hasHangul(token)
            groups.add(
                WordGroup(
                    id = groups.size, surface = token, reading = "",
                    romaji = if (isWord) Hangul.romanize(token) else token,
                    parts = if (isWord) rubyParts(token) else listOf(RubyPart(token, null)),
                    isWord = isWord,
                ),
            )
        }
        val line = AnalyzedLine(text, groups, "ko")
        cache.put(text, line)
        return line
    }

    /** Hanja of the dictionary word over the Hangul it stands for: 學校 over 학교 in 학교에서. */
    private fun rubyParts(token: String): List<RubyPart> {
        val plain = listOf(RubyPart(token, null))
        val core = token.takeWhile(Hangul::isHangul)
        if (core.isEmpty()) return plain
        val entry = KDict.lookup(core, 1).firstOrNull()?.entry ?: return plain
        val hanja = KoreanLanguage.hanja(entry)
        if (hanja.isEmpty() || hanja.length > core.length || !entry.headword.startsWith(core.take(hanja.length))) return plain
        val head = token.take(hanja.length)
        val tail = token.drop(hanja.length)
        return if (tail.isEmpty()) listOf(RubyPart(head, hanja)) else listOf(RubyPart(head, hanja), RubyPart(tail, null))
    }
}

object KoreanLanguage : StudyLanguage {
    override val id = "ko"
    override val title = "Корейский"
    override val genitive = "корейского"
    override val flag = "🇰🇷"
    override val region = "KR"
    override val speechLocale = "ko-KR"
    override val voices = listOf(
        VoiceInfo("ko-KR-SunHiNeural", "Сонхи", "ko-KR"),
        VoiceInfo("ko-KR-InJoonNeural", "Инджун", "ko-KR"),
    )
    override val defaultVoice = "ko-KR-SunHiNeural"
    override val rubyTitle = "Ханча над словами"
    override val rubyChip = "漢"
    override val romanTitle = "Романизация под словами"
    override val charactersTitle = "Ханча"
    override val sample = "한국어를 공부하고 있어요"
    override val sampleTranslation = "Я изучаю корейский"

    /** Words too common or too grammatical to deserve a meaning under them. */
    private val noGloss = setOf("것", "거", "수", "네", "예", "응", "음", "아", "어", "야", "그", "이", "저", "좀")

    private val posNames = mapOf(
        "명사" to "сущ.", "대명사" to "мест.", "수사" to "числ.", "동사" to "гл.", "형용사" to "прил.", "부사" to "нареч.",
        "관형사" to "определит.", "감탄사" to "межд.", "조사" to "частица", "의존 명사" to "служ. сущ.", "보조 동사" to "вспом. гл.",
        "보조 형용사" to "вспом. прил.", "어미" to "окончание", "접사" to "аффикс",
    )

    private val levelNames = mapOf(1 to "начальный", 2 to "средний", 3 to "продвинутый")

    override fun detects(text: String) = Hangul.hasHangul(text)
    override fun analyze(text: String) = KoreanAnalyzer.analyze(text)
    override fun cachedAnalysis(text: String) = KoreanAnalyzer.cached(text)
    override fun lookup(text: String, limit: Int): List<LookupResult> = KDict.lookup(text, limit)

    override fun wantsGloss(word: String): Boolean {
        val core = word.filter(Hangul::isHangul)
        if (core.isEmpty() || core in noGloss) return false
        return !KoreanMorph.isParticleChain(core)
    }

    /** The hanja a Sino-Korean word is written with, from the start of its origin field. */
    fun hanja(entry: DictEntry): String {
        val sb = StringBuilder()
        var i = 0
        val o = entry.origin
        while (i < o.length) {
            val cp = o.codePointAt(i)
            if (!Hangul.isHanja(cp)) break
            sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    override fun readingAbove(headword: String, entry: DictEntry?, hint: String?): String? {
        entry ?: return null
        return hanja(entry).ifEmpty { null }
    }

    override fun roman(headword: String, entry: DictEntry?, hint: String?) = Hangul.romanize(headword)

    override fun characters(headword: String, entry: DictEntry?): List<KanjiInfo> {
        entry ?: return emptyList()
        val h = hanja(entry)
        return if (h.isEmpty()) emptyList() else JDict.kanji(h)
    }

    override fun entrySubtitle(entry: DictEntry): String? {
        val parts = ArrayList<String>()
        posNames[entry.firstPos]?.let(parts::add)
        val pron = entry.pronunciation.replace("ː", "")
        if (pron.isNotEmpty() && pron != entry.headword) parts.add("[$pron]")
        if (entry.origin.isNotEmpty() && entry.origin != entry.headword) parts.add(entry.origin)
        levelNames[entry.level]?.let(parts::add)
        return if (parts.isEmpty()) null else parts.joinToString("  ")
    }
}
