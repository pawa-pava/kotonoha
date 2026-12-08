package com.pawapava.kotonoha.study.lang.ja

import com.atilika.kuromoji.ipadic.Tokenizer
import com.pawapava.kotonoha.study.lang.AnalyzedLine
import com.pawapava.kotonoha.study.lang.BoundedCache
import com.pawapava.kotonoha.study.lang.RubyPart
import com.pawapava.kotonoha.study.lang.WordGroup

/**
 * Morphology for Japanese lines: word boundaries, readings, furigana and romaji. The iOS app gets tokens
 * and readings from Apple's tokenizer; here Kuromoji with IPADIC does that job, and its part of speech
 * tags help glue endings to their verbs. Readings are then fixed with JMdict, as on iOS.
 */
object JapaneseAnalyzer {
    private val tokenizer: Tokenizer by lazy { Tokenizer() }
    private val cache = BoundedCache<String, AnalyzedLine>(4000)

    private class Token(val surface: String, val reading: String, val pos1: String = "", val pos2: String = "")

    private val particles = setOf(
        "は", "が", "を", "に", "で", "へ", "と", "も", "の", "や", "か", "よ", "ね", "な", "から", "まで", "より",
        "って", "けど", "けれど", "し", "ぞ", "ぜ", "さ", "わ", "かな", "だけ", "しか", "ほど", "など", "なら",
    )
    private val strongAux = setOf(
        "ます", "まし", "ませ", "ましょ", "ましょう", "ません", "たい", "たく", "たかっ", "たけれ", "られ", "られる",
        "れる", "させ", "させる", "せる", "ちゃ", "ちゃっ", "ちゃう", "じゃっ", "じゃう", "てる", "てた", "とく", "とい",
    )
    private val weakAux = setOf(
        "た", "て", "で", "だ", "ない", "なかっ", "なく", "なけれ", "ば", "う", "よう", "ん", "たら", "だら", "たり",
        "だり", "ず", "ぬ", "れ", "せ", "さ", "そう", "すぎ",
    )

    /** Loads the tokenizer dictionary ahead of the first line, it takes a second. */
    fun warmUp() {
        tokenizer.tokenize("日本語")
    }

    fun cached(text: String): AnalyzedLine? = cache.get(text)

    fun analyze(text: String): AnalyzedLine {
        cache.get(text)?.let { return it }
        val line = build(text)
        cache.put(text, line)
        return line
    }

    /** Furigana segments for page text: kanji runs carry a reading, everything else is plain. */
    fun furigana(text: String): List<RubyPart> {
        val parts = ArrayList<RubyPart>()
        for (t in refine(tokenize(text))) appendParts(parts, align(t.surface, t.reading))
        return parts
    }

    fun reading(text: String): String = refine(tokenize(text)).joinToString("") { it.reading }

    private fun appendParts(parts: MutableList<RubyPart>, add: List<RubyPart>) {
        for (p in add) {
            val last = parts.lastOrNull()
            if (p.ruby == null && last != null && last.ruby == null) {
                parts[parts.size - 1] = RubyPart(last.text + p.text, null)
            } else {
                parts.add(p)
            }
        }
    }

