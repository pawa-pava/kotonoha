package com.pawapava.kotonoha.study.lang.en

import com.pawapava.kotonoha.study.Scripts
import com.pawapava.kotonoha.study.lang.AnalyzedLine
import com.pawapava.kotonoha.study.lang.BoundedCache
import com.pawapava.kotonoha.study.lang.DictEntry
import com.pawapava.kotonoha.study.lang.KanjiInfo
import com.pawapava.kotonoha.study.lang.LookupResult
import com.pawapava.kotonoha.study.lang.RubyPart
import com.pawapava.kotonoha.study.lang.StudyLanguage
import com.pawapava.kotonoha.study.lang.WordGroup
import com.pawapava.kotonoha.study.tts.VoiceInfo

/**
 * Splits English text into words, joins phrasal verbs and set phrases the dictionary knows (gave up, a lot of),
 * puts the IPA over each word and a Russian letter reading under it.
 */
object EnglishAnalyzer {
    private val cache = BoundedCache<String, AnalyzedLine>(4000)

    fun cached(text: String) = cache.get(text)

    fun analyze(text: String): AnalyzedLine {
        cache.get(text)?.let { return it }
        val tokens = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val groups = ArrayList<WordGroup>()
        var i = 0
        while (i < tokens.size) {
            val n = phraseLength(tokens, i)
            if (n != null) {
                val slice = tokens.subList(i, i + n)
                val parts = ArrayList<RubyPart>()
                for ((k, t) in slice.withIndex()) {
                    if (k > 0) parts.add(RubyPart(" ", null))
                    parts += rubyParts(t)
                }
                val ipas = slice.mapNotNull { EDict.ipa(EDict.normalize(it)) }
                groups.add(
                    WordGroup(
                        groups.size, slice.joinToString(" "), ipas.joinToString(" "),
                        ipas.joinToString(" ") { EnglishReading.cyrillic(it) }, parts, true,
                    ),
                )
                i += n
                continue
            }
            val t = tokens[i]
            val core = EDict.normalize(t)
            val isWord = core.any { it.isLetter() }
            val ipa = if (isWord) EDict.ipa(core) else null
            groups.add(
                WordGroup(
                    groups.size, t, ipa ?: "", ipa?.let(EnglishReading::cyrillic) ?: "",
                    if (isWord) rubyParts(t) else listOf(RubyPart(t, null)), isWord,
                ),
            )
            i += 1
        }
        val line = AnalyzedLine(text, groups, "en")
        cache.put(text, line)
        return line
    }

    /** The word gets the IPA, punctuation around it stays bare: "(water," has the reading over water only. */
    private fun rubyParts(token: String): List<RubyPart> {
        val first = token.indexOfFirst { it.isLetterOrDigit() }
        val last = token.indexOfLast { it.isLetterOrDigit() }
        if (first < 0 || last < 0) return listOf(RubyPart(token, null))
        val lead = token.substring(0, first)
        val core = token.substring(first, last + 1)
        val tail = token.substring(last + 1)
        val out = ArrayList<RubyPart>()
        if (lead.isNotEmpty()) out.add(RubyPart(lead, null))
        out.add(RubyPart(core, EDict.ipa(EDict.normalize(core))))
        if (tail.isNotEmpty()) out.add(RubyPart(tail, null))
        return out
    }

    /** Words of a phrase start nothing: «to be» or «of the» are not looked for. */
    private val noPhraseStart = setOf("to", "the", "and", "or", "of", "is", "it", "i", "you", "he", "she", "we", "they")
    private val phrasePos = setOf("phrase", "verb", "adv", "prep", "conj", "intj", "adj")

