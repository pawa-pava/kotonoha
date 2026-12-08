package com.pawapava.kotonoha.study.lang.en

import com.pawapava.kotonoha.study.lang.BoundedCache
import com.pawapava.kotonoha.study.lang.DictDb
import com.pawapava.kotonoha.study.lang.DictEntry
import com.pawapava.kotonoha.study.lang.LookupResult
import com.pawapava.kotonoha.study.lang.Sense
import com.pawapava.kotonoha.study.lang.str

/**
 * English words of the Russian Wiktionary with WikDict translations and CMU pronunciations, built by
 * tools/build_en_dict.py. An inflected word is found through the form table, the lemma hint from its
 * sentence when there is one, contractions and suffix rules.
 */
object EDict {
    private val db = DictDb("en.sqlite")
    private val formCache = BoundedCache<String, List<Pair<Int, String>>>(30000)
    private val entryCache = BoundedCache<Int, DictEntry>(30000)
    private val rankCache = BoundedCache<Int, Int>(30000)
    private val ipaCache = BoundedCache<String, String>(30000)
    private val lookupCache = BoundedCache<String, List<LookupResult>>(4000)

    data class Hint(val lemma: String, val pos: String)

    /** Entries a lowercase written form belongs to, with the inflection it is ("" for the word itself). */
    fun forms(text: String): List<Pair<Int, String>> {
        formCache.get(text)?.let { return it }
        val found = db.query("SELECT entry, tag FROM form WHERE text = ?", arrayOf(text)) { c ->
            val out = ArrayList<Pair<Int, String>>()
            while (c.moveToNext()) out.add(c.getInt(0) to c.str(1))
            out
        } ?: emptyList()
        formCache.put(text, found)
        return found
    }

    fun has(text: String) = forms(text).isNotEmpty()

    fun entry(id: Int): DictEntry? {
        entryCache.get(id)?.let { return it }
        var rank = 0
        val entry = db.query("SELECT word, pos, pron, ru, rank FROM entry WHERE id = ?", arrayOf(id.toString())) { c ->
            if (!c.moveToFirst()) return@query null
            rank = c.getInt(4)
            val ru = c.str(3).split("\n").filter { it.isNotEmpty() }.map { line ->
                val tab = line.indexOf('\t')
                val note = if (tab >= 0) line.substring(tab + 1).replace(" ", "\n") else ""
                Sense(emptyList(), if (tab >= 0) line.substring(0, tab) else line, note)
            }
            DictEntry(
                id = id, common = rank >= 1100, kanji = listOf(c.str(0)), kana = emptyList(), pos = setOf(c.str(1)),
                ru = ru, en = emptyList(), pronunciation = c.str(2),
            )
        } ?: return null
        entryCache.put(id, entry)
        rankCache.put(id, rank)
        return entry
    }

    /** American pronunciation in IPA, without brackets. */
    fun ipa(word: String): String? {
        val key = word.lowercase()
        ipaCache.get(key)?.let { return it.ifEmpty { null } }
        var value = db.query("SELECT ipa FROM ipa WHERE word = ?", arrayOf(key)) { c ->
            if (c.moveToFirst()) c.str(0) else ""
        } ?: ""
        if (value.isEmpty() && key.contains("-")) {
            value = key.split("-").mapNotNull { ipa(it) }.joinToString("-")
        }
        ipaCache.put(key, value)
        return value.ifEmpty { null }
    }

    val tagNames = mapOf(
        "3sg" to "3 лицо ед. числа", "pl" to "мн. число", "past" to "прошедшее время", "pp" to "причастие прошедшего времени",
        "ing" to "форма на ing", "cmp" to "сравнительная степень", "sup" to "превосходная степень", "adv" to "наречие от прилагательного",
        "poss" to "притяжательная форма", "form" to "форма слова",
    )

    private data class Candidate(val text: String, val reasons: List<String>, val score: Int)

