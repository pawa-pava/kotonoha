package com.pawapava.kotonoha.study.lang.ko

import com.pawapava.kotonoha.study.lang.BoundedCache
import com.pawapava.kotonoha.study.lang.DictDb
import com.pawapava.kotonoha.study.lang.DictEntry
import com.pawapava.kotonoha.study.lang.LookupResult
import com.pawapava.kotonoha.study.lang.Sense
import com.pawapava.kotonoha.study.lang.str

/**
 * Read only Basic Korean Dictionary of NIKL with Russian, English and Japanese equivalents, built by
 * tools/build_ko_dict.py. A word in text is found by peeling particles and verb endings off it.
 */
object KDict {
    private val db = DictDb("ko.sqlite")
    private val formCache = BoundedCache<String, List<Int>>(20000)
    private val entryCache = BoundedCache<Int, DictEntry>(20000)
    private val lookupCache = BoundedCache<String, List<LookupResult>>(5000)

    fun entries(form: String): List<DictEntry> {
        val ids = formCache.get(form) ?: (
            db.query("SELECT entry FROM form WHERE text = ?", arrayOf(form)) { c ->
                val out = ArrayList<Int>()
                while (c.moveToNext()) out.add(c.getInt(0))
                out
            } ?: emptyList()
            ).also { formCache.put(form, it) }
        return ids.mapNotNull(::loadEntry)
    }

    private fun loadEntry(id: Int): DictEntry? {
        entryCache.get(id)?.let { return it }
        val entry = db.query(
            "SELECT word, pos, level, origin, pron, ru, en, ja, homonym FROM entry WHERE id = ?",
            arrayOf(id.toString()),
        ) { c ->
            if (!c.moveToFirst()) return@query null
            fun lines(s: String) = if (s.isEmpty()) emptyList() else s.split("\n")
            val level = c.getInt(2)
            val ru = lines(c.str(5)).map { line ->
                val parts = line.split("\t")
                Sense(emptyList(), parts[0], if (parts.size > 1) parts[1] else "")
            }
            DictEntry(
                id = id,
                common = level == 1 || level == 2,
                kanji = listOf(c.str(0)),
                kana = emptyList(),
                pos = setOf(c.str(1)),
                ru = ru,
                en = lines(c.str(6)).map { Sense(emptyList(), it) },
                origin = c.str(3),
                pronunciation = c.str(4),
                level = level,
                ja = lines(c.str(7)),
                homonym = c.getInt(8),
            )
        } ?: return null
        entryCache.put(id, entry)
        return entry
    }

    private val nominalPOS = setOf("명사", "대명사", "수사", "의존 명사", "부사", "관형사", "감탄사")
    private val predicatePOS = setOf("동사", "형용사", "보조 동사", "보조 형용사")
    private val functionPOS = setOf("조사", "어미", "접사")

    /** Best dictionary entries for a word as written in a sentence, with what was peeled off as the reason. */
    fun lookup(raw: String, limit: Int = 8): List<LookupResult> {
        val word = raw.filter(Hangul::isHangul)
        if (word.isEmpty()) return emptyList()
        lookupCache.get(word)?.let { return it.take(limit) }

        val chars = word.toCharArray()
        val scored = ArrayList<Pair<LookupResult, Int>>()
        val seen = HashSet<Int>()
        for (k in minOf(chars.size, 12) downTo 1) {
            val part = String(chars, 0, k)
            val rest = String(chars, k, chars.size - k)
            val restNominal = KoreanMorph.isParticleChain(rest)
            val restVerbal = KoreanMorph.isEndingChain(rest)
            if (!restNominal && !restVerbal) continue
            if (restNominal) {
                for (e in entries(part)) {
                    if (e.id in seen) continue
                    val pos = e.firstPos
                    if (pos in predicatePOS) continue
                    // A bare particle or ending entry only when it is the whole word.
                    if (pos in functionPOS && k < chars.size) continue
                    seen.add(e.id)
                    var score = k * 4 + levelScore(e.level) + 2
                    if (rest.isEmpty()) score += if (word.endsWith("요")) -2 else 1
                    // Interjections do not take particles: 그래요 is 그렇다, not 그래.
                    if (pos == "감탄사" && rest.isNotEmpty()) score -= 4
                    val reasons = if (rest.isEmpty()) emptyList() else listOf("частица $rest")
                    scored.add(LookupResult(e, word, e.headword, reasons) to score)
                }
            }
            for ((stem, changes) in KoreanMorph.predicateStems(chars.copyOfRange(0, k), rest.firstOrNull())) {
                for (e in entries(stem + "다")) {
                    if (e.id in seen) continue
                    if (e.firstPos !in predicatePOS) continue
                    seen.add(e.id)
                    var score = k * 4 + levelScore(e.level) - changes * 2
                    if (restVerbal) score += 2
                    // Polite and plain sentence endings are far more often a verb than a noun.
                    if (word.endsWith("요")) score += 5 else if (word.endsWith("다") || word.endsWith("까")) score += 3
                    if (e.firstPos.startsWith("보조")) score -= 3
                    val reasons = if (rest.isEmpty()) emptyList() else listOf("окончание -$rest")
                    scored.add(LookupResult(e, word, e.headword, reasons) to score)
                }
            }
        }
        // Grammar words alone, like 은 or 에서, when nothing else fits.
        if (scored.isEmpty()) {
            for (e in entries(word)) {
                if (!seen.add(e.id)) continue
                scored.add(LookupResult(e, word, e.headword, emptyList()) to 0)
            }
        }
        val results = scored.sortedWith(
            compareByDescending<Pair<LookupResult, Int>> { it.second }
                // The dictionary numbers homonyms by how basic the meaning is.
                .thenBy { it.first.entry.homonym }
                .thenBy { it.first.entry.id },
        ).map { it.first }
        lookupCache.put(word, results)
        return results.take(limit)
    }