    /** Fixes readings with JMdict and joins kanji compounds the tokenizer split (日本 + 語). */
    private fun refine(tokens: List<Token>): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            if (!Kana.hasKanji(t.surface)) {
                out.add(t)
                i += 1
                continue
            }
            var merged = false
            var n = minOf(4, tokens.size - i)
            while (n >= 2) {
                val slice = tokens.subList(i, i + n)
                if (slice.all { Kana.isKanjiOnly(it.surface) }) {
                    val surface = slice.joinToString("") { it.surface }
                    val r = JDict.readings(surface).firstOrNull()
                    if (r != null) {
                        out.add(Token(surface, r, slice[0].pos1, slice[0].pos2))
                        i += n
                        merged = true
                        break
                    }
                }
                n -= 1
            }
            if (merged) continue
            val known = JDict.readings(t.surface)
            val best = known.firstOrNull()
            if (best != null && (t.reading !in known || !Kana.isAllKana(t.reading))) {
                // The tokenizer's reading stays when it is one the dictionary knows for this spelling
                // (今日 as きょう in context); otherwise the most common dictionary reading wins.
                out.add(Token(t.surface, best, t.pos1, t.pos2))
            } else {
                out.add(t)
            }
            i += 1
        }
        return out
    }

    private fun build(text: String): AnalyzedLine {
        val tokens = refine(tokenize(text))
        val groups = ArrayList<MutableList<Token>>()
        for (t in tokens) {
            val last = groups.lastOrNull()
            if (last != null && attaches(t, last)) last.add(t) else groups.add(arrayListOf(t))
        }
        val result = ArrayList<WordGroup>()
        for ((i, g) in groups.withIndex()) {
            val surface = g.joinToString("") { it.surface }
            val reading = g.joinToString("") { it.reading }
            val parts = ArrayList<RubyPart>()
            for (t in g) appendParts(parts, align(t.surface, t.reading))
            val isWord = Kana.hasJapanese(surface)
            val romaji = if (g.size == 1 && surface in particles) {
                when (surface) {
                    "は" -> "wa"
                    "へ" -> "e"
                    "を" -> "o"
                    else -> Kana.romaji(reading)
                }
            } else if (isWord) {
                Kana.romaji(reading)
            } else {
                Kana.romaji(surface).trim()
            }
            result.add(WordGroup(i, surface, reading, romaji, parts, isWord))
        }
        return AnalyzedLine(text, result, "ja")
    }

    private fun attaches(t: Token, group: List<Token>): Boolean {
        val prev = group.lastOrNull() ?: return false
        val prevText = group.joinToString("") { it.surface }
        if (!Kana.hasJapanese(prev.surface) || !Kana.hasJapanese(t.surface)) return false
        if (group.size == 1 && prevText in particles) return false
        if (Kana.hasKanji(t.surface)) return false
        val h = Kana.toHiragana(t.surface)
        if (prev.surface.endsWith("っ") || prev.surface.endsWith("ッ")) return true
        if (h in strongAux) return true
        val prevInflects = prev.pos1 == "動詞" || prev.pos1 == "形容詞" || prev.pos1 == "助動詞" ||
            (prev.pos1 == "助詞" && prev.pos2 == "接続助詞")
        // Kuromoji tells endings from words: auxiliaries, dependent verbs (いる, しまう) and the te particle hang
        // on the verb before them.
        if (prevInflects) {
            if (t.pos1 == "助動詞") return true
            if ((t.pos1 == "動詞" || t.pos1 == "形容詞") && (t.pos2 == "非自立" || t.pos2 == "接尾")) return true
            if (t.pos1 == "助詞" && t.pos2 == "接続助詞" && h in setOf("て", "で", "ちゃ", "じゃ", "ば")) return true
        }
        val last = prev.surface.lastOrNull()
        if (h in weakAux && last != null && Kana.isHiragana(last.code)) {
            if ((h == "で" || h == "だ") && !prev.surface.endsWith("ん") && !prev.surface.endsWith("い")) return false
            return true
        }
        return false
    }

    private fun tokenize(text: String): List<Token> {
        if (text.isEmpty()) return emptyList()
        return tokenizer.tokenize(text).map { k ->
            val surface = k.surface
            var reading = Kana.toHiragana(surface)
            val r = k.reading
            if (Kana.hasKanji(surface) && r != null && r != "*") {
                val hira = Kana.toHiragana(r)
                if (Kana.isAllKana(hira)) reading = hira
            }
            Token(surface, reading, k.partOfSpeechLevel1 ?: "", k.partOfSpeechLevel2 ?: "")
        }
    }

    /** Splits a token into kanji runs with readings and kana runs without them (okurigana alignment). */
    fun align(surface: String, reading: String): List<RubyPart> {
        if (!Kana.hasKanji(surface) || !Kana.isAllKana(reading)) return listOf(RubyPart(surface, null))
        data class Run(val text: StringBuilder, val kanji: Boolean)
        val runs = ArrayList<Run>()
        var idx = 0
        while (idx < surface.length) {
            val cp = surface.codePointAt(idx)
            val chars = String(Character.toChars(cp))
            val kanji = Kana.isKanji(cp)
            val last = runs.lastOrNull()
            if (last != null && last.kanji == kanji) last.text.append(chars) else runs.add(Run(StringBuilder(chars), kanji))
            idx += Character.charCount(cp)
        }
        if (runs.size == 1) return listOf(RubyPart(surface, reading))
        val pattern = StringBuilder("^")
        for (run in runs) {
            pattern.append(if (run.kanji) "(.+?)" else "(" + Regex.escape(Kana.toHiragana(run.text.toString())) + ")")
        }
        pattern.append("$")
        val m = Regex(pattern.toString()).find(reading)
        if (m == null || m.groups.size != runs.size + 1) return listOf(RubyPart(surface, reading))
        return runs.mapIndexed { i, run ->
            if (run.kanji) RubyPart(run.text.toString(), m.groups[i + 1]?.value) else RubyPart(run.text.toString(), null)
        }
    }
}
