package com.pawapava.kotonoha.study.lang.ja

import com.pawapava.kotonoha.study.lang.BoundedCache
import com.pawapava.kotonoha.study.lang.DictDb
import com.pawapava.kotonoha.study.lang.DictEntry
import com.pawapava.kotonoha.study.lang.KanjiInfo
import com.pawapava.kotonoha.study.lang.LookupResult
import com.pawapava.kotonoha.study.lang.Sense
import com.pawapava.kotonoha.study.lang.intOrNull
import com.pawapava.kotonoha.study.lang.str

/** Read only JMdict (Russian and English glosses) plus KANJIDIC2, built by tools/build_ja_dict.py. */
object JDict {
    val db = DictDb("ja.sqlite")
    private val entryCache = BoundedCache<Int, DictEntry>(3000)
    private val readingMemo = BoundedCache<String, List<String>>(20000)

    /** Longest match from the start of the text, with deinflection, like a pop up dictionary. */
    fun lookup(raw: String, limit: Int = 8): List<LookupResult> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()
        val chars = text.codePoints().toArray()
        var length = minOf(chars.size, 16)
        while (length > 0) {
            val prefix = String(chars, 0, length)
            val found = ArrayList<LookupResult>()
            val seen = HashSet<Int>()
            val variants = arrayListOf(prefix)
            val hira = Kana.toHiragana(prefix)
            if (hira != prefix) variants.add(hira)
            for (variant in variants) {
                for (cand in Deinflector.candidates(variant)) {
                    for (entry in entries(cand.text)) {
                        if (entry.id in seen) continue
                        if (cand.type != Deinflector.T.ANY && (Deinflector.typeOfPos(entry.pos) and cand.type) == 0) continue
                        seen.add(entry.id)
                        found.add(LookupResult(entry, prefix, cand.text, cand.reasons))
                    }
                }
            }
            if (found.isNotEmpty()) {
                found.sortWith(
                    compareBy<LookupResult> { it.reasons.size }
                        .thenBy { if (it.entry.common) 0 else 1 }
                        .thenBy { if (it.entry.ru.isNotEmpty()) 0 else 1 }
                        .thenBy { it.entry.id },
                )
                return found.take(limit)
            }
            length -= 1
        }
        return emptyList()
    }

    fun entries(form: String): List<DictEntry> {
        val ids = db.query("SELECT DISTINCT entry FROM form WHERE text = ? LIMIT 12", arrayOf(form)) { c ->
            val out = ArrayList<Int>()
            while (c.moveToNext()) out.add(c.getLong(0).toInt())
            out
        } ?: return emptyList()
        return ids.mapNotNull(::loadEntry)
    }

    private fun loadEntry(id: Int): DictEntry? {
        entryCache.get(id)?.let { return it }
        val entry = db.query("SELECT common, kanji, kana, pos, ru, en FROM entry WHERE id = ?", arrayOf(id.toString())) { c ->
            if (!c.moveToFirst()) return@query null
            fun split(s: String) = if (s.isEmpty()) emptyList() else s.split("、")
            fun senses(s: String) = s.split("\n").filter { it.isNotEmpty() }.map { line ->
                val tab = line.indexOf('\t')
                val tags = if (tab >= 0) line.substring(0, tab).split(" ").filter { it.isNotEmpty() } else emptyList()
                Sense(tags, if (tab >= 0) line.substring(tab + 1) else line)
            }
            DictEntry(
                id = id, common = c.getInt(0) != 0, kanji = split(c.str(1)), kana = split(c.str(2)),
                pos = c.str(3).split(" ").filter { it.isNotEmpty() }.toSet(), ru = senses(c.str(4)), en = senses(c.str(5)),
            )
        } ?: return null
        entryCache.put(id, entry)
        return entry
    }

    /** First readings of the entries that have this exact kanji spelling, most common first. */
    fun readings(forKanjiForm: String): List<String> {
        readingMemo.get(forKanjiForm)?.let { return it }
        val out = db.query(
            "SELECT e.kana FROM form f JOIN entry e ON e.id = f.entry WHERE f.text = ? AND f.kana = 0 ORDER BY f.common DESC, e.common DESC, e.id LIMIT 8",
            arrayOf(forKanjiForm),
        ) { c ->
            val list = ArrayList<String>()
            while (c.moveToNext()) {
                val first = c.str(0).split("、").firstOrNull().orEmpty()
                if (first.isNotEmpty()) {
                    val h = Kana.toHiragana(first)
                    if (h !in list) list.add(h)
                }
            }
            list
        } ?: return emptyList()
        readingMemo.put(forKanjiForm, out)
        return out
    }

    fun kanji(text: String): List<KanjiInfo> {
        val seen = HashSet<String>()
        val result = ArrayList<KanjiInfo>()
        text.codePoints().forEach { cp ->
            if (!Kana.isKanji(cp)) return@forEach
            val s = String(Character.toChars(cp))
            if (!seen.add(s)) return@forEach
            kanjiInfo(s)?.let(result::add)
        }
        return result
    }

    private fun kanjiInfo(ch: String): KanjiInfo? =
        db.query("SELECT onyomi, kunyomi, meaning, grade, jlpt, strokes FROM kanji WHERE ch = ?", arrayOf(ch)) { c ->
            if (!c.moveToFirst()) null
            else KanjiInfo(ch, c.str(0), c.str(1), c.str(2), c.intOrNull(3), c.intOrNull(4), c.intOrNull(5))
        }

    private val tagNames: Map<String, String> = mapOf(
        "n" to "сущ.", "pn" to "мест.", "adv" to "нареч.", "adj-i" to "прил. на い", "adj-na" to "прил. на な", "adj-no" to "прил. с の",
        "adj-pn" to "определит.", "adj-t" to "прил. на と", "adj-f" to "определит.", "adj-ix" to "прил. いい", "prt" to "частица",
        "conj" to "союз", "int" to "межд.", "exp" to "выражение", "pref" to "префикс", "suf" to "суффикс", "ctr" to "счётный суффикс",
        "aux-v" to "вспом. гл.", "aux-adj" to "вспом. прил.", "aux" to "вспом.", "num" to "числ.", "cop" to "связка",
        "v1" to "гл. ichidan", "v1-s" to "гл. ichidan", "vk" to "гл. くる", "vs" to "с する", "vs-i" to "гл. する", "vs-s" to "гл. する",
        "vz" to "гл. ずる", "vt" to "перех.", "vi" to "неперех.", "uk" to "обычно каной", "col" to "разг.", "sl" to "сленг",
        "hon" to "почтит.", "hum" to "скромн.", "pol" to "вежл.", "arch" to "арх.", "abbr" to "сокр.", "male" to "муж. речь",
        "fem" to "жен. речь", "vulg" to "груб.", "derog" to "пренебр.", "fam" to "фамильярн.", "joc" to "шутл.", "on-mim" to "звукоподр.",
        "id" to "идиома", "yoji" to "ёдзидзюкуго", "proverb" to "пословица", "net-sl" to "интернет сленг", "rare" to "редк.",
        "obs" to "устар.", "dated" to "устар.", "poet" to "поэт.", "chn" to "детск.", "form" to "офиц.", "ksb" to "кансай",
        "adv-to" to "нареч. с と", "n-suf" to "суффикс", "n-pref" to "префикс",
    )

    fun label(tag: String): String? {
        tagNames[tag]?.let { return it }
        if (tag.startsWith("v5")) return "гл. godan"
        if (tag.startsWith("v4") || tag.startsWith("v2")) return "гл. стар."
        return null
    }
}