    private fun levelScore(level: Int) = when (level) {
        1 -> 4
        2 -> 2
        3 -> 1
        else -> 0
    }
}

/** Korean particles, endings and the spelling changes a verb stem goes through before them. */
object KoreanMorph {
    val particles = setOf(
        "이", "가", "은", "는", "을", "를", "에", "에서", "에게", "에게서", "한테", "한테서", "께", "께서", "의", "도", "만",
        "로", "으로", "로서", "으로서", "로써", "으로써", "와", "과", "랑", "이랑", "하고", "나", "이나", "나마", "이나마",
        "까지", "부터", "마다", "보다", "처럼", "같이", "만큼", "밖에", "조차", "마저", "야", "아", "이야", "요", "이요",
        "든지", "이든지", "라도", "이라도", "들", "뿐", "대로", "씩", "쯤", "엔", "에선", "에겐", "론", "으론", "인가",
        "이다", "다", "입니다", "입니까", "이에요", "예요", "이었다", "였다", "이었어요", "였어요", "이었어", "였어", "인데",
        "이고", "고", "라고", "이라고", "란", "이란", "인", "이면", "면", "이지", "지", "이죠", "죠", "이네", "네", "이니까",
        "니까", "라서", "이라서", "잖아", "이잖아", "거든", "이거든", "냐", "이냐", "니", "이니", "이세요", "세요", "이라",
        "라", "인가요", "가요", "일", "이었", "였", "이에", "에요", "이야말로", "야말로",
    )

    val endings = setOf(
        "다", "요", "어", "아", "여", "어요", "아요", "여요", "에요", "예요", "었", "았", "였", "겠", "시", "으시", "세요",
        "으세요", "셨", "으셨", "셔", "으셔", "십", "으십", "신", "으신", "실", "으실", "습니다", "니다", "습니까", "니까",
        "으니까", "면", "으면", "고", "지", "지만", "죠", "지요", "는데", "은데", "데", "는", "은", "을", "던", "기", "게",
        "거나", "려고", "으려고", "러", "으러", "자", "라", "어라", "아라", "서", "어서", "아서", "도", "어도", "아도", "네",
        "네요", "군", "군요", "는군요", "구나", "는구나", "잖아", "잖아요", "거든", "거든요", "더라", "다가", "도록", "는지",
        "은지", "지도", "냐", "니", "나", "까", "을까", "래", "대", "단다", "답니다", "랍니다", "야", "거예요", "게요",
        "을게", "을게요", "께", "께요", "을래", "래요", "을래요", "는다", "든", "든지", "던데", "는다고", "다고", "냐고",
        "라고", "자고", "라는", "다는", "는다는", "대요", "재요", "며", "으며", "면서", "으면서", "므로", "으므로", "니까요",
        "거라", "만", "고요", "구요", "지마", "지마요", "음", "기에", "기로", "기도", "고서", "자마자", "ㅂ니다",
        "어야", "아야", "어야지", "아야지", "어서요", "아서요", "든가", "는가", "은가", "나요", "는데요", "은데요", "데요",
        "을까요", "까요", "더니", "었는데", "았는데", "겠네", "겠어요", "였는데", "어도요",
    )