    /** Length of a set phrase starting at a token, three or two words, when the dictionary has it. */
    private fun phraseLength(tokens: List<String>, i: Int): Int? {
        for (n in listOf(3, 2)) {
            if (i + n > tokens.size) continue
            val slice = tokens.subList(i, i + n)
            // Punctuation inside breaks a phrase: "gave, up" is two words.
            if (slice.dropLast(1).any { t -> t.lastOrNull()?.isLetter() != true }) continue
            val words = slice.map { EDict.normalize(it).lowercase() }
            if (!words.all { w -> w.isNotEmpty() && w.all { it.isLetter() || it == '\'' } }) continue
            if (words[0] in noPhraseStart) continue
            val rest = words.drop(1).joinToString(" ")
            val firsts = arrayListOf(words[0])
            for ((id, tag) in EDict.forms(words[0])) {
                if (tag.isEmpty()) continue
                EDict.entry(id)?.let { firsts.add(it.headword.lowercase()) }
            }
            for (first in firsts) {
                val phrase = "$first $rest"
                if (EDict.forms(phrase).any { (id, _) ->
                        EDict.entry(id)?.let { it.ru.isNotEmpty() && it.firstPos in phrasePos } ?: false
                    }
                ) return n
            }
        }
        return null
    }
}

/** Russian letter approximation of an American pronunciation, with the stress shown by an accent. */
object EnglishReading {
    private val diphthongs = listOf("aɪ" to "ай", "aʊ" to "ау", "eɪ" to "эй", "oʊ" to "оу", "ɔɪ" to "ой")
    private val vowels = mapOf(
        'i' to "и", 'ɪ' to "и", 'u' to "у", 'ʊ' to "у", 'ɑ' to "а", 'ʌ' to "а", 'ə' to "э", 'ɔ' to "о", 'æ' to "э", 'ɛ' to "э",
        'e' to "э", 'o' to "о", 'a' to "а", 'ɒ' to "о",
    )
    private val consonants = mapOf(
        'b' to "б", 'd' to "д", 'f' to "ф", 'ɡ' to "г", 'g' to "г", 'h' to "х", 'k' to "к", 'l' to "л", 'm' to "м", 'n' to "н", 'ŋ' to "нг",
        'p' to "п", 'r' to "р", 's' to "с", 't' to "т", 'v' to "в", 'z' to "з", 'ʃ' to "ш", 'ʒ' to "ж", 'θ' to "с", 'ð' to "з", 'w' to "у",
    )
    private val iotated = mapOf('u' to "ю", 'ʊ' to "ю", 'ɑ' to "я", 'æ' to "я", 'ɛ' to "е", 'e' to "е", 'ɔ' to "йо", 'o' to "йо", 'ə' to "е", 'ʌ' to "я")

    fun cyrillic(ipa: String): String {
        val s = ipa.toCharArray()
        val out = StringBuilder()
        var i = 0
        var stressNext = false
        fun vowel(text: String) {
            if (stressNext && text.isNotEmpty()) {
                out.append(text[0]).append('́').append(text.substring(1))
                stressNext = false
            } else {
                out.append(text)
            }
        }
        while (i < s.size) {
            val c = s[i]
            val next: Char? = if (i + 1 < s.size) s[i + 1] else null
            when {
                c == 'ˈ' -> { stressNext = true; i += 1; continue }
                c == 'ˌ' || c == '.' -> { i += 1; continue }
                c == ' ' -> { out.append(' '); i += 1; continue }
                c == 'ɝ' || c == 'ɚ' -> {
                    // ё carries its own stress, no accent over it.
                    out.append(if (stressNext) "ёр" else "эр")
                    stressNext = false
                    i += 1
                    continue
                }
            }
            if (next != null) {
                val d = diphthongs.firstOrNull { it.first == "$c$next" }
                if (d != null) {
                    vowel(d.second)
                    i += 2
                    continue
                }
            }
            if (c == 't' && next == 'ʃ') { out.append("ч"); i += 2; continue }
            if (c == 'd' && next == 'ʒ') { out.append("дж"); i += 2; continue }
            if (c == 'j') {
                val v = next?.let { iotated[it] }
                if (v != null) {
                    vowel(v)
                    i += 2
                } else {
                    out.append("й")
                    i += 1
                }
                continue
            }
            val v = vowels[c]
            val k = consonants[c]
            if (v != null) vowel(v) else if (k != null) out.append(k)
            i += 1
        }
        return out.toString()
    }
}