    /** Best dictionary entries for a word or a short phrase as written in a sentence. */
    fun lookup(raw: String, hint: Hint?, limit: Int = 8): List<LookupResult> {
        val text = normalize(raw)
        if (!text.any { it.isLetter() }) return emptyList()
        val lower = text.lowercase()
        val cacheKey = lower + "|" + (hint?.let { it.lemma + "/" + it.pos } ?: "")
        lookupCache.get(cacheKey)?.let { return it.take(limit) }

        val candidates = arrayListOf(Candidate(lower, emptyList(), 100))
        val words = lower.split(" ")
        if (words.size > 1) {
            // Phrases: the first word may be inflected, gave up is give up.
            val rest = words.drop(1).joinToString(" ")
            for (c in stems(words[0])) candidates.add(Candidate(c.first + " " + rest, c.second, 92))
            for ((id, tag) in forms(words[0])) {
                if (tag.isEmpty()) continue
                val e = entry(id) ?: continue
                candidates.add(Candidate(e.headword.lowercase() + " " + rest, listOf(tagNames[tag] ?: ""), 95))
            }
        } else {
            if (hint != null && hint.lemma != lower && hint.lemma.isNotEmpty()) {
                candidates.add(Candidate(hint.lemma, emptyList(), 90))
            }
            candidates += contractions(lower)
            candidates += stems(lower).map { Candidate(it.first, it.second, 60) }
        }

        val scored = HashMap<Int, Pair<LookupResult, Int>>()
        for (c in candidates) {
            for ((id, tag) in forms(c.text)) {
                val e = entry(id) ?: continue
                var score = c.score
                var reasons = c.reasons.toMutableList()
                if (tag.isNotEmpty()) {
                    score -= 4
                    val name = tagNames[tag]
                    if (name != null && name !in reasons) reasons.add(0, name)
                }
                if (c.text != lower && reasons.isEmpty() && c.score == 90) reasons = mutableListOf(tagNames["form"]!!)
                val rank = rankCache.get(id) ?: 0
                score += minOf(rank, 2000) / 60
                val pos = e.firstPos
                if (pos.isNotEmpty() && hint != null && hint.pos.isNotEmpty()) {
                    if (pos == hint.pos) score += 22 else if (pos == "phrase" && words.size > 1) score += 10
                }
                // A capitalized entry is a name: Ran is not ran.
                val first = e.headword.firstOrNull()
                val typed = text.firstOrNull()
                if (first != null && first.isUpperCase() && typed != null && typed.isLowerCase()) score -= 30
                val matched = if (c.text == lower) e.headword else text
                val result = LookupResult(e, matched, e.headword, reasons.filter { it.isNotEmpty() })
                val old = scored[e.id]
                if (old != null && old.second >= score) continue
                scored[e.id] = result to score
            }
        }
        var ranked = scored.values.sortedWith(compareByDescending<Pair<LookupResult, Int>> { it.second }.thenBy { it.first.entry.id })
            .map { it.first }
        // non-procrastinators: the last part carries the meaning.
        val lastPart = lower.split("-").last()
        if (ranked.isEmpty() && words.size == 1 && lastPart.length > 2 && lastPart != lower) {
            ranked = lookup(lastPart, null, limit).map { it.copy(reasons = it.reasons + "часть слова $text") }
        }
        lookupCache.put(cacheKey, ranked)
        return ranked.take(limit)
    }

    /** Curly apostrophes made straight, punctuation around the word dropped. */
    fun normalize(raw: String): String {
        val straight = raw.replace('’', '\'').replace('‘', '\'')
        val trimmed = straight.trim { !(it.isLetter() || it.isDigit()) }
        return trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun contractions(w: String): List<Candidate> {
        val special = mapOf("won't" to "will", "can't" to "can", "shan't" to "shall", "ain't" to "be", "cannot" to "can")
        special[w]?.let { return listOf(Candidate(it, listOf("сокращение от $it not"), 85)) }
        val tails = listOf("n't" to "not", "'re" to "are", "'m" to "am", "'ll" to "will", "'ve" to "have", "'d" to "would", "'s" to "is")
        for ((tail, full) in tails) {
            if (!(w.endsWith(tail) && w.length > tail.length)) continue
            val base = w.dropLast(tail.length)
            val fullLemma = mapOf("are" to "be", "am" to "be", "is" to "be", "not" to "not")[full] ?: full
            val first = Candidate(base, listOf(if (tail == "'s") "$base с 's" else "сокращение от $base $full"), 84)
            return listOf(first, Candidate(fullLemma, listOf("сокращение от $base $full"), if (tail == "n't") 70 else 80))
        }
        return emptyList()
    }

    /** Dictionary form guesses by suffix: studies is study, stopped is stop, bigger is big. */
    fun stems(w: String): List<Pair<String, List<String>>> {
        val out = ArrayList<Pair<String, List<String>>>()
        fun add(s: String, tag: String) {
            if (s.length < 2) return
            out.add(s to listOf(tagNames[tag] ?: ""))
        }
        fun undouble(s: String): String? {
            if (s.length < 3) return null
            val last = s.last()
            if (s[s.length - 2] != last || last in "aeiouwxy") return null
            return s.dropLast(1)
        }
        if (w.endsWith("'s")) add(w.dropLast(2), "poss")
        if (w.endsWith("s'")) add(w.dropLast(1), "poss")
        if (w.endsWith("ies")) add(w.dropLast(3) + "y", "3sg")
        if (w.endsWith("es")) add(w.dropLast(2), "3sg")
        if (w.endsWith("s") && !w.endsWith("ss")) add(w.dropLast(1), "pl")
        if (w.endsWith("ves")) {
            add(w.dropLast(3) + "f", "pl")
            add(w.dropLast(3) + "fe", "pl")
        }
        if (w.endsWith("ied")) add(w.dropLast(3) + "y", "past")
        if (w.endsWith("ed")) {
            val s = w.dropLast(2)
            add(s, "past")
            add(s + "e", "past")
            undouble(s)?.let { add(it, "past") }
        }
        if (w.endsWith("ing")) {
            val s = w.dropLast(3)
            add(s, "ing")
            add(s + "e", "ing")
            undouble(s)?.let { add(it, "ing") }
            if (s.endsWith("y")) add(s.dropLast(1) + "ie", "ing")
        }
        if (w.endsWith("ier")) add(w.dropLast(3) + "y", "cmp")
        if (w.endsWith("iest")) add(w.dropLast(4) + "y", "sup")
        if (w.endsWith("er")) {
            val s = w.dropLast(2)
            add(s, "cmp")
            add(s + "e", "cmp")
            undouble(s)?.let { add(it, "cmp") }
        }
        if (w.endsWith("est")) {
            val s = w.dropLast(3)
            add(s, "sup")
            add(s + "e", "sup")
            undouble(s)?.let { add(it, "sup") }
        }
        if (w.endsWith("ily")) add(w.dropLast(3) + "y", "adv")
        if (w.endsWith("ally")) add(w.dropLast(4), "adv")
        if (w.endsWith("ly")) add(w.dropLast(2), "adv")
        return out
    }
}