    private val verbal = endings + particles

    /** The text after a noun is particles and copula forms one after another, like 들 + 에게 + 는. */
    fun isParticleChain(rest: String) = segments(rest, particles)

    /** The text after a verb stem is endings, optionally followed by particles, like 었 + 어요 or 기 + 는. */
    fun isEndingChain(rest: String) = segments(rest, verbal)

    private fun segments(s: String, set: Set<String>): Boolean {
        if (s.isEmpty()) return true
        val ok = BooleanArray(s.length + 1)
        ok[0] = true
        for (i in s.indices) {
            if (!ok[i]) continue
            for (len in 1..minOf(5, s.length - i)) {
                if (s.substring(i, i + len) in set) ok[i + len] = true
            }
        }
        return ok[s.length]
    }

    /**
     * Possible dictionary stems (without 다) for the front part of a word, with how many spelling changes
     * were undone: 가 from 갔, 하 from 했, 마시 from 마셔, 덥 from 더워, 모르 from 몰라, 살 from 사는.
     */
    fun predicateStems(part: CharArray, next: Char? = null): List<Pair<String, Int>> {
        val out = arrayListOf(String(part) to 0)
        val last = part.lastOrNull() ?: return out
        val s = Hangul.decompose(last) ?: return out
        val head = String(part, 0, part.size - 1)
        fun with(l: Int, v: Int, t: Int) = head + Hangul.compose(l, v, t)
        fun contracted(l: Int, v: Int, cost: Int) {
            when (v) {
                9 -> out.add(with(l, 8, 0) to cost)
                14 -> out.add(with(l, 13, 0) to cost)
                10 -> out.add(with(l, 11, 0) to cost)
                6 -> out.add(with(l, 20, 0) to cost)
                1 -> {
                    if (l == 18) out.add(with(l, 0, 0) to cost)
                    out.add(with(l, 4, 27) to cost + 1)
                    out.add(with(l, 0, 27) to cost + 1)
                }
                3 -> out.add(with(l, 2, 27) to cost + 1)
                4, 0 -> out.add(with(l, 18, 0) to cost)
            }
        }
        // Finals that belong to the ending: ㄴ ㄹ ㅁ ㅂ ㅆ, as in 간, 갈, 감, 갑니다, 갔어요.
        if (s.tail in listOf(4, 8, 16, 17, 20)) {
            out.add(with(s.lead, s.vowel, 0) to 1)
            contracted(s.lead, s.vowel, 2)
            if (s.tail == 4 || s.tail == 17 || s.tail == 16) out.add(with(s.lead, s.vowel, 8) to 1)
            if (s.tail == 4) out.add(with(s.lead, s.vowel, 27) to 1)
        }
        if (s.tail == 0) {
            contracted(s.lead, s.vowel, 1)
            val following = next?.let(Hangul::decompose)
            // ㄹ drops before ㄴ and ㅅ: 사세요 살, 아니까 알.
            if (following != null && (following.lead == 2 || following.lead == 9)) out.add(with(s.lead, s.vowel, 8) to 1)
            // ㅅ drops before a vowel: 나아요 낫, 지어 짓.
            if (following != null && following.lead == 11) out.add(with(s.lead, s.vowel, 19) to 1)
        }
        if (s.tail == 8) out.add(with(s.lead, s.vowel, 7) to 1)
        val prev = head.lastOrNull()?.let(Hangul::decompose)
        // ㅂ irregular: 더워 덥, 고마워 고맙, 도와 돕, 더운 덥.
        if (s.lead == 11 &&
            (s.vowel == 14 || s.vowel == 9 || (s.vowel == 13 && s.tail in listOf(0, 4, 8)) || (s.vowel == 14 && s.tail == 20)) &&
            prev != null && prev.tail == 0
        ) {
            out.add(head.dropLast(1) + Hangul.compose(prev.lead, prev.vowel, 17) to 2)
        }
        // 르 irregular: 몰라 모르, 불러 부르, 빨랐 빠르.
        if (s.lead == 5 && (s.vowel == 0 || s.vowel == 4) && (s.tail == 0 || s.tail == 20) && prev != null && prev.tail == 8) {
            out.add(head.dropLast(1) + Hangul.compose(prev.lead, prev.vowel, 0) + "르" to 2)
        }
        val seen = HashSet<String>()
        return out.filter { seen.add(it.first) }
    }
}