object EnglishLanguage : StudyLanguage {
    override val id = "en"
    override val title = "Английский"
    override val genitive = "английского"
    override val flag = "🇺🇸"
    override val region = "US"
    override val speechLocale = "en-US"
    override val voices = listOf(
        VoiceInfo("en-US-AriaNeural", "Ария", "en-US"),
        VoiceInfo("en-US-GuyNeural", "Гай", "en-US"),
        VoiceInfo("en-GB-SoniaNeural", "Соня, британский", "en-GB"),
        VoiceInfo("en-GB-RyanNeural", "Райан, британский", "en-GB"),
    )
    override val defaultVoice = "en-US-AriaNeural"
    override val rubyTitle = "Транскрипция над словами"
    override val rubyChip = "ə"
    override val romanTitle = "Чтение русскими буквами"
    override val charactersTitle = ""
    override val sample = "I'm learning English with YouTube"
    override val sampleTranslation = "Я учу английский по YouTube"
    override val distinctScript = false

    /** Words every learner knows or that carry grammar only; they get no meaning under them. */
    private val noGloss = setOf(
        "a", "an", "the", "to", "of", "and", "or", "but", "in", "on", "at", "by", "for", "with", "from", "as", "if", "so",
        "i", "you", "he", "she", "it", "we", "they", "me", "him", "her", "us", "them", "my", "your", "his", "its", "our", "their",
        "this", "that", "these", "those", "is", "am", "are", "was", "were", "be", "been", "do", "does", "did", "have", "has", "had",
        "will", "would", "can", "could", "not", "no", "yes", "oh", "uh", "um", "yeah", "ok", "okay", "hey", "hi", "i'm", "it's",
        "don't", "that's", "what", "who", "how", "why", "where", "when", "all", "just", "very", "too", "also", "there", "here",
    )

    private val posNames = mapOf(
        "noun" to "сущ.", "verb" to "гл.", "adj" to "прил.", "adv" to "нареч.", "pron" to "мест.", "prep" to "предлог", "conj" to "союз",
        "intj" to "межд.", "num" to "числ.", "phrase" to "выражение", "article" to "артикль", "particle" to "частица", "name" to "имя",
        "abbrev" to "сокращение", "prefix" to "приставка", "suffix" to "суффикс",
    )

    override fun detects(text: String): Boolean {
        var latin = 0
        var other = 0
        var i = 0
        while (i < text.length) {
            val u = text.codePointAt(i)
            when (u) {
                in 0x41..0x5A, in 0x61..0x7A -> latin += 1
                in 0x0400..0x04FF -> other += 1
                else -> if (Scripts.isForeignScript(u)) return false
            }
            i += Character.charCount(u)
        }
        return latin >= 2 && other * 2 < latin
    }

    override fun analyze(text: String) = EnglishAnalyzer.analyze(text)
    override fun cachedAnalysis(text: String) = EnglishAnalyzer.cached(text)
    override fun lookup(text: String, limit: Int): List<LookupResult> = EDict.lookup(text, null, limit)

    override fun wantsGloss(word: String): Boolean {
        val w = EDict.normalize(word).lowercase()
        if (w.length <= 1 || !w.any { it.isLetter() }) return false
        return w !in noGloss
    }

    /** IPA of the word or of each word of a phrase, in brackets as in Russian dictionaries. */
    fun ipaOf(text: String): String? {
        val parts = EDict.normalize(text).split(" ").mapNotNull { EDict.ipa(it) }
        return if (parts.isEmpty()) null else parts.joinToString(" ")
    }

    override fun readingAbove(headword: String, entry: DictEntry?, hint: String?): String? {
        ipaOf(headword)?.let { return "[$it]" }
        if (!hint.isNullOrEmpty() && !hint.startsWith("[")) return "[$hint]"
        return hint
    }

    override fun roman(headword: String, entry: DictEntry?, hint: String?): String {
        ipaOf(headword)?.let { return EnglishReading.cyrillic(it) }
        if (hint.isNullOrEmpty()) return ""
        return EnglishReading.cyrillic(hint.trim('[', ']', '/'))
    }

    override fun characters(headword: String, entry: DictEntry?): List<KanjiInfo> = emptyList()

    override fun entrySubtitle(entry: DictEntry): String? {
        val parts = ArrayList<String>()
        posNames[entry.firstPos]?.let(parts::add)
        if (entry.pronunciation.isNotEmpty()) parts.add(entry.pronunciation)
        return if (parts.isEmpty()) null else parts.joinToString("  ")
    }
}
